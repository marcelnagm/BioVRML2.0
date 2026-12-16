package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import com.marcelnagm.biovrml.core.BodyModel;
import com.marcelnagm.biovrml.core.HudState;
import com.marcelnagm.biovrml.core.Lead;
import com.marcelnagm.biovrml.core.LeadStatus;
import com.marcelnagm.biovrml.core.Mat4;
import com.marcelnagm.biovrml.core.Meshes;
import com.marcelnagm.biovrml.core.Panel;
import com.marcelnagm.biovrml.core.Placement;
import com.marcelnagm.biovrml.core.Ray;
import com.marcelnagm.biovrml.core.TrainingController;
import com.marcelnagm.biovrml.core.Vec3;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Renderizador estéreo (lado a lado) do consultório virtual. Toda a lógica de treino vive em
 * {@link TrainingController}; aqui só há desenho e a ligação com o giroscópio.
 */
final class VrRenderer implements GLSurfaceView.Renderer {
    private static final float IPD = 0.064f;
    private static final float LIGHT_X = 0.3f, LIGHT_Y = 1.0f, LIGHT_Z = 0.5f;

    private static final String SOLID_VS =
            "attribute vec3 aPos; attribute vec3 aNormal;\n"
                    + "uniform mat4 uMvp; uniform mat3 uNormalMat;\n"
                    + "varying vec3 vN;\n"
                    + "void main() { vN = uNormalMat * aNormal; gl_Position = uMvp * vec4(aPos, 1.0); }\n";
    private static final String SOLID_FS =
            "precision mediump float;\n"
                    + "varying vec3 vN; uniform vec4 uColor; uniform vec3 uLight;\n"
                    + "void main() {\n"
                    + "  float d = max(dot(normalize(vN), normalize(uLight)), 0.0);\n"
                    + "  gl_FragColor = vec4(uColor.rgb * (0.40 + 0.60 * d), uColor.a);\n"
                    + "}\n";
    private static final String TEX_VS =
            "attribute vec3 aPos; attribute vec2 aUv;\n"
                    + "uniform mat4 uMvp; uniform vec4 uUvRect;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() { vUv = uUvRect.xy + aUv * uUvRect.zw; gl_Position = uMvp * vec4(aPos, 1.0); }\n";
    private static final String TEX_FS =
            "precision mediump float;\n"
                    + "varying vec2 vUv; uniform sampler2D uTex; uniform vec4 uTint;\n"
                    + "void main() { gl_FragColor = texture2D(uTex, vUv) * uTint; }\n";

    /** Peça fixa da cena, com matrizes pré-calculadas. */
    private static final class Item {
        final GpuMesh mesh;
        final float[] model;
        final float[] normalMat;
        final int rgb;

        Item(GpuMesh mesh, Vec3 o, Vec3 ax, Vec3 ay, Vec3 az, int rgb) {
            this.mesh = mesh;
            this.model = Mat4.basis(o, ax, ay, az);
            this.normalMat = Mat4.normalMatrix(ax, ay, az);
            this.rgb = rgb;
        }
    }

    private final HeadTracker tracker;
    private final TrainingController controller = new TrainingController(BodyModel.adultSupine());
    private final HudPainter hudPainter;
    private final Vec3[] axes = new Vec3[3];
    private final List<Item> staticItems = new ArrayList<>();
    private final float[] mvpScratch = new float[16];

    private volatile boolean tapPending;
    private volatile boolean stereo = true;

    private int solidProg, aPos, aNormal, uMvp, uNormalMat, uColor, uLight;
    private int texProg, tPos, tUv, tMvp, tTex, tTint, tUvRect;
    private GpuMesh sphere, cylinder, box;
    private FloatBuffer quad;
    private int atlasTex, hudTex;
    private Bitmap hudBmp;
    private int width = 1, height = 1;
    private float[] vp = Mat4.identity();

    VrRenderer(HeadTracker tracker, float fontScale) {
        this.tracker = tracker;
        this.hudPainter = new HudPainter(fontScale);
    }

    void requestTap() {
        tapPending = true;
    }

    void toggleStereo() {
        stereo = !stereo;
    }

    boolean isStereo() {
        return stereo;
    }

    // ------------------------------------------------------------------ GL setup

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.10f, 0.12f, 0.16f, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glCullFace(GLES20.GL_BACK);

        solidProg = GlUtil.program(SOLID_VS, SOLID_FS);
        aPos = GLES20.glGetAttribLocation(solidProg, "aPos");
        aNormal = GLES20.glGetAttribLocation(solidProg, "aNormal");
        uMvp = GLES20.glGetUniformLocation(solidProg, "uMvp");
        uNormalMat = GLES20.glGetUniformLocation(solidProg, "uNormalMat");
        uColor = GLES20.glGetUniformLocation(solidProg, "uColor");
        uLight = GLES20.glGetUniformLocation(solidProg, "uLight");

