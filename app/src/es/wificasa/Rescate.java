package es.wificasa;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Código de seis cifras que cambia cada 30 segundos (RFC 6238). Un móvil lo enseña y el otro lo acepta.
 * No hace falta enviarlo ni tener wifi: los dos lo calculan a partir de la contraseña del Netgear y la hora.
 */
final class Rescate {
    static final int PASO = 30;
    private static String deClave;
    private static byte[] secreto;

    private Rescate() {
    }

    private static synchronized byte[] secreto(String clave) throws GeneralSecurityException {
        if (!clave.equals(deClave)) {
            secreto = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(
                    clave.toCharArray(), "wifi-casa/rescate/1".getBytes(StandardCharsets.UTF_8), 30000, 256)).getEncoded();
            deClave = clave;
        }
        return secreto;
    }

    static String codigo(byte[] secreto, long paso) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(secreto, "HmacSHA256"));
        byte[] h = m.doFinal(ByteBuffer.allocate(8).putLong(paso).array());
        int n = ByteBuffer.wrap(h).getInt(h[h.length - 1] & 15) & 0x7fffffff;
        return String.format(Locale.ROOT, "%06d", n % 1000000);
    }

    static String ahora(String clave, long ms) {
        try {
            return codigo(secreto(clave), ms / 1000 / PASO);
        } catch (GeneralSecurityException e) {
            return "";
        }
    }

    /** Vale el código de ahora, el anterior y el siguiente, por si los relojes no van clavados. */
    static boolean vale(String clave, String escrito, long ms) {
        try {
            boolean si = false;
            for (int d = -1; d <= 1; d++) {
                si |= MessageDigest.isEqual(codigo(secreto(clave), ms / 1000 / PASO + d).getBytes(StandardCharsets.UTF_8),
                        escrito.getBytes(StandardCharsets.UTF_8));
            }
            return si;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
