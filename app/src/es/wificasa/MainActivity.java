package es.wificasa;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.app.TimePickerDialog;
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
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final String REPO = "spainencinas/wifi-casa";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private Datos datos;
    private View raiz;
    private TeleView tele;
    private TextView titulo, estado, detalle, boton, gestionar, horarios, atajos, rescate, ajustes, novedad;
    private LinearLayout filas;
    /** Textos de las filas, que cambian de color con el fondo. */
    private final List<TextView> tintas = new ArrayList<>();
    private Casa casa = new Casa();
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
        horarios.setVisibility(View.INVISIBLE);
        filas.setVisibility(View.GONE);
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
            casa = datos.casa();
            if (casa.aparatos.isEmpty()) {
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
            buscarAparato();
        } else {
            mirar();
        }
    }

    private void mirar() {
        trabajar("Mirando…", "", Tele.MIRAR, null);
    }

    private void cortar(String clave, long fin) {
        trabajar("Cortando " + casa.nombre(clave) + "…", PACIENCIA, Tele.cambiar(clave, true, fin), clave);
    }

    private void devolver(String clave) {
        trabajar("Devolviendo " + casa.nombre(clave) + "…", PACIENCIA, Tele.cambiar(clave, false, 0), clave);
    }

    /** @param clave el aparato o grupo que se está cortando o devolviendo, o null */
    private void trabajar(String texto, String explicacion, final Tele.Orden orden, final String clave) {
        ocupado = true;
        turno++;
        estado.setText(texto);
        detalle.setText(explicacion);
        activar(false);
        Tele.COLA.execute(new Runnable() {
            @Override
            public void run() {
                Casa leida = null;
                Netgear.Fallo fallo = null;
                try {
                    leida = Tele.hacer(datos, orden);
                    Reloj.programar(MainActivity.this);
                } catch (Netgear.Fallo e) {
                    fallo = e;
                }
                final Casa queda = leida;
                final Netgear.Fallo error = fallo;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ocupado = false;
                        if (error != null) {
                            mostrarFallo(error);
                        } else {
                            casa = queda;
                            mostrar(clave);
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
        vacia = casa.aparatos.isEmpty();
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
        for (Netgear.Aparato a : casa.aparatos) {
            cortados += a.cortado ? 1 : 0;
        }
        int n = casa.aparatos.size();
        estado.setText(cortados == 0 ? "Todo con wifi" : cortados == n ? "Todo sin wifi"
                : cortados + " de " + n + " sin wifi");
        detalle.setText(recien == null ? "" : casa.cortados(recien) > 0
                ? "Lo que ya esté cargado puede seguir unos minutos."
                : "Tarda uno o dos minutos en volver a conectarse.");
        boton.setVisibility(View.GONE);
        filas.setVisibility(View.VISIBLE);
        filas.removeAllViews();
        tintas.clear();
        if (!casa.grupos.isEmpty()) {
            apartado("Grupos");
            for (Casa.Grupo g : casa.grupos) {
                fila(Casa.clave(g), g.icono, g.nombre);
            }
            apartado("Aparatos");
        }
        for (Netgear.Aparato a : casa.aparatos) {
            fila(a.mac, a.icono, a.nombre);
        }
        activar(true);
        pintar(noche);
        animar(cortados == n ? 1 : 0);
        if (recien != null) {
            vigilar(casa.de(recien));
        }
    }

    private void apartado(String nombre) {
        TextView t = texto(14, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setText(nombre);
        t.setPadding(dp(4), dp(16), 0, 0);
        if (Build.VERSION.SDK_INT >= 28) {
            t.setAccessibilityHeading(true);
        }
        tintas.add(t);
        filas.addView(t);
    }

    /** Emoticono, nombre, cómo está y su botón. Tocar la fila abre las demás opciones. */
    private void fila(final String clave, int icono, String nombre) {
        List<Netgear.Aparato> suyos = casa.de(clave);
        final int cortados = casa.cortados(clave);
        boolean grupo = casa.grupo(clave) != null;
        final boolean todos = !suyos.isEmpty() && cortados == suyos.size();
        long fin = cortados == 0 ? 0 : Long.MAX_VALUE;
        for (Netgear.Aparato a : suyos) {
            if (a.cortado) {
                fin = a.fin == 0 || fin == 0 ? 0 : Math.min(fin, a.fin);
            }
        }
        String como = suyos.isEmpty() ? "Sin aparatos" : cortados == 0 ? "Con wifi"
                : (todos ? "Sin wifi" : cortados + " de " + suyos.size() + " sin wifi")
                + (fin > 0 ? " " + Horas.hasta(fin) : "");

        LinearLayout f = new LinearLayout(this);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(dp(14), dp(10), dp(10), dp(10));
        f.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080), fondo(0x1F808080, 20), null));
        f.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!ocupado) {
                    opciones(clave);
                }
            }
        });
        TextView dibujo = texto(26, Typeface.DEFAULT);
        dibujo.setText(Casa.icono(icono));
        dibujo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(dibujo);
        LinearLayout centro = new LinearLayout(this);
        centro.setOrientation(LinearLayout.VERTICAL);
        centro.setPadding(dp(12), 0, dp(8), 0);
        TextView quien = texto(18, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        quien.setText(nombre);
        TextView esta = texto(14, Typeface.DEFAULT);
        esta.setText(grupo && !suyos.isEmpty() && cortados == 0 ? suyos.size() + (suyos.size() == 1 ? " aparato"
                : " aparatos") + ", con wifi" : como);
        centro.addView(quien);
        centro.addView(esta);
        tintas.add(quien);
        tintas.add(esta);
        f.addView(centro, new LinearLayout.LayoutParams(0, -2, 1));
        if (!suyos.isEmpty()) {
            TextView b = grande(new Runnable() {
                @Override
                public void run() {
                    if (todos) {
                        devolver(clave);
                    } else {
                        pedirHasta(clave);
                    }
                }
            });
            b.setTextSize(16);
            b.setMinHeight(dp(48));
            b.setText(todos ? "Devolver" : "Cortar");
            b.setTag(todos);
            b.setContentDescription((todos ? "Devolver " : "Cortar ") + nombre);
            f.addView(b);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        filas.addView(f, p);
    }

    private void mostrarFallo(Netgear.Fallo e) {
        vacia = false;
        estado.setText("No he podido");
        detalle.setText(e.getMessage() + (e.clave ? " Entra en Ajustes para arreglarlo." : ""));
        unBoton("Reintentar");
        activar(true);
    }

    private void unBoton(String rotulo) {
        filas.setVisibility(View.GONE);
        boton.setVisibility(View.VISIBLE);
        boton.setText(rotulo);
    }

    /** Recién cortados, comprueba que no se hayan ido a otro wifi. */
    private void vigilar(final List<Netgear.Aparato> cuales) {
        final int mio = turno;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Netgear.dormir(20000);
                for (final Netgear.Aparato a : cuales) {
                    if (mio == turno && a.cortado && Tele.sigueConRed(MainActivity.this, a.ip)) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (mio == turno && Candado.abierto()) {
                                    detalle.setText(a.nombre + " está cortado, pero sigue con red: se ha ido a otro wifi. "
                                            + "Mira si el router de la compañía tiene encendida la luz WLAN y apágala.");
                                }
                            }
                        });
                        return;
                    }
                }
            }
        }).start();
    }

    // --- Diálogos --------------------------------------------------------------------------

    private interface Eleccion {
        void hecha(int i);
    }

    private void menu(String titulo, List<String> opciones, final Eleccion e) {
        new AlertDialog.Builder(this).setTitle(titulo)
                .setItems(opciones.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        e.hecha(i);
                    }
                }).show();
    }

    private void confirmar(String titulo, String texto, final Runnable si) {
        new AlertDialog.Builder(this).setTitle(titulo).setMessage(texto)
                .setPositiveButton("Quitar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        si.run();
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void pedirHora(String titulo, int minutos, final Eleccion e) {
        TimePickerDialog t = new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(android.widget.TimePicker v, int hora, int minuto) {
                e.hecha(hora * 60 + minuto);
            }
        }, minutos / 60, minutos % 60, true);
        t.setTitle(titulo);
        t.show();
    }

    private static final int[] RATOS = {30, 60, 120};

    private void pedirHasta(final String clave) {
        final ZoneId zona = ZoneId.systemDefault();
        final long manana = Casa.manana(Tele.ahora(), zona);
        List<String> o = new ArrayList<>(Arrays.asList("30 minutos", "1 hora", "2 horas",
                mayuscula(Horas.hasta(manana)), "Hasta la hora que diga…", "Sin límite"));
        menu("Cortar " + casa.rotulo(clave), o, new Eleccion() {
            @Override
            public void hecha(int i) {
                if (i < RATOS.length) {
                    cortar(clave, Tele.ahora() + RATOS[i]);
                } else if (i == 3) {
                    cortar(clave, manana);
                } else if (i == 5) {
                    cortar(clave, 0);
                } else {
                    pedirHora("¿Hasta qué hora?", 21 * 60, new Eleccion() {
                        @Override
                        public void hecha(int hora) {
                            cortar(clave, Casa.alas(hora, Tele.ahora(), zona));
                        }
                    });
                }
            }
        });
    }

    private static String mayuscula(String t) {
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    /** Lo que se puede hacer con un aparato o un grupo. */
    private void opciones(final String clave) {
        final boolean grupo = casa.grupo(clave) != null;
        final List<String> o = new ArrayList<>();
        final List<Runnable> hacer = new ArrayList<>();
        int cortados = casa.cortados(clave);
        if (!casa.de(clave).isEmpty()) {
            o.add(cortados > 0 ? "Cambiar hasta cuándo se corta" : "Cortar");
            hacer.add(new Runnable() {
                @Override
                public void run() {
                    pedirHasta(clave);
                }
            });
        }
        if (cortados > 0) {
            o.add("Devolver el wifi ahora");
            hacer.add(new Runnable() {
                @Override
                public void run() {
                    devolver(clave);
                }
            });
        }
        o.add("Poner un horario");
        hacer.add(new Runnable() {
            @Override
            public void run() {
                Casa.Horario h = new Casa.Horario();
                h.quien = clave;
                pedirDias(h, null);
            }
        });
        o.add(grupo ? "Cambiar nombre, emoticono o aparatos" : "Cambiar nombre o emoticono");
        hacer.add(new Runnable() {
            @Override
            public void run() {
                if (grupo) {
                    editarGrupo(casa.grupo(clave));
                } else {
                    editarAparato(casa.aparato(clave));
                }
            }
        });
        o.add(grupo ? "Quitar el grupo" : "Quitar el aparato");
        hacer.add(new Runnable() {
            @Override
            public void run() {
                confirmar("¿Quitar " + casa.nombre(clave) + "?", grupo
                        ? "Sus aparatos siguen en la lista. Se quitan también los horarios del grupo."
                        : "Desaparecerá de todos los móviles y recuperará el wifi si está cortado.", new Runnable() {
                    @Override
                    public void run() {
                        guardar(casa.nombre(clave), new Tele.Orden() {
                            @Override
                            public void cumplir(Netgear n, Casa c) {
                                c.quitar(clave);
                            }
                        });
                    }
                });
            }
        });
        menu(casa.rotulo(clave), o, new Eleccion() {
            @Override
            public void hecha(int i) {
                hacer.get(i).run();
            }
        });
    }

    private void guardar(String que, Tele.Orden orden) {
        trabajar("Guardando " + que + "…", PACIENCIA, orden, null);
    }

    private static final String PACIENCIA = "Puede tardar medio minuto. El wifi de casa puede parpadear.";

    // --- Aparatos y grupos -----------------------------------------------------------------

    private void anadir() {
        menu("Añadir", Arrays.asList("Un aparato", "Un grupo de aparatos"), new Eleccion() {
            @Override
            public void hecha(int i) {
                if (i == 0) {
                    buscarAparato();
                } else {
                    editarGrupo(new Casa.Grupo());
                }
            }
        });
    }

    /** Enseña lo que hay conectado al Netgear para elegir uno. */
    private void buscarAparato() {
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
                Casa leida = null;
                Netgear.Fallo fallo = null;
                try {
                    leida = Tele.hacer(datos, new Tele.Orden() {
                        @Override
                        public void cumplir(Netgear n, Casa c) throws Netgear.Fallo {
                            for (Netgear.Aparato a : n.conectados()) {
                                // Ni los que ya están ni este móvil: cortado, no podría devolver nada.
                                if (c.aparato(a.mac) == null && !a.ip.equals(propia)) {
                                    vistos.add(a);
                                }
                            }
                        }
                    });
                } catch (Netgear.Fallo e) {
                    fallo = e;
                }
                final Casa queda = leida;
                final Netgear.Fallo error = fallo;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ocupado = false;
                        if (error != null) {
                            mostrarFallo(error);
                        } else {
                            casa = queda;
                            mostrar(null);
                        }
                        if (!Candado.abierto()) {
                            cerrar("");
                        } else if (error == null) {
                            elegirAparato(vistos);
                        }
                    }
                });
            }
        });
    }

    private void elegirAparato(final List<Netgear.Aparato> vistos) {
        Collections.sort(vistos, new Comparator<Netgear.Aparato>() {
            @Override
            public int compare(Netgear.Aparato a, Netgear.Aparato b) {
                return a.nombre.isEmpty() != b.nombre.isEmpty() ? (a.nombre.isEmpty() ? 1 : -1)
                        : a.nombre.compareToIgnoreCase(b.nombre);
            }
        });
        List<String> nombres = new ArrayList<>();
        for (Netgear.Aparato a : vistos) {
            a.icono = Casa.adivinar(a.nombre);
            nombres.add(Casa.icono(a.icono) + " " + (a.nombre.isEmpty() ? "Sin nombre" : a.nombre) + "\n" + a.mac);
        }
        menu(vistos.isEmpty() ? "No hay más aparatos conectados" : "¿Cuál añades?", nombres, new Eleccion() {
            @Override
            public void hecha(int i) {
                Netgear.Aparato a = vistos.get(i);
                a.nombre = a.nombre.equals("LGwebOSTV") ? "Tele" : a.nombre;
                editarAparato(a);
            }
        });
    }

    private interface Ficha {
        void lista(String nombre, int icono);
    }

    /** Un nombre y, al lado, el desplegable de emoticonos. Mientras no se toque, sigue lo que se escribe. */
    private void ficha(String titulo, String boton, String nombre, int icono, boolean nuevo, final Ficha f) {
        final Spinner lista = new Spinner(this, Spinner.MODE_DROPDOWN);
        final ArrayAdapter<String> dibujos = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item) {
            @Override
            public View getView(int i, View v, ViewGroup g) { // Cerrado: solo el emoticono.
                TextView t = (TextView) super.getView(i, v, g);
                t.setText(Casa.icono(i));
                t.setTextSize(28);
                return t;
            }
        };
        for (String[] uno : Casa.ICONOS) {
            dibujos.add(uno[0] + "  " + uno[1]);
        }
        dibujos.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        lista.setAdapter(dibujos);
        lista.setContentDescription("Emoticono");
        lista.setMinimumHeight(dp(48));
        lista.setSelection(icono);
        final boolean[] tocado = {!nuevo};
        lista.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                tocado[0] = true;
                return false;
            }
        });
        final EditText campo = new EditText(this);
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        campo.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        campo.setHint("Nombre");
        campo.setText(nombre);
        campo.selectAll();
        campo.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence t, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence t, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable t) {
                int i = Casa.adivinar(t.toString());
                if (!tocado[0] && i > 0) {
                    lista.setSelection(i);
                }
            }
        });
        LinearLayout caja = new LinearLayout(this);
        caja.setGravity(Gravity.CENTER_VERTICAL);
        caja.setPadding(dp(16), dp(8), dp(20), 0);
        caja.addView(lista, new LinearLayout.LayoutParams(dp(92), -2));
        caja.addView(campo, new LinearLayout.LayoutParams(0, -2, 1));
        new AlertDialog.Builder(this).setTitle(titulo).setView(caja)
                .setPositiveButton(boton, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        String n = campo.getText().toString().trim();
                        f.lista(n.isEmpty() ? Casa.ICONOS[lista.getSelectedItemPosition()][1] : n,
                                lista.getSelectedItemPosition());
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    private void editarAparato(final Netgear.Aparato a) {
        final boolean nuevo = casa.aparato(a.mac) == null;
        ficha(nuevo ? "¿Cómo lo llamamos?" : "Nombre y emoticono", "Guardar", a.nombre, a.icono, nuevo, new Ficha() {
            @Override
            public void lista(final String nombre, final int icono) {
                guardar(nombre, new Tele.Orden() {
                    @Override
                    public void cumplir(Netgear n, Casa c) throws Netgear.Fallo {
                        Netgear.Aparato suyo = c.aparato(a.mac);
                        if (suyo == null) {
                            if (c.aparatos.size() >= Casa.MAX_APARATOS) {
                                throw new Netgear.Fallo("Ya hay " + Casa.MAX_APARATOS + " aparatos. Quita alguno antes.");
                            }
                            suyo = new Netgear.Aparato();
                            suyo.mac = a.mac;
                            suyo.ip = a.ip;
                            c.aparatos.add(suyo);
                        }
                        suyo.nombre = nombre;
                        suyo.icono = icono;
                    }
                });
            }
        });
    }

    private void editarGrupo(final Casa.Grupo g) {
        final boolean nuevo = !casa.grupos.contains(g);
        final String clave = Casa.clave(g);
        ficha(nuevo ? "Grupo nuevo" : "Nombre y emoticono", "Siguiente", g.nombre, g.icono, nuevo, new Ficha() {
            @Override
            public void lista(final String nombre, final int icono) {
                String[] todos = new String[casa.aparatos.size()];
                final String[] macs = new String[todos.length];
                final boolean[] dentro = new boolean[todos.length];
                for (int i = 0; i < todos.length; i++) {
                    macs[i] = casa.aparatos.get(i).mac;
                    todos[i] = casa.rotulo(macs[i]);
                    dentro[i] = g.macs.contains(macs[i]);
                }
                marcar("¿Qué hay en " + nombre + "?", todos, dentro, new Runnable() {
                    @Override
                    public void run() {
                        guardar(nombre, new Tele.Orden() {
                            @Override
                            public void cumplir(Netgear n, Casa c) throws Netgear.Fallo {
                                Casa.Grupo suyo = nuevo ? c.nuevoGrupo(nombre) : c.grupo(clave);
                                if (suyo == null) {
                                    throw new Netgear.Fallo("Ese grupo lo han quitado desde otro móvil.");
                                }
                                suyo.nombre = nombre;
                                suyo.icono = icono;
                                suyo.macs.clear();
                                for (int i = 0; i < macs.length; i++) {
                                    if (dentro[i] && c.aparato(macs[i]) != null) {
                                        suyo.macs.add(macs[i]);
                                    }
                                }
                            }
                        });
                    }
                });
            }
        });
    }

    /** Casillas; no deja seguir sin marcar ninguna. */
    private void marcar(final String titulo, final String[] nombres, final boolean[] si, final Runnable seguir) {
        new AlertDialog.Builder(this).setTitle(titulo)
                .setMultiChoiceItems(nombres, si, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i, boolean marcado) {
                        si[i] = marcado;
                    }
                }).setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        for (boolean uno : si) {
                            if (uno) {
                                seguir.run();
                                return;
                            }
                        }
                        Toast.makeText(MainActivity.this, "Marca al menos uno.", Toast.LENGTH_SHORT).show();
                        marcar(titulo, nombres, si, seguir);
                    }
                }).setNegativeButton("Cancelar", null).show();
    }

    // --- Horarios --------------------------------------------------------------------------

    private void verHorarios() {
        List<String> o = new ArrayList<>();
        for (Casa.Horario h : casa.horarios) {
            o.add((h.activo ? "" : "(Parado) ") + casa.rotulo(h.quien) + "\n" + Horas.dias(h.dias) + ", de "
                    + Horas.hora(h.desde) + " a " + Horas.hora(h.hasta));
        }
        o.add("+ Horario nuevo");
        menu("Horarios de corte", o, new Eleccion() {
            @Override
            public void hecha(int i) {
                if (i < casa.horarios.size()) {
                    opcionesHorario(casa.horarios.get(i));
                } else {
                    horarioNuevo();
                }
            }
        });
    }

    private void horarioNuevo() {
        final List<String> claves = new ArrayList<>();
        List<String> nombres = new ArrayList<>();
        for (Casa.Grupo g : casa.grupos) {
            claves.add(Casa.clave(g));
        }
        for (Netgear.Aparato a : casa.aparatos) {
            claves.add(a.mac);
        }
        for (String c : claves) {
            nombres.add(casa.rotulo(c));
        }
        menu("¿Qué se corta?", nombres, new Eleccion() {
            @Override
            public void hecha(int i) {
                Casa.Horario h = new Casa.Horario();
                h.quien = claves.get(i);
                pedirDias(h, null);
            }
        });
    }

    private void opcionesHorario(final Casa.Horario h) {
        menu(casa.rotulo(h.quien), Arrays.asList("Cambiar días y horas", h.activo ? "Parar" : "Volver a activar",
                "Quitar"), new Eleccion() {
            @Override
            public void hecha(int i) {
                if (i == 0) {
                    pedirDias(copia(h), h);
                } else if (i == 1) {
                    Casa.Horario otro = copia(h);
                    otro.activo = !h.activo;
                    guardarHorario(otro, h);
                } else {
                    guardarHorario(null, h);
                }
            }
        });
    }

    private static Casa.Horario copia(Casa.Horario h) {
        Casa.Horario c = new Casa.Horario();
        c.quien = h.quien;
        c.dias = h.dias;
        c.desde = h.desde;
        c.hasta = h.hasta;
        c.activo = h.activo;
        return c;
    }

    private void pedirDias(final Casa.Horario h, final Casa.Horario viejo) {
        final boolean[] si = new boolean[7];
        for (int i = 0; i < 7; i++) {
            si[i] = (h.dias >> i & 1) == 1;
        }
        marcar("¿Qué días empieza?", Horas.LARGOS, si, new Runnable() {
            @Override
            public void run() {
                h.dias = 0;
                for (int i = 0; i < 7; i++) {
                    h.dias |= si[i] ? 1 << i : 0;
                }
                pedirHora("Se corta a las…", viejo == null ? 21 * 60 + 30 : h.desde, new Eleccion() {
                    @Override
                    public void hecha(int hora) {
                        h.desde = hora;
                        pedirHora("Vuelve a las…", viejo == null ? 8 * 60 : h.hasta, new Eleccion() {
                            @Override
                            public void hecha(int hora) {
                                h.hasta = hora;
                                guardarHorario(h, viejo);
                            }
                        });
                    }
                });
            }
        });
    }

    /** @param nuevo null para quitarlo; @param viejo null si no existía */
    private void guardarHorario(final Casa.Horario nuevo, final Casa.Horario viejo) {
        guardar("el horario", new Tele.Orden() {
            @Override
            public void cumplir(Netgear n, Casa c) throws Netgear.Fallo {
                for (Casa.Horario h : new ArrayList<>(c.horarios)) {
                    if (viejo != null && h.quien.equals(viejo.quien) && h.dias == viejo.dias && h.desde == viejo.desde
                            && h.hasta == viejo.hasta) {
                        c.horarios.remove(h);
                    }
                }
                if (nuevo == null) {
                    return;
                }
                if (c.nombre(nuevo.quien) == null) {
                    throw new Netgear.Fallo("Eso ya no está en la lista.");
                }
                if (c.horarios.size() >= Casa.MAX_HORARIOS) {
                    throw new Netgear.Fallo("Ya hay " + Casa.MAX_HORARIOS + " horarios. Quita alguno antes.");
                }
                c.horarios.add(nuevo);
            }
        });
    }

    // --- Atajos y versiones ----------------------------------------------------------------

    private void ponerAtajos() {
        final List<String> claves = new ArrayList<>();
        List<String> nombres = new ArrayList<>();
        for (Casa.Grupo g : casa.grupos) {
            claves.add(Casa.clave(g));
        }
        for (Netgear.Aparato a : casa.aparatos) {
            claves.add(a.mac);
        }
        for (String c : claves) {
            nombres.add(casa.rotulo(c));
        }
        if (Build.VERSION.SDK_INT >= 33) {
            nombres.add("Icono en el panel rápido");
        }
        menu("¿Un botón para qué?", nombres, new Eleccion() {
            @Override
            public void hecha(int i) {
                if (i == claves.size()) {
                    ponerEnPanel();
                } else {
                    elegirAtajo(claves.get(i));
                }
            }
        });
    }

    private void elegirAtajo(final String clave) {
        final int[] minutos = {0, 60, 120, TeleService.MANANA, 0};
        final String[] cola = {"", " 1 h", " 2 h", " hasta mañana", ""};
        final String nombre = casa.nombre(clave);
        menu("Botón para " + casa.rotulo(clave), Arrays.asList("Cortar sin límite", "Cortar 1 hora", "Cortar 2 horas",
                "Cortar hasta mañana", "Devolver"), new Eleccion() {
            @Override
            public void hecha(int i) {
                ponerBoton(clave, i < 4, minutos[i], (i < 4 ? "Cortar " : "Devolver ") + nombre + cola[i]);
            }
        });
    }

    private void ponerBoton(String clave, boolean cortar, int minutos, String rotulo) {
        ShortcutManager m = getSystemService(ShortcutManager.class);
        ShortcutInfo atajo = new ShortcutInfo.Builder(this, (cortar ? "cortar-" + (minutos == 0 ? "" : minutos + "-")
                : "devolver-") + clave)
                .setShortLabel(rotulo)
                .setIcon(Icon.createWithResource(this, cortar ? R.mipmap.atajo_cortar : R.mipmap.atajo_devolver))
                .setIntent(new Intent(this, AtajoActivity.class)
                        .setAction(cortar ? TeleService.CORTAR : TeleService.DEVOLVER)
                        .putExtra(TeleService.MAC, clave).putExtra(TeleService.MINUTOS, minutos))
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
        tele.setMinimumHeight(dp(130));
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
        filas = new LinearLayout(this);
        filas.setOrientation(LinearLayout.VERTICAL);
        filas.setVisibility(View.GONE);
        col.addView(filas, new LinearLayout.LayoutParams(-1, -2));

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

        gestionar = enlace("Añadir aparato o grupo", new Runnable() {
            @Override
            public void run() {
                anadir();
            }
        });
        gestionar.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pg = new LinearLayout.LayoutParams(-1, -2);
        pg.topMargin = dp(8);
        col.addView(gestionar, pg);
        horarios = enlace("Horarios", new Runnable() {
            @Override
            public void run() {
                verHorarios();
            }
        });
        horarios.setGravity(Gravity.CENTER);
        col.addView(horarios, new LinearLayout.LayoutParams(-1, -2));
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
        for (int i = 0; i < filas.getChildCount(); i++) {
            View f = filas.getChildAt(i);
            f.setAlpha(si ? 1 : 0.45f);
            View b = botonDe(f);
            if (b != null) {
                b.setEnabled(si);
            }
        }
        int otros = si && datos.listo() && filas.getVisibility() == View.VISIBLE ? View.VISIBLE : View.INVISIBLE;
        horarios.setVisibility(otros);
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
        for (TextView t : new TextView[]{titulo, estado, detalle, gestionar, horarios, atajos, rescate, ajustes}) {
            t.setTextColor(tinta);
        }
        for (TextView t : tintas) {
            t.setTextColor(tinta);
        }
        vestir(boton, false, n);
        for (int i = 0; i < filas.getChildCount(); i++) {
            TextView b = botonDe(filas.getChildAt(i));
            if (b != null) {
                vestir(b, (Boolean) b.getTag(), n);
            }
        }
        int v = raiz.getSystemUiVisibility();
        int claras = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        raiz.setSystemUiVisibility(n < 0.5f ? v | claras : v & ~claras);
    }

    /** El botón de una fila, o null si es un título o un grupo sin aparatos. */
    private static TextView botonDe(View fila) {
        LinearLayout f = fila instanceof LinearLayout ? (LinearLayout) fila : null;
        View ultimo = f == null ? null : f.getChildAt(f.getChildCount() - 1);
        return ultimo != null && ultimo.getTag() instanceof Boolean ? (TextView) ultimo : null;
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
