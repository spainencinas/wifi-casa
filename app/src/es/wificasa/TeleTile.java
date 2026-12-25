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
        pintar(new Datos(this).cortada() ? "Cortada" : "Con wifi");
    }

    private void pintar(String texto) {
        Tile t = getQsTile();
        if (t == null) {
            return;
        }
        t.setState(new Datos(this).cortada() ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            t.setLabel(getString(R.string.tile));
            t.setSubtitle(texto);
        } else {
            t.setLabel("Tele: " + texto.toLowerCase(java.util.Locale.ROOT));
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
            TeleService.pedir(this, TeleService.CAMBIAR);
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
