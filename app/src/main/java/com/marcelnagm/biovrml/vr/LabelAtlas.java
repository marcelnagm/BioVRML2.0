package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.marcelnagm.biovrml.core.Lead;

/**
 * Atlas 4x3 de células de 128 px: células 0..9 = rótulos dos eletrodos (ordem do enum Lead),
 * 10 = anel da mira, 11 = branco sólido.
 */
final class LabelAtlas {
    static final int COLS = 4, ROWS = 3, CELL = 128;
    static final int RETICLE = 10, SOLID = 11;

    static Bitmap create() {
        Bitmap bmp = Bitmap.createBitmap(COLS * CELL, ROWS * CELL, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        RectF r = new RectF();

        for (Lead l : Lead.values()) {
            int cell = l.ordinal();
            float x0 = (cell % COLS) * CELL, y0 = (cell / COLS) * CELL;
            r.set(x0 + 8, y0 + 28, x0 + CELL - 8, y0 + CELL - 28);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xCC10141C);
            c.drawRoundRect(r, 18, 18, p);
            p.setColor(0xFF000000 | l.rgb);
            r.set(x0 + 8, y0 + 28, x0 + 22, y0 + CELL - 28);
            c.drawRoundRect(r, 6, 6, p);

            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            if (l.precordial) {
                p.setTextSize(54);
                c.drawText(l.shortName, x0 + CELL / 2f + 6, y0 + CELL / 2f + 19, p);
            } else {
                p.setTextSize(44);
                c.drawText(l.shortName, x0 + CELL / 2f + 6, y0 + CELL / 2f + 2, p);
                p.setTextSize(26);
                p.setColor(0xFFBBBBBB);
                c.drawText(l.code, x0 + CELL / 2f + 6, y0 + CELL / 2f + 32, p);
            }
        }

        // Mira de alto contraste: preto externo, amarelo interno e ponto central preto.
        float rx = (RETICLE % COLS) * CELL, ry = (RETICLE / COLS) * CELL;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(18);
        p.setColor(0xFF000000);
        c.drawCircle(rx + CELL / 2f, ry + CELL / 2f, 42, p);
        p.setStrokeWidth(10);
        p.setColor(0xFFFFFF00);
        c.drawCircle(rx + CELL / 2f, ry + CELL / 2f, 42, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        c.drawCircle(rx + CELL / 2f, ry + CELL / 2f, 8, p);

        // Célula branca
        float sx = (SOLID % COLS) * CELL, sy = (SOLID / COLS) * CELL;
        p.setColor(0xFFFFFFFF);
        c.drawRect(sx, sy, sx + CELL, sy + CELL, p);
        return bmp;
    }

    /** {u0, v0, du, dv} da célula. */
    static float[] uvRect(int cell) {
        return new float[]{
                (cell % COLS) / (float) COLS,
                (cell / COLS) / (float) ROWS,
                1f / COLS,
                1f / ROWS};
    }
}
