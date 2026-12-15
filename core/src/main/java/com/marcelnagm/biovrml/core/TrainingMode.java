package com.marcelnagm.biovrml.core;

public enum TrainingMode {
    /** Mostra os alvos no corpo e o resultado ao vivo. */
    GUIADO("Guiado"),
    /** Resultado ao vivo (verde/vermelho) como no BioVRML3d original, sem mostrar os alvos. */
    TREINO("Treino"),
    /** Sem retorno até tocar em "Verificar". */
    PROVA("Prova");

    public final String label;

    TrainingMode(String label) {
        this.label = label;
    }

    public TrainingMode next() {
        TrainingMode[] v = values();
        return v[(ordinal() + 1) % v.length];
    }
}
