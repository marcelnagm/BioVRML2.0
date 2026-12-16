package com.marcelnagm.biovrml.vr;

import android.graphics.Bitmap;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import com.google.ar.core.Camera;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;

import com.marcelnagm.biovrml.core.BodyModel;
import com.marcelnagm.biovrml.core.HudState;
import com.marcelnagm.biovrml.core.Lead;
import com.marcelnagm.biovrml.core.LeadStatus;
import com.marcelnagm.biovrml.core.Mat4;
import com.marcelnagm.biovrml.core.Meshes;
import com.marcelnagm.biovrml.core.Panel;
import com.marcelnagm.biovrml.core.Placement;
import com.marcelnagm.biovrml.core.Ray;
import com.marcelnagm.biovrml.core.Room;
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
    private volatile Session arSession;
    private Session arTextureSession;
    private int arCameraTexture;
    private final float[] arPoseMatrix = new float[16];
    private Pose arOriginPose;
    private Vec3 arOriginRight;
    private Vec3 arOriginBack;
    private Vec3 arSceneRight;
    private Vec3 arSceneBack;
    private boolean arPoseWasTracked;

    /** Toque mais longo que isto vira "andar" em vez de "clicar". */
    private static final long HOLD_TO_WALK_NS = 350_000_000L;
    private static final double WALK_SPEED = 1.3;    // m/s, segurando a tela
    private static final double STICK_SPEED = 1.6;   // m/s, direcional do controle
    private static final float STICK_DEADZONE = 0.2f;
    /** Escala do rastreamento físico: 1 m real produz 1 m na sala virtual. */
    private static final double AR_SCENE_SCALE = 1.0;

    private volatile boolean tapPending;
    private volatile boolean stereo = true;
    private volatile boolean touching;
    private volatile long touchDownNs;
    private volatile float stickX, stickY;
    private long lastFrameNs;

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

    /** Liga/desliga a sessão ARCore no ciclo de vida da Activity. */
    void setArSession(Session session) {
        arSession = session;
        if (session == null) {
            arOriginPose = null;
            arPoseWasTracked = false;
            arTextureSession = null;
        }
    }

    /** Dedo (ou botão do Cardboard/controle) desceu. */
    void onTouchDown() {
        touchDownNs = System.nanoTime();
        touching = true;
    }

    /** Dedo subiu: toque curto = clique; toque longo já foi usado para andar. */
    void onTouchUp() {
        if (!touching) {
            return;
        }
        touching = false;
        if (System.nanoTime() - touchDownNs < HOLD_TO_WALK_NS) {
            tapPending = true;
        }
    }

    /** Direcional analógico do controle (-1..1; Y negativo = para frente). */
    void setStick(float x, float y) {
        stickX = x;
        stickY = y;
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
        arCameraTexture = 0;
        arTextureSession = null;
        configureArCoreTexture();
    }

    /** Cria a textura OES e a associa à sessão; sem ela o ARCore pode não entregar frames de câmera. */
    private void configureArCoreTexture() {
        if (arCameraTexture == 0) {
            int[] texture = new int[1];
            GLES20.glGenTextures(1, texture, 0);
            arCameraTexture = texture[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, arCameraTexture);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        }
        Session session = arSession;
        if (session != null && arTextureSession != session) {
            session.setCameraTextureName(arCameraTexture);
            arTextureSession = session;
        }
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

        // Sala: piso, teto e quatro paredes (lajes finas por fora dos limites, com a face de dentro voltada
        // para o examinador, já que as faces de trás não são desenhadas).
        final double t = 0.10;
        double cx = (Room.MIN_X + Room.MAX_X) / 2, cz = (Room.MIN_Z + Room.MAX_Z) / 2;
        double w = Room.MAX_X - Room.MIN_X, d = Room.MAX_Z - Room.MIN_Z;
        double h = Room.CEILING_Y - Room.FLOOR_Y, cy = (Room.CEILING_Y + Room.FLOOR_Y) / 2;
        staticItems.add(boxItem(new Vec3(cx, Room.FLOOR_Y - 0.01, cz), new Vec3(w + 2 * t, 0.02, d + 2 * t), 0x8D99A3));
        staticItems.add(boxItem(new Vec3(cx, Room.CEILING_Y + t / 2, cz), new Vec3(w + 2 * t, t, d + 2 * t), 0xECEFF1));
        staticItems.add(boxItem(new Vec3(Room.MIN_X - t / 2, cy, cz), new Vec3(t, h, d + 2 * t), 0xCFD8DC));
        staticItems.add(boxItem(new Vec3(Room.MAX_X + t / 2, cy, cz), new Vec3(t, h, d + 2 * t), 0xCFD8DC));
        staticItems.add(boxItem(new Vec3(cx, cy, Room.MIN_Z - t / 2), new Vec3(w, h, t), 0xB0BEC5));
        staticItems.add(boxItem(new Vec3(cx, cy, Room.MAX_Z + t / 2), new Vec3(w, h, t), 0xB0BEC5));
        // Referências para se orientar ao andar: uma porta na parede dos pés e uma janela na parede esquerda.
        staticItems.add(boxItem(new Vec3(1.5, Room.FLOOR_Y + 1.0, Room.MAX_Z - 0.02), new Vec3(0.90, 2.0, 0.04), 0x8D6E63));
        staticItems.add(boxItem(new Vec3(Room.MIN_X + 0.02, 0.9, 1.5), new Vec3(0.04, 1.0, 1.4), 0xBBDEFB));

        // Maca e pernas da maca (topo da maca em y = 0).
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
        long now = System.nanoTime();
        double dt = lastFrameNs == 0 ? 0 : Math.min(0.1, (now - lastFrameNs) / 1e9);
        lastFrameNs = now;

        configureArCoreTexture();
        if (!updateArPose()) {
            tracker.getAxes(axes);
            applyLocomotion(dt, now);
        }
        Vec3 eye = controller.eye();
        Ray gaze = new Ray(eye, axes[2].scale(-1));
        controller.update(gaze);

        if (tapPending) {
            tapPending = false;
            controller.tap();
        }
        if (controller.consumeStationChange()) {
            // Botão "Ir para": já chega olhando para o paciente.
            Vec3 h = controller.station().heading;
            tracker.recenter(h.x, h.z);
            // A nova estação define uma nova origem lógica para o espaço físico.
            arOriginPose = null;
            tracker.getAxes(axes);
        }
        if (controller.eye() != eye) {   // teleporte ou atalho moveram o examinador
            eye = controller.eye();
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

    /** Converte a pose ARCore para a origem e os eixos fixos da sala. */
    private boolean updateArPose() {
        Session session = arSession;
        if (session == null) {
            return false;
        }
        try {
            Frame frame = session.update();
            Camera camera = frame.getCamera();
            if (camera.getTrackingState() != TrackingState.TRACKING) {
                // Mantém a última pose válida; não troca bruscamente para o giroscópio.
                return arPoseWasTracked;
            }
            Pose pose = camera.getPose();
            pose.toMatrix(arPoseMatrix, 0);
            Vec3 worldRight = matrixAxis(0);
            Vec3 worldUp = matrixAxis(1);
            Vec3 worldBack = matrixAxis(2);
            if (arOriginPose == null) {
                arOriginPose = pose;
                arOriginRight = worldRight;
                arOriginBack = worldBack;
                Vec3 forward = controller.station().heading.normalized();
                arSceneBack = forward.scale(-1);
                arSceneRight = arSceneBack.cross(Vec3.UP).normalized();
            }
            Vec3 delta = poseToVec(pose).sub(poseToVec(arOriginPose));
            Vec3 sceneDelta = arSceneRight.scale(delta.dot(arOriginRight) * AR_SCENE_SCALE)
                    .add(arSceneBack.scale(delta.dot(arOriginBack) * AR_SCENE_SCALE))
                    .add(Vec3.UP.scale(delta.y * AR_SCENE_SCALE));
            // Rebase a cada quadro para não reaplicar o mesmo deslocamento.
            if (controller.setTrackedEye(controller.eye().add(sceneDelta))) {
                arOriginPose = pose;
                arOriginRight = worldRight;
                arOriginBack = worldBack;
            }
            axes[0] = mapArVector(worldRight);
            axes[1] = mapArVector(worldUp);
            axes[2] = mapArVector(worldBack);
            arPoseWasTracked = true;
            return true;
        } catch (Throwable ignored) {
            return arPoseWasTracked;
        }
    }

    private Vec3 matrixAxis(int column) {
        int i = column * 4;
        return new Vec3(arPoseMatrix[i], arPoseMatrix[i + 1], arPoseMatrix[i + 2]).normalized();
    }

    private static Vec3 poseToVec(Pose pose) {
        float[] t = pose.getTranslation();
        return new Vec3(t[0], t[1], t[2]);
    }

    private Vec3 mapArVector(Vec3 world) {
        return arSceneRight.scale(world.dot(arOriginRight))
                .add(Vec3.UP.scale(world.y))
                .add(arSceneBack.scale(world.dot(arOriginBack))).normalized();
    }

    /**
     * Segurar a tela anda na direção do olhar (projetada no piso); o direcional do controle anda para
     * frente/trás e de lado em relação ao olhar. Quem barra é o núcleo (paredes e maca).
     */
    private void applyLocomotion(double dt, long now) {
        double speedForward = 0, speedSide = 0;
        if (touching && now - touchDownNs >= HOLD_TO_WALK_NS) {
            speedForward = WALK_SPEED;
        }
        float sx = Math.abs(stickX) < STICK_DEADZONE ? 0 : stickX;
        float sy = Math.abs(stickY) < STICK_DEADZONE ? 0 : stickY;
        if (sx != 0 || sy != 0) {
            speedForward += -sy * STICK_SPEED;
            speedSide += sx * STICK_SPEED;
        }
        if (dt <= 0 || (speedForward == 0 && speedSide == 0)) {
            return;
        }
        controller.walkRelativeToGaze(axes[2].scale(-1), speedForward * dt, speedSide * dt);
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
        if (controller.hoverFloor()) {
            // Destino do teleporte: disco azul no piso com um ponto branco no centro.
            Vec3 fp = controller.floorPoint();
            Vec3 base = new Vec3(fp.x, Room.FLOOR_Y + 0.003, fp.z);
            Vec3[] ring = Mat4.segmentAxes(base, base.add(new Vec3(0, 0.010, 0)), 0.30, 0.30);
            drawMesh(cylinder, base, ring[0], ring[1], ring[2], 0x40C4FF, 0.55f);
            Vec3[] dot = Mat4.segmentAxes(base, base.add(new Vec3(0, 0.015, 0)), 0.10, 0.10);
            drawMesh(cylinder, base, dot[0], dot[1], dot[2], 0xFFFFFF, 0.85f);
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
        boolean active = controller.hoverLead() != null || controller.hoverButton() != null || controller.hoverFloor();
        float k = 1f;
        drawBillboard(LabelAtlas.uvRect(LabelAtlas.RETICLE), reticlePos, 0.200 * dist * (active ? 1.25 : 1.0),
                right, up, back, k);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);

        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ peças dinâmicas

    private void drawTray(TrainingController.Station st) {
        boolean alongZ = Math.abs(st.trayAxis.z) > 0.5;
        double len = TrainingController.TRAY_LENGTH + 0.08, wid = TrainingController.TRAY_WIDTH;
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
