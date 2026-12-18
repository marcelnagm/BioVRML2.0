package com.marcelnagm.biovrml.vr;

import android.opengl.GLES20;

import com.marcelnagm.biovrml.core.TriMesh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Malha do paciente na GPU: posição(3) + normal(3) + uv(2) intercalados. */
final class PatientMesh {
    private static final int STRIDE = 8 * 4;
    private final FloatBuffer vertices;
    private final ShortBuffer indices;
    private final int indexCount;

    PatientMesh(TriMesh m) {
        int n = m.vertexCount();
        if (n > 65535) {
            throw new IllegalArgumentException("malha grande demais");
        }
        float[] v = new float[n * 8];
        for (int i = 0; i < n; i++) {
            System.arraycopy(m.pos, i * 3, v, i * 8, 3);
            System.arraycopy(m.normal, i * 3, v, i * 8 + 3, 3);
            v[i * 8 + 6] = m.uv[i * 2];
            v[i * 8 + 7] = 1f - m.uv[i * 2 + 1];   // OBJ tem v para cima; Bitmap, para baixo
        }
        vertices = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(v).position(0);
        indexCount = m.idx.length;
        indices = ByteBuffer.allocateDirect(indexCount * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        for (int i : m.idx) {
            indices.put((short) i);
        }
        indices.position(0);
    }

    void draw(int aPos, int aNormal, int aUv) {
        vertices.position(0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, STRIDE, vertices);
        GLES20.glEnableVertexAttribArray(aPos);
        vertices.position(3);
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, STRIDE, vertices);
        GLES20.glEnableVertexAttribArray(aNormal);
        vertices.position(6);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, STRIDE, vertices);
        GLES20.glEnableVertexAttribArray(aUv);
        indices.position(0);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indices);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aNormal);
        GLES20.glDisableVertexAttribArray(aUv);
    }
}
