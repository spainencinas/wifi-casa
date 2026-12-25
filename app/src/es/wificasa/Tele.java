package es.wificasa;

import android.content.Context;
import android.net.Network;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Mirar, cortar y devolver la tele. Lo usan la pantalla y los botones rápidos, de uno en uno. */
final class Tele {
    static final ExecutorService COLA = Executors.newSingleThreadExecutor();

    private Tele() {
    }

    static boolean mirar(Datos d) throws Netgear.Fallo {
        return trabajar(d, false, null);
    }

    /** @param cortar true corta, false devuelve, null cambia al contrario de como esté */
    static boolean cambiar(Datos d, Boolean cortar) throws Netgear.Fallo {
        return trabajar(d, true, cortar);
    }

    /** Devuelve si la tele queda cortada. */
    private static boolean trabajar(Datos d, boolean cambiar, Boolean cortar) throws Netgear.Fallo {
        try {
            Netgear n = d.netgear();
            n.entrar();
            try {
                boolean cortada = n.bloqueadas().contains(d.mac());
                if (cambiar) {
                    boolean quiero = cortar == null ? !cortada : cortar;
                    if (quiero) {
                        for (Netgear.Aparato a : n.conectados()) {
                            if (a.mac.equals(d.mac()) && !a.ip.isEmpty()) {
                                d.ip(a.ip);
                            }
                        }
                    }
                    n.bloquear(d.mac(), quiero);
                    cortada = quiero;
                }
                d.cortada(cortada);
                return cortada;
            } finally {
                n.salir();
            }
        } catch (RuntimeException e) {
            throw new Netgear.Fallo("Algo no ha ido bien (" + e.getClass().getSimpleName() + ").");
        }
    }

    /** Con la tele cortada, dice si sigue en la red de casa por otro wifi. */
    static boolean sigueConRed(Context c, Datos d) {
        Network red = Datos.red(c);
        if (red == null || d.ip().isEmpty()) {
            return false;
        }
        for (int puerto : new int[]{3001, 3000}) {
            try (Socket s = red.getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress(d.ip(), puerto), 2500);
                return true;
            } catch (IOException e) {
                if (String.valueOf(e.getMessage()).contains("ECONNREFUSED")) {
                    return true;
                }
            }
        }
        return false;
    }
}
