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

/** Cumple la orden de los botones rápidos sin abrir la app y avisa al terminar. */
public final class TeleService extends Service {
    static final String CORTAR = "es.wificasa.CORTAR";
    static final String DEVOLVER = "es.wificasa.DEVOLVER";
    static final String CAMBIAR = "es.wificasa.CAMBIAR";
    static final String MAC = "mac";
    private static final String CANAL_MARCHA = "marcha";
    private static final String CANAL_AVISOS = "avisos";
    private static final int EN_MARCHA = 1;
    private static final int AVISO = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile int ultima;

    /** @param mac el aparato, o null para el principal (la tele) */
    static void pedir(Context c, String orden, String mac) {
        c.startForegroundService(new Intent(c, TeleService.class).setAction(orden).putExtra(MAC, mac));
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
        final String mac = pedida == null ? d.principal() : pedida;
        String texto = (cortar == null ? "Cambiando " : cortar ? "Cortando " : "Devolviendo ") + nombre(d, mac) + "…";
        startForeground(EN_MARCHA, nota(CANAL_MARCHA, texto, null).setOngoing(true).build());
        if (orden == null) {
            stopSelf(id);
            return START_NOT_STICKY;
        }
        ultima = id;
        getSystemService(NotificationManager.class).cancel(AVISO);
        Toast.makeText(this, texto, Toast.LENGTH_SHORT).show();
        Tele.COLA.execute(new Runnable() {
            @Override
            public void run() {
                cumplir(d, mac, cortar, id);
            }
        });
        return START_NOT_STICKY;
    }

    private static String nombre(Datos d, String mac) {
        Netgear.Aparato a = Datos.buscar(d.aparatos(), mac);
        return a == null ? "Tele" : a.nombre;
    }

    private void cumplir(Datos d, String mac, Boolean cortar, final int id) {
        Netgear.Aparato hecho = null;
        try {
            hecho = Datos.buscar(Tele.hacer(d, Tele.cambiar(mac, cortar)), mac);
            decir(hecho.nombre + (hecho.cortado ? ": sin wifi" : ": con wifi"));
        } catch (Netgear.Fallo e) {
            decir(nombre(d, mac) + ": no he podido");
            avisar("No he podido cambiar " + nombre(d, mac), e.getMessage());
        }
        TileService.requestListeningState(this, new ComponentName(this, TeleTile.class));
        if (hecho == null || !hecho.cortado) {
            stopSelf(id);
            return;
        }
        final Netgear.Aparato a = hecho;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Netgear.dormir(20000);
                if (ultima == id && Tele.sigueConRed(TeleService.this, a.ip)) {
                    avisar(a.nombre + ": cortado, pero sigue con red", "Se ha ido a otro wifi. Mira si el router "
                            + "de la compañía tiene encendida la luz WLAN y apágala.");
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
