package es.wificasa;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Recibe los atajos sin mostrar nada (no es accesible para otras apps) y los cumple por detrás. */
public final class AtajoActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (new Datos(this).listo()) {
            TeleService.pedir(this, getIntent().getAction(), getIntent().getStringExtra(TeleService.MAC),
                    getIntent().getIntExtra(TeleService.MINUTOS, 0));
        } else {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
    }
}
