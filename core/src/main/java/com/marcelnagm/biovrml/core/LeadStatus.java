package com.marcelnagm.biovrml.core;

/** Resultado da verificação de um eletrodo. */
public final class LeadStatus {
    public enum State {
        NOT_PLACED,
        CORRECT,
        /** Fora do local correto. */
        INCORRECT,
        /** Está no local de outro eletrodo. */
        SWAPPED
    }

    public final Lead lead;
    public final State state;
    /** Distância (m) até o alvo do próprio eletrodo; NaN se não colocado. */
    public final double distance;
    /** Para SWAPPED: de qual eletrodo é esse local. */
    public final Lead swappedWith;
    /** Orientação de correção em português; vazio se correto ou não colocado. */
    public final String hint;

    public LeadStatus(Lead lead, State state, double distance, Lead swappedWith, String hint) {
        this.lead = lead;
        this.state = state;
        this.distance = distance;
        this.swappedWith = swappedWith;
        this.hint = hint;
    }
}
