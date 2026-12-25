package es.wificasa;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Recibe los atajos (no es accesible para otras apps) y pasa la orden a la pantalla principal. */
public final class AtajoActivity extends Activity {
    static final String CORTAR = "es.wificasa.CORTAR";
    static final String DEVOLVER = "es.wificasa.DEVOLVER";
    static final String CAMBIAR = "es.wificasa.CAMBIAR";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.pendiente = getIntent().getAction();
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
