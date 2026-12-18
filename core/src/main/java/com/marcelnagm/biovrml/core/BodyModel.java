package com.marcelnagm.biovrml.core;

import java.util.ArrayList;
import java.util.Collections;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.List;
import java.util.Properties;

/**
 * Paciente adulto deitado em decúbito dorsal sobre a maca (topo da maca em y = 0).
 * Eixos: x = esquerda do paciente, y = para cima, z = dos ombros em direção aos pés (cabeça em z &lt; 0).
 *
 * O corpo é um conjunto de primitivas (cápsulas e um cilindro elíptico para o tronco) definidas por
 * campo de distância com sinal (SDF). A mesma descrição serve para desenhar, para o raio do olhar
 * encontrar a pele e para calcular os alvos anatômicos dos eletrodos.
 */
public final class BodyModel {

    /**
     * Lado do paciente no eixo x. Com a cabeça em -z e a face para cima (+y), num sistema destro, a ESQUERDA do
     * paciente é +x e a DIREITA é -x (o examinador em x < 0 está do lado direito do paciente).
     */
    private static double mirrorX(double x) {
        return x;
    }

    /** Sinal do eixo x que aponta para a ESQUERDA do paciente (+1). */
    public static double patientLeftSign() {
        return mirrorX(1.0);
    }

    public interface Part {
        double sdf(Vec3 p);
    }

    public static final class Capsule implements Part {
        public final Vec3 a, b;
        public final double radius;

        public Capsule(Vec3 a, Vec3 b, double radius) {
            this.a = a;
            this.b = b;
            this.radius = radius;
        }

