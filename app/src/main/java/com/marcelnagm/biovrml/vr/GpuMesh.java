package com.marcelnagm.biovrml.vr;

import android.opengl.GLES20;

import com.marcelnagm.biovrml.core.Meshes;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Malha com vértices intercalados posição(3) + normal(3), em buffers diretos. */
final class GpuMesh {
    private static final int STRIDE = 6 * 4;

    private final FloatBuffer vertices;
    private final ShortBuffer indices;
    private final int indexCount;

    GpuMesh(Meshes.Data data) {
        vertices = ByteBuffer.allocateDirect(data.vertices.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(data.vertices).position(0);
        indices = ByteBuffer.allocateDirect(data.indices.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        indices.put(data.indices).position(0);
        indexCount = data.indices.length;
    }

    void draw(int aPos, int aNormal) {
        vertices.position(0);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, STRIDE, vertices);
        GLES20.glEnableVertexAttribArray(aPos);
        vertices.position(3);
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, STRIDE, vertices);
        GLES20.glEnableVertexAttribArray(aNormal);
        indices.position(0);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indices);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aNormal);
    }
}
