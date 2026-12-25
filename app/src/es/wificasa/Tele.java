package es.wificasa;

import android.content.Context;
import android.net.Network;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Las órdenes de la app. Las usan la pantalla y los botones rápidos, de una en una. */
final class Tele {
    static final ExecutorService COLA = Executors.newSingleThreadExecutor();

    /** Algo que hacer con el Netgear ya abierto y la lista compartida leída. */
    interface Orden {
        void cumplir(Netgear n, List<Netgear.Aparato> aparatos) throws Netgear.Fallo;
    }

    static final Orden MIRAR = new Orden() {
        @Override
        public void cumplir(Netgear n, List<Netgear.Aparato> aparatos) {
        }
    };

    private Tele() {
    }

    /** @param cortar true corta, false devuelve, null cambia al contrario de como esté */
    static Orden cambiar(final String mac, final Boolean cortar) {
        return new Orden() {
            @Override
            public void cumplir(Netgear n, List<Netgear.Aparato> aparatos) throws Netgear.Fallo {
                Netgear.Aparato a = Datos.buscar(aparatos, mac);
                if (a == null) {
                    throw new Netgear.Fallo("Ese aparato ya no está en la lista.");
                }
                boolean quiero = cortar == null ? !a.cortado : cortar;
                n.bloquear(mac, quiero);
                a.cortado = quiero;
            }
        };
    }

    /** Añade el aparato para todos los móviles o, si ya estaba, le cambia el nombre. */
    static Orden vincular(final Netgear.Aparato nuevo) {
        return new Orden() {
            @Override
            public void cumplir(Netgear n, List<Netgear.Aparato> aparatos) throws Netgear.Fallo {
                Netgear.Aparato a = Datos.buscar(aparatos, nuevo.mac);
                if (a == null) {
                    if (aparatos.size() >= Netgear.MAX_APARATOS) {
                        throw new Netgear.Fallo("Ya hay " + Netgear.MAX_APARATOS + " aparatos. Quita alguno antes.");
                    }
                    aparatos.add(nuevo);
                } else {
                    a.nombre = nuevo.nombre;
                }
                n.compartir(aparatos);
            }
        };
    }

    /** Lo quita de la lista de todos y, si estaba cortado, le devuelve el wifi. */
    static Orden quitar(final String mac) {
        return new Orden() {
            @Override
            public void cumplir(Netgear n, List<Netgear.Aparato> aparatos) throws Netgear.Fallo {
                Netgear.Aparato a = Datos.buscar(aparatos, mac);
                if (a != null) {
                    n.bloquear(mac, false);
                    aparatos.remove(a);
                    n.compartir(aparatos);
                }
            }
        };
    }

    /** Cumple la orden y devuelve los aparatos tal como quedan. */
    static List<Netgear.Aparato> hacer(Datos d, Orden orden) throws Netgear.Fallo {
        try {
            Netgear n = d.netgear();
            n.entrar();
            try {
                List<Netgear.Aparato> aparatos = n.compartidos();
                List<String> bloqueadas = n.bloqueadas();
                List<Netgear.Aparato> conectados = n.conectados();
                List<Netgear.Aparato> antes = d.aparatos();

                String antigua = d.teleAntigua();
                if (!antigua.isEmpty()) {
                    if (Datos.buscar(aparatos, antigua) == null) {
                        Netgear.Aparato a = new Netgear.Aparato();
                        a.mac = antigua;
                        a.nombre = "Tele";
                        aparatos.add(a);
                        n.compartir(aparatos);
                    }
                    d.teleAntiguaPasada();
                }
                for (Netgear.Aparato a : aparatos) {
                    a.cortado = bloqueadas.contains(a.mac);
                    Netgear.Aparato visto = Datos.buscar(conectados, a.mac);
                    Netgear.Aparato previo = Datos.buscar(antes, a.mac);
                    a.ip = visto != null && !visto.ip.isEmpty() ? visto.ip : previo != null ? previo.ip : "";
                }
                orden.cumplir(n, aparatos);
                d.aparatos(aparatos);
                return aparatos;
            } finally {
                n.salir();
            }
        } catch (RuntimeException e) {
            throw new Netgear.Fallo("Algo no ha ido bien (" + e.getClass().getSimpleName() + ").");
        }
    }

    /** Con un aparato cortado, dice si sigue en la red de casa por otro wifi. */
    static boolean sigueConRed(Context c, String ip) {
        Network red = Datos.red(c);
        if (red == null || ip.isEmpty()) {
            return false;
        }
        for (int puerto : new int[]{3001, 3000}) {
            try (Socket s = red.getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress(ip, puerto), 2500);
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
