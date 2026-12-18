package com.marcelnagm.biovrml.core;

/** Modelos de paciente disponíveis (arquivos em /models/ e textura em assets do app). */
public enum PatientKind {
    MALE("patient", "Homem"),
    FEMALE("patient_f", "Mulher");

    /** Nome-base dos recursos: models/&lt;base&gt;.obj, .properties e a textura &lt;base&gt;.jpg. */
    public final String base;
    public final String label;

    PatientKind(String base, String label) {
        this.base = base;
        this.label = label;
    }

    public PatientKind next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
