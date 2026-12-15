package com.marcelnagm.biovrml.core;

/**
 * Os 10 eletrodos do ECG de 12 derivações, na mesma ordem do BioVRML3d original:
 * Punho Esquerdo, Punho Direito, Tornozelo Esquerdo, Tornozelo Direito, V1..V6.
 * Cores no padrão IEC 60601 (usado no Brasil).
 */
public enum Lead {
    LA("PE", "LA", "Punho Esquerdo", false, 0xFFD600),
    RA("PD", "RA", "Punho Direito", false, 0xE53935),
    LL("TE", "LL", "Tornozelo Esquerdo", false, 0x43A047),
    RL("TD", "RL", "Tornozelo Direito", false, 0x212121),
    V1("V1", "V1", "V1", true, 0xE53935),
    V2("V2", "V2", "V2", true, 0xFFD600),
    V3("V3", "V3", "V3", true, 0x43A047),
    V4("V4", "V4", "V4", true, 0x795548),
    V5("V5", "V5", "V5", true, 0x212121),
    V6("V6", "V6", "V6", true, 0x8E24AA);

    /** Sigla em português (PE, PD, TE, TD, V1..V6). */
    public final String shortName;
    /** Sigla internacional (LA, RA, LL, RL, V1..V6). */
    public final String code;
    public final String displayName;
    public final boolean precordial;
    /** Cor do eletrodo, 0xRRGGBB. */
    public final int rgb;

    Lead(String shortName, String code, String displayName, boolean precordial, int rgb) {
        this.shortName = shortName;
        this.code = code;
        this.displayName = displayName;
        this.precordial = precordial;
        this.rgb = rgb;
    }

    /** Nome com a sigla internacional quando difere, ex.: "Punho Esquerdo (LA)". */
    public String fullLabel() {
        return precordial ? displayName : displayName + " (" + code + ")";
    }
}
