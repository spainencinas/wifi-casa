package es.wificasa;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.time.ZoneId;

/**
 * Hace que los bloqueos empiecen y terminen a su hora. El Netgear no sabe de horas, así que lo hace el móvil que
 * esté en casa: una alarma para el momento justo y un repaso cada media hora, por si la alarma pilló a todos fuera.
 */
public final class Reloj extends BroadcastReceiver {
    private static final int REPASO = 1;

    /** Hay que llamarlo cada vez que cambian los datos. */
    static void programar(Context c) {
        Datos d = new Datos(c);
        if (!d.listo()) {
            return;
        }
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent alarma = PendingIntent.getBroadcast(c, 0, new Intent(c, Reloj.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long ahora = Tele.ahora();
        long proximo = d.casa().proximo(ahora, ZoneId.systemDefault());
        if (proximo > ahora) {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, proximo * 60000, alarma);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, proximo * 60000, alarma);
            }
        } else {
            am.cancel(alarma); // O no hay nada, o ya ha pasado y lo hará el repaso.
        }
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(REPASO) == null) {
            js.schedule(new JobInfo.Builder(REPASO, new ComponentName(c, Repaso.class))
                    .setPeriodic(30 * 60000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setPersisted(true).build());
        }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String que = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(que) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(que)
                || Intent.ACTION_TIME_CHANGED.equals(que) || Intent.ACTION_TIMEZONE_CHANGED.equals(que)) {
            programar(c);
            return;
        }
        try {
            TeleService.pedir(c, TeleService.REPASAR, null, 0);
        } catch (IllegalStateException e) {
            // Android no deja trabajar ahora: lo hará el repaso.
        }
    }

    /** El repaso de cada media hora, solo con wifi. */
    public static final class Repaso extends JobService {
        @Override
        public boolean onStartJob(final JobParameters p) {
            Tele.COLA.execute(new Runnable() {
                @Override
                public void run() {
                    Datos d = new Datos(Repaso.this);
                    try {
                        if (d.listo()) {
                            Tele.hacer(d, Tele.MIRAR);
                        }
                    } catch (Netgear.Fallo e) {
                        // Será otro wifi. Ya se repetirá.
                    }
                    programar(Repaso.this);
                    jobFinished(p, false);
                }
            });
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters p) {
            return false;
        }
    }
}
