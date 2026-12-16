package com.marcelnagm.biovrml.core;

/**
 * A sala: limites, piso e o que bloqueia a caminhada (paredes e a maca).
 * Coordenadas da cena: topo da maca em y = 0; piso em {@link #FLOOR_Y}.
 */
public final class Room {
    public static final double FLOOR_Y = -0.85;
    public static final double CEILING_Y = 2.15;
    /** Altura dos olhos de uma pessoa em pé (1,60 m do piso), relativa ao topo da maca. */
    public static final double EYE_Y = 0.75;

    public static final double MIN_X = -3.0, MAX_X = 3.0;
    public static final double MIN_Z = -3.0, MAX_Z = 4.5;

    /** Distância mínima das paredes. */
    public static final double WALL_MARGIN = 0.30;
    /** Folga entre o examinador e a borda da maca. */
    public static final double BODY_RADIUS = 0.28;

    // Maca: retângulo no plano xz.
    public static final double TABLE_HALF_WIDTH = 0.40;
    public static final double TABLE_Z0 = -0.45, TABLE_Z1 = 1.55;

    /** Maior distância de teleporte pelo olhar (m). */
    public static final double MAX_TELEPORT = 8.0;

    private Room() {
    }

    /** Pode-se ficar de pé em (x, z)? */
    public static boolean isWalkable(double x, double z) {
        if (x < MIN_X + WALL_MARGIN || x > MAX_X - WALL_MARGIN || z < MIN_Z + WALL_MARGIN || z > MAX_Z - WALL_MARGIN) {
            return false;
        }
        boolean nearTable = Math.abs(x) < TABLE_HALF_WIDTH + BODY_RADIUS
                && z > TABLE_Z0 - BODY_RADIUS && z < TABLE_Z1 + BODY_RADIUS;
        return !nearTable;
    }

    /**
     * Anda (dx, dz) a partir de "from" deslizando em paredes e na maca: se o passo inteiro é bloqueado,
     * tenta só o eixo x e depois só o eixo z. Mantém y.
     */
    public static Vec3 slide(Vec3 from, double dx, double dz) {
        double x = from.x + dx, z = from.z + dz;
        if (isWalkable(x, z)) {
            return new Vec3(x, from.y, z);
        }
        if (isWalkable(from.x + dx, from.z)) {
            return new Vec3(from.x + dx, from.y, from.z);
        }
        if (isWalkable(from.x, from.z + dz)) {
            return new Vec3(from.x, from.y, from.z + dz);
        }
        return from;
    }

    /** O raio atravessa o topo da maca (e portanto a maca esconde o que está atrás/abaixo)? */
    public static boolean hitsTable(Ray ray) {
        if (ray.dir.y >= -1e-6 || ray.origin.y <= 0) {
            return false;
        }
        double t = -ray.origin.y / ray.dir.y;
        Vec3 p = ray.at(t);
        return Math.abs(p.x) <= TABLE_HALF_WIDTH && p.z >= TABLE_Z0 && p.z <= TABLE_Z1;
    }

    /**
     * Ponto do piso (livre para ficar de pé) atingido pelo olhar, ou null se o olhar não desce até o piso,
     * é bloqueado pela maca, cai fora da sala ou está longe demais.
     */
    public static Vec3 floorTarget(Ray ray) {
        if (ray.dir.y > -0.02) {
            return null;
        }
        double t = (FLOOR_Y - ray.origin.y) / ray.dir.y;
        if (t <= 0 || t > MAX_TELEPORT || hitsTable(ray)) {
            return null;
        }
        Vec3 p = ray.at(t);
        return isWalkable(p.x, p.z) ? p : null;
    }
}
