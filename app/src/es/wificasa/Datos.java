package es.wificasa;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Base64;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.URL;
import java.net.URLConnection;
import java.util.HashSet;
import java.util.Set;

/** Lo que la app recuerda. Se queda en el móvil: ni copias de seguridad ni internet. */
final class Datos {
    private final SharedPreferences p;
    private final Context contexto;

    Datos(Context c) {
        contexto = c.getApplicationContext();
        p = contexto.getSharedPreferences("casa", Context.MODE_PRIVATE);
    }

    boolean listo() {
        return !host().isEmpty() && !clave().isEmpty();
    }

    String host() {
        return p.getString("host", "");
    }

    String clave() {
        return p.getString("clave", "");
    }

    String huella() {
        return p.getString("huella", "");
    }

    void conexion(String host, String clave, String huella) {
        p.edit().putString("host", host).putString("clave", clave).putString("huella", huella).apply();
    }

    /** La tele que guardaban las versiones 1 y 2, si aún no se ha pasado a la lista compartida. */
    String teleAntigua() {
        return p.getString("mac", "");
    }

    void teleAntiguaPasada() {
        p.edit().putString("principal", teleAntigua()).remove("mac").remove("ip").apply();
    }

    /** Copia de lo que se leyó la última vez: sirve para enseñar algo al momento y para saber las horas. */
    Casa casa() {
        Casa c = Casa.deBytes(Base64.decode(p.getString("casa", ""), Base64.NO_WRAP));
        if (c == null) {
            return new Casa();
        }
        Set<String> cortados = p.getStringSet("cortados", new HashSet<String>());
        for (Netgear.Aparato a : c.aparatos) {
            a.cortado = cortados.contains(a.mac);
            a.ip = p.getString("ip-" + a.mac, "");
        }
        return c;
    }

    void casa(Casa c) {
        SharedPreferences.Editor e = p.edit();
        Set<String> cortados = new HashSet<>();
        for (Netgear.Aparato a : c.aparatos) {
            if (a.cortado) {
                cortados.add(a.mac);
            }
            if (!a.ip.isEmpty()) {
                e.putString("ip-" + a.mac, a.ip);
            }
        }
        e.putString("casa", Base64.encodeToString(c.bytes(), Base64.NO_WRAP)).putStringSet("cortados", cortados)
                .remove("aparatos").apply();
    }

    /** Lo que cambian «Cortar tele», «Devolver tele» y el panel rápido. */
    String principal() {
        Casa c = casa();
        String clave = p.getString("principal", teleAntigua());
        if (c.nombre(clave) != null || c.aparatos.isEmpty()) {
            return clave;
        }
        for (Netgear.Aparato a : c.aparatos) {
            if (a.icono == 1) {
                return a.mac;
            }
        }
        return c.aparatos.get(0).mac;
    }

    /** Lo que queda de espera por fallar con la huella, en milisegundos. */
    long falta() {
        long falta = p.getLong("espera", 0) - System.currentTimeMillis();
        return falta > Candado.ESPERA ? 0 : Math.max(0, falta); // Más de la cuenta: han cambiado la hora.
    }

    void sinEspera() {
        p.edit().remove("espera").remove("fallos").remove("esperaCodigo").apply();
    }

    /** Segundos que faltan para poder probar otro código de rescate. */
    long faltaCodigo() {
        long falta = p.getLong("esperaCodigo", 0) - System.currentTimeMillis();
        return falta > Candado.ESPERA ? 0 : (Math.max(0, falta) + 999) / 1000;
    }

    /** Apunta un código equivocado: al quinto, un minuto sin poder probar. */
    void codigoMalo() {
        int fallos = p.getInt("fallos", 0) + 1;
        SharedPreferences.Editor e = p.edit();
        if (fallos >= 5) {
            e.putLong("esperaCodigo", System.currentTimeMillis() + Candado.ESPERA).putInt("fallos", 0);
        } else {
            e.putInt("fallos", fallos);
        }
        e.apply();
    }

    void esperar() {
        p.edit().putLong("espera", System.currentTimeMillis() + Candado.ESPERA).apply();
    }

    /** Dice si es la primera vez que se pregunta, para no pedir el permiso de avisos a cada rato. */
    boolean primeraVez(String que) {
        boolean primera = !p.contains(que);
        p.edit().putBoolean(que, true).apply();
        return primera;
    }

    Netgear netgear() throws Netgear.Fallo {
        Netgear n = new Netgear(host(), clave(), huella(), wifi());
        n.sesion(p.getString("sesion", ""));
        return n;
    }

    void sesion(String s) {
        p.edit().putString("sesion", s).apply();
    }

    /** Red wifi del móvil, aunque también tenga datos encendidos. */
    @SuppressWarnings("deprecation")
    static Network red(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return n;
            }
        }
        return null;
    }

    /** Se busca la red en cada conexión, porque el wifi puede parpadear a mitad. */
    Netgear.Abridor wifi() throws Netgear.Fallo {
        if (red(contexto) == null) {
            throw new Netgear.Fallo("El móvil no está conectado al wifi de casa.");
        }
        return new Netgear.Abridor() {
            @Override
            public URLConnection abrir(URL url) throws IOException {
                Network n = red(contexto);
                if (n == null) {
                    throw new IOException("sin wifi");
                }
                return n.openConnection(url);
            }
        };
    }

    /** Dirección de este móvil en casa, o vacía. */
    static String propia(Context c) {
        Network n = red(c);
        LinkProperties lp = n == null ? null
                : c.getSystemService(ConnectivityManager.class).getLinkProperties(n);
        if (lp != null) {
            for (LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) {
                    return a.getAddress().getHostAddress();
                }
            }
        }
        return "";
    }
}
