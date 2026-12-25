package es.wificasa;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Habla con un punto de acceso Netgear WAX6xx para bloquear aparatos por su MAC.
 * Parte de lo descubierto en https://github.com/rroller/netgear (licencia MIT).
 */
final class Netgear {
    /** MAC inventada, para que la lista de bloqueados nunca quede vacía. */
    static final String RELLENO = "02-00-00-00-00-01";

    static final class Fallo extends Exception {
        final boolean clave;

        Fallo(String mensaje) {
            this(mensaje, false);
        }

        Fallo(String mensaje, boolean clave) {
            super(mensaje);
            this.clave = clave;
        }
    }

    static final class Aparato {
        String mac, ip, nombre;
    }

    /** Abre la conexión por la red que toque (en el móvil, siempre la wifi). */
    interface Abridor {
        URLConnection abrir(URL url) throws IOException;
    }

    private final String host;
    private final String clave;
    private final Abridor abridor;
    private String huella;
    private String cookie;
    private String permiso;
    private String grupo;
    private String nombreGrupo;

    /** @param huella la del certificado conocido, o vacía para aceptar el que tenga y recordarlo */
    Netgear(String host, String clave, String huella, Abridor abridor) {
        this.host = host;
        this.clave = clave;
        this.huella = huella == null ? "" : huella;
        this.abridor = abridor;
    }

    String huella() {
        return huella;
    }

    static String normal(String mac) {
        return mac.trim().toUpperCase(Locale.ROOT).replace(':', '-');
    }

    // --- Órdenes ---------------------------------------------------------------------------

    void entrar() throws Fallo {
        cookie = null;
        permiso = null;
        try {
            String ruta = "/";
            for (int i = 0; i < 4 && ruta != null; i++) {
                ruta = enviar("GET", ruta, null, 10000).destino;
            }
            JSONObject datos = new JSONObject().put("system", new JSONObject().put("basicSettings",
                    new JSONObject().put("adminName", "admin").put("adminPasswd", clave)));
            Respuesta r = enviar("POST", "/socketCommunication", datos.toString(), 15000);
            JSONObject cuerpo = json(r.texto);
            JSONObject error = cuerpo.optJSONObject("data");
            String codigo = error == null ? "" : error.optString("err_code");
            if (r.permiso != null) {
                permiso = r.permiso;
            } else if (cuerpo.optJSONObject("system") != null) {
                permiso = cuerpo.getJSONObject("system").optString("security_token", null);
            }
            if (r.estado == 401 || r.estado == 403 || codigo.equals("26") || codigo.equals("27")) {
                throw new Fallo("El Netgear rechaza la contraseña.", true);
            }
            if (permiso == null || permiso.isEmpty() || cookie == null) {
                throw new Fallo("El Netgear contesta, pero no me deja entrar (HTTP " + r.estado
                        + ", estado " + cuerpo.optString("status", "?") + ").");
            }
        } catch (JSONException e) {
            throw new Fallo("El Netgear ha contestado algo que no entiendo.");
        }
    }

    void salir() {
        try {
            enviar("POST", "/logout", "{\"admin\": \"admin\"}", 5000);
        } catch (Fallo ignorado) {
            // La sesión caduca sola.
        }
    }

    /** Busca el grupo de bloqueo que usan las redes wifi. Si no es de denegar, no se toca nada. */
    private void buscarGrupo() throws Fallo, JSONException {
        if (grupo != null) {
            return;
        }
        JSONObject redes = pedir("{\"wlanSettings\":{\"wlanSettingTable\":{\"ssidGetDetails\":\"\"}}}", 15000)
                .getJSONObject("wlanSettings").getJSONObject("wlanSettingTable").getJSONObject("ssidGetDetails");
        String usado = null;
        for (Iterator<String> i = redes.keys(); i.hasNext(); ) {
            JSONObject red = redes.optJSONObject(i.next());
            if (red == null) {
                continue;
            }
            for (Iterator<String> j = red.keys(); j.hasNext(); ) {
                String banda = j.next();
                JSONObject vaps = red.optJSONObject(banda);
                if (!banda.matches("wlan\\d") || vaps == null) {
                    continue;
                }
                for (Iterator<String> k = vaps.keys(); k.hasNext(); ) {
                    JSONObject vap = vaps.optJSONObject(k.next());
                    if (vap == null || vap.optString("vapProfileStatus").equals("0")) {
                        continue;
                    }
                    String g = vap.optString("accessControlGroup");
                    if (!g.matches("group\\d") || (usado != null && !usado.equals(g))) {
                        throw new Fallo("Las redes wifi del Netgear tienen que usar todas el mismo grupo de MAC ACL.");
                    }
                    usado = g;
                }
            }
        }
        if (usado == null) {
            throw new Fallo("El Netgear no tiene ninguna red wifi encendida.");
        }
        JSONObject g = tabla(usado, "{\"name\":\"\",\"accessControlPolicy\":\"\"}", 15000);
        if (!g.optString("accessControlPolicy").equals("deny")) {
            throw new Fallo("El grupo de MAC ACL del Netgear no es de denegar. No toco nada.");
        }
        nombreGrupo = g.getString("name");
        grupo = usado;
    }

