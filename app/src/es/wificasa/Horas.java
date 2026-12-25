package es.wificasa;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

/** Las horas y los días, escritos como se dicen. */
final class Horas {
    private static final String[] DIAS = {"L", "M", "X", "J", "V", "S", "D"};
    static final String[] LARGOS = {"Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo"};

    private Horas() {
    }

    static String hora(int minutos) {
        return String.format(Locale.ROOT, "%d:%02d", minutos / 60, minutos % 60);
    }

    /** «hasta las 21:30», «hasta mañana a las 8:00», «hasta el lunes a las 8:00». */
    static String hasta(long fin) {
        ZoneId zona = ZoneId.systemDefault();
        ZonedDateTime z = ZonedDateTime.ofInstant(Instant.ofEpochSecond(fin * 60), zona);
        LocalDate hoy = LocalDate.now(zona);
        String hora = (z.getHour() == 1 ? "la " : "las ")
                + hora(z.getHour() * 60 + z.getMinute());
        long d = z.toLocalDate().toEpochDay() - hoy.toEpochDay();
        return d <= 0 ? "hasta " + hora : d == 1 ? "hasta mañana a " + hora
                : "hasta el " + LARGOS[z.getDayOfWeek().getValue() - 1].toLowerCase(Locale.ROOT) + " a " + hora;
    }

    static String dias(int dias) {
        if (dias == 127) {
            return "Todos los días";
        }
        if (dias == 31) {
            return "De lunes a viernes";
        }
        if (dias == 96) {
            return "Fines de semana";
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((dias >> i & 1) == 1) {
                s.append(s.length() == 0 ? "" : " ").append(DIAS[i]);
            }
        }
        return s.toString();
    }
}
