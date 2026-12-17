package com.marcelnagm.biovrml.core;

/**
 * Sinal exibido na tela do aparelho de ECG (derivação II simulada). Funções puras e periódicas no tempo, para o
 * app animar a varredura da tela. Amplitudes em unidades de "R = 1".
 */
public final class EcgSignal {
    public enum Kind {
        /** Aparelho desligado: tela apagada. */
        OFF("ECG desligado"),
        /** Prova ainda não verificada: não mostra o sinal (não revela se há erro). */
        WAITING("Prova: toque em Verificar para ver o sinal"),
        /** Falta eletrodo: linha quase reta ("eletrodo solto"). */
        LEADS_OFF("ELETRODO SOLTO"),
        /** Punhos LA/RA trocados: complexos invertidos. */
        REVERSED("ELETRODOS DOS BRAÇOS INVERTIDOS"),
        /** Algum eletrodo mal posicionado: ritmo e complexos distorcidos com artefato. */
        ARTIFACT("SINAL ANORMAL - ELETRODO MAL POSICIONADO"),
        /** Tudo correto: traçado normal. */
        NORMAL("SINAL NORMAL");

        public final String label;

        Kind(String label) {
            this.label = label;
        }

        /** O sinal é desenhado? (falso para tela apagada ou em espera). */
        public boolean hasTrace() {
            return this != OFF && this != WAITING;
        }
    }

    /** Intervalo RR do ritmo normal (75 bpm) e período do ciclo do sinal anormal (4 batimentos irregulares). */
    public static final double NORMAL_RR = 0.80;
    public static final double ARTIFACT_CYCLE = 3.0;
    public static final int NORMAL_BPM = 75;

    private static final double[] ART_RR = {0.80, 0.50, 1.05, 0.65};
    private static final double[] ART_R = {0.70, 1.15, 0.45, 0.90};

    private EcgSignal() {
    }

    /** Amplitude do sinal no instante t (s). Periódico: NORMAL/REVERSED com 0,8 s; ARTIFACT com 3,0 s. */
    public static double sample(Kind kind, double t) {
        switch (kind) {
            case NORMAL:
                return normalBeat(mod(t, NORMAL_RR));
            case REVERSED:
                return -normalBeat(mod(t, NORMAL_RR));
            case ARTIFACT:
                return artifact(t);
            case LEADS_OFF:
                return 0.02 * noise((long) Math.floor(mod(t, 4.0) * 250));
            default:
                return 0;
        }
    }

    /** Um batimento normal: P, QRS e T. s = segundos desde o início do batimento. */
    static double normalBeat(double s) {
        return 0.12 * gauss(s, 0.14, 0.025)
                - 0.10 * gauss(s, 0.255, 0.009)
                + 1.00 * gauss(s, 0.285, 0.011)
                - 0.22 * gauss(s, 0.315, 0.010)
                + 0.30 * gauss(s, 0.500, 0.045);
    }

    private static double artifact(double t) {
        double tc = mod(t, ARTIFACT_CYCLE);
        double start = 0;
        int k = 0;
        while (k < ART_RR.length - 1 && tc >= start + ART_RR[k]) {
            start += ART_RR[k];
            k++;
        }
        double s = tc - start;
        // Complexo largo e irregular, sem onda P em alguns batimentos, mais deriva da linha de base e ruído.
        double qrs = ART_R[k] * (gauss(s, 0.27, 0.030) - 0.45 * gauss(s, 0.34, 0.035) + 0.25 * gauss(s, 0.22, 0.012));
        double p = (k % 2 == 0) ? 0.10 * gauss(s, 0.12, 0.030) : 0;
        double tw = -0.18 * gauss(s, 0.50, 0.060);
        double wander = 0.22 * Math.sin(2 * Math.PI * 0.5 * tc) + 0.10 * Math.sin(2 * Math.PI * 1.3 * tc);
        double hum = 0.12 * noise((long) Math.floor(tc * 200));
        return qrs + p + tw + wander + hum;
    }

    private static double gauss(double x, double mu, double sigma) {
        double z = (x - mu) / sigma;
        return Math.exp(-0.5 * z * z);
    }

    private static double mod(double t, double period) {
        double r = t % period;
        return r < 0 ? r + period : r;
    }

    /** Ruído determinístico em [-1, 1]. */
    private static double noise(long n) {
        long h = n * 0x9E3779B97F4A7C15L;
        h ^= (h >>> 29);
        h *= 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 32);
        return ((h & 0xFFFFFF) / (double) 0xFFFFFF) * 2 - 1;
    }
}
