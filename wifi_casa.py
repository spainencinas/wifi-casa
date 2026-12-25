"""Corta y devuelve el wifi de la tele, por su MAC, en un Netgear WAX6xx.

Los datos de la casa (contraseña, MAC, direcciones) se guardan solo en el móvil,
en ~/.config/wifi-casa/config.json. No deben subirse nunca a este repositorio.
"""
import getpass
import json
import os
import re
import socket
import sys
import time
from concurrent.futures import ThreadPoolExecutor

import requests
import urllib3

urllib3.disable_warnings()  # el Netgear usa un certificado propio
CONFIG = os.path.expanduser("~/.config/wifi-casa/config.json")
ANTIGUO = os.path.expanduser("~/.boton-tele")
RELLENO = "02-00-00-00-00-01"  # MAC inventada, para que la lista nunca quede vacía


class Fallo(Exception):
    pass


def normal(mac):
    return str(mac).strip().upper().replace(":", "-")


class Netgear:
    def __init__(self, host, clave):
        self.url = "https://" + host
        self.clave = clave
        self.cookie = self.token = None

    def _enviar(self, metodo, ruta, datos=None, espera=15):
        cabeceras = {}
        if self.cookie:
            cabeceras["Cookie"] = "lhttpdsid=" + self.cookie
        if self.token:
            cabeceras["security"] = self.token
        try:
            r = requests.request(metodo, self.url + ruta, headers=cabeceras, verify=False,
                                 data=None if datos is None else json.dumps(datos), timeout=espera)
        except requests.RequestException as e:
            raise Fallo("No llego al Netgear (%s). ¿Estás en el wifi de casa?" % type(e).__name__)
        for paso in r.history + [r]:
            c = re.search(r"lhttpdsid=([^;,\s]+)", paso.headers.get("Set-Cookie", ""))
            if c:
                self.cookie = c.group(1)
        return r

    def entrar(self):
        self._enviar("GET", "/")
        r = self._enviar("POST", "/socketCommunication", {"system": {"basicSettings": {
            "adminName": "admin", "adminPasswd": self.clave}}})
        try:
            cuerpo = r.json()
        except ValueError:
            cuerpo = {}
        datos = cuerpo.get("data") if isinstance(cuerpo.get("data"), dict) else {}
        error = str(datos.get("err_code", ""))
        self.token = r.headers.get("security") or cuerpo.get("system", {}).get("security_token")
        if r.status_code in (401, 403) or error in ("26", "27"):
            raise Fallo("El Netgear rechaza la contraseña. Si la has cambiado, ejecuta:\n"
                        "  bash ~/wifi-casa/instalar.sh configurar")
        if not self.token or not self.cookie:
            raise Fallo("El Netgear contesta, pero no me deja entrar (HTTP %s, estado %s, error %s)."
                        % (r.status_code, cuerpo.get("status"), error or "-"))

    def pedir(self, sistema, espera=15):
        r = self._enviar("POST", "/socketCommunication", {"system": sistema}, espera)
        try:
            cuerpo = r.json()
        except ValueError:
            cuerpo = {}
        if r.status_code != 200 or str(cuerpo.get("status")) != "0":
            raise Fallo("El Netgear no ha aceptado la orden (HTTP %s, estado %s)."
                        % (r.status_code, cuerpo.get("status")))
        return cuerpo.get("system", {})

    def salir(self):
        try:
            self._enviar("POST", "/logout", {"admin": "admin"}, 5)
        except Fallo:
            pass

    def _tabla(self, grupo, contenido, espera=15):
        s = self.pedir({"accessControlSettings": {"wlanAccessControlLocalTable": {grupo: contenido}}}, espera)
        return s.get("accessControlSettings", {}).get("wlanAccessControlLocalTable", {}).get(grupo, {})

    def grupo(self):
        """El grupo de bloqueo puesto en las redes wifi: (identificador, nombre). Tiene que ser de denegar."""
        s = self.pedir({"wlanSettings": {"wlanSettingTable": {"ssidGetDetails": ""}}})
        redes = s["wlanSettings"]["wlanSettingTable"]["ssidGetDetails"]
        usados = {v.get("accessControlGroup") for red in redes.values()
                  for b, banda in red.items() if re.fullmatch(r"wlan\d", b)
                  for v in banda.values() if isinstance(v, dict) and str(v.get("vapProfileStatus")) != "0"}
        if len(usados) != 1 or not re.fullmatch(r"group\d", str(next(iter(usados)))):
            raise Fallo("Las redes wifi del Netgear tienen que usar todas el mismo grupo de MAC ACL.")
        ident = usados.pop()
        g = self._tabla(ident, {"name": "", "accessControlPolicy": ""})
        if g.get("accessControlPolicy") != "deny":
            raise Fallo("El grupo de MAC ACL del Netgear no es de denegar. No toco nada.")
        return ident, g["name"]

    def bloqueadas(self, ident):
        lista = self._tabla(ident, {"macList": ""}).get("macList")
        if not isinstance(lista, list):
            raise Fallo("No puedo leer la lista de bloqueados. No toco nada.")
        return [normal(m) for m in lista]

    def guardar(self, ident, nombre, lista):
        self._tabla(ident, {"name": nombre, "accessControlPolicy": "deny", "macList": lista}, 60)

    def conectados(self):
        """[(mac, ip, nombre)] de los aparatos conectados por wifi."""
        salida = []
        for b in ("wlan0", "wlan1"):
            s = self.pedir({"monitor": {"optCliList": {b: {"3146087": ""}}}})
            lista = s.get("monitor", {}).get("optCliList", {}).get(b, {}).get("3146087", [])
            for c in lista if isinstance(lista, list) else []:
                salida.append((normal(c.get("mac", "")), c.get("ip") or "", c.get("hname") or "sin nombre"))
        return salida