    List<String> bloqueadas() throws Fallo {
        try {
            buscarGrupo();
            JSONArray lista = tabla(grupo, "{\"macList\":\"\"}", 15000).optJSONArray("macList");
            if (lista == null) {
                throw new Fallo("No puedo leer la lista de bloqueados. No toco nada.");
            }
            List<String> macs = new ArrayList<>();
            for (int i = 0; i < lista.length(); i++) {
                macs.add(normal(lista.getString(i)));
            }
            return macs;
        } catch (JSONException e) {
            throw new Fallo("El Netgear ha contestado algo que no entiendo.");
        }
    }

    List<Aparato> conectados() throws Fallo {
        List<Aparato> salida = new ArrayList<>();
        for (String banda : new String[]{"wlan0", "wlan1"}) {
            JSONObject s = pedir("{\"monitor\":{\"optCliList\":{\"" + banda + "\":{\"3146087\":\"\"}}}}", 15000);
            JSONObject o = s.optJSONObject("monitor");
            o = o == null ? null : o.optJSONObject("optCliList");
            o = o == null ? null : o.optJSONObject(banda);
            JSONArray lista = o == null ? null : o.optJSONArray("3146087");
            for (int i = 0; lista != null && i < lista.length(); i++) {
                JSONObject c = lista.optJSONObject(i);
                if (c == null) {
                    continue;
                }
                Aparato a = new Aparato();
                a.mac = normal(c.optString("mac"));
                a.ip = c.optString("ip");
                a.nombre = c.optString("hname");
                salida.add(a);
            }
        }
        return salida;
    }

    /** Pone o quita la MAC de la lista y no vuelve hasta que el Netgear lo confirma. */
    void bloquear(String mac, boolean bloquear) throws Fallo {
        List<String> lista = bloqueadas();
        if (lista.contains(mac) == bloquear) {
            return;
        }
        JSONArray nueva = new JSONArray();
        for (String m : lista) {
            if (!m.equals(mac) && !m.equals(RELLENO)) {
                nueva.put(m);
            }
        }
        nueva.put(RELLENO);
        if (bloquear) {
            nueva.put(mac);
        }
        try {
            tabla(grupo, new JSONObject().put("name", nombreGrupo).put("accessControlPolicy", "deny")
                    .put("macList", nueva).toString(), 60000);
        } catch (Fallo | JSONException ignorado) {
            // Al guardar, el wifi puede parpadear y perderse la respuesta: manda lo que se lea después.
        }
        for (int i = 0; i < 10; i++) {
            try {
                if (bloqueadas().contains(mac) == bloquear) {
                    return;
                }
            } catch (Fallo ignorado) {
                // Aún no ha vuelto el wifi.
            }
            dormir(3000);
            try {
                entrar();
            } catch (Fallo ignorado) {
                // Se reintenta.
            }
        }
        throw new Fallo("He dado la orden, pero el Netgear no confirma el cambio.");
    }

    static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // --- Comunicación ----------------------------------------------------------------------

    private JSONObject tabla(String g, String contenido, int espera) throws Fallo {
        JSONObject s = pedir("{\"accessControlSettings\":{\"wlanAccessControlLocalTable\":{\"" + g + "\":"
                + contenido + "}}}", espera);
        for (String clave : new String[]{"accessControlSettings", "wlanAccessControlLocalTable", g}) {
            s = s.optJSONObject(clave);
            if (s == null) {
                return new JSONObject();
            }
        }
        return s;
    }

    private JSONObject pedir(String sistema, int espera) throws Fallo {
        Respuesta r = enviar("POST", "/socketCommunication", "{\"system\":" + sistema + "}", espera);
        JSONObject cuerpo = json(r.texto);
        if (r.estado != 200 || !cuerpo.optString("status").equals("0")) {
            throw new Fallo("El Netgear no ha aceptado la orden (HTTP " + r.estado + ", estado "
                    + cuerpo.optString("status", "?") + ").");
        }
        JSONObject s = cuerpo.optJSONObject("system");
        return s == null ? new JSONObject() : s;
    }

