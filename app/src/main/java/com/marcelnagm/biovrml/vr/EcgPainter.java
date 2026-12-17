package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import com.marcelnagm.biovrml.core.EcgSignal;

/**
 * Desenha a tela do aparelho de ECG: fundo preto, grade e traçado em varredura (cíclico), verde quando o sinal é
 * normal e vermelho quando há algo errado.
 */
final class EcgPainter {
    static final int WIDTH = 512;
    static final int HEIGHT = 256;

    private static final float SWEEP_PX_PER_S = 150f;   // ~3,4 s por tela: 4 batimentos a 75 bpm
    private static final int GAP_PX = 26;               // trecho apagado à frente da varredura
    private static final float TRACE_Y = 140f, TRACE_SCALE = 62f;

    private static final int GREEN = 0xFF39FF14;
    private static final int RED = 0xFFFF5252;
    private static final int AMBER = 0xFFFFB300;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    EcgPainter() {
        paint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    void paint(Bitmap bmp, EcgSignal.Kind kind, double timeSec) {
        Canvas c = new Canvas(bmp);
        c.drawColor(0xFF000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);

        if (kind == EcgSignal.Kind.OFF) {
            paint.setColor(0xFF2A2A2A);
            paint.setTextSize(30);
            c.drawText(kind.label, WIDTH / 2f, HEIGHT / 2f + 10, paint);
            return;
        }
        if (kind == EcgSignal.Kind.WAITING) {
            paint.setColor(AMBER);
            paint.setTextSize(28);
            c.drawText("PROVA", WIDTH / 2f, HEIGHT / 2f - 10, paint);
            paint.setTextSize(20);
            c.drawText("Toque em Verificar para ver o sinal", WIDTH / 2f, HEIGHT / 2f + 28, paint);
            return;
        }

        // Grade
        paint.setStrokeWidth(1);
        paint.setColor(0xFF0B2B0B);
        for (int x = 0; x < WIDTH; x += 16) {
            c.drawLine(x, 40, x, HEIGHT - 36, paint);
        }
        for (int y = 40; y < HEIGHT - 30; y += 16) {
            c.drawLine(0, y, WIDTH, y, paint);
        }

        boolean good = kind == EcgSignal.Kind.NORMAL;
        int color = good ? GREEN : (kind == EcgSignal.Kind.LEADS_OFF ? AMBER : RED);

        // Traçado em varredura: cada coluna x mostra o sinal do instante em que a varredura passou por ela.
        float head = (float) ((timeSec * SWEEP_PX_PER_S) % WIDTH);
        path.reset();
        boolean penDown = false;
        float lastX = 0, lastY = 0;
        for (int x = 0; x < WIDTH; x++) {
            float behind = ((head - x) % WIDTH + WIDTH) % WIDTH;   // 0 = recém desenhado
            if (behind > WIDTH - GAP_PX) {
                penDown = false;
                continue;
            }
            double t = timeSec - behind / SWEEP_PX_PER_S;
            float y = TRACE_Y - (float) EcgSignal.sample(kind, t) * TRACE_SCALE;
            if (!penDown) {
                path.moveTo(x, y);
                penDown = true;
            } else {
                path.lineTo(x, y);
            }
            if (behind < 1) {
                lastX = x;
                lastY = y;
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.5f);
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(lastX, lastY, 4.5f, paint);

        // Cabeçalho e rodapé
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(color);
        paint.setTextSize(24);
        c.drawText("ECG  DII", 12, 28, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        boolean rhythm = kind == EcgSignal.Kind.NORMAL || kind == EcgSignal.Kind.REVERSED;
        c.drawText(rhythm ? EcgSignal.NORMAL_BPM + " bpm" : "-- bpm", WIDTH - 12, 28, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(kind.label.length() > 30 ? 19 : 24);
        c.drawText(kind.label, WIDTH / 2f, HEIGHT - 10, paint);
    }
}
