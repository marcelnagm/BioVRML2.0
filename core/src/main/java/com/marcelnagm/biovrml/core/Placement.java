package com.marcelnagm.biovrml.core;

/** Posição de um eletrodo na pele e a normal da superfície nesse ponto. */
public final class Placement {
    public final Vec3 position;
    public final Vec3 normal;

    public Placement(Vec3 position, Vec3 normal) {
        this.position = position;
        this.normal = normal;
    }
}