    private static JSONObject json(String texto) {
        try {
            return new JSONObject(texto);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static final class Respuesta {
        int estado;
        String texto = "";
        String permiso;
        String destino;
    }

    private Respuesta enviar(String metodo, String ruta, String datos, int espera) throws Fallo {
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) abridor.abrir(new URL("https://" + host + ruta));
            c.setSSLSocketFactory(contexto().getSocketFactory());
            c.setHostnameVerifier(SOLO_HUELLA);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(Math.min(espera, 8000));
            c.setReadTimeout(espera);
            c.setUseCaches(false);
            c.setRequestMethod(metodo);
            c.setRequestProperty("Connection", "close");
            if (cookie != null) {
                c.setRequestProperty("Cookie", "lhttpdsid=" + cookie);
            }
            if (permiso != null) {
                c.setRequestProperty("security", permiso);
            }
            if (datos != null) {
                byte[] bytes = datos.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
                c.setFixedLengthStreamingMode(bytes.length);
                c.getOutputStream().write(bytes);
            }
            Respuesta r = new Respuesta();
            r.estado = c.getResponseCode();
            r.permiso = c.getHeaderField("security");
            for (Map.Entry<String, List<String>> cab : c.getHeaderFields().entrySet()) {
                if ("Set-Cookie".equalsIgnoreCase(cab.getKey())) {
                    for (String v : cab.getValue()) {
                        Matcher m = Pattern.compile("lhttpdsid=([^;,\\s]+)").matcher(v);
                        if (m.find()) {
                            cookie = m.group(1);
                        }
                    }
                }
            }
            String destino = c.getHeaderField("Location");
            if (r.estado >= 300 && r.estado < 400 && destino != null) {
                URL u = new URL(c.getURL(), destino);
                r.destino = u.getProtocol().equals("https") && u.getHost().equals(host) && !u.getFile().isEmpty()
                        ? u.getFile() : null;
            }
            r.texto = leer(r.estado >= 400 ? c.getErrorStream() : c.getInputStream(), 4 << 20);
            return r;
        } catch (IOException | GeneralSecurityException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof HuellaDistinta) {
                    throw new Fallo("El Netgear no es el mismo de siempre (o lo han reiniciado de fábrica).", true);
                }
            }
            throw new Fallo("No llego al Netgear. ¿Estás en el wifi de casa?");
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    static String leer(InputStream entrada, int maximo) throws IOException {
        if (entrada == null) {
            return "";
        }
        try (InputStream in = entrada) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] trozo = new byte[8192];
            int n;
            while (out.size() < maximo && (n = in.read(trozo)) > 0) {
                out.write(trozo, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // --- Certificado -----------------------------------------------------------------------
    // El Netgear usa un certificado propio, sin autoridad que lo avale. Se acepta el que tenga al
    // configurar la app y desde entonces solo ese: así la contraseña no va a otro aparato.

    private static final class HuellaDistinta extends CertificateException {
    }

    private static final HostnameVerifier SOLO_HUELLA = new HostnameVerifier() {
        @Override
        public boolean verify(String nombre, SSLSession sesion) {
            return true; // La identidad la da la huella del certificado, no el nombre.
        }
    };

    private SSLContext contexto() throws GeneralSecurityException {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] cadena, String tipo) throws CertificateException {
                throw new CertificateException();
            }

            @Override
            public void checkServerTrusted(X509Certificate[] cadena, String tipo) throws CertificateException {
                String h = huellaDe(cadena[0]);
                if (huella.isEmpty()) {
                    huella = h;
                } else if (!huella.equals(h)) {
                    throw new HuellaDistinta();
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        return ctx;
    }

    private static String huellaDe(X509Certificate c) throws CertificateException {
        try {
            StringBuilder s = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(c.getEncoded())) {
                s.append(String.format(Locale.ROOT, "%02x", b));
            }
            return s.toString();
        } catch (GeneralSecurityException e) {
            throw new CertificateException(e);
        }
    }

    // --- Búsqueda --------------------------------------------------------------------------

    /** Dice si en esa dirección hay un Netgear WAX. No envía la contraseña. */
    static boolean esNetgear(String ip, Abridor abridor) {
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) abridor.abrir(new URL("https://" + ip + "/"));
            c.setSSLSocketFactory(new Netgear(ip, "", "", abridor).contexto().getSocketFactory());
            c.setHostnameVerifier(SOLO_HUELLA);
            c.setConnectTimeout(2500);
            c.setReadTimeout(4000);
            return Pattern.compile("<title>\\s*NETGEAR\\s+WAX6", Pattern.CASE_INSENSITIVE)
                    .matcher(leer(c.getInputStream(), 65536)).find();
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
}
