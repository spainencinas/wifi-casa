package es.wificasa;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** La tele de la pantalla principal: encendida con su wifi, o a oscuras y con luna. */
final class TeleView extends View {
    static final int DIA = 0xFFFFF6E6;
    static final int NOCHE = 0xFF1D2438;
    static final int LUZ = 0xFFFFC24B;
    private static final int APAGADA = 0xFF2C3654;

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

    /** 0 = con wifi, 1 = cortada. */
    void noche(float n) {
        noche = n;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float u = Math.min(getWidth() / 60f, getHeight() / 56f);
        c.translate(getWidth() / 2f, getHeight() / 2f - 2 * u);
        c.scale(u, u);
        int marco = mezcla(NOCHE, DIA, noche);

        trazo.setColor(marco);
        trazo.setStrokeWidth(3);
        c.drawLine(-11, 19, -15, 25, trazo);
        c.drawLine(11, 19, 15, 25, trazo);

        relleno.setColor(marco);
        r.set(-27, -20, 27, 20);
        c.drawRoundRect(r, 5, 5, relleno);
        relleno.setColor(mezcla(LUZ, APAGADA, noche));
        r.set(-23.5f, -16.5f, 23.5f, 16.5f);
        c.drawRoundRect(r, 2, 2, relleno);

        int visible = Math.round(255 * Math.max(0, 1 - 2 * noche));
        if (visible > 0) {
            trazo.setColor(NOCHE);
            trazo.setAlpha(visible);
            trazo.setStrokeWidth(3);
            for (int radio = 9; radio <= 17; radio += 8) {
                r.set(-radio, 8 - radio, radio, 8 + radio);
                c.drawArc(r, 225, 90, false, trazo);
            }
            relleno.setColor(NOCHE);
            relleno.setAlpha(visible);
            c.drawCircle(0, 7, 2.6f, relleno);
        }
        int luna = Math.round(255 * Math.max(0, 2 * noche - 1));
        if (luna > 0) {
            Path disco = new Path();
            disco.addCircle(0, 0, 9.5f, Path.Direction.CW);
            Path sombra = new Path();
            sombra.addCircle(5, -4, 8.5f, Path.Direction.CW);
            disco.op(sombra, Path.Op.DIFFERENCE);
            relleno.setColor(LUZ);
            relleno.setAlpha(luna);
            c.drawPath(disco, relleno);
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
