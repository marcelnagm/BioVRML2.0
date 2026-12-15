package com.marcelnagm.biovrml.core;

/** Multiplica a tolerância (raio de aceitação) de cada eletrodo. */
public enum Difficulty {
    FACIL("Fácil", 1.5),
    NORMAL("Normal", 1.0),
    DIFICIL("Difícil", 0.6);

    public final String label;
    public final double toleranceFactor;

    Difficulty(String label, double toleranceFactor) {
        this.label = label;
        this.toleranceFactor = toleranceFactor;
    }

    public Difficulty next() {
        Difficulty[] v = values();
        return v[(ordinal() + 1) % v.length];
    }
}
