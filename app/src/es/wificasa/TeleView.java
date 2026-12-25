package es.wificasa;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** La señal de wifi de la pantalla principal; tachada cuando está todo cortado. */
final class TeleView extends View {
    static final int DIA = 0xFFFFF6E6;
    static final int NOCHE = 0xFF1D2438;
    static final int LUZ = 0xFFFFC24B;
    private static final int APAGADA = 0xFF6C789C;

    private final Paint relleno = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trazo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float noche;

    TeleView(Context c) {
        super(c);
        trazo.setStyle(Paint.Style.STROKE);
        trazo.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** 0 = con wifi, 1 = cortado. */
    void noche(float n) {
        noche = n;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float u = Math.min(getWidth() / 66f, getHeight() / 58f);
        c.translate(getWidth() / 2f, getHeight() / 2f + 19 * u);
        c.scale(u, u);
        int senal = mezcla(NOCHE, APAGADA, noche);
        trazo.setColor(senal);
        trazo.setStrokeWidth(6.5f);
        for (int radio = 14; radio <= 40; radio += 13) {
            r.set(-radio, -radio, radio, radio);
            c.drawArc(r, 225, 90, false, trazo);
        }
        relleno.setColor(senal);
        c.drawCircle(0, 0, 5, relleno);
        if (noche > 0) { // La raya se va dibujando de arriba abajo.
            float fin = -40 + 44 * noche;
            trazo.setColor(NOCHE);
            trazo.setStrokeWidth(13);
            c.drawLine(-22, -40, -22 + (fin + 40), fin, trazo);
            trazo.setColor(LUZ);
            trazo.setStrokeWidth(5.5f);
            c.drawLine(-22, -40, -22 + (fin + 40), fin, trazo);
        }
    }

    static int mezcla(int a, int b, float t) {
        int salida = 0;
        for (int d = 0; d < 32; d += 8) {
            int x = (a >>> d) & 255;
            int y = (b >>> d) & 255;
            salida |= Math.round(x + (y - x) * t) << d;
        }
        return salida;
    }
}
