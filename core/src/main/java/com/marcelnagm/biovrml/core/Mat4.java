package com.marcelnagm.biovrml.core;

/** Matrizes 4x4 em float, ordem de colunas (como o OpenGL). */
public final class Mat4 {
    private Mat4() {
    }

    public static float[] identity() {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1;
        return m;
    }

    /** r = a * b */
    public static float[] multiply(float[] a, float[] b) {
        float[] r = new float[16];
        for (int c = 0; c < 4; c++) {
            for (int row = 0; row < 4; row++) {
                float s = 0;
                for (int k = 0; k < 4; k++) {
                    s += a[k * 4 + row] * b[c * 4 + k];
                }
                r[c * 4 + row] = s;
            }
        }
        return r;
    }

    public static float[] perspective(double fovyDeg, double aspect, double near, double far) {
        double f = 1.0 / Math.tan(Math.toRadians(fovyDeg) / 2);
        float[] m = new float[16];
        m[0] = (float) (f / aspect);
        m[5] = (float) f;
        m[10] = (float) ((far + near) / (near - far));
        m[11] = -1;
        m[14] = (float) (2 * far * near / (near - far));
        return m;
    }

    /**
     * Matriz de vista para uma cabeça com eixos (direita, cima, trás) no mundo, na posição eye.
     * A câmera olha ao longo de -trás.
     */
    public static float[] view(Vec3 right, Vec3 up, Vec3 back, Vec3 eye) {
        float[] m = new float[16];
        m[0] = (float) right.x;
        m[4] = (float) right.y;
        m[8] = (float) right.z;
        m[1] = (float) up.x;
        m[5] = (float) up.y;
        m[9] = (float) up.z;
        m[2] = (float) back.x;
        m[6] = (float) back.y;
        m[10] = (float) back.z;
        m[12] = (float) -right.dot(eye);
        m[13] = (float) -up.dot(eye);
        m[14] = (float) -back.dot(eye);
        m[15] = 1;
        return m;
    }

    /** Modelo a partir de origem e três eixos (já com escala), em colunas. */
    public static float[] basis(Vec3 origin, Vec3 ax, Vec3 ay, Vec3 az) {
        float[] m = new float[16];
        m[0] = (float) ax.x;
        m[1] = (float) ax.y;
        m[2] = (float) ax.z;
        m[4] = (float) ay.x;
        m[5] = (float) ay.y;
        m[6] = (float) ay.z;
        m[8] = (float) az.x;
        m[9] = (float) az.y;
        m[10] = (float) az.z;
        m[12] = (float) origin.x;
        m[13] = (float) origin.y;
        m[14] = (float) origin.z;
        m[15] = 1;
        return m;
    }

    /** Matriz de normais 3x3 (colunas) para eixos ortogonais com escala: eixo / |eixo|². */
    public static float[] normalMatrix(Vec3 ax, Vec3 ay, Vec3 az) {
        float[] n = new float[9];
        Vec3[] a = {ax, ay, az};
        for (int i = 0; i < 3; i++) {
            double l2 = Math.max(a[i].dot(a[i]), 1e-12);
            n[i * 3] = (float) (a[i].x / l2);
            n[i * 3 + 1] = (float) (a[i].y / l2);
            n[i * 3 + 2] = (float) (a[i].z / l2);
        }
        return n;
    }

    /** Cilindro unitário (y de 0 a 1) esticado de a até b, com raios rx, rz. Eixos devolvidos em out[0..2]. */
    public static Vec3[] segmentAxes(Vec3 a, Vec3 b, double rx, double rz) {
        Vec3 ay = b.sub(a);
        Vec3 d = ay.normalized();
        Vec3 h = Math.abs(d.y) > 0.9 ? new Vec3(1, 0, 0) : Vec3.UP;
        Vec3 ex = h.cross(d).normalized();
        Vec3 ez = ex.cross(d).normalized();
        return new Vec3[]{ex.scale(rx), ay, ez.scale(rz)};
    }
}
