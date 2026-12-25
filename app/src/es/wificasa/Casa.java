package es.wificasa;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * Los aparatos, grupos y horarios de casa, iguales en todos los móviles. Aquí solo hay cuentas: quién lo lee y lo
 * guarda en el Netgear es {@link Tele}. Las horas van en minutos desde 1970.
 */
final class Casa {
    static final int MAX_APARATOS = 16;
    static final int MAX_GRUPOS = 12;
    static final int MAX_HORARIOS = 12;
    private static final int MAX_NOMBRE = 32;
    /** Direcciones que caben en un grupo del Netgear, con margen (el firmware 9.6.0 admite 256). */
    private static final int MAX_TROZOS = 240;
    private static final int VERSION = 1;

    /** Emoticono y para qué es. En el Netgear se guarda la posición: añadir solo al final. */
    static final String[][] ICONOS = {
            {"📦", "Otro"}, {"📺", "Tele"}, {"🎮", "Consola"}, {"📱", "Móvil"}, {"📲", "Tableta"}, {"💻", "Portátil"},
            {"🖥️", "Ordenador"}, {"🔊", "Altavoz"}, {"⌚", "Reloj"}, {"📷", "Cámara"}, {"🖨️", "Impresora"},
            {"💡", "Luz"}, {"🔌", "Enchufe"}, {"🤖", "Robot"}, {"👦", "Niño"}, {"👧", "Niña"}, {"👨", "Padre"},
            {"👩", "Madre"}, {"👨‍👩‍👧‍👦", "Familia"}, {"🏠", "Casa"}, {"🌙", "Noche"}, {"📚", "Estudio"}, {"⭐", "Favorito"},
    };
    private static final String[][] PISTAS = {
            {"2", "play", "ps4", "ps5", "xbox", "switch", "nintendo", "consola", "wii"},
            {"1", "tele", "tv", "chromecast", "fire", "bravia", "roku"},
            {"4", "tablet", "tableta", "ipad", "tab-", "galaxy-tab"},
            {"5", "laptop", "portatil", "portátil", "thinkpad", "macbook", "notebook"},
            {"6", "desktop", "ordenador", "imac", "-pc", "pc-"},
            {"8", "watch", "reloj"},
            {"7", "home-mini", "google-home", "nest", "echo", "alexa", "altavoz", "sonos"},
            {"12", "plug", "enchufe"}, {"11", "bombilla", "luz", "light", "bulb"},
            {"9", "camara", "cámara", "camera", "cam-"}, {"10", "printer", "impresora", "epson", "canon"},
            {"13", "robot", "roomba"},
            {"3", "movil", "móvil", "galaxy", "phone", "redmi", "xiaomi", "pixel", "poco", "oppo", "s2"},
    };

    /** El emoticono que le pega a un nombre. */
    static int adivinar(String nombre) {
        String n = nombre.toLowerCase(Locale.ROOT);
        for (String[] pista : PISTAS) {
            for (int i = 1; i < pista.length; i++) {
                if (n.contains(pista[i])) {
                    return Integer.parseInt(pista[0]);
                }
            }
        }
        return 0;
    }

    static String icono(int i) {
        return ICONOS[i >= 0 && i < ICONOS.length ? i : 0][0];
    }

    static final class Grupo {
        int id;
        int icono;
        String nombre = "";
        final List<String> macs = new ArrayList<>();
    }

    static final class Horario {
        /** MAC de un aparato o {@link #clave(Grupo)} de un grupo. */
        String quien = "";
        /** Bit 0, lunes; bit 6, domingo. Cuenta el día en que empieza. */
        int dias;
        int desde, hasta;
        boolean activo = true;
        /** Último comienzo que ya se cumplió, para no repetirlo ni pisar un «Devolver» posterior. */
        long hecho;
    }

    final List<Netgear.Aparato> aparatos = new ArrayList<>();
    final List<Grupo> grupos = new ArrayList<>();
    final List<Horario> horarios = new ArrayList<>();

    // --- Consultas -------------------------------------------------------------------------

    static String clave(Grupo g) {
        return "g" + g.id;
    }

