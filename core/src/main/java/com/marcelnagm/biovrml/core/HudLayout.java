package com.marcelnagm.biovrml.core;

/** Layout normalizado (0..1, origem no canto superior esquerdo) do painel; compartilhado entre toque e desenho. */
public final class HudLayout {
    public static final double TITLE_BOTTOM = 0.11;

    public static final double ROW_LEFT = 0.03, ROW_RIGHT = 0.57, ROW_TOP = 0.13, ROW_H = 0.068;

    public static final double BTN_LEFT = 0.61, BTN_RIGHT = 0.97, BTN_TOP = 0.14, BTN_H = 0.115, BTN_STEP = 0.145;

    public static final double MSG_LEFT = 0.03, MSG_RIGHT = 0.97, MSG_TOP = 0.86, MSG_BOTTOM = 0.98;

    private HudLayout() {
    }

    /** {u0, v0, u1, v1} */
    public static double[] rowRect(int i) {
        double v0 = ROW_TOP + i * ROW_H;
        return new double[]{ROW_LEFT, v0, ROW_RIGHT, v0 + ROW_H - 0.006};
    }

    /** {u0, v0, u1, v1} */
    public static double[] buttonRect(HudButton b) {
        double v0 = BTN_TOP + b.ordinal() * BTN_STEP;
        return new double[]{BTN_LEFT, v0, BTN_RIGHT, v0 + BTN_H};
    }

    public static HudButton buttonAt(double u, double v) {
        for (HudButton b : HudButton.values()) {
            double[] r = buttonRect(b);
            if (u >= r[0] && u <= r[2] && v >= r[1] && v <= r[3]) {
                return b;
            }
        }
        return null;
    }
}
