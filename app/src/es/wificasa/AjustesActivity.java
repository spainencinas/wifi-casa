package es.wificasa;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.ViewGroup;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Conecta con el Netgear y elige la tele. */
public final class AjustesActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Datos datos;
    private EditText host, clave;
    private TextView aviso;
    private Button conectar;
    private TextView codigo, cambia;

    private final Runnable reloj = new Runnable() {
        @Override
        public void run() {
            long ms = System.currentTimeMillis();
            String c = Rescate.ahora(datos.clave(), ms);
            if (c.length() == 6) {
                codigo.setText(c.substring(0, 3) + " " + c.substring(3));
                cambia.setText("Cambia en " + (Rescate.PASO - ms / 1000 % Rescate.PASO) + " s. Sirve para entrar en la "
                        + "app del otro móvil si se le bloquea la huella.");
            }
            ui.postDelayed(this, 1000 - ms % 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        datos = new Datos(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        final boolean guardada = datos.listo();
        texto(col, guardada ? "Ajustes" : "Conectar con el Netgear", 26, 0);
        texto(col, guardada ? "Todo está guardado. Entra aquí solo si cambias la contraseña o el Netgear."
                : "Solo se hace una vez en cada móvil. Los aparatos se comparten solos.", 16, 8);

        if (guardada) {
            texto(col, "Código de rescate", 14, 28);
            codigo = texto(col, "", 40, 0);
            codigo.setTypeface(android.graphics.Typeface.MONOSPACE);
            cambia = texto(col, "", 14, 0);
        }
        texto(col, "Dirección del Netgear", 14, 28);
        host = campo(col, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(datos.host());
        texto(col, "Contraseña de administrador (usuario admin)", 14, 20);
        clave = campo(col, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        clave.setTransformationMethod(PasswordTransformationMethod.getInstance());
        if (guardada) {
            clave.setHint("Guardada. Vacía = no cambiarla");
        }
        CheckBox ver = new CheckBox(this);
        ver.setText("Mostrar contraseña");
        ver.setTextColor(TeleView.NOCHE);
        ver.setMinHeight(dp(48));
        ver.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean si) {
                clave.setTransformationMethod(si ? null : PasswordTransformationMethod.getInstance());
                clave.setSelection(clave.length());
            }
        });
        col.addView(ver);

        conectar = new Button(this);
        conectar.setText(guardada ? "Guardar" : "Conectar");
        conectar.setAllCaps(false);
        conectar.setTextSize(18);
        conectar.setMinHeight(dp(60));
        conectar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                conectar();
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(16);
        col.addView(conectar, p);
        aviso = texto(col, "", 16, 16);
        aviso.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        texto(col, "La contraseña se guarda solo en este móvil.\nVersión " + version(), 14, 16);

        ScrollView s = new ScrollView(this);
        s.addView(col, new ViewGroup.LayoutParams(-1, -2));
        s.setBackgroundColor(TeleView.DIA);
        MainActivity.margenes(s, col, dp(24));
        s.setSystemUiVisibility(s.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(s);
        if (datos.host().isEmpty()) {
            buscar();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Candado.abierto()) {
            finish(); // Se ha salido de la app: la pantalla principal pide la huella otra vez.
        } else if (codigo != null) {
            reloj.run();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(reloj);
    }

    private void buscar() {
        aviso.setText("Buscando el Netgear en tu wifi…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String ip = encontrar();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (host.length() > 0) {
                            aviso.setText("");
                        } else if (ip != null) {
                            host.setText(ip);
                            aviso.setText("Netgear encontrado. Pon la contraseña.");
                        } else {
                            aviso.setText("No lo encuentro. Comprueba que el móvil está en el wifi de casa, "
                                    + "o escribe la dirección a mano.");
                        }
                    }
                });
            }
        }).start();
    }

    private String encontrar() {
        final Netgear.Abridor abridor;
        String propia = Datos.propia(this);
        try {
            abridor = datos.wifi();
        } catch (Netgear.Fallo e) {
            return null;
        }
        if (propia.isEmpty()) {
            return null;
        }
        String prefijo = propia.substring(0, propia.lastIndexOf('.') + 1);
        ExecutorService muchos = Executors.newFixedThreadPool(40);
        try {
            List<Future<String>> pruebas = new ArrayList<>();
            for (int i = 1; i < 255; i++) {
                final String ip = prefijo + i;
                pruebas.add(muchos.submit(new Callable<String>() {
                    @Override
                    public String call() {
                        return Netgear.esNetgear(ip, abridor) ? ip : null;
                    }
                }));
            }
            for (Future<String> f : pruebas) {
                String ip = f.get();
                if (ip != null) {
                    return ip;
                }
            }
        } catch (Exception ignorado) {
            // Se escribirá a mano.
        } finally {
            muchos.shutdownNow();
        }
        return null;
    }

    private void conectar() {
        final String h = host.getText().toString().trim().replaceFirst("^https?://", "").split("[/:]")[0];
        // La contraseña guardada solo se envía al Netgear de siempre, reconocido por su certificado.
        final boolean misma = clave.length() == 0 && h.equals(datos.host());
        final String k = misma ? datos.clave() : clave.getText().toString();
        final String conocida = misma ? datos.huella() : "";
        if (h.isEmpty() || k.isEmpty()) {
            aviso.setText("Faltan la dirección o la contraseña.");
            return;
        }
        conectar.setEnabled(false);
        aviso.setText("Conectando…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                Netgear n = null;
                try {
                    n = new Netgear(h, k, conocida, datos.wifi());
                    n.entrar();
                    try {
                        n.bloqueadas(); // Comprueba que el bloqueo por MAC está preparado.
                    } finally {
                        n.salir();
                    }
                } catch (Netgear.Fallo e) {
                    error = e.getMessage();
                } catch (RuntimeException e) {
                    error = "Algo no ha ido bien (" + e.getClass().getSimpleName() + ").";
                }
                final String fallo = error;
                final String huella = n == null ? "" : n.huella();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        conectar.setEnabled(true);
                        if (fallo != null) {
                            aviso.setText(fallo);
                        } else {
                            datos.conexion(h, k, huella);
                            finish();
                        }
                    }
                });
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private TextView texto(LinearLayout col, String t, int sp, int arriba) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(TeleView.NOCHE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(arriba);
        col.addView(v, p);
        return v;
    }

    private EditText campo(LinearLayout col, int tipo) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(tipo);
        e.setTextSize(18);
        e.setTextColor(TeleView.NOCHE);
        e.setMinHeight(dp(52));
        col.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
}