        texProg = GlUtil.program(TEX_VS, TEX_FS);
        tPos = GLES20.glGetAttribLocation(texProg, "aPos");
        tUv = GLES20.glGetAttribLocation(texProg, "aUv");
        tMvp = GLES20.glGetUniformLocation(texProg, "uMvp");
        tTex = GLES20.glGetUniformLocation(texProg, "uTex");
        tTint = GLES20.glGetUniformLocation(texProg, "uTint");
        tUvRect = GLES20.glGetUniformLocation(texProg, "uUvRect");

        sphere = new GpuMesh(Meshes.sphere(16, 24));
        cylinder = new GpuMesh(Meshes.cylinder(24));
        box = new GpuMesh(Meshes.box());

        float[] q = {
                -0.5f, -0.5f, 0, 0, 1,
                0.5f, -0.5f, 0, 1, 1,
                -0.5f, 0.5f, 0, 0, 0,
                0.5f, 0.5f, 0, 1, 0};
        quad = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(q).position(0);

        Bitmap atlas = LabelAtlas.create();
        atlasTex = createTexture(atlas);
        atlas.recycle();

        hudBmp = Bitmap.createBitmap(HudPainter.WIDTH, HudPainter.HEIGHT, Bitmap.Config.ARGB_8888);
        hudPainter.paint(hudBmp, controller.hudState());
        hudTex = createTexture(hudBmp);

