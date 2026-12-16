package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.marcelnagm.biovrml.core.HudButton;
import com.marcelnagm.biovrml.core.HudLayout;
import com.marcelnagm.biovrml.core.HudState;

/** Desenha o painel de verificação com escala de fonte do sistema. */
final class HudPainter {
    static final int WIDTH = 1024;
    static final int HEIGHT = 683;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float fontScale;

    HudPainter(float fontScale) {
        this.fontScale = Math.max(0.85f, Math.min(fontScale, 1.8f));
        text.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void paint(Bitmap bmp, HudState s) {
        Canvas c = new Canvas(bmp);
        c.drawColor(0xF21A1F2B);

        text.setColor(0xFFFFFFFF);
        text.setTextSize(sp(40));
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(fit(s.title, 940, 40), px(0.03), py(0.085), text);

        for (int i = 0; i < s.rows.size(); i++) {
            HudState.Row row = s.rows.get(i);
            double[] r = HudLayout.rowRect(i);
            rect.set(px(r[0]), py(r[1]), px(r[2]), py(r[3]));
            fill.setColor(0x552F3B4D);
            c.drawRoundRect(rect, 10, 10, fill);

            float cy = rect.centerY();
            fill.setColor(0xFF000000 | row.leadRgb);
            c.drawCircle(rect.left + 26, cy, 15, fill);
            fill.setColor(0xFFFFFFFF);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(2);
            c.drawCircle(rect.left + 26, cy, 15, fill);
            fill.setStyle(Paint.Style.FILL);

            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(sp(28));
            c.drawText(fit(row.name, 250, 28), rect.left + 54, cy + 10, text);

            fill.setColor(0xFF000000 | row.statusRgb);
            c.drawCircle(rect.left + 335, cy, 13, fill);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(sp(26));
            c.drawText(fit(row.status, 200, 26), rect.left + 358, cy + 9, text);
        }

        for (HudButton b : HudButton.values()) {
            double[] r = HudLayout.buttonRect(b);
            rect.set(px(r[0]), py(r[1]), px(r[2]), py(r[3]));
            boolean enabled = s.buttonEnabled[b.ordinal()];
            boolean hover = enabled && s.hover == b;
            boolean select = b == HudButton.SELECT;
            int buttonColor = select
                    ? (s.selectionEnabled ? 0xFF087F5B : 0xFF111111)
                    : (enabled ? (hover ? 0xFF005FCC : 0xFF26364A) : 0xFF3A3A3A);
            fill.setColor(buttonColor);
            c.drawRoundRect(rect, 16, 16, fill);
            if (select || hover) {
                fill.setColor(select ? 0xFFFFFF00 : 0xFFFFFFFF);
                fill.setStyle(Paint.Style.STROKE);
                fill.setStrokeWidth(select ? 8 : 5);
                c.drawRoundRect(rect, 16, 16, fill);
                fill.setStyle(Paint.Style.FILL);
            }
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(select ? 0xFFFFFFFF : (enabled ? 0xFFFFFFFF : 0x99FFFFFF));
            text.setTextSize(sp(30));
            c.drawText(fit(s.buttonLabels[b.ordinal()], rect.width() - 20, 30), rect.centerX(), rect.centerY() + 11, text);
        }

        rect.set(px(HudLayout.MSG_LEFT), py(HudLayout.MSG_TOP), px(HudLayout.MSG_RIGHT), py(HudLayout.MSG_BOTTOM));
        fill.setColor(0xAA000000);
        c.drawRoundRect(rect, 12, 12, fill);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFF000000 | s.messageRgb);
        drawWrapped(c, s.message, rect.left + 16, rect.top + 36, rect.width() - 32, 30, 34);
    }

    private void drawWrapped(Canvas c, String msg, float x, float y, float maxWidth, float size, float lineHeight) {
        text.setTextSize(sp(size));
        String[] words = msg.split(" ");
        StringBuilder line = new StringBuilder();
        float yy = y;
        int lines = 0;
        for (String w : words) {
            String candidate = line.length() == 0 ? w : line + " " + w;
            if (text.measureText(candidate) > maxWidth && line.length() > 0) {
                c.drawText(line.toString(), x, yy, text);
                yy += lineHeight;
                lines++;
                line = new StringBuilder(w);
                if (lines >= 2) {
                    break;
                }
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (lines < 2 && line.length() > 0) {
            c.drawText(line.toString(), x, yy, text);
        }
    }

    private String fit(String s, float maxWidth, float size) {
        text.setTextSize(sp(size));
        while (text.measureText(s) > maxWidth && size > 14) {
            size -= 1;
            text.setTextSize(sp(size));
        }
        return s;
    }

    private static float px(double u) {
        return (float) (u * WIDTH);
    }

    private static float py(double v) {
        return (float) (v * HEIGHT);
    }

    private float sp(float size) {
        return size * fontScale;
    }
}
