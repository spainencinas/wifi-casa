package es.wificasa;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.text.InputFilter;
import android.text.InputType;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class MainActivity extends Activity {
    private static final String REPO = "spainencinas/wifi-casa";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private Datos datos;
    private View raiz;
    private TeleView tele;
    private TextView titulo, estado, detalle, boton, gestionar, atajos, rescate, ajustes, novedad;
    private LinearLayout botones;
    private List<Netgear.Aparato> aparatos = new ArrayList<>();
    private boolean ocupado, preguntando, pedirSola, vacia;
    private float noche;
    private volatile int turno;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        datos = new Datos(this);
        setContentView(pantalla());
        pintar(0);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // La huella se pide sola una vez cada vez que se entra; si se cancela, con el botón.
        pedirSola = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Candado.abierto()) {
            empezar();
        } else if (!preguntando) {
            if (pedirSola) {
                cerrar("");
                pedirHuella();
            }
        }
        pedirSola = false;
    }

    /** Lo que se ve hasta que se pone la huella. */
    private void cerrar(String motivo) {
        ajustes.setVisibility(View.INVISIBLE);
        atajos.setVisibility(View.INVISIBLE);
        gestionar.setVisibility(View.INVISIBLE);
        botones.setVisibility(View.GONE);
        boton.setVisibility(View.VISIBLE);
        boton.setText("Entrar con la huella");
        long falta = datos.falta();
        rescate.setVisibility(datos.listo() && (falta > 0 || Candado.anulada()) ? View.VISIBLE : View.GONE);
        if (falta > 0) {
            long seg = (falta + 999) / 1000;
            estado.setText("Espera " + seg / 60 + ":" + (seg % 60 < 10 ? "0" : "") + seg % 60);
            detalle.setText("Demasiados intentos fallidos con la huella.");
            boton.setEnabled(false);
            boton.setAlpha(0.35f);
            ui.removeCallbacks(cuenta);
            ui.postDelayed(cuenta, 500);
        } else {
            estado.setText("Cerrada");
            detalle.setText(motivo);
            boton.setEnabled(true);
            boton.setAlpha(1);
        }
    }

    private final Runnable cuenta = new Runnable() {
        @Override
        public void run() {
            if (!Candado.abierto() && !preguntando) {
                cerrar("");
            }
        }
    };

    /** Entrar con el código que enseña el otro móvil en Ajustes. */
    private void pedirCodigo() {
        long falta = datos.faltaCodigo();
        if (falta > 0) {
            Toast.makeText(this, "Demasiados códigos equivocados. Espera " + falta + " segundos.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final EditText campo = new EditText(this);
        campo.setInputType(InputType.TYPE_CLASS_NUMBER);
        campo.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        campo.setTextSize(28);
        campo.setGravity(Gravity.CENTER);
        FrameLayout marco = new FrameLayout(this);
        marco.setPadding(dp(20), dp(8), dp(20), 0);
        marco.addView(campo);
        new AlertDialog.Builder(this).setTitle("Código de rescate")
                .setMessage("Está en el otro móvil: Wifi casa > Ajustes. Cambia cada 30 segundos.").setView(marco)
                .setPositiveButton("Entrar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        if (Rescate.vale(datos.clave(), campo.getText().toString(), System.currentTimeMillis())) {
                            datos.sinEspera();
                            Candado.abrir();
                            empezar();
                        } else {
                            datos.codigoMalo();
                            Toast.makeText(MainActivity.this, "Ese código no vale.", Toast.LENGTH_LONG).show();
                        }
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void pedirHuella() {
        if (preguntando || datos.falta() > 0) {
            return;
        }
        preguntando = true;
        Candado.pedir(this, new Candado.Respuesta() {
            @Override
            public void abierto() {
                preguntando = false;
                empezar();
            }

            @Override
            public void cerrado(String motivo) {
                preguntando = false;
                cerrar(motivo);
            }
        });
    }

    @Override
    protected void onActivityResult(int que, int resultado, Intent i) {
        super.onActivityResult(que, resultado, i);
        if (que == Candado.PIN) { // Android llama aquí justo antes de onResume.
            preguntando = false;
            pedirSola = false;
            if (resultado == RESULT_OK) {
                Candado.abrir();
            } else {
                cerrar("");
            }
        }
    }

    private void empezar() {
        ajustes.setVisibility(View.VISIBLE);
        rescate.setVisibility(View.GONE);
        buscarVersion();
        if (!datos.listo()) {
            estado.setText("Falta conectar");
            detalle.setText("Conecta la app con tu Netgear. Solo se hace una vez.");
            unBoton("Empezar");
            activar(true);
            return;
        }
        if (ocupado) {
            unBoton("Un momento…");
            estado.setText("Un momento…");
            detalle.setText("");
            activar(false);
        } else {
            // Primero lo último que se sabe, y enseguida lo que diga el Netgear.
            aparatos = datos.aparatos();
            if (aparatos.isEmpty()) {
                unBoton("Un momento…");
            } else {
                mostrar(null);
            }
            mirar();
        }
        // Sin este permiso, Android no deja que los botones rápidos avisen al terminar.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED && datos.primeraVez("avisos")) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    // --- Órdenes ---------------------------------------------------------------------------

    /** El botón único: entrar, empezar, reintentar o añadir el primer aparato. */
    private void pulsado() {
        if (!Candado.abierto()) {
            pedirHuella();
        } else if (!datos.listo()) {
            startActivity(new Intent(this, AjustesActivity.class));
        } else if (vacia) {
            anadir();
        } else {
            mirar();
        }
    }

    private void mirar() {
        trabajar("Mirando…", "", Tele.MIRAR, null);
    }

    private void cambiar(Netgear.Aparato a) {
        trabajar((a.cortado ? "Devolviendo " : "Cortando ") + a.nombre + "…",
                "Puede tardar medio minuto. El wifi de casa puede parpadear.", Tele.cambiar(a.mac, !a.cortado), a.mac);
    }

    /** @param mac el aparato que se está cambiando, o null */
    private void trabajar(String texto, String explicacion, final Tele.Orden orden, final String mac) {
        ocupado = true;
        turno++;
        estado.setText(texto);
        detalle.setText(explicacion);
        activar(false);
        Tele.COLA.execute(new Runnable() {
            @Override
            public void run() {
                List<Netgear.Aparato> lista = null;
                Netgear.Fallo fallo = null;
                try {
                    lista = Tele.hacer(datos, orden);
                } catch (Netgear.Fallo e) {
                    fallo = e;
                }
                final List<Netgear.Aparato> quedan = lista;
                final Netgear.Fallo error = fallo;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ocupado = false;
                        if (error != null) {
                            mostrarFallo(error);
                        } else {
                            aparatos = quedan;
                            mostrar(mac);
                        }
                        if (!Candado.abierto()) {
                            cerrar("");
                        }
                    }
                });
            }
        });
    }

    private void mostrar(String recien) {
        vacia = aparatos.isEmpty();
        if (vacia) {
            estado.setText("Sin aparatos");
            detalle.setText("Añade la tele, la consola o lo que quieras poder cortar. Lo verán todos los móviles "
                    + "que tengan la app.");
            unBoton("Añadir aparato");
            activar(true);
            animar(0);
            return;
        }
        int cortados = 0;
        for (Netgear.Aparato a : aparatos) {
            cortados += a.cortado ? 1 : 0;
        }
        int n = aparatos.size();
        estado.setText(n == 1 ? aparatos.get(0).nombre + (cortados == 1 ? ": sin wifi" : ": con wifi")
                : cortados == 0 ? "Todos con wifi" : cortados == n ? "Todos sin wifi"
                : cortados + " de " + n + " sin wifi");
        Netgear.Aparato a = recien == null ? null : Datos.buscar(aparatos, recien);
        detalle.setText(a == null ? "" : a.cortado ? "Lo que ya esté cargado puede seguir unos minutos."
                : "Tarda uno o dos minutos en volver a conectarse.");
        boton.setVisibility(View.GONE);
        botones.setVisibility(View.VISIBLE);
        botones.removeAllViews();
        for (final Netgear.Aparato uno : aparatos) {
            TextView b = grande(new Runnable() {
                @Override
                public void run() {
                    cambiar(uno);
                }
            });
            b.setText((uno.cortado ? "Devolver " : "Cortar ") + uno.nombre);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(12);
            botones.addView(b, p);
        }
        activar(true);
        pintar(noche);
        animar(cortados == n ? 1 : 0);
        if (a != null && a.cortado) {
            vigilar(a);
        }
    }

    private void mostrarFallo(Netgear.Fallo e) {
        vacia = false;
        estado.setText("No he podido");
        detalle.setText(e.getMessage() + (e.clave ? " Entra en Ajustes para arreglarlo." : ""));
        unBoton("Reintentar");
        activar(true);
    }

    private void unBoton(String rotulo) {
        botones.setVisibility(View.GONE);
        boton.setVisibility(View.VISIBLE);
        boton.setText(rotulo);
    }

    /** Recién cortado, comprueba que no se haya ido a otro wifi. */
    private void vigilar(final Netgear.Aparato a) {
        final int mio = turno;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Netgear.dormir(20000);
                if (mio == turno && Tele.sigueConRed(MainActivity.this, a.ip)) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mio == turno && Candado.abierto()) {
                                estado.setText(a.nombre + ": sigue con red");
                                detalle.setText("Está cortado, pero se ha ido a otro wifi. Mira si el router de la "
                                        + "compañía tiene encendida la luz WLAN y apágala.");
                            }
                        }
                    });
                }
            }
        }).start();
    }

    // --- Aparatos --------------------------------------------------------------------------

    private void gestionar() {
        String[] nombres = new String[aparatos.size() + 1];
        for (int i = 0; i < aparatos.size(); i++) {
            nombres[i] = aparatos.get(i).nombre;
        }
        nombres[aparatos.size()] = "+ Añadir aparato";
        new AlertDialog.Builder(this).setTitle("Aparatos de todos los móviles")
                .setItems(nombres, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        if (i == aparatos.size()) {
                            anadir();
                        } else {
                            editar(aparatos.get(i));
                        }
                    }
                }).show();
    }

    private void editar(final Netgear.Aparato a) {
        new AlertDialog.Builder(this).setTitle(a.nombre)
                .setItems(new String[]{"Cambiar nombre", "Quitar de la lista"}, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        if (i == 0) {
                            nombrar(a, "Cambiar nombre");
                        } else {
                            preguntarQuitar(a);
                        }
                    }
                }).show();
    }

    private void preguntarQuitar(final Netgear.Aparato a) {
        new AlertDialog.Builder(this).setTitle("¿Quitar " + a.nombre + "?")
                .setMessage("Desaparecerá de todos los móviles" + (a.cortado ? " y recuperará el wifi." : "."))
                .setPositiveButton("Quitar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        trabajar("Quitando " + a.nombre + "…", "Puede tardar medio minuto.", Tele.quitar(a.mac), null);
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    /** Enseña lo que hay conectado al Netgear para elegir uno. */
    private void anadir() {
        ocupado = true;
        turno++;
        estado.setText("Buscando aparatos…");
        detalle.setText("El que quieras añadir tiene que estar encendido y conectado al wifi.");
        activar(false);
        final String propia = Datos.propia(this);
        Tele.COLA.execute(new Runnable() {
            @Override
            public void run() {
                final List<Netgear.Aparato> vistos = new ArrayList<>();
                Netgear.Fallo fallo = null;
                try {
                    Tele.hacer(datos, new Tele.Orden() {
                        @Override
                        public void cumplir(Netgear n, List<Netgear.Aparato> ya) throws Netgear.Fallo {
                            for (Netgear.Aparato a : n.conectados()) {
                                // Ni los que ya están ni este móvil: cortado, no podría devolver nada.
                                if (Datos.buscar(ya, a.mac) == null && !a.ip.equals(propia)) {
                                    vistos.add(a);
                                }
                            }
                        }
                    });
                } catch (Netgear.Fallo e) {
                    fallo = e;
                }
                final Netgear.Fallo error = fallo;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ocupado = false;
                        if (error != null) {
                            mostrarFallo(error);
                        } else {
                            aparatos = datos.aparatos();
                            mostrar(null);
                        }
                        if (!Candado.abierto()) {
                            cerrar("");
                        } else if (error == null) {
                            elegir(vistos);
                        }
                    }
                });
            }
        });
    }

    private void elegir(final List<Netgear.Aparato> vistos) {
        Collections.sort(vistos, new Comparator<Netgear.Aparato>() {
            @Override
            public int compare(Netgear.Aparato a, Netgear.Aparato b) {
                return a.nombre.isEmpty() != b.nombre.isEmpty() ? (a.nombre.isEmpty() ? 1 : -1)
                        : a.nombre.compareToIgnoreCase(b.nombre);
            }
        });
        String[] nombres = new String[vistos.size()];
        for (int i = 0; i < nombres.length; i++) {
            Netgear.Aparato a = vistos.get(i);
            nombres[i] = (a.nombre.isEmpty() ? "Sin nombre" : a.nombre) + "\n" + a.mac;
        }
        new AlertDialog.Builder(this).setTitle(nombres.length == 0 ? "No hay más aparatos conectados" : "¿Cuál añades?")
                .setItems(nombres, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        Netgear.Aparato a = vistos.get(i);
                        a.nombre = a.nombre.equals("LGwebOSTV") ? "Tele" : a.nombre;
                        nombrar(a, "¿Cómo lo llamamos?");
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void nombrar(final Netgear.Aparato a, String pregunta) {
        final EditText campo = new EditText(this);
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        campo.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        campo.setText(a.nombre);
        campo.selectAll();
        FrameLayout marco = new FrameLayout(this);
        marco.setPadding(dp(20), dp(8), dp(20), 0);
        marco.addView(campo);
        new AlertDialog.Builder(this).setTitle(pregunta).setView(marco)
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        String nombre = campo.getText().toString().trim();
                        Netgear.Aparato nuevo = new Netgear.Aparato();
                        nuevo.mac = a.mac;
                        nuevo.ip = a.ip;
                        nuevo.nombre = nombre.isEmpty() ? "Aparato" : nombre;
                        trabajar("Guardando " + nuevo.nombre + "…", "Puede tardar medio minuto. El wifi de casa puede "
                                + "parpadear.", Tele.vincular(nuevo), null);
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    // --- Atajos y versiones ----------------------------------------------------------------

    private void ponerAtajos() {
        final List<String> opciones = new ArrayList<>();
        for (Netgear.Aparato a : aparatos) {
            opciones.add("Botón «Cortar " + a.nombre + "»");
            opciones.add("Botón «Devolver " + a.nombre + "»");
        }
        if (Build.VERSION.SDK_INT >= 33) {
            opciones.add("Icono en el panel rápido");
        }
        new AlertDialog.Builder(this).setTitle("¿Qué quieres añadir?")
                .setItems(opciones.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        if (i / 2 < aparatos.size()) {
                            ponerBoton(aparatos.get(i / 2), i % 2 == 0);
                        } else {
                            ponerEnPanel();
                        }
                    }
                }).show();
    }

    private void ponerBoton(Netgear.Aparato a, boolean cortar) {
        ShortcutManager m = getSystemService(ShortcutManager.class);
        ShortcutInfo atajo = new ShortcutInfo.Builder(this, (cortar ? "cortar-" : "devolver-") + a.mac)
                .setShortLabel((cortar ? "Cortar " : "Devolver ") + a.nombre)
                .setIcon(Icon.createWithResource(this, cortar ? R.mipmap.atajo_cortar : R.mipmap.atajo_devolver))
                .setIntent(new Intent(this, AtajoActivity.class)
                        .setAction(cortar ? TeleService.CORTAR : TeleService.DEVOLVER)
                        .putExtra(TeleService.MAC, a.mac))
                .build();
        if (m == null || !m.isRequestPinShortcutSupported() || !m.requestPinShortcut(atajo, null)) {
            Toast.makeText(this, "La pantalla de inicio de este móvil no admite atajos.", Toast.LENGTH_LONG).show();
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
                    HttpURLConnection c = (HttpURLConnection) new URL("https://raw.githubusercontent.com/" + REPO
                            + "/main/version.txt").openConnection();
                    c.setUseCaches(false);
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    int nueva = Integer.parseInt(Netgear.leer(c.getInputStream(), 64).trim());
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
                    + "/raw/main/wifi-casa.apk")));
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
        detalle.setMinLines(2);
        LinearLayout.LayoutParams pd = new LinearLayout.LayoutParams(-1, -2);
        pd.topMargin = dp(8);
        col.addView(detalle, pd);

        boton = grande(new Runnable() {
            @Override
            public void run() {
                pulsado();
            }
        });
        LinearLayout.LayoutParams pb = new LinearLayout.LayoutParams(-1, -2);
        pb.topMargin = dp(12);
        col.addView(boton, pb);
        botones = new LinearLayout(this);
        botones.setOrientation(LinearLayout.VERTICAL);
        botones.setVisibility(View.GONE);
        col.addView(botones, new LinearLayout.LayoutParams(-1, -2));

        rescate = enlace("Entrar con código de rescate", new Runnable() {
            @Override
            public void run() {
                pedirCodigo();
            }
        });
        rescate.setGravity(Gravity.CENTER);
        rescate.setVisibility(View.GONE);
        LinearLayout.LayoutParams pr = new LinearLayout.LayoutParams(-1, -2);
        pr.topMargin = dp(8);
        col.addView(rescate, pr);

        gestionar = enlace("Añadir o quitar aparatos", new Runnable() {
            @Override
            public void run() {
                gestionar();
            }
        });
        gestionar.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pg = new LinearLayout.LayoutParams(-1, -2);
        pg.topMargin = dp(8);
        col.addView(gestionar, pg);
        atajos = enlace("Poner botones en este móvil", new Runnable() {
            @Override
            public void run() {
                ponerAtajos();
            }
        });
        atajos.setGravity(Gravity.CENTER);
        col.addView(atajos, new LinearLayout.LayoutParams(-1, -2));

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

    private TextView grande(final Runnable accion) {
        TextView t = texto(20, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(64));
        t.setPadding(dp(20), dp(8), dp(20), dp(8));
        t.setFocusable(true);
        t.setAccessibilityDelegate(COMO_BOTON);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                accion.run();
            }
        });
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
        for (int i = 0; i < botones.getChildCount(); i++) {
            botones.getChildAt(i).setEnabled(si);
            botones.getChildAt(i).setAlpha(si ? 1 : 0.35f);
        }
        int otros = si && datos.listo() && botones.getVisibility() == View.VISIBLE ? View.VISIBLE : View.INVISIBLE;
        gestionar.setVisibility(otros);
        atajos.setVisibility(otros);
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
        for (TextView t : new TextView[]{titulo, estado, detalle, gestionar, atajos, rescate, ajustes}) {
            t.setTextColor(tinta);
        }
        vestir(boton, false, n);
        for (int i = 0; i < botones.getChildCount() && i < aparatos.size(); i++) {
            vestir((TextView) botones.getChildAt(i), aparatos.get(i).cortado, n);
        }
        int v = raiz.getSystemUiVisibility();
        int claras = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        raiz.setSystemUiVisibility(n < 0.5f ? v | claras : v & ~claras);
    }

    /** Los que están cortados llevan siempre el color de la luz: son los que se pueden encender. */
    private void vestir(TextView b, boolean cortado, float n) {
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080),
                fondo(cortado ? TeleView.LUZ : TeleView.mezcla(TeleView.NOCHE, TeleView.LUZ, n), 32), null));
        b.setTextColor(!cortado && n < 0.5f ? TeleView.DIA : TeleView.NOCHE);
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