        buildStaticScene();
    }

    private static int createTexture(Bitmap bmp) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        return t[0];
    }

    private void buildStaticScene() {
        staticItems.clear();
        final int skin = 0xD9A58A;

        // Piso, maca e pernas da maca (topo da maca em y = 0).
        staticItems.add(boxItem(new Vec3(0, -0.86, 0.5), new Vec3(7, 0.02, 8), 0x4B5560));
        staticItems.add(boxItem(new Vec3(0, -0.03, 0.55), new Vec3(0.80, 0.06, 2.00), 0xEFF3F6));
        double[] lx = {-0.33, 0.33};
        double[] lz = {-0.35, 1.45};
        for (double x : lx) {
            for (double z : lz) {
                staticItems.add(boxItem(new Vec3(x, -0.455, z), new Vec3(0.06, 0.79, 0.06), 0x90A4AE));
            }
        }

        // Corpo: o mesmo conjunto de primitivas usado para detectar a pele.
        for (BodyModel.Part part : controller.body().parts()) {
            if (part instanceof BodyModel.Capsule) {
                BodyModel.Capsule c = (BodyModel.Capsule) part;
                if (c.a.distance(c.b) > 1e-9) {
                    Vec3[] ax = Mat4.segmentAxes(c.a, c.b, c.radius, c.radius);
                    staticItems.add(new Item(cylinder, c.a, ax[0], ax[1], ax[2], skin));
                }
                staticItems.add(sphereItem(c.a, c.radius, skin));
                if (c.a.distance(c.b) > 1e-9) {
                    staticItems.add(sphereItem(c.b, c.radius, skin));
                }
            } else if (part instanceof BodyModel.EllipticCylinder) {
                BodyModel.EllipticCylinder e = (BodyModel.EllipticCylinder) part;
                Vec3 a = new Vec3(e.cx, e.cy, e.z0);
                Vec3 b = new Vec3(e.cx, e.cy, e.z1);
                Vec3[] ax = Mat4.segmentAxes(a, b, e.a, e.b);
                staticItems.add(new Item(cylinder, a, ax[0], ax[1], ax[2], skin));
            }
        }
    }

    private Item boxItem(Vec3 center, Vec3 size, int rgb) {
        return new Item(box, center, new Vec3(size.x, 0, 0), new Vec3(0, size.y, 0), new Vec3(0, 0, size.z), rgb);
    }

    private Item sphereItem(Vec3 c, double r, int rgb) {
        return new Item(sphere, c, new Vec3(r, 0, 0), new Vec3(0, r, 0), new Vec3(0, 0, r), rgb);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = Math.max(w, 1);
        height = Math.max(h, 1);
    }

    // ------------------------------------------------------------------ quadro

    @Override
    public void onDrawFrame(GL10 gl) {
        tracker.getAxes(axes);
        Vec3 eye = controller.station().eye;
        Ray gaze = new Ray(eye, axes[2].scale(-1));
        controller.update(gaze);

        if (tapPending) {
            tapPending = false;
            controller.tap();
        }
        if (controller.consumeStationChange()) {
            Vec3 h = controller.station().heading;
            tracker.recenter(h.x, h.z);
            tracker.getAxes(axes);
            eye = controller.station().eye;
            gaze = new Ray(eye, axes[2].scale(-1));
            controller.update(gaze);
        }

        if (controller.hudChanged()) {
            HudState hs = controller.hudState();
            hudPainter.paint(hudBmp, hs);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTex);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, hudBmp, 0);
        }

        GLES20.glViewport(0, 0, width, height);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        Vec3 right = axes[0], up = axes[1], back = axes[2];
        if (stereo) {
            int half = width / 2;
            float[] proj = Mat4.perspective(85, (double) half / height, 0.05, 30);
            for (int e = 0; e < 2; e++) {
                double side = e == 0 ? -1 : 1;
                Vec3 eyePos = eye.add(right.scale(side * IPD / 2));
                GLES20.glViewport(e * half, 0, half, height);
                vp = Mat4.multiply(proj, Mat4.view(right, up, back, eyePos));
                drawScene(gaze, right, up, back);
            }
        } else {
            float[] proj = Mat4.perspective(65, (double) width / height, 0.05, 30);
            vp = Mat4.multiply(proj, Mat4.view(right, up, back, eye));
            drawScene(gaze, right, up, back);
        }
    }

    private void drawScene(Ray gaze, Vec3 right, Vec3 up, Vec3 back) {
        TrainingController.Station st = controller.station();

        // --- opacos
        GLES20.glUseProgram(solidProg);
        GLES20.glUniform3f(uLight, LIGHT_X, LIGHT_Y, LIGHT_Z);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
        for (Item it : staticItems) {
            drawItem(it, 1f);
        }
        drawTray(st);
        for (Lead l : Lead.values()) {
            drawElectrode(l);
        }

        // --- translúcidos (alvos do modo Guiado, realce do eletrodo sob o olhar)
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        if (controller.showTargets()) {
            double factor = controller.session().difficulty().toleranceFactor;
            for (Lead l : Lead.values()) {
                Vec3 t = controller.body().target(l);
                Vec3 n = controller.body().normalAt(t);
                double r = controller.body().tolerance(l) * factor;
                Vec3[] a = Mat4.segmentAxes(t.sub(n.scale(0.001)), t.add(n.scale(0.003)), r, r);
                drawMesh(cylinder, t, a[0], a[1], a[2], l.rgb, 0.50f);
            }
        }
        Lead hover = controller.hoverLead();
        if (hover != null) {
            Vec3 p = controller.electrode(hover).position;
            drawMesh(sphere, p, new Vec3(0.04, 0, 0), new Vec3(0, 0.04, 0), new Vec3(0, 0, 0.04), 0xFFFFFF, 0.30f);
        }

        // --- texturas: rótulos, painel e mira
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(texProg);
        GLES20.glUniform1i(tTex, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex);
        for (Lead l : Lead.values()) {
            Vec3 p = controller.electrode(l).position.add(Vec3.UP.scale(0.055));
            drawBillboard(LabelAtlas.uvRect(l.ordinal()), p, 0.085, right, up, back, 1f);
        }
        if (controller.showTargets()) {
            for (Lead l : Lead.values()) {
                Vec3 p = controller.body().target(l).add(Vec3.UP.scale(0.07));
                drawBillboard(LabelAtlas.uvRect(l.ordinal()), p, 0.085, right, up, back, 0.8f);
            }
        }

        Panel panel = controller.hudPanel();
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTex);
        drawQuad(new float[]{0, 0, 1, 1}, panel.center,
                panel.right.scale(panel.width), Vec3.UP.scale(panel.height), panel.normal, 1f, 1f, 1f, 1f);

        // Mira (sempre visível, tamanho angular constante)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTex);
        Vec3 focus = controller.focusPoint();
        double dist = Math.max(0.3, Math.min(3.0, focus.distance(gaze.origin)));
        Vec3 reticlePos = gaze.origin.add(gaze.dir.scale(dist - 0.01));
        boolean active = controller.hoverLead() != null || controller.hoverButton() != null;
        float k = 1f;
        drawBillboard(LabelAtlas.uvRect(LabelAtlas.RETICLE), reticlePos, 0.050 * dist * (active ? 1.25 : 1.0),
                right, up, back, k);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);

        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ peças dinâmicas

    private void drawTray(TrainingController.Station st) {
        boolean alongZ = Math.abs(st.trayAxis.z) > 0.5;
        double len = TrainingController.TRAY_LENGTH + 0.08, wid = 0.22;
        Vec3 size = alongZ ? new Vec3(wid, 0.02, len) : new Vec3(len, 0.02, wid);
        Vec3 c = new Vec3(st.trayCenter.x, st.trayCenter.y - 0.01, st.trayCenter.z);
        drawMesh(box, c, new Vec3(size.x, 0, 0), new Vec3(0, size.y, 0), new Vec3(0, 0, size.z), 0xB0BEC5, 1f);
        // coluna do carrinho até o piso
        Vec3 top = new Vec3(c.x, c.y - 0.01, c.z);
        Vec3 bottom = new Vec3(c.x, -0.85, c.z);
        Vec3[] a = Mat4.segmentAxes(bottom, top, 0.03, 0.03);
        drawMesh(cylinder, bottom, a[0], a[1], a[2], 0x78909C, 1f);
    }

    private void drawElectrode(Lead l) {
        Placement pl = controller.electrode(l);
        Vec3 n = pl.normal;
        Vec3 base = pl.position.add(n.scale(0.001));

        int padRgb = 0xDDDDDD;
        int capRgb = l.rgb;
        boolean blinkingCorrect = false;
        boolean onSkin = !controller.isOnTray(l) && controller.held() != l;
        if (onSkin && controller.resultsVisible()) {
            LeadStatus s = controller.session().status(l);
            if (s.state == LeadStatus.State.CORRECT) {
                blinkingCorrect = true;
                boolean bright = (System.nanoTime() / 260_000_000L) % 2 == 0;
                padRgb = bright ? 0x00FF66 : 0x006B2E;
                capRgb = bright ? 0xFFFFFF : 0x00FF66;
            } else if (s.state == LeadStatus.State.SWAPPED) {
                padRgb = HudState.ORANGE;
            } else if (s.state == LeadStatus.State.INCORRECT) {
                padRgb = HudState.RED;
            }
        }
        double padRadius = blinkingCorrect ? 0.026 + ((System.nanoTime() % 520_000_000L) / 520_000_000.0) * 0.006 : 0.026;
        Vec3[] pad = Mat4.segmentAxes(base, base.add(n.scale(0.004)), padRadius, padRadius);
        drawMesh(cylinder, base, pad[0], pad[1], pad[2], padRgb, 1f);
        Vec3 capBase = base.add(n.scale(0.004));
        Vec3[] cap = Mat4.segmentAxes(capBase, capBase.add(n.scale(0.010)), 0.017, 0.017);
        drawMesh(cylinder, capBase, cap[0], cap[1], cap[2], capRgb, 1f);
    }

    // ------------------------------------------------------------------ primitivas de desenho

    private void drawItem(Item it, float alpha) {
        drawPre(it.mesh, it.model, it.normalMat, it.rgb, alpha);
    }

    private void drawMesh(GpuMesh mesh, Vec3 o, Vec3 ax, Vec3 ay, Vec3 az, int rgb, float alpha) {
        drawPre(mesh, Mat4.basis(o, ax, ay, az), Mat4.normalMatrix(ax, ay, az), rgb, alpha);
    }

    private void drawPre(GpuMesh mesh, float[] model, float[] normalMat, int rgb, float alpha) {
        mulInto(mvpScratch, vp, model);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpScratch, 0);
        GLES20.glUniformMatrix3fv(uNormalMat, 1, false, normalMat, 0);
        GLES20.glUniform4f(uColor, ((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f, alpha);
        mesh.draw(aPos, aNormal);
    }

    private void drawBillboard(float[] uv, Vec3 pos, double size, Vec3 right, Vec3 up, Vec3 back, float alpha) {
        drawQuad(uv, pos, right.scale(size), up.scale(size), back, 1f, 1f, 1f, alpha);
    }

    private void drawQuad(float[] uv, Vec3 o, Vec3 ax, Vec3 ay, Vec3 az, float r, float g, float b, float a) {
        float[] model = Mat4.basis(o, ax, ay, az);
        mulInto(mvpScratch, vp, model);
        GLES20.glUniformMatrix4fv(tMvp, 1, false, mvpScratch, 0);
        GLES20.glUniform4f(tUvRect, uv[0], uv[1], uv[2], uv[3]);
        GLES20.glUniform4f(tTint, r, g, b, a);
        quad.position(0);
        GLES20.glVertexAttribPointer(tPos, 3, GLES20.GL_FLOAT, false, 20, quad);
        GLES20.glEnableVertexAttribArray(tPos);
        quad.position(3);
        GLES20.glVertexAttribPointer(tUv, 2, GLES20.GL_FLOAT, false, 20, quad);
        GLES20.glEnableVertexAttribArray(tUv);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(tPos);
        GLES20.glDisableVertexAttribArray(tUv);
    }

    /** out = a * b (matrizes em ordem de colunas); out não pode ser a nem b. */
    private static void mulInto(float[] out, float[] a, float[] b) {
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                float s = 0;
                for (int k = 0; k < 4; k++) {
                    s += a[k * 4 + r] * b[c * 4 + k];
                }
                out[c * 4 + r] = s;
            }
        }
    }
}