    Grupo grupo(String clave) {
        for (Grupo g : grupos) {
            if (clave(g).equals(clave)) {
                return g;
            }
        }
        return null;
    }

    Netgear.Aparato aparato(String mac) {
        for (Netgear.Aparato a : aparatos) {
            if (a.mac.equals(mac)) {
                return a;
            }
        }
        return null;
    }

    /** Los aparatos de una clave: el propio aparato o los del grupo. Vacía si ya no existe. */
    List<Netgear.Aparato> de(String clave) {
        List<Netgear.Aparato> salida = new ArrayList<>();
        Grupo g = grupo(clave);
        for (Netgear.Aparato a : aparatos) {
            if (g == null ? a.mac.equals(clave) : g.macs.contains(a.mac)) {
                salida.add(a);
            }
        }
        return salida;
    }

    String nombre(String clave) {
        Grupo g = grupo(clave);
        Netgear.Aparato a = aparato(clave);
        return g != null ? g.nombre : a != null ? a.nombre : null;
    }

    /** Emoticono y nombre, o null si ya no existe. */
    String rotulo(String clave) {
        Grupo g = grupo(clave);
        Netgear.Aparato a = aparato(clave);
        return g != null ? icono(g.icono) + " " + g.nombre : a != null ? icono(a.icono) + " " + a.nombre : null;
    }

    int cortados(String clave) {
        int n = 0;
        for (Netgear.Aparato a : de(clave)) {
            n += a.cortado ? 1 : 0;
        }
        return n;
    }

    // --- Cambios ---------------------------------------------------------------------------

    /** @param fin minuto en que vuelve solo, o 0 para dejarlo cortado sin límite */
    void cortar(String clave, long fin) {
        for (Netgear.Aparato a : de(clave)) {
            a.cortado = true;
            a.fin = fin;
        }
    }

    void devolver(String clave) {
        for (Netgear.Aparato a : de(clave)) {
            a.cortado = false;
            a.fin = 0;
        }
    }

    Grupo nuevoGrupo(String nombre) throws Netgear.Fallo {
        if (grupos.size() >= MAX_GRUPOS) {
            throw new Netgear.Fallo("Ya hay " + MAX_GRUPOS + " grupos. Quita alguno antes.");
        }
        Grupo g = new Grupo();
        while (grupo(clave(g)) != null) {
            g.id++;
        }
        g.nombre = nombre;
        grupos.add(g);
        return g;
    }

    /** Quita un aparato o un grupo y los horarios que lo usaban. Quitar un grupo no quita sus aparatos. */
    void quitar(String clave) {
        Grupo g = grupo(clave);
        if (g != null) {
            grupos.remove(g);
        } else {
            aparatos.remove(aparato(clave));
            for (Grupo otro : grupos) {
                otro.macs.remove(clave);
            }
        }
        for (Horario h : new ArrayList<>(horarios)) {
            if (h.quien.equals(clave)) {
                horarios.remove(h);
            }
        }
    }

    // --- El paso del tiempo ----------------------------------------------------------------

    /** Cumple lo que tocara hasta ahora: empieza los horarios y devuelve lo que ya ha vencido. */
    void poner(long ahora, ZoneId zona) {
        for (Netgear.Aparato a : aparatos) {
            if (!a.cortado) {
                a.fin = 0; // Lo han devuelto desde otro sitio.
            }
        }
        for (Horario h : horarios) {
            long[] turno = turno(h, ahora, zona);
            if (!h.activo || turno == null || h.hecho >= turno[0]) {
                continue;
            }
            h.hecho = turno[0];
            for (Netgear.Aparato a : de(h.quien)) {
                if (!a.cortado || a.fin > 0 && a.fin < turno[1]) {
                    a.cortado = true;
                    a.fin = turno[1];
                }
            }
        }
        for (Netgear.Aparato a : aparatos) {
            if (a.cortado && a.fin > 0 && a.fin <= ahora) {
                a.cortado = false;
                a.fin = 0;
            }
        }
    }

