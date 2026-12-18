package com.marcelnagm.biovrml.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Malha triangular carregada de um Wavefront OBJ (v, vt e f com índices v/vt).
 * Os vértices com o mesmo par (posição, uv) são unificados; as normais são suaves por posição
 * (média ponderada pela área), de modo que as costuras de textura não criam arestas duras.
 */
public final class TriMesh {
    public final float[] pos;      // x,y,z por vértice
    public final float[] normal;   // x,y,z por vértice
    public final float[] uv;       // u,v por vértice (v do OBJ, origem embaixo)
    public final int[] idx;        // 3 por triângulo

    private static final double EPS = 1e-7;
    private final double minX, minY, minZ, maxX, maxY, maxZ;

    private TriMesh(float[] pos, float[] normal, float[] uv, int[] idx) {
        this.pos = pos;
        this.normal = normal;
        this.uv = uv;
        this.idx = idx;
        double[] mn = {1e30, 1e30, 1e30}, mx = {-1e30, -1e30, -1e30};
        for (int i = 0; i < pos.length; i += 3) {
            for (int k = 0; k < 3; k++) {
                mn[k] = Math.min(mn[k], pos[i + k]);
                mx[k] = Math.max(mx[k], pos[i + k]);
            }
        }
        minX = mn[0]; minY = mn[1]; minZ = mn[2];
        maxX = mx[0]; maxY = mx[1]; maxZ = mx[2];
    }

    public int vertexCount() {
        return pos.length / 3;
    }

    public int triangleCount() {
        return idx.length / 3;
    }

