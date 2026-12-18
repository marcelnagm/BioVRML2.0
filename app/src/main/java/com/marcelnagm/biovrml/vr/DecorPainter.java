package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.marcelnagm.biovrml.core.EcgSignal;
import com.marcelnagm.biovrml.core.Lead;

import java.util.Calendar;

/** Desenha, com Canvas, as texturas da decoração do consultório (pôsteres, relógio, piso, teto, vista da janela...). */
final class DecorPainter {
    private static final String[] MONTHS = {"Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho",
            "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"};

    private DecorPainter() {
    }

    private static Paint paint() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        return p;
    }

    private static Bitmap bmp(int w, int h) {
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    }

    private static void fill(Canvas c, Paint p, int argb, float l, float t, float r, float b) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(argb);
        c.drawRect(l, t, r, b, p);
    }

    private static void text(Canvas c, Paint p, String s, float x, float y, float size, int argb, Paint.Align a) {
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(a);
        p.setTextSize(size);
        p.setColor(argb);
        c.drawText(s, x, y, p);
    }

    private static void line(Canvas c, Paint p, int argb, float w, float x0, float y0, float x1, float y1) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setColor(argb);
        c.drawLine(x0, y0, x1, y1, p);
    }

    private static void disc(Canvas c, Paint p, int argb, float x, float y, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(argb);
        c.drawCircle(x, y, r, p);
    }

    /** Piso de tábuas de madeira (repetível, 1 m = 1 repetição). */
    static Bitmap floor() {
        final int n = 256;
        Bitmap b = bmp(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        int[] tones = {0xFFB58B5E, 0xFFAA8054, 0xFFBE946A, 0xFFA77A4E, 0xFFB38A5C};
        int plank = n / 4;
        for (int i = 0; i < 4; i++) {
            int offset = (i * 97) % n;
            for (int j = 0; j < 2; j++) {
                float x0 = (offset + j * n / 2f) % n;
                int tone = tones[(i * 2 + j) % tones.length];
                fill(c, p, tone, 0, i * plank, n, (i + 1) * plank - 2);
                // veios
                for (int k = 0; k < 4; k++) {
                    line(c, p, 0x22000000, 1, 0, i * plank + 6 + k * 13, n, i * plank + 8 + k * 13 + (k % 2 == 0 ? 2 : -2));
                }
                line(c, p, 0x55302010, 2, x0, i * plank, x0, (i + 1) * plank);
            }
            fill(c, p, 0x66302010, 0, (i + 1) * plank - 2, n, (i + 1) * plank);
        }
        return b;
    }

    /** Forro de placas 60 x 60 cm (repetível: uma repetição = 1,2 m, 2 x 2 placas). */
    static Bitmap ceiling() {
        final int n = 256;
        Bitmap b = bmp(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFF1F1EC, 0, 0, n, n);
        for (int i = 0; i < 40; i++) {   // furinhos acústicos
            float x = (i * 53) % n, y = (i * 91) % n;
            disc(c, p, 0x18000000, x, y, 1.6f);
        }
        line(c, p, 0xFFB9BCB5, 4, 0, 0, n, 0);
        line(c, p, 0xFFB9BCB5, 4, 0, 0, 0, n);
        line(c, p, 0xFFB9BCB5, 4, 0, n / 2f, n, n / 2f);
        line(c, p, 0xFFB9BCB5, 4, n / 2f, 0, n / 2f, n);
        return b;
    }

    /** Halo suave da lâmpada (anéis concêntricos translúcidos). */
    static Bitmap glow() {
        final int n = 128;
        Bitmap b = bmp(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        for (int i = 32; i >= 1; i--) {
            float f = i / 32f;
            int a = (int) (255 * (1 - f) * (1 - f) * 0.55f);
            disc(c, p, (a << 24) | 0xFFE9B0, n / 2f, n / 2f, f * n / 2f);
        }
        return b;
    }

    /** Pôster: posição dos eletrodos precordiais (silhueta do tórax com V1-V6). */
    static Bitmap leadsPoster() {
        Bitmap b = bmp(512, 768);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFFDFBF5, 0, 0, 512, 768);
        fill(c, p, 0xFF0D47A1, 0, 0, 512, 96);
        text(c, p, "POSIÇÃO DOS ELETRODOS", 256, 60, 38, 0xFFFFFFFF, Paint.Align.CENTER);
        // tórax
        Path t = new Path();
        t.moveTo(120, 190);
        t.lineTo(392, 190);
        t.lineTo(430, 330);
        t.lineTo(410, 620);
        t.lineTo(102, 620);
        t.lineTo(82, 330);
        t.lineTo(120, 190);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFF1C9AE);
        c.drawPath(t, p);
        line(c, p, 0xFFB98363, 4, 256, 200, 256, 610);   // esterno
        for (int i = 0; i < 5; i++) {                      // costelas
            float y = 250 + i * 55;
            line(c, p, 0x55B98363, 3, 130, y, 382, y);
        }
        // pontos (esquerda do paciente = direita da imagem)
        float[][] pts = {{236, 340}, {276, 340}, {316, 388}, {336, 408}, {378, 408}, {412, 408}};
        Lead[] ls = {Lead.V1, Lead.V2, Lead.V3, Lead.V4, Lead.V5, Lead.V6};
        line(c, p, 0x33000000, 2, 236, 340, 276, 340);
        for (int i = 0; i < 6; i++) {
            disc(c, p, 0xFF000000 | ls[i].rgb, pts[i][0], pts[i][1], 17);
            text(c, p, ls[i].shortName, pts[i][0], pts[i][1] + 7, 18, 0xFFFFFFFF, Paint.Align.CENTER);
        }
        text(c, p, "D", 60, 200, 28, 0xFF37474F, Paint.Align.CENTER);
        text(c, p, "E", 452, 200, 28, 0xFF37474F, Paint.Align.CENTER);
        text(c, p, "V1  4º EIC, borda esternal direita", 40, 668, 21, 0xFF263238, Paint.Align.LEFT);
        text(c, p, "V2  4º EIC, borda esternal esquerda", 40, 696, 21, 0xFF263238, Paint.Align.LEFT);
        text(c, p, "V4  5º EIC, linha hemiclavicular", 40, 724, 21, 0xFF263238, Paint.Align.LEFT);
        text(c, p, "V5-V6  mesmo nível de V4", 40, 752, 21, 0xFF263238, Paint.Align.LEFT);
        return b;
    }

    /** Pôster: anatomia do coração. */
    static Bitmap heartPoster() {
        Bitmap b = bmp(512, 768);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFFAF3E7, 0, 0, 512, 768);
        text(c, p, "O CORAÇÃO", 256, 90, 52, 0xFF8E0000, Paint.Align.CENTER);
        line(c, p, 0xFF8E0000, 4, 80, 112, 432, 112);
        // aorta e vasos
        disc(c, p, 0xFFD32F2F, 270, 210, 46);
        disc(c, p, 0xFF1565C0, 190, 230, 36);
        fill(c, p, 0xFF1565C0, 160, 130, 210, 260);
        fill(c, p, 0xFFD32F2F, 256, 140, 300, 240);
        // câmaras
        Path h = new Path();
        h.moveTo(256, 640);
        h.lineTo(110, 420);
        h.lineTo(130, 280);
        h.lineTo(260, 250);
        h.lineTo(400, 300);
        h.lineTo(410, 430);
        h.lineTo(256, 640);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFE57373);
        c.drawPath(h, p);
        line(c, p, 0xFFB71C1C, 6, 256, 270, 256, 620);
        line(c, p, 0xFFB71C1C, 6, 130, 400, 400, 400);
        text(c, p, "AD", 190, 345, 34, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, p, "AE", 330, 345, 34, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, p, "VD", 195, 505, 38, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, p, "VE", 325, 505, 38, 0xFFFFFFFF, Paint.Align.CENTER);
        text(c, p, "Sistema de condução: nó SA → nó AV → feixe de His", 256, 700, 20, 0xFF4E342E, Paint.Align.CENTER);
        text(c, p, "→ fibras de Purkinje", 256, 728, 20, 0xFF4E342E, Paint.Align.CENTER);
        return b;
    }

    /** Fita de ECG normal sobre papel milimetrado. */
    static Bitmap ecgStrip() {
        final int w = 1024, h = 256;
        Bitmap b = bmp(w, h);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFFFE8EC, 0, 0, w, h);
        for (int x = 0; x < w; x += 8) {
            line(c, p, x % 40 == 0 ? 0xFFF48FB1 : 0xFFF8BBD0, x % 40 == 0 ? 2 : 1, x, 0, x, h);
        }
        for (int y = 0; y < h; y += 8) {
            line(c, p, y % 40 == 0 ? 0xFFF48FB1 : 0xFFF8BBD0, y % 40 == 0 ? 2 : 1, 0, y, w, y);
        }
        float px = 0, py = h / 2f;
        for (int x = 1; x < w; x++) {
            float y = h / 2f - (float) EcgSignal.sample(EcgSignal.Kind.NORMAL, x / 230.0) * 80f;
            line(c, p, 0xFF212121, 3, px, py, x, y);
            px = x;
            py = y;
        }
        text(c, p, "II", 14, 34, 28, 0xFF212121, Paint.Align.LEFT);
        return b;
    }

    /** Relógio de parede com a hora atual. */
    static Bitmap clock() {
        final int n = 256;
        Bitmap b = bmp(n, n);
        Canvas c = new Canvas(b);
        Paint p = paint();
        float cx = n / 2f, cy = n / 2f;
        disc(c, p, 0xFF37474F, cx, cy, 126);
        disc(c, p, 0xFFFAFAFA, cx, cy, 114);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            float s = (float) Math.sin(a), co = (float) Math.cos(a);
            line(c, p, 0xFF263238, i % 3 == 0 ? 7 : 3, cx + s * 92, cy - co * 92, cx + s * 106, cy - co * 106);
        }
        Calendar now = Calendar.getInstance();
        int hh = now.get(Calendar.HOUR), mm = now.get(Calendar.MINUTE), ss = now.get(Calendar.SECOND);
        double ah = Math.toRadians((hh + mm / 60.0) * 30), am = Math.toRadians((mm + ss / 60.0) * 6), as = Math.toRadians(ss * 6);
        line(c, p, 0xFF212121, 9, cx, cy, cx + (float) Math.sin(ah) * 56, cy - (float) Math.cos(ah) * 56);
        line(c, p, 0xFF212121, 6, cx, cy, cx + (float) Math.sin(am) * 84, cy - (float) Math.cos(am) * 84);
        line(c, p, 0xFFD32F2F, 3, cx - (float) Math.sin(as) * 18, cy + (float) Math.cos(as) * 18,
                cx + (float) Math.sin(as) * 96, cy - (float) Math.cos(as) * 96);
        disc(c, p, 0xFFD32F2F, cx, cy, 8);
        return b;
    }

    /** Diploma emoldurado. */
    static Bitmap diploma() {
        Bitmap b = bmp(512, 384);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFFFF8E1, 0, 0, 512, 384);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(8);
        p.setColor(0xFFB8860B);
        c.drawRect(14, 14, 498, 370, p);
        p.setStrokeWidth(2);
        c.drawRect(28, 28, 484, 356, p);
        text(c, p, "CERTIFICADO", 256, 110, 50, 0xFF5D4037, Paint.Align.CENTER);
        text(c, p, "de Competência em Eletrocardiografia", 256, 150, 24, 0xFF5D4037, Paint.Align.CENTER);
        line(c, p, 0xFFB8860B, 2, 100, 178, 412, 178);
        text(c, p, "Posicionamento correto dos 10 eletrodos", 256, 224, 22, 0xFF6D4C41, Paint.Align.CENTER);
        disc(c, p, 0xFFC62828, 256, 292, 32);
        disc(c, p, 0xFFEF5350, 256, 292, 22);
        line(c, p, 0xFF5D4037, 2, 90, 330, 200, 330);
        line(c, p, 0xFF5D4037, 2, 312, 330, 422, 330);
        return b;
    }

    /** Quadro com uma paisagem. */
    static Bitmap landscape() {
        Bitmap b = bmp(512, 384);
        Canvas c = new Canvas(b);
        Paint p = paint();
        for (int i = 0; i < 12; i++) {   // céu em faixas
            fill(c, p, 0xFF000000 | ((0x7F + i * 6) << 16) | ((0xB8 + i * 3) << 8) | 0xE8, 0, i * 20, 512, i * 20 + 21);
        }
        disc(c, p, 0xFFFFF59D, 380, 90, 38);
        Path m = new Path();
        m.moveTo(0, 300);
        m.lineTo(120, 150);
        m.lineTo(220, 260);
        m.lineTo(320, 130);
        m.lineTo(512, 300);
        m.lineTo(512, 384);
        m.lineTo(0, 384);
        m.lineTo(0, 300);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF5C7A6B);
        c.drawPath(m, p);
        fill(c, p, 0xFF3E7C45, 0, 300, 512, 384);
        fill(c, p, 0xFF2D5E34, 0, 340, 512, 384);
        return b;
    }

    /** Calendário do mês atual. */
    static Bitmap calendar() {
        Bitmap b = bmp(384, 512);
        Canvas c = new Canvas(b);
        Paint p = paint();
        Calendar now = Calendar.getInstance();
        fill(c, p, 0xFFFFFFFF, 0, 0, 384, 512);
        fill(c, p, 0xFFC62828, 0, 0, 384, 110);
        text(c, p, MONTHS[now.get(Calendar.MONTH)], 192, 70, 44, 0xFFFFFFFF, Paint.Align.CENTER);
        String[] dow = {"D", "S", "T", "Q", "Q", "S", "S"};
        for (int i = 0; i < 7; i++) {
            text(c, p, dow[i], 32 + i * 53, 150, 22, 0xFF616161, Paint.Align.CENTER);
        }
        Calendar first = (Calendar) now.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int start = first.get(Calendar.DAY_OF_WEEK) - 1;
        int days = now.getActualMaximum(Calendar.DAY_OF_MONTH);
        int today = now.get(Calendar.DAY_OF_MONTH);
        for (int d = 1; d <= days; d++) {
            int idx = start + d - 1;
            float x = 32 + (idx % 7) * 53, y = 200 + (idx / 7) * 58;
            if (d == today) {
                disc(c, p, 0xFFC62828, x, y - 8, 22);
            }
            text(c, p, String.valueOf(d), x, y, 24, d == today ? 0xFFFFFFFF : 0xFF212121, Paint.Align.CENTER);
        }
        return b;
    }

    /** Tabela de acuidade visual. */
    static Bitmap eyeChart() {
        Bitmap b = bmp(384, 640);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFFFFFFF, 0, 0, 384, 640);
        String[] rows = {"E", "F P", "T O Z", "L P E D", "P E C F D", "E D F C Z P", "F E L O P Z D"};
        float[] sizes = {190, 140, 104, 78, 58, 44, 34};
        float y = 20;
        for (int i = 0; i < rows.length; i++) {
            y += sizes[i] * 0.95f;
            text(c, p, rows[i], 192, y, sizes[i], 0xFF111111, Paint.Align.CENTER);
            y += sizes[i] * 0.18f;
        }
        return b;
    }

    /** Mural de cortiça com avisos. */
    static Bitmap bulletin() {
        Bitmap b = bmp(768, 512);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFC19A6B, 0, 0, 768, 512);
        for (int i = 0; i < 160; i++) {
            disc(c, p, 0x22604020, (i * 137) % 768, (i * 71) % 512, 2.5f);
        }
        int[] colors = {0xFFFFF59D, 0xFFB3E5FC, 0xFFF8BBD0, 0xFFC8E6C9, 0xFFFFE0B2, 0xFFFFFFFF};
        String[] titles = {"ESCALA", "LAVE AS MÃOS", "REUNIÃO 14h", "PLANTÃO", "LIMPEZA", "RAMAIS"};
        for (int i = 0; i < 6; i++) {
            float x = 40 + (i % 3) * 240, y = 40 + (i / 3) * 230;
            fill(c, p, 0x33000000, x + 6, y + 6, x + 206, y + 196);
            fill(c, p, colors[i], x, y, x + 200, y + 190);
            disc(c, p, 0xFFD32F2F, x + 100, y + 14, 8);
            text(c, p, titles[i], x + 100, y + 56, 24, 0xFF37474F, Paint.Align.CENTER);
            for (int k = 0; k < 4; k++) {
                line(c, p, 0x55455A64, 3, x + 22, y + 92 + k * 26, x + 178 - (k % 2) * 30, y + 92 + k * 26);
            }
        }
        return b;
    }

    /** Cartaz "Lave as mãos". */
    static Bitmap handwash() {
        Bitmap b = bmp(384, 512);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFFE3F2FD, 0, 0, 384, 512);
        fill(c, p, 0xFF1565C0, 0, 0, 384, 120);
        text(c, p, "LAVE AS MÃOS", 192, 76, 40, 0xFFFFFFFF, Paint.Align.CENTER);
        disc(c, p, 0xFF64B5F6, 192, 250, 80);
        disc(c, p, 0xFFE3F2FD, 192, 270, 50);
        fill(c, p, 0xFF64B5F6, 160, 120, 224, 190);
        text(c, p, "20 segundos", 192, 400, 36, 0xFF0D47A1, Paint.Align.CENTER);
        text(c, p, "antes e depois de", 192, 440, 24, 0xFF37474F, Paint.Align.CENTER);
        text(c, p, "cada paciente", 192, 470, 24, 0xFF37474F, Paint.Align.CENTER);
        return b;
    }

    /** Vista pela janela: céu, nuvens, prédios e árvores ao longe. */
    static Bitmap windowView() {
        Bitmap b = bmp(512, 384);
        Canvas c = new Canvas(b);
        Paint p = paint();
        for (int i = 0; i < 16; i++) {
            fill(c, p, 0xFF000000 | ((0x4F + i * 9) << 16) | ((0xA8 + i * 4) << 8) | 0xF0, 0, i * 24, 512, i * 24 + 25);
        }
        disc(c, p, 0xCCFFFFFF, 120, 80, 30);
        disc(c, p, 0xCCFFFFFF, 160, 90, 38);
        disc(c, p, 0xCCFFFFFF, 205, 82, 28);
        disc(c, p, 0xCCFFFFFF, 380, 60, 24);
        disc(c, p, 0xCCFFFFFF, 410, 68, 30);
        int[] bh = {120, 190, 150, 230, 110, 170};
        for (int i = 0; i < bh.length; i++) {
            float x = 10 + i * 84;
            fill(c, p, 0xFF90A4AE, x, 300 - bh[i], x + 70, 300);
            for (int r = 0; r < bh[i] / 26; r++) {
                for (int q = 0; q < 3; q++) {
                    fill(c, p, 0xFFCFD8DC, x + 8 + q * 20, 300 - bh[i] + 10 + r * 26, x + 20 + q * 20, 300 - bh[i] + 24 + r * 26);
                }
            }
        }
        fill(c, p, 0xFF4E8F4A, 0, 300, 512, 384);
        for (int i = 0; i < 6; i++) {
            disc(c, p, 0xFF2E6B33, 40 + i * 90, 296, 34);
            fill(c, p, 0xFF5D4037, 36 + i * 90, 296, 44 + i * 90, 340);
        }
        return b;
    }

    /** Tela de monitor de mesa (protetor de tela com um traço de ECG). */
    static Bitmap monitor() {
        Bitmap b = bmp(512, 288);
        Canvas c = new Canvas(b);
        Paint p = paint();
        fill(c, p, 0xFF0D1B2A, 0, 0, 512, 288);
        fill(c, p, 0xFF1B3A57, 0, 0, 512, 28);
        text(c, p, "Prontuário", 12, 21, 18, 0xFFFFFFFF, Paint.Align.LEFT);
        for (int i = 0; i < 6; i++) {
            fill(c, p, 0xFF22405F, 24, 50 + i * 32, 200, 74 + i * 32);
        }
        float px = 230, py = 160;
        for (int x = 231; x < 500; x++) {
            float y = 160 - (float) EcgSignal.sample(EcgSignal.Kind.NORMAL, (x - 230) / 120.0) * 60f;
            line(c, p, 0xFF39FF14, 2, px, py, x, y);
            px = x;
            py = y;
        }
        return b;
    }
}
