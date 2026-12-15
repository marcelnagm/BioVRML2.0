package com.marcelnagm.biovrml.core;

/** Malhas unitárias procedurais. Vértices intercalados: posição(3) + normal(3). */
public final class Meshes {
    public static final class Data {
        public final float[] vertices;
        public final short[] indices;

        Data(float[] vertices, short[] indices) {
            this.vertices = vertices;
            this.indices = indices;
        }
    }

    private Meshes() {
    }

    /** Esfera de raio 1 centrada na origem. */
    public static Data sphere(int lat, int lon) {
        float[] v = new float[(lat + 1) * (lon + 1) * 6];
        int k = 0;
        for (int i = 0; i <= lat; i++) {
            double th = Math.PI * i / lat;
            for (int j = 0; j <= lon; j++) {
                double ph = 2 * Math.PI * j / lon;
                float x = (float) (Math.sin(th) * Math.cos(ph));
                float y = (float) Math.cos(th);
                float z = (float) (Math.sin(th) * Math.sin(ph));
                v[k++] = x;
                v[k++] = y;
                v[k++] = z;
                v[k++] = x;
                v[k++] = y;
                v[k++] = z;
            }
        }
        short[] idx = new short[lat * lon * 6];
        int n = 0;
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                short a = (short) (i * (lon + 1) + j);
                short b = (short) (a + lon + 1);
                idx[n++] = a;
                idx[n++] = (short) (a + 1);
                idx[n++] = b;
                idx[n++] = (short) (a + 1);
                idx[n++] = (short) (b + 1);
                idx[n++] = b;
            }
        }
        return new Data(v, idx);
    }

    /** Cilindro de raio 1 ao longo de y, de 0 a 1, com tampas. */
    public static Data cylinder(int seg) {
        int sideVerts = (seg + 1) * 2;
        int capVerts = (seg + 2) * 2;
        float[] v = new float[(sideVerts + capVerts) * 6];
        int k = 0;
        for (int j = 0; j <= seg; j++) {
            double ph = 2 * Math.PI * j / seg;
            float c = (float) Math.cos(ph), s = (float) Math.sin(ph);
            k = put(v, k, c, 0, s, c, 0, s);
            k = put(v, k, c, 1, s, c, 0, s);
        }
        int bottomCenter = k / 6;
        k = put(v, k, 0, 0, 0, 0, -1, 0);
        for (int j = 0; j <= seg; j++) {
            double ph = 2 * Math.PI * j / seg;
            k = put(v, k, (float) Math.cos(ph), 0, (float) Math.sin(ph), 0, -1, 0);
        }
        int topCenter = k / 6;
        k = put(v, k, 0, 1, 0, 0, 1, 0);
        for (int j = 0; j <= seg; j++) {
            double ph = 2 * Math.PI * j / seg;
            k = put(v, k, (float) Math.cos(ph), 1, (float) Math.sin(ph), 0, 1, 0);
        }
        short[] idx = new short[seg * 12];
        int n = 0;
        for (int j = 0; j < seg; j++) {
            short b0 = (short) (j * 2), t0 = (short) (j * 2 + 1);
            short b1 = (short) ((j + 1) * 2), t1 = (short) ((j + 1) * 2 + 1);
            idx[n++] = b0;
            idx[n++] = t0;
            idx[n++] = b1;
            idx[n++] = b1;
            idx[n++] = t0;
            idx[n++] = t1;
            idx[n++] = (short) bottomCenter;
            idx[n++] = (short) (bottomCenter + 1 + j);
            idx[n++] = (short) (bottomCenter + 2 + j);
            idx[n++] = (short) topCenter;
            idx[n++] = (short) (topCenter + 2 + j);
            idx[n++] = (short) (topCenter + 1 + j);
        }
        return new Data(v, idx);
    }

    /** Cubo de lado 1 centrado na origem. */
    public static Data box() {
        // normal, u, v com u x v = normal
        float[][] faces = {
                {1, 0, 0, 0, 1, 0, 0, 0, 1},
                {-1, 0, 0, 0, 0, 1, 0, 1, 0},
                {0, 1, 0, 0, 0, 1, 1, 0, 0},
                {0, -1, 0, 1, 0, 0, 0, 0, 1},
                {0, 0, 1, 1, 0, 0, 0, 1, 0},
                {0, 0, -1, 0, 1, 0, 1, 0, 0}
        };
        float[] v = new float[6 * 4 * 6];
        short[] idx = new short[6 * 6];
        int k = 0, n = 0;
        for (int f = 0; f < 6; f++) {
            float[] g = faces[f];
            short base = (short) (k / 6);
            float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
            for (float[] c : corners) {
                float x = 0.5f * g[0] + 0.5f * (c[0] * g[3] + c[1] * g[6]);
                float y = 0.5f * g[1] + 0.5f * (c[0] * g[4] + c[1] * g[7]);
                float z = 0.5f * g[2] + 0.5f * (c[0] * g[5] + c[1] * g[8]);
                k = put(v, k, x, y, z, g[0], g[1], g[2]);
            }
            idx[n++] = base;
            idx[n++] = (short) (base + 1);
            idx[n++] = (short) (base + 2);
            idx[n++] = base;
            idx[n++] = (short) (base + 2);
            idx[n++] = (short) (base + 3);
        }
        return new Data(v, idx);
    }

    private static int put(float[] v, int k, float x, float y, float z, float nx, float ny, float nz) {
        v[k++] = x;
        v[k++] = y;
        v[k++] = z;
        v[k++] = nx;
        v[k++] = ny;
        v[k++] = nz;
        return k;
    }
}
