package es.wificasa;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Icono del panel rápido: cambia la tele al estado contrario sin abrir la app. */
public final class TeleTile extends TileService {
    @Override
    public void onStartListening() {
        pintar(null);
    }

    private void pintar(String texto) {
        Tile t = getQsTile();
        if (t == null) {
            return;
        }
        Datos d = new Datos(this);
        Casa c = d.casa();
        String clave = d.principal();
        boolean cortado = c.cortados(clave) > 0;
        String nombre = c.nombre(clave) == null ? getString(R.string.tile) : c.nombre(clave);
        String abajo = texto != null ? texto : c.nombre(clave) == null ? "" : cortado ? "Sin wifi" : "Con wifi";
        t.setState(cortado ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            t.setLabel(nombre);
            t.setSubtitle(abajo);
        } else {
            t.setLabel(abajo.isEmpty() ? nombre : nombre + ": " + abajo.toLowerCase(java.util.Locale.ROOT));
        }
        t.updateTile();
    }

    @Override
    public void onClick() {
        if (isLocked()) {
            unlockAndRun(new Runnable() {
                @Override
                public void run() {
                    cambiar();
                }
            });
        } else {
            cambiar();
        }
    }

    private void cambiar() {
        if (!new Datos(this).listo()) {
            abrir(new Intent(this, MainActivity.class));
            return;
        }
        pintar("Cambiando…");
        try {
            TeleService.pedir(this, TeleService.CAMBIAR, null, 0);
        } catch (IllegalStateException e) {
            // Algún móvil no deja empezar desde el panel: se pasa por la actividad invisible.
            abrir(new Intent(this, AtajoActivity.class).setAction(TeleService.CAMBIAR));
        }
    }

    @SuppressWarnings("deprecation")
    private void abrir(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            startActivityAndCollapse(i);
        }
    }
}