    public static TriMesh parseObj(InputStream in) throws IOException {
        List<float[]> vs = new ArrayList<>();
        List<float[]> vts = new ArrayList<>();
        List<int[]> faces = new ArrayList<>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            String[] p = line.split("\\s+");
            if (p[0].equals("v") && p.length >= 4) {
                vs.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
            } else if (p[0].equals("vt") && p.length >= 3) {
                vts.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2])});
            } else if (p[0].equals("f") && p.length >= 4) {
                int n = p.length - 1;
                int[] vi = new int[n], ti = new int[n];
                for (int i = 0; i < n; i++) {
                    String[] c = p[i + 1].split("/");
                    vi[i] = Integer.parseInt(c[0]) - 1;
                    ti[i] = c.length > 1 && !c[1].isEmpty() ? Integer.parseInt(c[1]) - 1 : -1;
                }
                for (int i = 1; i + 1 < n; i++) {   // leque
                    faces.add(new int[]{vi[0], ti[0], vi[i], ti[i], vi[i + 1], ti[i + 1]});
                }
            }
        }
        Map<Long, Integer> unify = new HashMap<>();
        List<float[]> outPos = new ArrayList<>();
        List<float[]> outUv = new ArrayList<>();
        List<Integer> outSrc = new ArrayList<>();
        int[] idx = new int[faces.size() * 3];
        int k = 0;
        for (int[] f : faces) {
            for (int c = 0; c < 3; c++) {
                int vi = f[c * 2], ti = f[c * 2 + 1];
                long key = ((long) vi << 32) | (ti + 1L);
                Integer id = unify.get(key);
                if (id == null) {
                    id = outPos.size();
                    unify.put(key, id);
                    outPos.add(vs.get(vi));
                    outUv.add(ti >= 0 ? vts.get(ti) : new float[]{0, 0});
                    outSrc.add(vi);
                }
                idx[k++] = id;
            }
        }
        int n = outPos.size();
        float[] pos = new float[n * 3], uv = new float[n * 2];
        for (int i = 0; i < n; i++) {
            pos[i * 3] = outPos.get(i)[0];
            pos[i * 3 + 1] = outPos.get(i)[1];
            pos[i * 3 + 2] = outPos.get(i)[2];
            uv[i * 2] = outUv.get(i)[0];
            uv[i * 2 + 1] = outUv.get(i)[1];
        }
        // normais suaves por posição original
        double[] acc = new double[vs.size() * 3];
        for (int t = 0; t < idx.length; t += 3) {
            int a = idx[t], b = idx[t + 1], c = idx[t + 2];
            Vec3 pa = v(pos, a), pb = v(pos, b), pc = v(pos, c);
            Vec3 fn = pb.sub(pa).cross(pc.sub(pa));   // comprimento = 2 x área
            for (int q : new int[]{a, b, c}) {
                int s = outSrc.get(q) * 3;
                acc[s] += fn.x;
                acc[s + 1] += fn.y;
                acc[s + 2] += fn.z;
            }
        }
        float[] nrm = new float[n * 3];
        for (int i = 0; i < n; i++) {
            int s = outSrc.get(i) * 3;
            Vec3 nn = new Vec3(acc[s], acc[s + 1], acc[s + 2]).normalized();
            nrm[i * 3] = (float) nn.x;
            nrm[i * 3 + 1] = (float) nn.y;
            nrm[i * 3 + 2] = (float) nn.z;
        }
        return new TriMesh(pos, nrm, uv, idx);
    }

    private static Vec3 v(float[] a, int i) {
        return new Vec3(a[i * 3], a[i * 3 + 1], a[i * 3 + 2]);
    }

    /** Resultado de um raio: parâmetro t, ponto e normal suave interpolada. */
    public static final class Hit {
        public final double t;
        public final Vec3 point, normal;

        Hit(double t, Vec3 point, Vec3 normal) {
            this.t = t;
            this.point = point;
            this.normal = normal;
        }
    }

    /** Primeiro triângulo atingido (Möller–Trumbore, dos dois lados), ou null. */
    public Hit raycast(Ray ray, double maxT) {
        if (!hitsBox(ray, maxT)) {
            return null;
        }
        final double ox = ray.origin.x, oy = ray.origin.y, oz = ray.origin.z;
        final double dx = ray.dir.x, dy = ray.dir.y, dz = ray.dir.z;
        double best = maxT;
        int bt = -1;
        double bu = 0, bv = 0;
        for (int t = 0; t < idx.length; t += 3) {
            int a = idx[t] * 3, b = idx[t + 1] * 3, c = idx[t + 2] * 3;
            double e1x = pos[b] - pos[a], e1y = pos[b + 1] - pos[a + 1], e1z = pos[b + 2] - pos[a + 2];
            double e2x = pos[c] - pos[a], e2y = pos[c + 1] - pos[a + 1], e2z = pos[c + 2] - pos[a + 2];
            double px = dy * e2z - dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y - dy * e2x;
            double det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1e-14) {
                continue;
            }
            double inv = 1.0 / det;
            double tx = ox - pos[a], ty = oy - pos[a + 1], tz = oz - pos[a + 2];
            double u = (tx * px + ty * py + tz * pz) * inv;
            if (u < -EPS || u > 1 + EPS) {
                continue;
            }
            double qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
            double w = (dx * qx + dy * qy + dz * qz) * inv;
            if (w < -EPS || u + w > 1 + EPS) {
                continue;
            }
            double tt = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (tt > 1e-6 && tt < best) {
                best = tt;
                bt = t;
                bu = u;
                bv = w;
            }
        }
        if (bt < 0) {
            return null;
        }
        int a = idx[bt], b = idx[bt + 1], c = idx[bt + 2];
        Vec3 n = v(normal, a).scale(1 - bu - bv).add(v(normal, b).scale(bu)).add(v(normal, c).scale(bv)).normalized();
        Vec3 face = v(pos, b).sub(v(pos, a)).cross(v(pos, c).sub(v(pos, a))).normalized();
        if (n.length() < 0.5) {
            n = face;
        }
        if (n.dot(ray.dir) > 0) {   // normal sempre voltada para quem olha
            n = n.scale(-1);
        }
        return new Hit(best, ray.at(best), n);
    }

    private boolean hitsBox(Ray ray, double maxT) {
        double t0 = 0, t1 = maxT;
        double[] o = {ray.origin.x, ray.origin.y, ray.origin.z};
        double[] d = {ray.dir.x, ray.dir.y, ray.dir.z};
        double[] mn = {minX, minY, minZ}, mx = {maxX, maxY, maxZ};
        for (int k = 0; k < 3; k++) {
            if (Math.abs(d[k]) < 1e-12) {
                if (o[k] < mn[k] || o[k] > mx[k]) {
                    return false;
                }
            } else {
                double a = (mn[k] - o[k]) / d[k], b = (mx[k] - o[k]) / d[k];
                t0 = Math.max(t0, Math.min(a, b));
                t1 = Math.min(t1, Math.max(a, b));
                if (t0 > t1) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Distância (sem sinal) de p até a superfície. */
    public double distance(Vec3 p) {
        double best = 1e30;
        for (int t = 0; t < idx.length; t += 3) {
            best = Math.min(best, closestOnTriangle(p, v(pos, idx[t]), v(pos, idx[t + 1]), v(pos, idx[t + 2]), null));
        }
        return best;
    }

    /** Normal (da face mais próxima) no ponto da superfície mais próximo de p. */
    public Vec3 normalNear(Vec3 p) {
        double best = 1e30;
        int bt = -1;
        for (int t = 0; t < idx.length; t += 3) {
            double d = closestOnTriangle(p, v(pos, idx[t]), v(pos, idx[t + 1]), v(pos, idx[t + 2]), null);
            if (d < best) {
                best = d;
                bt = t;
            }
        }
        if (bt < 0) {
            return Vec3.UP;
        }
        Vec3 a = v(pos, idx[bt]), b = v(pos, idx[bt + 1]), c = v(pos, idx[bt + 2]);
        double[] bary = new double[2];
        closestOnTriangle(p, a, b, c, bary);
        double u = bary[0], w = bary[1];
        Vec3 n = v(normal, idx[bt]).scale(1 - u - w).add(v(normal, idx[bt + 1]).scale(u)).add(v(normal, idx[bt + 2]).scale(w));
        n = n.normalized();
        return n.length() < 0.5 ? b.sub(a).cross(c.sub(a)).normalized() : n;
    }

    /** Distância de p ao triângulo abc; se bary != null devolve (u,w) do ponto mais próximo. */
    private static double closestOnTriangle(Vec3 p, Vec3 a, Vec3 b, Vec3 c, double[] bary) {
        Vec3 ab = b.sub(a), ac = c.sub(a), ap = p.sub(a);
        double d1 = ab.dot(ap), d2 = ac.dot(ap);
        double u, w;
        Vec3 q;
        if (d1 <= 0 && d2 <= 0) {
            u = 0; w = 0; q = a;
        } else {
            Vec3 bp = p.sub(b);
            double d3 = ab.dot(bp), d4 = ac.dot(bp);
            if (d3 >= 0 && d4 <= d3) {
                u = 1; w = 0; q = b;
            } else {
                double vc = d1 * d4 - d3 * d2;
                if (vc <= 0 && d1 >= 0 && d3 <= 0) {
                    u = d1 / (d1 - d3); w = 0; q = a.add(ab.scale(u));
                } else {
                    Vec3 cp = p.sub(c);
                    double d5 = ab.dot(cp), d6 = ac.dot(cp);
                    if (d6 >= 0 && d5 <= d6) {
                        u = 0; w = 1; q = c;
                    } else {
                        double vb = d5 * d2 - d1 * d6;
                        if (vb <= 0 && d2 >= 0 && d6 <= 0) {
                            u = 0; w = d2 / (d2 - d6); q = a.add(ac.scale(w));
                        } else {
                            double va = d3 * d6 - d5 * d4;
                            if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) {
                                w = (d4 - d3) / ((d4 - d3) + (d5 - d6)); u = 1 - w;
                                q = b.add(c.sub(b).scale(w));
                            } else {
                                double denom = 1.0 / (va + vb + vc);
                                u = vb * denom; w = vc * denom;
                                q = a.add(ab.scale(u)).add(ac.scale(w));
                            }
                        }
                    }
                }
            }
        }
        if (bary != null) {
            bary[0] = u;
            bary[1] = w;
        }
        return p.distance(q);
    }
}
