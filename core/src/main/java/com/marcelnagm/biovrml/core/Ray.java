package com.marcelnagm.biovrml.core;

/** Raio (olhar do usuário). A direção é sempre normalizada. */
public final class Ray {
    public final Vec3 origin;
    public final Vec3 dir;

    public Ray(Vec3 origin, Vec3 dir) {
        this.origin = origin;
        this.dir = dir.normalized();
    }

    public Vec3 at(double t) {
        return origin.add(dir.scale(t));
    }

    /** Distância ao longo do raio da projeção de p. */
    public double projection(Vec3 p) {
        return p.sub(origin).dot(dir);
    }

    /** Distância perpendicular de p ao raio (se p está atrás da origem, distância até a origem). */
    public double distanceToPoint(Vec3 p) {
        double t = projection(p);
        if (t < 0) {
            return p.distance(origin);
        }
        return p.distance(at(t));
    }
}
