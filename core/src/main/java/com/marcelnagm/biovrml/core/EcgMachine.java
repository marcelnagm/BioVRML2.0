package com.marcelnagm.biovrml.core;

/**
 * Aparelho de ECG num carrinho na cabeceira, perpendicular à maca (largo em x, estreito em z) e com a tela voltada
 * para o paciente/pés (+z). Guarda a geometria e o estado liga/desliga; o sinal vem de
 * {@link TrainingController#ecgSignal()}.
 */
public final class EcgMachine {
    /** Centro do carrinho no plano do piso: acima da cabeça do paciente, junto à maca (que começa em z = -0,45). */
    public static final double CX = 0.0, CZ = -0.62;
    /** Altura do corpo do aparelho (y relativo ao topo da maca). */
    public static final double UNIT_Y0 = 0.02, UNIT_Y1 = 0.40;
    /** Corpo do aparelho: meia-largura (x) e meia-profundidade (z). */
    public static final double UNIT_HALF_X = 0.36, UNIT_HALF_Z = 0.12;
    /** Face da tela, voltada para +z. */
    public static final double FRONT_Z = CZ + UNIT_HALF_Z;
    public static final double SCREEN_W = 0.62, SCREEN_H = 0.24, SCREEN_CY = 0.25;
    /** Botão liga/desliga (à esquerda de quem olha a tela, ou seja, em -x) e raio de pontaria. */
    public static final double BUTTON_Y = 0.07, BUTTON_DX = -0.26, BUTTON_RADIUS = 0.03;
    public static final double BUTTON_PICK_RADIUS = 0.07;
    /** Pegada para colisão (m). */
    private static final double FOOT_HALF_X = 0.40, FOOT_HALF_Z = 0.20;

    private boolean on;

    public boolean isOn() {
        return on;
    }

    public void toggle() {
        on = !on;
    }

    public static Vec3 buttonCenter() {
        return new Vec3(CX + BUTTON_DX, BUTTON_Y, FRONT_Z + 0.012);
    }

    public static Vec3 screenCenter() {
        return new Vec3(CX, SCREEN_CY, FRONT_Z + 0.004);
    }

    /** (x, z) está na pegada do carrinho, com folga? */
    public static boolean blocks(double x, double z, double margin) {
        return Math.abs(x - CX) < FOOT_HALF_X + margin && Math.abs(z - CZ) < FOOT_HALF_Z + margin;
    }
}
