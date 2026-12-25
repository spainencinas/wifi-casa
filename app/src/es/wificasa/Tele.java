package es.wificasa;

import android.content.Context;
import android.net.Network;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Las órdenes de la app. Las usan la pantalla y los botones rápidos, de una en una. */
final class Tele {
    static final ExecutorService COLA = Executors.newSingleThreadExecutor();

    /** Un cambio en los datos de casa. Quien lo guarda en el Netgear es {@link #hacer}. */
    interface Orden {
        void cumplir(Netgear n, Casa c) throws Netgear.Fallo;
    }

    static final Orden MIRAR = new Orden() {
        @Override
        public void cumplir(Netgear n, Casa c) {
        }
    };

    private Tele() {
    }

    /**
     * @param clave  un aparato o un grupo
     * @param cortar true corta, false devuelve, null cambia al contrario de como esté
     * @param fin    minuto en que vuelve solo, o 0
     */
    static Orden cambiar(final String clave, final Boolean cortar, final long fin) {
        return new Orden() {
            @Override
            public void cumplir(Netgear n, Casa c) throws Netgear.Fallo {
                int cuantos = c.de(clave).size();
                if (cuantos == 0) {
                    throw new Netgear.Fallo(c.nombre(clave) == null ? "Eso ya no está en la lista."
                            : "Ese grupo no tiene aparatos.");
                }
                if (cortar == null ? c.cortados(clave) < cuantos : cortar) {
                    c.cortar(clave, fin);
                } else {
                    c.devolver(clave);
                }
            }
        };
    }

    static long ahora() {
        return System.currentTimeMillis() / 60000;
    }

    /** Lee la casa, cumple los horarios y la orden, guarda lo que haya cambiado y devuelve cómo queda. */
    static Casa hacer(Datos d, Orden orden) throws Netgear.Fallo {
        try {
            Netgear n = d.netgear();
            n.entrar();
            try {
                Casa c = n.casa();
                byte[] antes = c.bytes();
                List<String> bloqueadas = n.bloqueadas();
                Casa copia = d.casa();
                List<Netgear.Aparato> conectados = n.conectados();
                Set<String> cortadosAntes = new HashSet<>();
                String antigua = d.teleAntigua();
                if (!antigua.isEmpty() && c.aparato(antigua) == null) {
                    Netgear.Aparato a = new Netgear.Aparato();
                    a.mac = antigua;
                    a.nombre = "Tele";
                    a.icono = 1;
                    c.aparatos.add(a);
                }
                for (Netgear.Aparato a : c.aparatos) {
                    a.cortado = bloqueadas.contains(a.mac);
                    Netgear.Aparato previo = copia.aparato(a.mac);
                    a.ip = previo == null ? "" : previo.ip;
                    for (Netgear.Aparato v : conectados) {
                        if (v.mac.equals(a.mac) && !v.ip.isEmpty()) {
                            a.ip = v.ip;
                        }
                    }
                }
                for (Netgear.Aparato a : c.aparatos) {
                    if (a.cortado) {
                        cortadosAntes.add(a.mac);
                    }
                }
                Set<String> conocidos = macs(c);
                c.poner(ahora(), ZoneId.systemDefault());
                orden.cumplir(n, c);
                c.poner(ahora(), ZoneId.systemDefault());

                // Lo que se ha quitado de la lista también recupera el wifi.
                conocidos.addAll(macs(c));
                Set<String> cortados = new HashSet<>();
                for (Netgear.Aparato a : c.aparatos) {
                    if (a.cortado) {
                        cortados.add(a.mac);
                    }
                }
                List<String> nueva = null;
                if (!cortados.equals(cortadosAntes)) {
                    nueva = new ArrayList<>();
                    for (String mac : bloqueadas) {
                        if (!conocidos.contains(mac) && !mac.equals(Netgear.RELLENO)) {
                            nueva.add(mac); // Bloqueos que ha puesto alguien a mano: no se tocan.
                        }
                    }
                    nueva.add(Netgear.RELLENO);
                    nueva.addAll(cortados);
                }
                boolean distinta = !Arrays.equals(antes, c.bytes());
                if (nueva != null || distinta) {
                    n.guardar(nueva, distinta ? c : null);
                }
                if (!antigua.isEmpty()) {
                    d.teleAntiguaPasada();
                }
                d.casa(c);
                return c;
            } finally {
                n.salir();
            }
        } catch (RuntimeException e) {
            throw new Netgear.Fallo("Algo no ha ido bien (" + e.getClass().getSimpleName() + ").");
        }
    }

    private static Set<String> macs(Casa c) {
        Set<String> s = new HashSet<>();
        for (Netgear.Aparato a : c.aparatos) {
            s.add(a.mac);
        }
        return s;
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
