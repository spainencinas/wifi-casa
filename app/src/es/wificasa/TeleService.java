package es.wificasa;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Cumple la orden de los botones rápidos sin abrir la app y avisa al terminar. */
public final class TeleService extends Service {
    static final String CORTAR = "es.wificasa.CORTAR";
    static final String DEVOLVER = "es.wificasa.DEVOLVER";
    static final String CAMBIAR = "es.wificasa.CAMBIAR";
    /** Lo pide el reloj: cumplir los horarios sin decir nada. */
    static final String REPASAR = "es.wificasa.REPASAR";
    /** Clave del aparato o del grupo. Se llama así por los atajos que ya crearon las versiones anteriores. */
    static final String MAC = "mac";
    /** Minutos de corte; 0, sin límite; {@link #MANANA}, hasta mañana. */
    static final String MINUTOS = "minutos";
    static final int MANANA = -1;
    private static final String CANAL_MARCHA = "marcha";
    private static final String CANAL_AVISOS = "avisos";
    private static final int EN_MARCHA = 1;
    private static final int AVISO = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile int ultima;

    /** @param clave aparato o grupo, o null para el principal (la tele) */
    static void pedir(Context c, String orden, String clave, int minutos) {
        c.startForegroundService(new Intent(c, TeleService.class).setAction(orden).putExtra(MAC, clave)
                .putExtra(MINUTOS, minutos));
    }

    static long fin(int minutos) {
        long ahora = Tele.ahora();
        return minutos == MANANA ? Casa.manana(ahora, ZoneId.systemDefault()) : minutos > 0 ? ahora + minutos : 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel(CANAL_MARCHA, "Mientras trabaja",
                NotificationManager.IMPORTANCE_LOW));
        m.createNotificationChannel(new NotificationChannel(CANAL_AVISOS, "Si algo no va bien",
                NotificationManager.IMPORTANCE_HIGH));
    }

    @Override
    public int onStartCommand(Intent i, int marcas, final int id) {
        final String orden = i == null ? null : i.getAction();
        final Boolean cortar = CORTAR.equals(orden) ? Boolean.TRUE : DEVOLVER.equals(orden) ? Boolean.FALSE : null;
        final Datos d = new Datos(this);
        String pedida = i == null ? null : i.getStringExtra(MAC);
        final String clave = pedida == null ? d.principal() : pedida;
        final int minutos = i == null ? 0 : i.getIntExtra(MINUTOS, 0);
        final boolean repaso = REPASAR.equals(orden);
        String texto = repaso ? "Cumpliendo los horarios…"
                : (cortar == null ? "Cambiando " : cortar ? "Cortando " : "Devolviendo ") + nombre(d, clave) + "…";
        startForeground(EN_MARCHA, nota(CANAL_MARCHA, texto, null).setOngoing(true).build());
        if (orden == null) {
            stopSelf(id);
            return START_NOT_STICKY;
        }
        ultima = id;
        if (!repaso) {
            getSystemService(NotificationManager.class).cancel(AVISO);
            Toast.makeText(this, texto, Toast.LENGTH_SHORT).show();
        }
        Tele.COLA.execute(new Runnable() {
            @Override
            public void run() {
                if (repaso) {
                    repasar(d);
                    stopSelf(id);
                } else {
                    cumplir(d, clave, cortar, minutos, id);
                }
            }
        });
        return START_NOT_STICKY;
    }

    private static String nombre(Datos d, String clave) {
        String n = d.casa().nombre(clave);
        return n == null ? "Tele" : n;
    }

    private void repasar(Datos d) {
        // Todos los móviles despiertan a la vez: con un poco de azar, el segundo ya se lo encuentra hecho.
        Netgear.dormir(new Random().nextInt(30000));
        try {
            Tele.hacer(d, Tele.MIRAR);
        } catch (Netgear.Fallo e) {
            // Este móvil no está en casa. Lo hará otro, o el repaso cuando vuelva.
        }
        alTerminar();
    }

    private void alTerminar() {
        Reloj.programar(this);
        TileService.requestListeningState(this, new ComponentName(this, TeleTile.class));
    }

    private void cumplir(Datos d, String clave, Boolean cortar, int minutos, final int id) {
        final List<Netgear.Aparato> vigilar = new ArrayList<>();
        try {
            Casa c = Tele.hacer(d, Tele.cambiar(clave, cortar, fin(minutos)));
            boolean cortado = c.cortados(clave) > 0;
            long fin = c.de(clave).get(0).fin;
            decir(c.rotulo(clave) + (cortado ? ": sin wifi" + (fin > 0 ? " " + Horas.hasta(fin) : "") : ": con wifi"));
            for (Netgear.Aparato a : c.de(clave)) {
                if (a.cortado) {
                    vigilar.add(a);
                }
            }
        } catch (Netgear.Fallo e) {
            decir(nombre(d, clave) + ": no he podido");
            avisar("No he podido cambiar " + nombre(d, clave), e.getMessage());
        }
        alTerminar();
        if (vigilar.isEmpty()) {
            stopSelf(id);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                Netgear.dormir(20000);
                for (Netgear.Aparato a : vigilar) {
                    if (ultima == id && Tele.sigueConRed(TeleService.this, a.ip)) {
                        avisar(a.nombre + ": cortado, pero sigue con red", "Se ha ido a otro wifi. Mira si el router "
                                + "de la compañía tiene encendida la luz WLAN y apágala.");
                        break;
                    }
                }
                stopSelf(id);
            }
        }).start();
    }

    private void decir(final String texto) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(getApplicationContext(), texto, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void avisar(String titulo, String texto) {
        getSystemService(NotificationManager.class)
                .notify(AVISO, nota(CANAL_AVISOS, titulo, texto).setAutoCancel(true).build());
    }

    private Notification.Builder nota(String canal, String titulo, String texto) {
        Notification.Builder b = new Notification.Builder(this, canal).setSmallIcon(R.drawable.ic_tele)
                .setColor(TeleView.NOCHE).setContentTitle(titulo)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE));
        return texto == null ? b : b.setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto));
    }

    /** Android 14 y posteriores limitan estos trabajos a unos minutos. */
    @Override
    public void onTimeout(int id) {
        stopSelf();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