        @Override
        public double sdf(Vec3 p) {
            Vec3 ba = b.sub(a);
            Vec3 pa = p.sub(a);
            double len2 = ba.dot(ba);
            double h = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, pa.dot(ba) / len2));
            return pa.sub(ba.scale(h)).length() - radius;
        }
    }

    /** Cilindro de seção elíptica ao longo de z (tronco). */
    public static final class EllipticCylinder implements Part {
        public final double cx, cy, a, b, z0, z1;

        public EllipticCylinder(double cx, double cy, double a, double b, double z0, double z1) {
            this.cx = cx;
            this.cy = cy;
            this.a = a;
            this.b = b;
            this.z0 = z0;
            this.z1 = z1;
        }

        @Override
        public double sdf(Vec3 p) {
            double qx = (p.x - cx) / a;
            double qy = (p.y - cy) / b;
            double e = Math.sqrt(qx * qx + qy * qy);
            // Subestima a distância real (seguro para ray marching).
            double dr = (e - 1.0) * Math.min(a, b);
            double dz = Math.max(z0 - p.z, p.z - z1);
            double ox = Math.max(dr, 0), oz = Math.max(dz, 0);
            return Math.sqrt(ox * ox + oz * oz) + Math.min(Math.max(dr, dz), 0);
        }
    }

    public static final class SurfaceHit {
        public final Vec3 point;
        public final Vec3 normal;
        public final double t;

        SurfaceHit(Vec3 point, Vec3 normal, double t) {
            this.point = point;
            this.normal = normal;
            this.t = t;
        }
    }

    // Geometria do tronco (também usada para posicionar V1..V6 por comprimento de arco).
    public static final double TORSO_A = 0.17;   // semi-largura (lateral)
    public static final double TORSO_B = 0.10;   // semi-espessura (anteroposterior)
    public static final double TORSO_CY = 0.10;  // centro da seção; base do tronco toca a maca
    public static final double TORSO_Z0 = 0.0;
    public static final double TORSO_Z1 = 0.62;

    // Altura dos espaços intercostais ao longo do corpo (z, a partir da linha dos ombros).
    private static final double Z_ICS4 = 0.150;
    private static final double Z_ICS5 = 0.175;

    private final List<Part> parts = new ArrayList<>();
    private final EnumMap<Lead, Vec3> targets = new EnumMap<>(Lead.class);
    private final EnumMap<Lead, Double> tolerances = new EnumMap<>(Lead.class);

    /** Malha do paciente (modelo original Homem.wrl convertido); null quando o corpo é o modelo procedural. */
    private TriMesh mesh;

    private BodyModel() {
    }

    /**
     * Paciente com a malha texturizada do projeto original (recurso /models/patient.obj). Se o recurso não puder ser
     * lido, volta ao corpo procedural.
     */
    public static BodyModel patient() {
        return patient(PatientKind.MALE);
    }

    public static BodyModel patient(PatientKind kind) {
        try (InputStream in = BodyModel.class.getResourceAsStream("/models/" + kind.base + ".obj");
             InputStream pin = BodyModel.class.getResourceAsStream("/models/" + kind.base + ".properties")) {
            if (in == null || pin == null) {
                return adultSupine();
            }
            BodyModel m = new BodyModel();
            m.mesh = TriMesh.parseObj(in);
            Properties pr = new Properties();
            pr.load(pin);
            m.buildMeshTargets(pr);
            return m;
        } catch (IOException | RuntimeException e) { 
            return adultSupine();
        }
    }

    /** Malha do paciente, ou null no modelo procedural. */
    public TriMesh mesh() {
        return mesh;
    }

    private static double[] xz(Properties pr, String key) {
        String[] t = pr.getProperty(key).split(",");
        return new double[]{Double.parseDouble(t[0].trim()), Double.parseDouble(t[1].trim())};
    }

    private void buildMeshTargets(Properties pr) {
        for (Lead l : new Lead[]{Lead.LA, Lead.RA, Lead.LL, Lead.RL}) {
            double[] p = xz(pr, l.name());
            targets.put(l, dropOnto(p[0], p[1]));
        }
        double z4 = Double.parseDouble(pr.getProperty("ics4_z"));
        double z5 = Double.parseDouble(pr.getProperty("ics5_z"));
        Vec3 v1 = chestPoint(-0.030, z4);
        Vec3 v2 = chestPoint(0.030, z4);
        double a4 = Double.parseDouble(pr.getProperty("arc4", "0.100"));
        double a5 = Double.parseDouble(pr.getProperty("arc5", "0.150"));
        double a6 = Double.parseDouble(pr.getProperty("arc6", "0.190"));
        Vec3 v4 = chestPoint(a4, z5);
        Vec3 v3 = dropOnto((v2.x + v4.x) / 2, (z4 + z5) / 2);
        targets.put(Lead.V1, v1);
        targets.put(Lead.V2, v2);
        targets.put(Lead.V3, v3);
        targets.put(Lead.V4, v4);
        targets.put(Lead.V5, chestPoint(a5, z5));
        targets.put(Lead.V6, chestPoint(a6, z5));
        fillTolerances();
    }

    /** Ponto da pele do tórax a "arc" metros (com sinal) da linha média (x = 0), seguindo o contorno no nível z. */
    private Vec3 chestPoint(double arc, double z) {
        double sign = arc < 0 ? -1 : 1;
        double target = Math.abs(arc);
        final double dx = 0.0005;
        double x = 0, acc = 0;
        Vec3 prev = dropOnto(0, z);
        while (true) {
            x += dx;
            Vec3 cur = dropOnto(sign * x, z);
            double step = cur.distance(prev);
            if (acc + step >= target) {
                double f = (target - acc) / step;
                return prev.add(cur.sub(prev).scale(f));
            }
            acc += step;
            prev = cur;
        }
    }

    public static BodyModel adultSupine() {
        BodyModel m = new BodyModel();
        m.buildParts();
        m.buildTargets();
        return m;
    }

    private void buildParts() {
        parts.add(new EllipticCylinder(0, TORSO_CY, TORSO_A, TORSO_B, TORSO_Z0, TORSO_Z1));
        parts.add(new Capsule(new Vec3(mirrorX(0), 0.085, -0.12), new Vec3(mirrorX(0), 0.085, 0.0), 0.055));   // pescoço
        Vec3 head = new Vec3(0, 0.10, -0.25);
        parts.add(new Capsule(head, head, 0.095));                                            // cabeça
        parts.add(new Capsule(new Vec3(mirrorX(-0.20), 0.07, 0.01), new Vec3(mirrorX(0.20), 0.07, 0.01), 0.05)); // ombros
        for (int i = 0; i < 2; i++) {
            double s = i == 0 ? -1 : 1;
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.225), 0.040, 0.02), new Vec3(mirrorX(s * 0.235), 0.040, 0.30), 0.040)); // braço
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.235), 0.040, 0.30), new Vec3(mirrorX(s * 0.245), 0.032, 0.55), 0.032)); // antebraço
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.250), 0.025, 0.57), new Vec3(mirrorX(s * 0.255), 0.025, 0.65), 0.025)); // mão
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.085), 0.075, 0.60), new Vec3(mirrorX(s * 0.090), 0.070, 1.00), 0.075)); // coxa
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.090), 0.050, 1.00), new Vec3(mirrorX(s * 0.090), 0.050, 1.33), 0.050)); // perna
            parts.add(new Capsule(new Vec3(mirrorX(s * 0.090), 0.035, 1.36), new Vec3(mirrorX(s * 0.090), 0.035, 1.44), 0.040)); // pé
        }
    }

    private void buildTargets() {
        // Membros: face superior do antebraço (punho) e da perna (tornozelo).
        targets.put(Lead.LA, dropOnto(mirrorX(0.2438), 0.52));
        targets.put(Lead.RA, dropOnto(mirrorX(-0.2438), 0.52));
        targets.put(Lead.LL, dropOnto(mirrorX(0.090), 1.28));
        targets.put(Lead.RL, dropOnto(mirrorX(-0.090), 1.28));

        // Precordiais, posicionadas por comprimento de arco a partir da linha média do esterno.
        // V1: 4º EIC, borda esternal direita.   V2: 4º EIC, borda esternal esquerda.
        // V4: 5º EIC, linha hemiclavicular.     V3: ponto médio entre V2 e V4.
        // V5: 5º EIC, linha axilar anterior.    V6: 5º EIC, linha axilar média (mesmo nível de V4).
        Vec3 v1 = torsoSurface(-0.030, Z_ICS4);
        Vec3 v2 = torsoSurface(0.030, Z_ICS4);
        Vec3 v4 = torsoSurface(0.100, Z_ICS5);
        Vec3 v3 = torsoSurface(0.065, (Z_ICS4 + Z_ICS5) / 2);
        Vec3 v5 = torsoSurface(0.150, Z_ICS5);
        Vec3 v6 = torsoSurface(0.190, Z_ICS5);
        targets.put(Lead.V1, v1);
        targets.put(Lead.V2, v2);
        targets.put(Lead.V3, v3);
        targets.put(Lead.V4, v4);
        targets.put(Lead.V5, v5);
        targets.put(Lead.V6, v6);

        fillTolerances();
    }

    private void fillTolerances() {
        for (Lead l : Lead.values()) {
            double tol;
            if (!l.precordial) {
                tol = 0.050;
            } else if (l == Lead.V1 || l == Lead.V2) {
                tol = 0.020;
            } else {
                tol = 0.025;
            }
            tolerances.put(l, tol);
        }
    }

    /** Ponto na superfície do tronco a "arc" metros (com sinal; + = lado esquerdo do paciente) da linha média. */
    public static Vec3 torsoSurface(double arc, double z) {
        double sign = arc < 0 ? -1 : 1;
        double s = Math.abs(arc);
        double t = 0, acc = 0;
        final double dt = 1e-4;
        while (acc < s && t < Math.PI / 2) {
            double tm = t + dt / 2;
            double ca = TORSO_A * Math.cos(tm), sb = TORSO_B * Math.sin(tm);
            acc += Math.sqrt(ca * ca + sb * sb) * dt;
            t += dt;
        }
        return new Vec3(mirrorX(sign * TORSO_A * Math.sin(t)), TORSO_CY + TORSO_B * Math.cos(t), z);
    }

    public List<Part> parts() {
        return Collections.unmodifiableList(parts);
    }

    public double sdf(Vec3 p) {
        if (mesh != null) {
            return mesh.distance(p);   // distância sem sinal à pele
        }
        double d = Double.MAX_VALUE;
        for (int i = 0; i < parts.size(); i++) {
            d = Math.min(d, parts.get(i).sdf(p));
        }
        return d;
    }

    public Vec3 normalAt(Vec3 p) {
        if (mesh != null) {
            return mesh.normalNear(p);
        }
        final double e = 1e-3;
        double dx = sdf(new Vec3(p.x + e, p.y, p.z)) - sdf(new Vec3(p.x - e, p.y, p.z));
        double dy = sdf(new Vec3(p.x, p.y + e, p.z)) - sdf(new Vec3(p.x, p.y - e, p.z));
        double dz = sdf(new Vec3(p.x, p.y, p.z + e)) - sdf(new Vec3(p.x, p.y, p.z - e));
        Vec3 n = new Vec3(dx, dy, dz).normalized();
        return n.length() < 0.5 ? Vec3.UP : n;
    }

    /** Primeiro ponto da pele atingido pelo raio, ou null. */
    public SurfaceHit raycast(Ray ray, double maxDist) {
        if (mesh != null) {
            TriMesh.Hit h = mesh.raycast(ray, maxDist);
            return h == null ? null : new SurfaceHit(h.point, h.normal, h.t);
        }
        double t = 0;
        for (int i = 0; i < 300; i++) {
            Vec3 p = ray.at(t);
            double d = sdf(p);
            if (d < 1e-4) {
                return new SurfaceHit(p, normalAt(p), t);
            }
            t += Math.max(d * 0.8, 1e-4);
            if (t > maxDist) {
                return null;
            }
        }
        return null;
    }

    /** Projeta verticalmente (de cima para baixo) o ponto (x, z) sobre a pele. */
    public Vec3 dropOnto(double x, double z) {
        SurfaceHit h = raycast(new Ray(new Vec3(x, 1.0, z), new Vec3(0, -1, 0)), 2.0);
        if (h == null) {
            throw new IllegalStateException("Sem pele em x=" + x + " z=" + z);
        }
        return h.point;
    }

    /** Local exato (na pele) onde o eletrodo deve ficar. */
    public Vec3 target(Lead lead) {
        return targets.get(lead);
    }

    /** Raio de aceitação base (nível Normal), em metros. */
    public double tolerance(Lead lead) {
        return tolerances.get(lead);
    }
}
