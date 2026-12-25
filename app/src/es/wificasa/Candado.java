package es.wificasa;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;

/** La app se abre con la huella y se vuelve a cerrar en cuanto se sale de ella. */
public final class Candado extends Application implements Application.ActivityLifecycleCallbacks {
    static final int PIN = 7;
    /** Tras 5 fallos con la huella, la app espera un minuto. */
    static final long ESPERA = 60000;

    interface Respuesta {
        void abierto();

        void cerrado(String motivo);
    }

    private static boolean abierto;
    private static boolean pedirPin;
    private int visibles;

    static boolean abierto() {
        return abierto;
    }

    static void abrir() {
        abierto = true;
        pedirPin = false;
    }

    /** Android ha anulado la huella por demasiados fallos. */
    static boolean anulada() {
        return pedirPin;
    }

    @SuppressWarnings("deprecation")
    static void pedir(final Activity a, final Respuesta r) {
        KeyguardManager km = a.getSystemService(KeyguardManager.class);
        final Datos datos = new Datos(a);
        boolean huella = Build.VERSION.SDK_INT >= 28 && hayHuella(a) && !pedirPin;
        if (!huella) {
            // Sin huella registrada, o si Android la ha anulado por muchos fallos, se pide el PIN del móvil.
            // Sin PIN, no hay nada con lo que proteger.
            Intent i = km.isDeviceSecure() ? km.createConfirmDeviceCredentialIntent("Wifi casa",
                    "Desbloquea para entrar") : null;
            if (i == null) {
                abrir();
                r.abierto();
            } else {
                a.startActivityForResult(i, PIN);
            }
            return;
        }
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(a).setTitle("Wifi casa")
                .setDescription("Pon la huella para entrar")
                .setNegativeButton("Cancelar", a.getMainExecutor(), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        r.cerrado("");
                    }
                });
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        }
        b.build().authenticate(new CancellationSignal(), a.getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult x) {
                        abrir();
                        r.abierto();
                    }

                    @Override
                    public void onAuthenticationError(int codigo, CharSequence texto) {
                        if (codigo == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT) { // Android corta al quinto fallo.
                            datos.esperar();
                            r.cerrado("");
                            return;
                        }
                        if (codigo == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT) {
                            pedirPin = true;
                            r.cerrado("Android ha anulado la huella por demasiados fallos. Entra con el PIN del móvil "
                                    + "o con el código de rescate del otro.");
                            return;
                        }
                        boolean cancelado = codigo == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                || codigo == BiometricPrompt.BIOMETRIC_ERROR_CANCELED;
                        r.cerrado(cancelado || texto == null ? "" : texto.toString());
                    }
                });
    }

    @SuppressWarnings("deprecation")
    private static boolean hayHuella(Context c) {
        if (Build.VERSION.SDK_INT >= 30) {
            return c.getSystemService(BiometricManager.class).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            return c.getSystemService(BiometricManager.class).canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
        }
        android.hardware.fingerprint.FingerprintManager f =
                c.getSystemService(android.hardware.fingerprint.FingerprintManager.class);
        return f != null && f.isHardwareDetected() && f.hasEnrolledFingerprints();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
    }

    @Override
    public void onActivityStarted(Activity a) {
        visibles++;
    }

    @Override
    public void onActivityStopped(Activity a) {
        if (--visibles <= 0) {
            visibles = 0;
            abierto = false;
        }
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
    }

    @Override
    public void onActivityResumed(Activity a) {
    }

    @Override
    public void onActivityPaused(Activity a) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {
    }

    @Override
    public void onActivityDestroyed(Activity a) {
    }
}
