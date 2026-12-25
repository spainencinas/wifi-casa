package es.wificasa;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String REPO = "spainencinas/wifi-casa";

    /** Orden que llega de un atajo; se cumple al mostrarse la pantalla. */
    static volatile String pendiente;

    private static final ExecutorService COLA = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Datos datos;
    private View raiz;
    private TeleView tele;
    private TextView titulo, estado, detalle, boton, atajos, ajustes, novedad;
    private boolean ocupado;
    private Boolean cortada;
    private float noche;
    private volatile int turno;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        datos = new Datos(this);
        setContentView(pantalla());
        pintar(0);
        buscarVersion();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!datos.listo()) {
            pendiente = null;
            estado.setText("Falta conectar");
            detalle.setText("Dile a la app cuál es tu Netgear y cuál es la tele. Solo se hace una vez.");
            boton.setText("Empezar");
            activar(true);
        } else if (!ocupado && !atenderAtajo()) {
            mirar();
        }
    }

    private boolean atenderAtajo() {
        String orden = pendiente;
        pendiente = null;
        if (AtajoActivity.CORTAR.equals(orden)) {
            ordenar(Boolean.TRUE);
        } else if (AtajoActivity.DEVOLVER.equals(orden)) {
            ordenar(Boolean.FALSE);
        } else if (AtajoActivity.CAMBIAR.equals(orden)) {
            ordenar(null);
        } else {
            return false;
        }
        return true;
    }

    // --- Órdenes ---------------------------------------------------------------------------

    private void pulsado() {
        if (!datos.listo()) {
            startActivity(new Intent(this, AjustesActivity.class));
        } else if (cortada == null) {
            mirar();
        } else {
            ordenar(!cortada);
        }
    }

    /** Pregunta al Netgear cómo está la tele. */
    private void mirar() {
        trabajar("Mirando cómo está la tele…", "", false, null);
    }

    /** @param cortar true corta, false devuelve, null cambia al contrario de como esté */
    private void ordenar(Boolean cortar) {
        trabajar(cortar == null ? "Cambiando…" : cortar ? "Cortando…" : "Devolviendo…",
                "Puede tardar medio minuto. El wifi de casa puede parpadear.", true, cortar);
    }

    private void trabajar(String texto, String explicacion, final boolean cambiar, final Boolean cortar) {
        ocupado = true;
        turno++;
        estado.setText(texto);
        detalle.setText(explicacion);
        activar(false);
        COLA.execute(new Runnable() {
            @Override
            public void run() {
                boolean resultado = false;
                Netgear.Fallo fallo = null;
                try {
                    Netgear n = datos.netgear();
                    n.entrar();
                    try {
                        resultado = n.bloqueadas().contains(datos.mac());
                        if (cambiar) {
                            boolean quiero = cortar == null ? !resultado : cortar;
                            if (quiero) {
                                recordarIp(n);
                            }
                            n.bloquear(datos.mac(), quiero);
                            resultado = quiero;
                        }
                    } finally {
                        n.salir();
                    }
                } catch (Netgear.Fallo e) {
                    fallo = e;
                } catch (RuntimeException e) {
                    fallo = new Netgear.Fallo("Algo no ha ido bien (" + e.getClass().getSimpleName() + ").");
                }
                final boolean bloqueada = resultado;
                final Netgear.Fallo error = fallo;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ocupado = false;
                        if (error != null) {
                            mostrarFallo(error);
                        } else {
                            mostrar(bloqueada, cambiar);
                        }
                        if (pendiente != null) {
                            atenderAtajo(); // Han pulsado un atajo mientras terminaba lo anterior.
                        }
                    }
                });
            }
        });
    }

    private void recordarIp(Netgear n) throws Netgear.Fallo {
        for (Netgear.Aparato a : n.conectados()) {
            if (a.mac.equals(datos.mac()) && !a.ip.isEmpty()) {
                datos.ip(a.ip);
            }
        }
    }

    private void mostrar(boolean bloqueada, boolean recien) {
        cortada = bloqueada;
        estado.setText(bloqueada ? "La tele está cortada" : "La tele tiene wifi");
        detalle.setText(bloqueada && recien ? "Lo que ya esté cargado puede seguir unos minutos."
                : !bloqueada && recien ? "Tarda uno o dos minutos en volver a conectarse." : "");
        boton.setText(bloqueada ? "Devolver tele" : "Cortar tele");
        activar(true);
        animar(bloqueada ? 1 : 0);
        if (bloqueada) {
            vigilar(recien ? 20000 : 0);
        }
    }

    private void mostrarFallo(Netgear.Fallo e) {
        cortada = null;
        estado.setText("No he podido");
        detalle.setText(e.getMessage() + (e.clave ? " Entra en Ajustes para arreglarlo." : ""));
        boton.setText("Reintentar");
        activar(true);
    }

    /** Con la tele cortada, comprueba que no se haya ido a otro wifi. */
    private void vigilar(final long espera) {
        final int mio = turno;
        final String ip = datos.ip();
        if (ip.isEmpty()) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                Netgear.dormir(espera);
                if (mio == turno && responde(ip)) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mio == turno) {
                                estado.setText("Cortada, pero sigue con red");
                                detalle.setText("La tele se ha ido a otro wifi. Mira si el router de la "
                                        + "compañía tiene encendida la luz WLAN y apágala.");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private boolean responde(String ip) {
        Network red = Datos.red(this);
        if (red == null) {
            return false;
        }
        for (int puerto : new int[]{3001, 3000}) {
            try (Socket s = red.getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress(ip, puerto), 2500);
                return true;
            } catch (IOException e) {
                if (String.valueOf(e.getMessage()).contains("ECONNREFUSED")) {
                    return true;
                }
            }
        }
        return false;
    }

    // --- Atajos y versiones ----------------------------------------------------------------

    private void ponerAtajos() {
        final boolean panel = Build.VERSION.SDK_INT >= 33;
        String[] opciones = panel
                ? new String[]{"Botón «Cortar tele»", "Botón «Devolver tele»", "Icono en el panel rápido"}
                : new String[]{"Botón «Cortar tele»", "Botón «Devolver tele»"};
        new AlertDialog.Builder(this).setTitle("¿Qué quieres añadir?")
                .setItems(opciones, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        if (i == 2) {
                            ponerEnPanel();
                        } else {
                            ponerBoton(i == 0 ? "cortar" : "devolver");
                        }
                    }
                }).show();
    }

    private void ponerBoton(String id) {
        ShortcutManager m = getSystemService(ShortcutManager.class);
        if (m == null || !m.isRequestPinShortcutSupported()
                || !m.requestPinShortcut(new ShortcutInfo.Builder(this, id).build(), null)) {
            Toast.makeText(this, "Mantén pulsado el icono de la app y arrastra el atajo a la pantalla.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void ponerEnPanel() {
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, TeleTile.class), getString(R.string.tile),
                    Icon.createWithResource(this, R.drawable.ic_tele), getMainExecutor(),
                    new java.util.function.Consumer<Integer>() {
                        @Override
                        public void accept(Integer resultado) {
                            if (resultado == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                Toast.makeText(MainActivity.this, "Ya estaba en el panel rápido.",
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
        }
    }

    @SuppressWarnings("deprecation")
    private void buscarVersion() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO
                            + "/releases/latest").openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    String etiqueta = new JSONObject(Netgear.leer(c.getInputStream(), 1 << 20)).getString("tag_name");
                    int nueva = Integer.parseInt(etiqueta.replaceAll("\\D", ""));
                    if (nueva > getPackageManager().getPackageInfo(getPackageName(), 0).versionCode) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                novedad.setVisibility(View.VISIBLE);
                            }
                        });
                    }
                } catch (Exception ignorado) {
                    // Sin internet no hay aviso de versión; la app funciona igual.
                }
            }
        }).start();
    }

    private void descargar() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + REPO
                    + "/releases/latest/download/wifi-casa.apk")));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No encuentro un navegador para descargarla.", Toast.LENGTH_LONG).show();
        }
    }

    // --- Pantalla --------------------------------------------------------------------------

    private View pantalla() {
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        final int m = dp(24);

        LinearLayout arriba = new LinearLayout(this);
        arriba.setGravity(Gravity.CENTER_VERTICAL);
        titulo = texto(20, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titulo.setText(R.string.app);
        arriba.addView(titulo, new LinearLayout.LayoutParams(0, -2, 1));
        ajustes = enlace("Ajustes", new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(MainActivity.this, AjustesActivity.class));
            }
        });
        arriba.addView(ajustes);
        col.addView(arriba, new LinearLayout.LayoutParams(-1, -2));

        novedad = enlace("Hay una versión nueva. Descargar", new Runnable() {
            @Override
            public void run() {
                descargar();
            }
        });
        novedad.setTextColor(TeleView.NOCHE);
        novedad.setBackground(fondo(TeleView.LUZ, 16));
        novedad.setGravity(Gravity.CENTER);
        novedad.setVisibility(View.GONE);
        col.addView(novedad, new LinearLayout.LayoutParams(-1, -2));

        tele = new TeleView(this);
        tele.setMinimumHeight(dp(180));
        col.addView(tele, new LinearLayout.LayoutParams(-1, 0, 1));

        estado = texto(30, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        estado.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        col.addView(estado, new LinearLayout.LayoutParams(-1, -2));
        detalle = texto(16, Typeface.DEFAULT);
        detalle.setMinLines(3);
        LinearLayout.LayoutParams pd = new LinearLayout.LayoutParams(-1, -2);
        pd.topMargin = dp(8);
        col.addView(detalle, pd);

        boton = texto(20, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        boton.setGravity(Gravity.CENTER);
        boton.setMinHeight(dp(68));
        boton.setClickable(true);
        boton.setFocusable(true);
        boton.setAccessibilityDelegate(COMO_BOTON);
        boton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pulsado();
            }
        });
        LinearLayout.LayoutParams pb = new LinearLayout.LayoutParams(-1, -2);
        pb.topMargin = dp(16);
        col.addView(boton, pb);

        atajos = enlace("Añadir botones al móvil", new Runnable() {
            @Override
            public void run() {
                ponerAtajos();
            }
        });
        atajos.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pa = new LinearLayout.LayoutParams(-1, -2);
        pa.topMargin = dp(8);
        col.addView(atajos, pa);

        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(col, new ViewGroup.LayoutParams(-1, -1));
        margenes(s, col, m);
        raiz = s;
        return s;
    }

    /** Deja sitio a las barras del sistema (y al teclado) alrededor del contenido. */
    @SuppressWarnings("deprecation")
    static void margenes(View raiz, final View contenido, final int m) {
        raiz.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        contenido.setPadding(m, m, m, m);
        raiz.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                int abajo = i.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 30) {
                    abajo = Math.max(abajo, i.getInsets(WindowInsets.Type.ime()).bottom);
                }
                contenido.setPadding(m + i.getSystemWindowInsetLeft(), m / 2 + i.getSystemWindowInsetTop(),
                        m + i.getSystemWindowInsetRight(), m / 2 + abajo);
                return i;
            }
        });
    }

    static final View.AccessibilityDelegate COMO_BOTON = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(v, i);
            i.setClassName(android.widget.Button.class.getName());
        }
    };

    private TextView texto(int sp, Typeface letra) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTypeface(letra);
        return t;
    }

    private TextView enlace(String rotulo, final Runnable accion) {
        TextView t = texto(16, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setText(rotulo);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setAccessibilityDelegate(COMO_BOTON);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                accion.run();
            }
        });
        return t;
    }

    private void activar(boolean si) {
        boton.setEnabled(si);
        boton.setAlpha(si ? 1 : 0.35f);
        atajos.setVisibility(datos.listo() ? View.VISIBLE : View.INVISIBLE);
    }

    private void animar(final float destino) {
        if (noche == destino) {
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(noche, destino).setDuration(500);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator v) {
                pintar((Float) v.getAnimatedValue());
            }
        });
        a.start();
    }

    @SuppressWarnings("deprecation")
    private void pintar(float n) {
        noche = n;
        raiz.setBackgroundColor(TeleView.mezcla(TeleView.DIA, TeleView.NOCHE, n));
        tele.noche(n);
        int tinta = n < 0.5f ? TeleView.NOCHE : TeleView.DIA;
        for (TextView t : new TextView[]{titulo, estado, detalle, atajos, ajustes}) {
            t.setTextColor(tinta);
        }
        boton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080),
                fondo(TeleView.mezcla(TeleView.NOCHE, TeleView.LUZ, n), 34), null));
        boton.setTextColor(n < 0.5f ? TeleView.DIA : TeleView.NOCHE);
        int v = raiz.getSystemUiVisibility();
        int claras = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        raiz.setSystemUiVisibility(n < 0.5f ? v | claras : v & ~claras);
    }

    private GradientDrawable fondo(int color, int radio) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radio));
        return g;
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
}
