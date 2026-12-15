package com.marcelnagm.biovrml.core;

/** Painel retangular vertical no mundo, voltado para o usuário (o HUD). */
public final class Panel {
    public static final class Hit {
        /** Coordenadas no painel, 0..1, origem no canto superior esquerdo. */
        public final double u, v;
        public final double t;

        Hit(double u, double v, double t) {
            this.u = u;
            this.v = v;
            this.t = t;
        }
    }

    public final Vec3 center;
    /** Direção "direita" do ponto de vista do usuário. */
    public final Vec3 right;
    public final Vec3 up = Vec3.UP;
    /** Normal voltada para o usuário. */
    public final Vec3 normal;
    public final double width, height;

    public Panel(Vec3 center, Vec3 right, double width, double height) {
        this.center = center;
        this.right = right.normalized();
        this.normal = this.right.cross(Vec3.UP).normalized();
        this.width = width;
        this.height = height;
    }

    public Hit intersect(Ray ray) {
        double denom = ray.dir.dot(normal);
        if (Math.abs(denom) < 1e-9) {
            return null;
        }
        double t = center.sub(ray.origin).dot(normal) / denom;
        if (t <= 0) {
            return null;
        }
        Vec3 local = ray.at(t).sub(center);
        double u = local.dot(right) / width + 0.5;
        double v = 0.5 - local.dot(up) / height;
        if (u < 0 || u > 1 || v < 0 || v > 1) {
            return null;
        }
        return new Hit(u, v, t);
    }
}
