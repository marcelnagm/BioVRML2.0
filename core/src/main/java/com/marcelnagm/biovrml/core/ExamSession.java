package com.marcelnagm.biovrml.core;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

/** Estado do exame: quais eletrodos estão na pele, nível, modo e resultado da verificação. */
public final class ExamSession {
    private final BodyModel body;
    private final EnumMap<Lead, Placement> placed = new EnumMap<>(Lead.class);
    private Difficulty difficulty = Difficulty.NORMAL;
    private TrainingMode mode = TrainingMode.TREINO;
    private boolean verified;
    private int version;
    private List<LeadStatus> cache;
    private int cacheVersion = -1;

    public ExamSession(BodyModel body) {
        this.body = body;
    }

    public BodyModel body() {
        return body;
    }

    public Difficulty difficulty() {
        return difficulty;
    }

    public TrainingMode mode() {
        return mode;
    }

    /** Muda a cada alteração; serve para saber quando redesenhar o painel. */
    public int version() {
        return version;
    }

    public boolean isVerified() {
        return verified;
    }

    public Placement placement(Lead lead) {
        return placed.get(lead);
    }

    public boolean isPlaced(Lead lead) {
        return placed.containsKey(lead);
    }

    public int placedCount() {
        return placed.size();
    }

    public void place(Lead lead, Vec3 position, Vec3 normal) {
        placed.put(lead, new Placement(position, normal));
        touch();
    }

    public void remove(Lead lead) {
        if (placed.remove(lead) != null) {
            touch();
        }
    }

    public void reset() {
        placed.clear();
        touch();
    }

    public void setDifficulty(Difficulty d) {
        difficulty = d;
        touch();
    }

    public void setMode(TrainingMode m) {
        mode = m;
        touch();
    }

    /** Modo Prova: libera o resultado. Qualquer alteração posterior o esconde de novo. */
    public void verify() {
        verified = true;
        version++;
    }

    private void touch() {
        verified = false;
        version++;
    }

    public List<LeadStatus> evaluate() {
        if (cache == null || cacheVersion != version) {
            cache = Collections.unmodifiableList(PlacementValidator.evaluate(body, difficulty, placed));
            cacheVersion = version;
        }
        return cache;
    }

    public LeadStatus status(Lead lead) {
        return evaluate().get(lead.ordinal());
    }

    public int correctCount() {
        int n = 0;
        for (LeadStatus s : evaluate()) {
            if (s.state == LeadStatus.State.CORRECT) {
                n++;
            }
        }
        return n;
    }

    /** Os 10 eletrodos colocados e corretos. */
    public boolean isComplete() {
        return correctCount() == Lead.values().length;
    }
}
