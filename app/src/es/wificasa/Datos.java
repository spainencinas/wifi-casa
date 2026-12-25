package es.wificasa;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.URL;
import java.net.URLConnection;

/** Lo que la app recuerda. Se queda en el móvil: ni copias de seguridad ni internet. */
final class Datos {
    private final SharedPreferences p;
    private final Context contexto;

    Datos(Context c) {
        contexto = c.getApplicationContext();
        p = contexto.getSharedPreferences("casa", Context.MODE_PRIVATE);
    }

    boolean listo() {
        return !host().isEmpty() && !clave().isEmpty() && !mac().isEmpty();
    }

    String host() {
        return p.getString("host", "");
    }

    String clave() {
        return p.getString("clave", "");
    }

    String mac() {
        return p.getString("mac", "");
    }

    String ip() {
        return p.getString("ip", "");
    }

    void guardar(String host, String clave, String huella, String mac, String ip) {
        p.edit().putString("host", host).putString("clave", clave).putString("huella", huella)
                .putString("mac", mac).putString("ip", ip).apply();
    }

    String huella() {
        return p.getString("huella", "");
    }

    /** Cómo estaba la tele la última vez que se miró. */
    boolean cortada() {
        return p.getBoolean("cortada", false);
    }

    void cortada(boolean si) {
        p.edit().putBoolean("cortada", si).apply();
    }

    /** Dice si es la primera vez que se pregunta, para no pedir el permiso de avisos a cada rato. */
    boolean primeraVez(String que) {
        boolean primera = !p.contains(que);
        p.edit().putBoolean(que, true).apply();
        return primera;
    }

    void ip(String ip) {
        p.edit().putString("ip", ip).apply();
    }

    Netgear netgear() throws Netgear.Fallo {
        return new Netgear(host(), clave(), huella(), wifi());
    }

    /** Red wifi del móvil, aunque también tenga datos encendidos. */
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

    /** Principio de las direcciones de casa, por ejemplo "192.168.1.", o null. */
    static String prefijo(Context c) {
        Network n = red(c);
        LinkProperties lp = n == null ? null
                : c.getSystemService(ConnectivityManager.class).getLinkProperties(n);
        if (lp != null) {
            for (LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) {
                    String ip = a.getAddress().getHostAddress();
                    return ip.substring(0, ip.lastIndexOf('.') + 1);
                }
            }
        }
        return null;
    }
}
