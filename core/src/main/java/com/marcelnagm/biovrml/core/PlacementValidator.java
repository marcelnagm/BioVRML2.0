package com.marcelnagm.biovrml.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Regra de correção. Um eletrodo está CORRETO quando:
 *  1. está a até "tolerância" metros do SEU alvo; e
 *  2. o seu alvo é o mais próximo entre os 10 (evita aceitar V3 colocado mais perto do local de V2).
 * Diferente do original (que só pintava de verde o local ocupado), aqui cada eletrodo tem identidade.
 */
public final class PlacementValidator {
    private static final Locale PT = Locale.forLanguageTag("pt-BR");

    private PlacementValidator() {
    }

    public static List<LeadStatus> evaluate(BodyModel body, Difficulty difficulty, Map<Lead, Placement> placed) {
        List<LeadStatus> out = new ArrayList<>();
        for (Lead lead : Lead.values()) {
            out.add(evaluateOne(body, difficulty, lead, placed.get(lead)));
        }
        return out;
    }

    static LeadStatus evaluateOne(BodyModel body, Difficulty difficulty, Lead lead, Placement pl) {
        if (pl == null) {
            return new LeadStatus(lead, LeadStatus.State.NOT_PLACED, Double.NaN, null, "");
        }
        Vec3 pos = pl.position;
        Vec3 target = body.target(lead);
        double d = pos.distance(target);
        double tol = body.tolerance(lead) * difficulty.toleranceFactor;

        Lead nearest = null;
        double nearestD = Double.MAX_VALUE;
        for (Lead other : Lead.values()) {
            if (other == lead) {
                continue;
            }
            double od = pos.distance(body.target(other));
            if (od < nearestD) {
                nearestD = od;
                nearest = other;
            }
        }

        if (d <= tol && d <= nearestD) {
            return new LeadStatus(lead, LeadStatus.State.CORRECT, d, null, "");
        }
        if (nearest != null && nearestD <= body.tolerance(nearest) * difficulty.toleranceFactor) {
            return new LeadStatus(lead, LeadStatus.State.SWAPPED, d, nearest,
                    "Este é o local de " + nearest.displayName + ". " + hint(pos, target));
        }
        return new LeadStatus(lead, LeadStatus.State.INCORRECT, d, null, hint(pos, target));
    }

    /** Direção de correção em termos anatômicos (cabeça/pés, direita/esquerda do paciente). */
    static String hint(Vec3 pos, Vec3 target) {
        // + = eletrodo muito para a esquerda do paciente (o sentido de x depende do espelhamento do modelo)
        double dx = (pos.x - target.x) * BodyModel.patientLeftSign();
        double dz = pos.z - target.z;   // + = eletrodo muito em direção aos pés
        final double min = 0.008;
        List<String> parts = new ArrayList<>();
        if (Math.abs(dz) >= min) {
            parts.add(String.format(PT, "%.0f cm para %s", Math.abs(dz) * 100, dz > 0 ? "a cabeça" : "os pés"));
        }
        if (Math.abs(dx) >= min) {
            parts.add(String.format(PT, "%.0f cm para a %s do paciente", Math.abs(dx) * 100,
                    dx > 0 ? "direita" : "esquerda"));
        }
        if (parts.isEmpty()) {
            return "Ajuste fino: aproxime-se do ponto de referência.";
        }
        return "Mova cerca de " + String.join(" e ", parts) + ".";
    }
}