def es_netgear(host):
    try:
        r = requests.get("https://%s/" % host, verify=False, timeout=3)
    except requests.RequestException:
        return False
    return bool(re.search(r"<title>\s*NETGEAR\s+WAX6", r.text, re.I))


def buscar_netgear():
    """Mira en la red del móvil qué aparato es el Netgear. No envía la contraseña."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("192.0.2.1", 9))  # no envía nada: solo sirve para saber la IP propia
        propia = s.getsockname()[0]
    except OSError:
        return None
    finally:
        s.close()
    base = propia.rsplit(".", 1)[0]
    ips = ["%s.%d" % (base, n) for n in range(1, 255)]
    with ThreadPoolExecutor(64) as grupo:
        for ip, si in zip(ips, grupo.map(es_netgear, ips)):
            if si:
                return ip
    return None


def leer():
    try:
        with open(CONFIG) as f:
            cfg = json.load(f)
        if all(cfg.get(k) for k in ("host", "clave", "mac")):
            return cfg
    except (OSError, ValueError, AttributeError):
        pass
    return None


def escribir(cfg):
    os.makedirs(os.path.dirname(CONFIG), mode=0o700, exist_ok=True)
    fd = os.open(CONFIG, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as f:
        json.dump(cfg, f)


def migrar():
    """Aprovecha los datos de la primera versión del botón, si los hay."""
    try:
        with open(os.path.join(ANTIGUO, "config.json")) as f:
            viejo = json.load(f)
        with open(os.path.join(ANTIGUO, "tele.py")) as f:
            mac = re.search(r'^MAC_TELE = "([0-9A-F-]{17})"', f.read(), re.M)
        escribir({"host": viejo["host"], "clave": viejo["clave"], "mac": mac.group(1),
                  "ip": viejo.get("ip_tele", "")})
    except (OSError, ValueError, KeyError, AttributeError):
        return False
    return True


def preparar():
    """Lo que hace el instalador: configura solo si hace falta."""
    if leer():
        print("Ya estaba configurado.")
    elif migrar():
        print("He aprovechado los datos que ya tenías.")
    else:
        configurar()


def configurar():
    cfg = leer() or {}
    print("Buscando el Netgear...")
    host = buscar_netgear()
    if host:
        print("Encontrado en", host)
    else:
        host = input("No lo encuentro. Escribe su IP (o Intro para salir): ").strip()
        host = re.sub(r"^https?://", "", host).split("/")[0]
        if not host:
            raise Fallo("Sin cambios.")
    clave = getpass.getpass("Contraseña de administrador del Netgear (no se ve al escribir): ")
    print("Has escrito %d caracteres. Conectando..." % len(clave))
    red = Netgear(host, clave)
    red.entrar()
    try:
        ident, _ = red.grupo()
        conectados = red.conectados()
        bloqueadas = [m for m in red.bloqueadas(ident) if m != RELLENO]
    finally:
        red.salir()

    vistos = {m for m, _, _ in conectados}
    opciones = [(m, "", "bloqueado ahora") for m in bloqueadas if m not in vistos] + conectados
    opciones.sort(key=lambda o: (o[0] != cfg.get("mac"), "LG" not in o[2].upper() and "TV" not in o[2].upper()))
    if not opciones:
        raise Fallo("No hay aparatos conectados al Netgear.")
    print("\n¿Cuál es la tele? Si no sale, enciéndela y repite.")
    for i, (mac, ip, nombre) in enumerate(opciones, 1):
        print("%2d. %s  %s  %s" % (i, nombre, ip, mac))
    while True:
        n = input("Número (o Intro para salir): ").strip()
        if not n:
            raise Fallo("Sin cambios.")
        if n.isdigit() and 1 <= int(n) <= len(opciones):
            break
        print("Ese número no está en la lista.")
    mac, ip, nombre = opciones[int(n) - 1]
    escribir({"host": host, "clave": clave, "mac": mac, "ip": ip or (cfg.get("ip", "") if mac == cfg.get("mac") else "")})
    print("\nGuardado:", nombre, mac)


def responde(ip):
    for puerto in (3001, 3000):
        try:
            socket.create_connection((ip, puerto), 2).close()
            return True
        except ConnectionRefusedError:
            return True
        except OSError:
            pass
    return False


def pulsar(cortar):
    cfg = leer()
    if not cfg:
        raise Fallo("Falta configurar. Ejecuta:\n  bash ~/wifi-casa/instalar.sh configurar")
    mac = cfg["mac"]
    print("Cortando" if cortar else "Devolviendo", "el wifi de la tele. Puede tardar medio minuto...")
    red = Netgear(cfg["host"], cfg["clave"])
    red.entrar()
    try:
        ident, nombre = red.grupo()
        lista = red.bloqueadas(ident)
        if cortar:
            ip = next((i for m, i, _ in red.conectados() if m == mac and i), None)
            if ip and ip != cfg.get("ip"):
                cfg["ip"] = ip
                escribir(cfg)
        if (mac in lista) != cortar:
            nueva = [m for m in lista if m not in (mac, RELLENO)] + [RELLENO] + ([mac] if cortar else [])
            try:
                red.guardar(ident, nombre, nueva)
            except Fallo:
                pass  # el wifi puede parpadear al guardar: manda lo que se lea después
            for _ in range(8):
                try:
                    if (mac in red.bloqueadas(ident)) == cortar:
                        break
                except Fallo:
                    pass
                time.sleep(4)
                try:
                    red.entrar()
                except Fallo:
                    pass
            else:
                raise Fallo("He dado la orden, pero el Netgear no confirma el cambio.")
    finally:
        red.salir()
    if not cortar:
        print("\n  TELE CON WIFI")
    else:
        print("\n  TELE BLOQUEADA\nLo que ya esté cargado puede seguir unos minutos.")
        if cfg.get("ip"):
            print("Compruebo que no se cuele por otro wifi...")
            time.sleep(20)
            if responde(cfg["ip"]):
                raise Fallo("OJO: la tele sigue con red. Mira si el otro router tiene encendida la luz WLAN.")
            print("  TELE SIN WIFI")
    time.sleep(1)


ORDENES = {"preparar": preparar, "configurar": configurar,
           "cortar": lambda: pulsar(True), "devolver": lambda: pulsar(False)}

if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] not in ORDENES:
        sys.exit("Uso: wifi_casa.py " + " | ".join(ORDENES))
    try:
        ORDENES[sys.argv[1]]()
    except Fallo as e:
        sys.exit("\n%s" % e)
