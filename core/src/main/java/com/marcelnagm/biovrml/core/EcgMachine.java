package com.marcelnagm.biovrml.core;

/**
 * Aparelho de ECG num carrinho ao lado da cabeça do paciente (lado direito do paciente, -x). Guarda a geometria e o
 * estado liga/desliga; o sinal exibido vem de {@link TrainingController#ecgSignal()}.
 */
public final class EcgMachine {
    /** Centro do carrinho no plano do piso. */
    public static final double CX = -1.00, CZ = -0.60;
    /** Topo do pedestal / base e altura do corpo do aparelho (y relativo ao topo da maca). */
    public static final double UNIT_Y0 = 0.05, UNIT_Y1 = 0.57;
    /** Corpo do aparelho: meia-profundidade (x) e meia-largura (z). */
    public static final double UNIT_HALF_X = 0.15, UNIT_HALF_Z = 0.39;
    /** Face voltada para a maca (+x) e tela nela. */
    public static final double FRONT_X = CX + UNIT_HALF_X;
    public static final double SCREEN_W = 0.68, SCREEN_H = 0.34, SCREEN_CY = 0.36;
    /** Botão liga/desliga e raio de pontaria. */
    public static final double BUTTON_Y = 0.12, BUTTON_DZ = 0.28, BUTTON_RADIUS = 0.04;
    public static final double BUTTON_PICK_RADIUS = 0.07;
    /** Pegada para colisão (m). */
    private static final double FOOT_HALF_X = 0.32, FOOT_HALF_Z = 0.40;

    private boolean on;

    public boolean isOn() {
        return on;
    }

    public void toggle() {
        on = !on;
    }

    public static Vec3 buttonCenter() {
        return new Vec3(FRONT_X + 0.012, BUTTON_Y, CZ + BUTTON_DZ);
    }

    public static Vec3 screenCenter() {
        return new Vec3(FRONT_X + 0.004, SCREEN_CY, CZ);
    }

    /** (x, z) está na pegada do carrinho, com folga? */
    public static boolean blocks(double x, double z, double margin) {
        return Math.abs(x - CX) < FOOT_HALF_X + margin && Math.abs(z - CZ) < FOOT_HALF_Z + margin;
    }
}