    /** Comienzo y final del turno del horario en el que estamos, o null si ahora no toca. */
    private static long[] turno(Horario h, long ahora, ZoneId zona) {
        LocalDate hoy = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(ahora * 60), zona).toLocalDate();
        for (int d = 0; d >= -1; d--) {
            long[] t = turno(h, hoy.plusDays(d), zona);
            if (t != null && t[0] <= ahora && ahora < t[1]) {
                return t;
            }
        }
        return null;
    }

    private static long[] turno(Horario h, LocalDate dia, ZoneId zona) {
        if ((h.dias >> (dia.getDayOfWeek().getValue() - 1) & 1) == 0) {
            return null;
        }
        return new long[]{minuto(dia, h.desde, zona), minuto(h.hasta > h.desde ? dia : dia.plusDays(1), h.hasta, zona)};
    }

    private static long minuto(LocalDate dia, int hora, ZoneId zona) {
        return ZonedDateTime.of(dia, LocalTime.of(hora / 60, hora % 60), zona).toEpochSecond() / 60;
    }

    /** El próximo minuto en que habrá que hacer algo, o 0 si no hay nada previsto. */
    long proximo(long ahora, ZoneId zona) {
        long antes = Long.MAX_VALUE;
        for (Netgear.Aparato a : aparatos) {
            if (a.cortado && a.fin > 0) {
                antes = Math.min(antes, Math.max(a.fin, ahora));
            }
        }
        LocalDate hoy = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(ahora * 60), zona).toLocalDate();
        for (Horario h : horarios) {
            for (int d = 0; h.activo && d <= 7; d++) {
                long[] t = turno(h, hoy.plusDays(d), zona);
                if (t != null && t[0] > ahora) {
                    antes = Math.min(antes, t[0]);
                    break;
                }
            }
        }
        return antes == Long.MAX_VALUE ? 0 : antes;
    }

    /** Las 8 de la mañana siguientes: de madrugada, las de hoy. */
    static long manana(long ahora, ZoneId zona) {
        ZonedDateTime z = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(ahora * 60), zona);
        return minuto(z.getHour() < 5 ? z.toLocalDate() : z.toLocalDate().plusDays(1), 8 * 60, zona);
    }

    /** La próxima vez que el reloj marque esa hora. */
    static long alas(int hora, long ahora, ZoneId zona) {
        LocalDate hoy = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(ahora * 60), zona).toLocalDate();
        long t = minuto(hoy, hora, zona);
        return t > ahora ? t : minuto(hoy.plusDays(1), hora, zona);
    }

    // --- Escritura -------------------------------------------------------------------------
    // Un grupo de MAC ACL solo admite direcciones MAC, así que los datos van troceados en MAC inventadas:
    // 0A-[número de trozo]-cuatro bytes. Aunque alguien activara el grupo, no bloquearía nada.

    List<String> trozos() throws Netgear.Fallo {
        byte[] datos = bytes();
        List<String> macs = new ArrayList<>();
        for (int i = 0; i * 4 < datos.length; i++) {
            byte[] b = Arrays.copyOfRange(datos, i * 4, i * 4 + 4);
            macs.add(String.format(Locale.ROOT, "0A-%02X-%02X-%02X-%02X-%02X", i, b[0], b[1], b[2], b[3]));
        }
        if (macs.size() > MAX_TROZOS) {
            throw new Netgear.Fallo("No cabe más en el Netgear. Quita algo o usa nombres más cortos.");
        }
        return macs;
    }

    static Casa deTrozos(List<String> macs) throws Netgear.Fallo {
        byte[] datos = new byte[1024];
        int bien = 0;
        for (String m : macs) {
            if (m.matches("0A(-[0-9A-F]{2}){5}")) {
                int i = Integer.parseInt(m.substring(3, 5), 16);
                for (int j = 0; j < 4; j++) {
                    datos[i * 4 + j] = (byte) Integer.parseInt(m.substring(6 + j * 3, 8 + j * 3), 16);
                }
                bien++;
            }
        }
        Casa c = bien == 0 ? null : deBytes(datos);
        if (c == null) {
            throw new Netgear.Fallo("La lista guardada en el Netgear está dañada. No toco nada.");
        }
        return c;
    }

    byte[] bytes() {
        ByteBuffer b = ByteBuffer.allocate(4096);
        b.position(6);
        b.put((byte) VERSION).put((byte) aparatos.size()).put((byte) grupos.size()).put((byte) horarios.size());
        for (Netgear.Aparato a : aparatos) {
            for (int i = 0; i < 6; i++) {
                b.put((byte) Integer.parseInt(a.mac.substring(i * 3, i * 3 + 2), 16));
            }
            b.putInt((int) a.fin).put((byte) a.icono);
            texto(b, a.nombre);
        }
        for (Grupo g : grupos) {
            int quienes = 0;
            for (int i = 0; i < aparatos.size(); i++) {
                quienes |= g.macs.contains(aparatos.get(i).mac) ? 1 << i : 0;
            }
            b.put((byte) g.id).put((byte) g.icono).putShort((short) quienes);
            texto(b, g.nombre);
        }
        for (Horario h : horarios) {
            Grupo g = grupo(h.quien);
            b.put((byte) (g != null ? 128 | g.id : aparatos.indexOf(aparato(h.quien))));
            b.put((byte) (h.dias | (h.activo ? 128 : 0))).putShort((short) h.desde).putShort((short) h.hasta)
                    .putInt((int) h.hecho);
        }
        byte[] datos = Arrays.copyOf(b.array(), b.position());
        ByteBuffer.wrap(datos).putShort((short) datos.length).putInt(suma(datos));
        return datos;
    }

    /** Devuelve null si no son datos de esta app o están incompletos. */
    static Casa deBytes(byte[] datos) {
        try {
            ByteBuffer b = ByteBuffer.wrap(datos);
            int largo = b.getShort();
            int suma = b.getInt();
            if (largo < 10 || largo > datos.length || suma != suma(Arrays.copyOf(datos, largo)) || b.get() != VERSION) {
                return null;
            }
            int na = b.get(), ng = b.get(), nh = b.get();
            Casa c = new Casa();
            for (int i = 0; i < na; i++) {
                Netgear.Aparato a = new Netgear.Aparato();
                byte[] m = new byte[6];
                b.get(m);
                a.mac = String.format(Locale.ROOT, "%02X-%02X-%02X-%02X-%02X-%02X", m[0], m[1], m[2], m[3], m[4], m[5]);
                a.fin = b.getInt();
                a.icono = b.get();
                a.nombre = texto(b);
                c.aparatos.add(a);
            }
            for (int i = 0; i < ng; i++) {
                Grupo g = new Grupo();
                g.id = b.get();
                g.icono = b.get();
                int quienes = b.getShort();
                for (int j = 0; j < na; j++) {
                    if ((quienes >> j & 1) == 1) {
                        g.macs.add(c.aparatos.get(j).mac);
                    }
                }
                g.nombre = texto(b);
                c.grupos.add(g);
            }
            for (int i = 0; i < nh; i++) {
                Horario h = new Horario();
                int q = b.get() & 255;
                h.quien = q >= 128 ? "g" + (q & 127) : c.aparatos.get(q).mac;
                int dias = b.get() & 255;
                h.dias = dias & 127;
                h.activo = dias >= 128;
                h.desde = b.getShort();
                h.hasta = b.getShort();
                h.hecho = b.getInt();
                c.horarios.add(h);
            }
            return c;
        } catch (BufferUnderflowException | IndexOutOfBoundsException | NegativeArraySizeException e) {
            return null;
        }
    }

    private static int suma(byte[] datos) {
        CRC32 c = new CRC32();
        c.update(datos, 6, datos.length - 6);
        return (int) c.getValue();
    }

    private static void texto(ByteBuffer b, String t) {
        while (t.getBytes(StandardCharsets.UTF_8).length > MAX_NOMBRE) {
            t = t.substring(0, t.offsetByCodePoints(t.length(), -1));
        }
        byte[] n = t.getBytes(StandardCharsets.UTF_8);
        b.put((byte) n.length).put(n);
    }

    private static String texto(ByteBuffer b) {
        byte[] n = new byte[b.get()];
        b.get(n);
        return new String(n, StandardCharsets.UTF_8);
    }
}
