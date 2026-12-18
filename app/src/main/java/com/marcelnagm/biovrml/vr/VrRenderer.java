package com.marcelnagm.biovrml.vr;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import com.marcelnagm.biovrml.core.BodyModel;
import com.marcelnagm.biovrml.core.EcgMachine;
import com.marcelnagm.biovrml.core.EcgSignal;
import com.marcelnagm.biovrml.core.HudState;
import com.marcelnagm.biovrml.core.Lead;
import com.marcelnagm.biovrml.core.LeadStatus;
import com.marcelnagm.biovrml.core.Mat4;
import com.marcelnagm.biovrml.core.Meshes;
import com.marcelnagm.biovrml.core.Panel;
import com.marcelnagm.biovrml.core.TriMesh;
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

    /** Luz pontual na lâmpada do teto + um pouco de luz ambiente de céu/chão. */
    private static final String LIGHTING =
            "uniform vec3 uLightPos;\n"
                    + "float lighting(vec3 n, vec3 w) {\n"
                    + "  vec3 L = uLightPos - w; float dist = length(L); L /= dist;\n"
                    + "  float d = max(dot(n, L), 0.0);\n"
                    + "  float att = 1.0 / (1.0 + 0.030 * dist * dist);\n"
                    + "  return 0.34 + 0.12 * (0.5 + 0.5 * n.y) + 0.90 * d * att;\n"
                    + "}\n";
    private static final String SOLID_VS =
            "attribute vec3 aPos; attribute vec3 aNormal;\n"
                    + "uniform mat4 uMvp; uniform mat4 uModel; uniform mat3 uNormalMat;\n"
                    + "varying vec3 vN; varying vec3 vW;\n"
                    + "void main() { vN = uNormalMat * aNormal; vW = (uModel * vec4(aPos, 1.0)).xyz;\n"
                    + "  gl_Position = uMvp * vec4(aPos, 1.0); }\n";
    private static final String SOLID_FS =
            "precision mediump float;\n"
                    + "varying vec3 vN; varying vec3 vW; uniform vec4 uColor; uniform float uUnlit;\n"
                    + LIGHTING
                    + "void main() {\n"
                    + "  vec3 c = uColor.rgb * min(lighting(normalize(vN), vW), 1.15);\n"
                    + "  gl_FragColor = vec4(mix(c, uColor.rgb, uUnlit), uColor.a);\n"
                    + "}\n";
    /** Pele do paciente: textura do modelo original com a mesma iluminação. */
    private static final String SKIN_VS =
            "attribute vec3 aPos; attribute vec3 aNormal; attribute vec2 aUv;\n"
                    + "uniform mat4 uMvp; varying vec3 vN; varying vec3 vW; varying vec2 vUv;\n"
                    + "void main() { vN = aNormal; vW = aPos; vUv = aUv; gl_Position = uMvp * vec4(aPos, 1.0); }\n";
    private static final String SKIN_FS =
            "precision mediump float;\n"
                    + "varying vec3 vN; varying vec3 vW; varying vec2 vUv; uniform sampler2D uTex;\n"
                    + LIGHTING
                    + "void main() {\n"
                    + "  vec3 base = texture2D(uTex, vUv).rgb;\n"
                    + "  gl_FragColor = vec4(base * min(lighting(normalize(vN), vW) + 0.10, 1.15), 1.0);\n"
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
        boolean unlit;

        Item(GpuMesh mesh, Vec3 o, Vec3 ax, Vec3 ay, Vec3 az, int rgb) {
            this.mesh = mesh;
            this.model = Mat4.basis(o, ax, ay, az);
            this.normalMat = Mat4.normalMatrix(ax, ay, az);
            this.rgb = rgb;
        }
    }

    private final HeadTracker tracker;
    private final TrainingController controller = new TrainingController(BodyModel.patient());
    private final AssetManager assets;
    private final HudPainter hudPainter;
    private final EcgPainter ecgPainter = new EcgPainter();
    private final Vec3[] axes = new Vec3[3];
    private final List<Item> staticItems = new ArrayList<>();
    private final float[] mvpScratch = new float[16];

    /** Toque mais longo que isto vira "andar" em vez de "clicar". */
    private static final long HOLD_TO_WALK_NS = 350_000_000L;
    private static final double WALK_SPEED = 1.3;    // m/s, segurando a tela
    private static final double STICK_SPEED = 1.6;   // m/s, direcional do controle
    private static final float STICK_DEADZONE = 0.2f;

    private volatile boolean tapPending;
    private volatile boolean stereo = true;
    private volatile boolean touching;
    private volatile long touchDownNs;
    private volatile float stickX, stickY;
    private long lastFrameNs;

    private int solidProg, aPos, aNormal, uMvp, uModel, uNormalMat, uColor, uLightPos, uUnlit;
    private int skinProg, kPos, kNormal, kUv, kMvp, kTex, kLightPos;
    private PatientMesh patientMesh;
    private int loadedPatientVersion;
    private int patientTex;
    private static final int T_FLOOR = 0, T_CEIL = 1, T_GLOW = 2, T_LEADS = 3, T_HEART = 4, T_STRIP = 5, T_CLOCK = 6,
            T_DIPLOMA = 7, T_LAND = 8, T_CAL = 9, T_EYE = 10, T_BULL = 11, T_HAND = 12, T_VIEW = 13, T_MON = 14, T_COUNT = 15;
    private final int[] decorTex = new int[T_COUNT];
    private final List<DecorQuad> decorQuads = new ArrayList<>();
    private long lastClockNs;
    /** Posição da lâmpada pendente (fonte de luz da sala). */
    private static final float LAMP_X = 0f, LAMP_Y = 1.88f, LAMP_Z = 0.55f;

    /** Quadro texturizado fixo (pôster, piso, teto...). */
    private static final class DecorQuad {
        final int tex;
        final float[] uv;
        final Vec3 o, ax, ay;
        final float tint;

        DecorQuad(int tex, float[] uv, Vec3 o, Vec3 ax, Vec3 ay, float tint) {
            this.tex = tex;
            this.uv = uv;
            this.o = o;
            this.ax = ax;
            this.ay = ay;
            this.tint = tint;
        }
    }
    private int texProg, tPos, tUv, tMvp, tTex, tTint, tUvRect;
    private GpuMesh sphere, cylinder, box;
    private FloatBuffer quad;
    private int atlasTex, hudTex, ecgTex;
    private Bitmap hudBmp, ecgBmp;
    private EcgSignal.Kind lastEcgKind;
    private long lastEcgPaintNs;
    private int width = 1, height = 1;
    private float[] vp = Mat4.identity();

    VrRenderer(HeadTracker tracker, float fontScale, AssetManager assets) {
        this.tracker = tracker;
        this.assets = assets;
        this.hudPainter = new HudPainter(fontScale);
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
        uModel = GLES20.glGetUniformLocation(solidProg, "uModel");
        uNormalMat = GLES20.glGetUniformLocation(solidProg, "uNormalMat");
        uColor = GLES20.glGetUniformLocation(solidProg, "uColor");
        uLightPos = GLES20.glGetUniformLocation(solidProg, "uLightPos");
        uUnlit = GLES20.glGetUniformLocation(solidProg, "uUnlit");

        skinProg = GlUtil.program(SKIN_VS, SKIN_FS);
        kPos = GLES20.glGetAttribLocation(skinProg, "aPos");
        kNormal = GLES20.glGetAttribLocation(skinProg, "aNormal");
        kUv = GLES20.glGetAttribLocation(skinProg, "aUv");
        kMvp = GLES20.glGetUniformLocation(skinProg, "uMvp");
        kTex = GLES20.glGetUniformLocation(skinProg, "uTex");
        kLightPos = GLES20.glGetUniformLocation(skinProg, "uLightPos");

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

        ecgBmp = Bitmap.createBitmap(EcgPainter.WIDTH, EcgPainter.HEIGHT, Bitmap.Config.ARGB_8888);
        ecgPainter.paint(ecgBmp, EcgSignal.Kind.OFF, 0);
        ecgTex = createTexture(ecgBmp);
        lastEcgKind = EcgSignal.Kind.OFF;

        loadPatient();
        loadDecorTextures();
        buildStaticScene();
    }

    /** Textura + malha do paciente; se algo falhar, o corpo procedural continua sendo desenhado. */
    private void loadPatient() {
        patientMesh = null;
        loadedPatientVersion = controller.patientVersion();
        if (patientTex != 0) {
            GLES20.glDeleteTextures(1, new int[]{patientTex}, 0);
            patientTex = 0;
        }
        TriMesh m = controller.body().mesh();
        if (m == null || assets == null) {
            return;
        }
        try {
            Bitmap skin = BitmapFactory.decodeStream(assets.open(controller.patientKind().base + ".jpg"));
            if (skin == null) {
                return;
            }
            patientTex = createTexture(skin, false, true);
            skin.recycle();
            patientMesh = new PatientMesh(m);
        } catch (java.io.IOException | RuntimeException e) {
            patientMesh = null;
        }
    }

    private int decor(int slot, Bitmap b, boolean repeat, boolean mip) {
        decorTex[slot] = createTexture(b, repeat, mip);
        b.recycle();
        return decorTex[slot];
    }

    private void loadDecorTextures() {
        decor(T_FLOOR, DecorPainter.floor(), true, true);
        decor(T_CEIL, DecorPainter.ceiling(), true, true);
        decor(T_GLOW, DecorPainter.glow(), false, false);
        decor(T_LEADS, DecorPainter.leadsPoster(), false, false);
        decor(T_HEART, DecorPainter.heartPoster(), false, false);
        decor(T_STRIP, DecorPainter.ecgStrip(), false, false);
        decor(T_CLOCK, DecorPainter.clock(), false, false);
        decor(T_DIPLOMA, DecorPainter.diploma(), false, false);
        decor(T_LAND, DecorPainter.landscape(), false, false);
        decor(T_CAL, DecorPainter.calendar(), false, false);
        decor(T_EYE, DecorPainter.eyeChart(), false, false);
        decor(T_BULL, DecorPainter.bulletin(), false, false);
        decor(T_HAND, DecorPainter.handwash(), false, false);
        decor(T_VIEW, DecorPainter.windowView(), false, false);
        decor(T_MON, DecorPainter.monitor(), false, false);
        lastClockNs = System.nanoTime();
    }

    private static int createTexture(Bitmap bmp) {
        return createTexture(bmp, false, false);
    }

    /** repeat e mip só valem para texturas de lados em potência de 2 (limite do OpenGL ES 2.0). */
    private static int createTexture(Bitmap bmp, boolean repeat, boolean mip) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                mip ? GLES20.GL_LINEAR_MIPMAP_LINEAR : GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        int wrap = repeat ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        if (mip) {
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        }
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
        staticItems.add(roomBoxItem(new Vec3(cx, Room.FLOOR_Y - 0.01, cz), new Vec3(w + 2 * t, 0.02, d + 2 * t), 0x6D5A45));
        staticItems.add(roomBoxItem(new Vec3(cx, Room.CEILING_Y + t / 2, cz), new Vec3(w + 2 * t, t, d + 2 * t), 0xF1F1EC));
        staticItems.add(roomBoxItem(new Vec3(Room.MIN_X - t / 2, cy, cz), new Vec3(t, h, d + 2 * t), 0xE9E4D8));
        staticItems.add(roomBoxItem(new Vec3(Room.MAX_X + t / 2, cy, cz), new Vec3(t, h, d + 2 * t), 0xE9E4D8));
        staticItems.add(roomBoxItem(new Vec3(cx, cy, Room.MIN_Z - t / 2), new Vec3(w, h, t), 0xCFE3E8));
        staticItems.add(roomBoxItem(new Vec3(cx, cy, Room.MAX_Z + t / 2), new Vec3(w, h, t), 0xE9E4D8));
        // Porta (parede dos pés, x = -1,5 na tela) com batente e maçaneta.
        staticItems.add(roomBoxItem(new Vec3(1.5, Room.FLOOR_Y + 1.0, Room.MAX_Z - 0.02), new Vec3(0.90, 2.0, 0.04), 0x8D6E63));
        staticItems.add(boxItem(new Vec3(-1.5, Room.FLOOR_Y + 2.03, Room.MAX_Z - 0.03), new Vec3(1.04, 0.07, 0.06), 0x5D4037));
        staticItems.add(boxItem(new Vec3(-1.5 - 0.485, Room.FLOOR_Y + 1.0, Room.MAX_Z - 0.03), new Vec3(0.06, 2.0, 0.06), 0x5D4037));
        staticItems.add(boxItem(new Vec3(-1.5 + 0.485, Room.FLOOR_Y + 1.0, Room.MAX_Z - 0.03), new Vec3(0.06, 2.0, 0.06), 0x5D4037));
        staticItems.add(sphereItem(new Vec3(-1.5 + 0.34, Room.FLOOR_Y + 1.0, Room.MAX_Z - 0.07), 0.028, 0xCFB53B));
        // Lambris (parte de baixo das paredes), friso e rodapé.
        double hw = 0.9, ym = Room.FLOOR_Y + hw / 2;
        int lambri = 0x7E9AA8, friso = 0xF3EEE4, rodape = 0x4E342E;
        staticItems.add(boxItem(new Vec3(cx, ym, Room.MIN_Z + 0.0075), new Vec3(w, hw, 0.015), lambri));
        staticItems.add(boxItem(new Vec3(cx, ym, Room.MAX_Z - 0.0075), new Vec3(w, hw, 0.015), lambri));
        staticItems.add(boxItem(new Vec3(Room.MIN_X + 0.0075, ym, cz), new Vec3(0.015, hw, d), lambri));
        staticItems.add(boxItem(new Vec3(Room.MAX_X - 0.0075, ym, cz), new Vec3(0.015, hw, d), lambri));
        double yr = Room.FLOOR_Y + hw + 0.02;
        staticItems.add(boxItem(new Vec3(cx, yr, Room.MIN_Z + 0.015), new Vec3(w, 0.05, 0.03), friso));
        staticItems.add(boxItem(new Vec3(cx, yr, Room.MAX_Z - 0.015), new Vec3(w, 0.05, 0.03), friso));
        staticItems.add(boxItem(new Vec3(Room.MIN_X + 0.015, yr, cz), new Vec3(0.03, 0.05, d), friso));
        staticItems.add(boxItem(new Vec3(Room.MAX_X - 0.015, yr, cz), new Vec3(0.03, 0.05, d), friso));
        double yb = Room.FLOOR_Y + 0.06;
        staticItems.add(boxItem(new Vec3(cx, yb, Room.MIN_Z + 0.02), new Vec3(w, 0.12, 0.04), rodape));
        staticItems.add(boxItem(new Vec3(cx, yb, Room.MAX_Z - 0.02), new Vec3(w, 0.12, 0.04), rodape));
        staticItems.add(boxItem(new Vec3(Room.MIN_X + 0.02, yb, cz), new Vec3(0.04, 0.12, d), rodape));
        staticItems.add(boxItem(new Vec3(Room.MAX_X - 0.02, yb, cz), new Vec3(0.04, 0.12, d), rodape));
        buildFurniture();

        // Maca e pernas da maca (topo da maca em y = 0).
        staticItems.add(roomBoxItem(new Vec3(0, -0.03, 0.55), new Vec3(0.80, 0.06, 2.00), 0xEFF3F6));
        double[] lx = {-0.33, 0.33};
        double[] lz = {-0.35, 1.45};
        for (double x : lx) {
            for (double z : lz) {
                staticItems.add(roomBoxItem(new Vec3(x, -0.455, z), new Vec3(0.06, 0.79, 0.06), 0x90A4AE));
            }
        }

        // Aparelho de ECG encostado na cabeceira, perpendicular à maca, baixo, com a tela voltada para +z (mundo, sem espelhar).
        final double ecx = EcgMachine.CX, ecz = EcgMachine.CZ;
        staticItems.add(boxItem(new Vec3(ecx, Room.FLOOR_Y + 0.02, ecz), new Vec3(0.78, 0.04, 0.42), 0x455A64));
        staticItems.add(boxItem(new Vec3(ecx, (Room.FLOOR_Y + EcgMachine.UNIT_Y0) / 2, ecz),
                new Vec3(0.12, EcgMachine.UNIT_Y0 - Room.FLOOR_Y, 0.12), 0x78909C));
        staticItems.add(boxItem(new Vec3(ecx, (EcgMachine.UNIT_Y0 + EcgMachine.UNIT_Y1) / 2, ecz),
                new Vec3(2 * EcgMachine.UNIT_HALF_X, EcgMachine.UNIT_Y1 - EcgMachine.UNIT_Y0, 2 * EcgMachine.UNIT_HALF_Z),
                0xCFD8DC));
        // moldura escura ao redor da tela
        staticItems.add(boxItem(new Vec3(ecx, EcgMachine.SCREEN_CY, EcgMachine.FRONT_Z + 0.001),
                new Vec3(EcgMachine.SCREEN_W + 0.04, EcgMachine.SCREEN_H + 0.04, 0.002), 0x263238));

        // Corpo procedural (só quando a malha do paciente não pôde ser carregada).
        for (BodyModel.Part part : patientMesh != null ? new ArrayList<BodyModel.Part>() : controller.body().parts()) {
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

    private Item emissive(Item it) {
        it.unlit = true;
        return it;
    }

    /** Mobília e decoração de escritório. Tudo em coordenadas reais (o que se vê é onde está). */
    private void buildFurniture() {
        final double fy = Room.FLOOR_Y;
        // Estante na parede esquerda (cabeceira), com livros.
        staticItems.add(boxItem(new Vec3(-2.81, fy + 1.0, -2.0), new Vec3(0.38, 2.0, 1.2), 0x5D4037));
        int[] spines = {0xC62828, 0x1565C0, 0x2E7D32, 0xF9A825, 0x6A1B9A, 0x00838F, 0xEF6C00, 0x37474F};
        for (int row = 0; row < 4; row++) {
            double z = -2.55;
            int k = row * 3;
            while (z < -1.5) {
                double bw = 0.035 + 0.012 * ((k * 7) % 4);
                double bh = 0.24 + 0.03 * ((k * 5) % 4);
                staticItems.add(boxItem(new Vec3(-2.625, fy + 0.20 + row * 0.46 + bh / 2, z + bw / 2),
                        new Vec3(0.03, bh, bw), spines[k % spines.length]));
                z += bw + 0.004;
                k++;
            }
            staticItems.add(boxItem(new Vec3(-2.63, fy + 0.18 + row * 0.46, -2.0), new Vec3(0.04, 0.02, 1.16), 0x3E2723));
        }
        // Mesa de escritório com monitor, na parede direita.
        staticItems.add(boxItem(new Vec3(2.62, fy + 0.75, -1.8), new Vec3(0.70, 0.04, 1.5), 0xB08968));
        for (double dz : new double[]{-0.70, 0.70}) {
            for (double dx : new double[]{-0.30, 0.30}) {
                staticItems.add(boxItem(new Vec3(2.62 + dx, fy + 0.365, -1.8 + dz), new Vec3(0.05, 0.73, 0.05), 0x5D4037));
            }
        }
        staticItems.add(boxItem(new Vec3(2.88, fy + 0.83, -1.8), new Vec3(0.12, 0.12, 0.20), 0x263238));
        staticItems.add(boxItem(new Vec3(2.90, fy + 1.04, -1.8), new Vec3(0.03, 0.36, 0.62), 0x212121));
        staticItems.add(boxItem(new Vec3(2.56, fy + 0.775, -1.8), new Vec3(0.18, 0.02, 0.45), 0x37474F));
        staticItems.add(boxItem(new Vec3(2.15, fy + 0.45, -1.8), new Vec3(0.45, 0.06, 0.45), 0x37474F));
        staticItems.add(boxItem(new Vec3(1.94, fy + 0.72, -1.8), new Vec3(0.06, 0.50, 0.45), 0x37474F));
        staticItems.add(boxItem(new Vec3(2.15, fy + 0.22, -1.8), new Vec3(0.06, 0.40, 0.06), 0x90A4AE));
        staticItems.add(boxItem(new Vec3(2.15, fy + 0.02, -1.8), new Vec3(0.50, 0.04, 0.06), 0x90A4AE));
        staticItems.add(boxItem(new Vec3(2.15, fy + 0.02, -1.8), new Vec3(0.06, 0.04, 0.50), 0x90A4AE));
        // Arquivo (parede direita, pés) e armário de vidro (parede esquerda).
        staticItems.add(boxItem(new Vec3(2.72, fy + 0.65, 3.3), new Vec3(0.55, 1.3, 0.6), 0x78909C));
        for (int i = 0; i < 3; i++) {
            staticItems.add(boxItem(new Vec3(2.44, fy + 0.25 + i * 0.4, 3.3), new Vec3(0.02, 0.30, 0.50), 0x607D8B));
            staticItems.add(boxItem(new Vec3(2.42, fy + 0.33 + i * 0.4, 3.3), new Vec3(0.02, 0.03, 0.18), 0xCFD8DC));
        }
        staticItems.add(boxItem(new Vec3(-2.78, fy + 0.5, 2.6), new Vec3(0.45, 1.0, 0.9), 0xECEFF1));
        staticItems.add(boxItem(new Vec3(-2.545, fy + 0.62, 2.6), new Vec3(0.02, 0.60, 0.80), 0x9FC5D6));
        staticItems.add(boxItem(new Vec3(-2.545, fy + 0.17, 2.6), new Vec3(0.02, 0.26, 0.80), 0xB0BEC5));
        // Plantas em vasos.
        plant(-2.55, 4.05);
        plant(2.60, 4.10);
        plant(2.60, -2.75);
        // Janela com moldura, cortinas e varão (parede direita, z = 1,5).
        staticItems.add(boxItem(new Vec3(2.98, 0.90, 1.5), new Vec3(0.04, 1.0, 1.4), 0x90CAF9));
        double fz = 0.07;
        staticItems.add(boxItem(new Vec3(2.96, 0.90 + 0.5, 1.5), new Vec3(0.08, fz, 1.5), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.96, 0.90 - 0.5, 1.5), new Vec3(0.08, fz, 1.5), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.96, 0.90, 1.5 - 0.72), new Vec3(0.08, 1.07, fz), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.96, 0.90, 1.5 + 0.72), new Vec3(0.08, 1.07, fz), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.96, 0.90, 1.5), new Vec3(0.06, 1.0, 0.035), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.96, 0.90, 1.5), new Vec3(0.06, 0.035, 1.4), 0xF5F5F5));
        staticItems.add(boxItem(new Vec3(2.90, 0.90 + 0.70, 1.5), new Vec3(0.05, 0.04, 2.2), 0x4E342E));
        for (double zc : new double[]{1.5 - 0.95, 1.5 + 0.95}) {
            staticItems.add(boxItem(new Vec3(2.90, 0.20, zc), new Vec3(0.07, 1.45, 0.40), 0xB0614F));
            staticItems.add(boxItem(new Vec3(2.935, 0.20, zc), new Vec3(0.02, 1.40, 0.06), 0x8E4A3C));
        }
        // Lâmpada: painéis de luz no forro e lâmpada pendente sobre o paciente.
        double ly = Room.CEILING_Y - 0.02;
        staticItems.add(emissive(boxItem(new Vec3(-1.2, ly, 0.4), new Vec3(0.6, 0.04, 1.2), 0xFFFBEA)));
        staticItems.add(emissive(boxItem(new Vec3(1.2, ly, 0.4), new Vec3(0.6, 0.04, 1.2), 0xFFFBEA)));
        staticItems.add(emissive(boxItem(new Vec3(0, ly, 3.0), new Vec3(1.2, 0.04, 0.6), 0xFFFBEA)));
        double cordLen = Room.CEILING_Y - LAMP_Y - 0.10;
        staticItems.add(boxItem(new Vec3(LAMP_X, Room.CEILING_Y - cordLen / 2, LAMP_Z), new Vec3(0.012, cordLen, 0.012), 0x212121));
        staticItems.add(boxItem(new Vec3(LAMP_X, Room.CEILING_Y - 0.02, LAMP_Z), new Vec3(0.10, 0.04, 0.10), 0x37474F));
        staticItems.add(new Item(sphere, new Vec3(LAMP_X, LAMP_Y + 0.10, LAMP_Z),
                new Vec3(0.18, 0, 0), new Vec3(0, 0.09, 0), new Vec3(0, 0, 0.18), 0x2E3B45));
        staticItems.add(emissive(sphereItem(new Vec3(LAMP_X, LAMP_Y, LAMP_Z), 0.065, 0xFFF3C4)));
        staticItems.add(boxItem(new Vec3(LAMP_X, LAMP_Y + 0.07, LAMP_Z), new Vec3(0.06, 0.05, 0.06), 0x9E9E9E));

        buildDecorQuads();
    }

    private void plant(double x, double z) {
        double fy = Room.FLOOR_Y;
        staticItems.add(new Item(cylinder, new Vec3(x, fy, z), new Vec3(0.19, 0, 0), new Vec3(0, 0.38, 0), new Vec3(0, 0, 0.19), 0xB4553A));
        staticItems.add(sphereItem(new Vec3(x, fy + 0.38, z), 0.17, 0x4E342E));
        int[] greens = {0x2E7D32, 0x388E3C, 0x1B5E20, 0x43A047};
        double[][] blobs = {{0, 0.65, 0, 0.22}, {0.12, 0.85, 0.05, 0.17}, {-0.13, 0.80, -0.06, 0.18}, {0.03, 1.02, -0.10, 0.15},
                {-0.05, 1.05, 0.10, 0.14}, {0.15, 0.62, -0.12, 0.14}, {-0.16, 0.60, 0.10, 0.15}};
        for (int i = 0; i < blobs.length; i++) {
            staticItems.add(sphereItem(new Vec3(x + blobs[i][0], fy + blobs[i][1], z + blobs[i][2]), blobs[i][3], greens[i % 4]));
        }
    }

    private static final int WALL_HEAD = 0, WALL_LEFT = 1, WALL_RIGHT = 2, WALL_FOOT = 3;

    /** Pôster emoldurado numa parede; u = posição ao longo da parede (x ou z), y = altura do centro. */
    private void poster(int tex, int wall, double u, double y, double w, double h, int frame, float tint) {
        final double e = 0.012;
        Vec3 o, ax, size, off;
        switch (wall) {
            case WALL_HEAD:
                o = new Vec3(u, y, Room.MIN_Z + 0.04 + e);
                ax = new Vec3(w, 0, 0);
                size = new Vec3(w + 0.05, h + 0.05, 0.02);
                off = new Vec3(u, y, Room.MIN_Z + 0.04);
                break;
            case WALL_FOOT:
                o = new Vec3(u, y, Room.MAX_Z - 0.04 - e);
                ax = new Vec3(-w, 0, 0);
                size = new Vec3(w + 0.05, h + 0.05, 0.02);
                off = new Vec3(u, y, Room.MAX_Z - 0.04);
                break;
            case WALL_LEFT:
                o = new Vec3(Room.MIN_X + 0.04 + e, y, u);
                ax = new Vec3(0, 0, -w);
                size = new Vec3(0.02, h + 0.05, w + 0.05);
                off = new Vec3(Room.MIN_X + 0.04, y, u);
                break;
            default:
                o = new Vec3(Room.MAX_X - 0.04 - e, y, u);
                ax = new Vec3(0, 0, w);
                size = new Vec3(0.02, h + 0.05, w + 0.05);
                off = new Vec3(Room.MAX_X - 0.04, y, u);
                break;
        }
        staticItems.add(boxItem(off, size, frame));
        decorQuads.add(new DecorQuad(tex, new float[]{0, 0, 1, 1}, o, ax, new Vec3(0, h, 0), tint));
    }

    private void buildDecorQuads() {
        decorQuads.clear();
        double w = Room.MAX_X - Room.MIN_X, d = Room.MAX_Z - Room.MIN_Z;
        double cx = (Room.MIN_X + Room.MAX_X) / 2, cz = (Room.MIN_Z + Room.MAX_Z) / 2;
        // piso de madeira e forro de placas
        decorQuads.add(new DecorQuad(T_FLOOR, new float[]{0, 0, (float) w, (float) d},
                new Vec3(cx, Room.FLOOR_Y + 0.004, cz), new Vec3(w, 0, 0), new Vec3(0, 0, d), 0.95f));
        decorQuads.add(new DecorQuad(T_CEIL, new float[]{0, 0, (float) (w / 1.2), (float) (d / 1.2)},
                new Vec3(cx, Room.CEILING_Y - 0.002, cz), new Vec3(w, 0, 0), new Vec3(0, 0, d), 1.0f));
        // parede da cabeceira
        poster(T_LEADS, WALL_HEAD, -1.0, 0.95, 0.80, 1.20, 0x37474F, 0.97f);
        poster(T_HEART, WALL_HEAD, 0.1, 0.95, 0.80, 1.20, 0x37474F, 0.97f);
        poster(T_STRIP, WALL_HEAD, 1.45, 0.45, 1.20, 0.30, 0x455A64, 0.97f);
        poster(T_CLOCK, WALL_HEAD, 1.45, 1.35, 0.45, 0.45, 0x263238, 1.0f);
        poster(T_DIPLOMA, WALL_HEAD, -2.15, 1.15, 0.60, 0.45, 0xB8860B, 0.97f);
        poster(T_DIPLOMA, WALL_HEAD, -2.15, 0.50, 0.60, 0.45, 0xB8860B, 0.97f);
        // parede esquerda
        poster(T_BULL, WALL_LEFT, 0.2, 0.75, 1.20, 0.80, 0x6D4C41, 0.97f);
        poster(T_CAL, WALL_LEFT, 1.45, 0.70, 0.30, 0.40, 0x455A64, 1.0f);
        poster(T_LAND, WALL_LEFT, -0.95, 0.95, 0.70, 0.52, 0x5D4037, 0.97f);
        // parede direita
        poster(T_LAND, WALL_RIGHT, -0.15, 0.95, 0.70, 0.52, 0x5D4037, 0.97f);
        poster(T_HAND, WALL_RIGHT, 3.2, 0.90, 0.32, 0.43, 0x1565C0, 0.97f);
        // parede dos pés
        poster(T_EYE, WALL_FOOT, 0.4, 0.75, 0.36, 0.60, 0x455A64, 0.97f);
        poster(T_HAND, WALL_FOOT, 1.35, 0.75, 0.40, 0.53, 0x1565C0, 0.97f);
        poster(T_LAND, WALL_FOOT, 2.2, 0.95, 0.70, 0.52, 0x5D4037, 0.97f);
        poster(T_CAL, WALL_FOOT, -0.45, 0.75, 0.30, 0.40, 0x455A64, 1.0f);
        // vista da janela e tela do monitor
        decorQuads.add(new DecorQuad(T_VIEW, new float[]{0, 0, 1, 1}, new Vec3(2.957, 0.90, 1.5),
                new Vec3(0, 0, 1.40), new Vec3(0, 1.0, 0), 1.0f));
        decorQuads.add(new DecorQuad(T_MON, new float[]{0, 0, 1, 1}, new Vec3(2.880, 0.19, -1.8),
                new Vec3(0, 0, 0.56), new Vec3(0, 0.32, 0), 1.0f));
    }

    private Item boxItem(Vec3 center, Vec3 size, int rgb) {
        return new Item(box, center, new Vec3(size.x, 0, 0), new Vec3(0, size.y, 0), new Vec3(0, 0, size.z), rgb);
    }

    /** Espelha somente a sala e seus objetos; o paciente permanece nas coordenadas originais. */
    private Item roomBoxItem(Vec3 center, Vec3 size, int rgb) {
        return boxItem(new Vec3(-center.x, center.y, center.z), size, rgb);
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

        tracker.getAxes(axes);
        applyLocomotion(dt, now);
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
            tracker.getAxes(axes);
        }
        Vec3 look = controller.consumeLookRequest();
        if (look != null) {
            // Botão "Olhar o ECG": vira a cabeça para a tela do aparelho.
            tracker.recenter(look.x, look.z);
            tracker.getAxes(axes);
            gaze = new Ray(eye, axes[2].scale(-1));
            controller.update(gaze);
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

        EcgSignal.Kind ek = controller.ecgSignal();
        if (ek != lastEcgKind || (ek.hasTrace() && now - lastEcgPaintNs >= 40_000_000L)) {
            ecgPainter.paint(ecgBmp, ek, now / 1e9);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ecgTex);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, ecgBmp, 0);
            lastEcgKind = ek;
            lastEcgPaintNs = now;
        }

        if (controller.patientVersion() != loadedPatientVersion) {   // botão "Paciente": troca malha e textura
            loadPatient();
            buildStaticScene();
        }
        if (now - lastClockNs >= 1_000_000_000L) {   // relógio de parede: ponteiros em dia
            Bitmap clock = DecorPainter.clock();
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decorTex[T_CLOCK]);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, clock, 0);
            clock.recycle();
            lastClockNs = now;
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
        GLES20.glUniform3f(uLightPos, LAMP_X, LAMP_Y - 0.05f, LAMP_Z);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
        for (Item it : staticItems) {
            drawItem(it, 1f);
        }
        drawPatient();
        drawDecorQuads();
        GLES20.glUseProgram(solidProg);
        drawTray(st);
        for (Lead l : Lead.values()) {
            drawElectrode(l);
        }
        drawEcgButton();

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
            Vec3 base = new Vec3(fp.x, Room.FLOOR_Y + 0.012, fp.z);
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

        // Tela do ECG, na face voltada para +z: a direita de quem a olha é +x.
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ecgTex);
        drawQuad(new float[]{0, 0, 1, 1}, EcgMachine.screenCenter(),
                new Vec3(EcgMachine.SCREEN_W, 0, 0), new Vec3(0, EcgMachine.SCREEN_H, 0), new Vec3(0, 0, 1),
                1f, 1f, 1f, 1f);

        // Halo da lâmpada pendente
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decorTex[T_GLOW]);
        drawBillboard(new float[]{0, 0, 1, 1}, new Vec3(LAMP_X, LAMP_Y, LAMP_Z), 1.0, right, up, back, 0.9f);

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

    /** Botão liga/desliga: anel cinza com miolo verde (ligado) ou vermelho (desligado); realça ao olhar. */
    private void drawEcgButton() {
        Vec3 c = EcgMachine.buttonCenter();
        double r = EcgMachine.BUTTON_RADIUS * (controller.hoverEcg() ? 1.35 : 1.0);
        Vec3 a = c.sub(new Vec3(0, 0, 0.012)), b = c.add(new Vec3(0, 0, 0.012));
        Vec3[] ring = Mat4.segmentAxes(a, b, r * 1.25, r * 1.25);
        drawMesh(cylinder, a, ring[0], ring[1], ring[2], controller.hoverEcg() ? 0xFFFFFF : 0x37474F, 1f);
        Vec3 a2 = c, b2 = c.add(new Vec3(0, 0, 0.016));
        Vec3[] core = Mat4.segmentAxes(a2, b2, r, r);
        drawMesh(cylinder, a2, core[0], core[1], core[2], controller.ecg().isOn() ? 0x00E676 : 0xD32F2F, 1f);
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
        drawPre(it.mesh, it.model, it.normalMat, it.rgb, alpha, it.unlit);
    }

    private void drawMesh(GpuMesh mesh, Vec3 o, Vec3 ax, Vec3 ay, Vec3 az, int rgb, float alpha) {
        drawPre(mesh, Mat4.basis(o, ax, ay, az), Mat4.normalMatrix(ax, ay, az), rgb, alpha, false);
    }

    private void drawPre(GpuMesh mesh, float[] model, float[] normalMat, int rgb, float alpha, boolean unlit) {
        mulInto(mvpScratch, vp, model);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpScratch, 0);
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0);
        GLES20.glUniform1f(uUnlit, unlit ? 1f : 0f);
        GLES20.glUniformMatrix3fv(uNormalMat, 1, false, normalMat, 0);
        GLES20.glUniform4f(uColor, ((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f, alpha);
        mesh.draw(aPos, aNormal);
    }

    /** Paciente texturizado (malha do modelo original). */
    private void drawPatient() {
        if (patientMesh == null) {
            return;
        }
        GLES20.glUseProgram(skinProg);
        GLES20.glUniform3f(kLightPos, LAMP_X, LAMP_Y - 0.05f, LAMP_Z);
        GLES20.glUniformMatrix4fv(kMvp, 1, false, vp, 0);
        GLES20.glUniform1i(kTex, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, patientTex);
        patientMesh.draw(kPos, kNormal, kUv);
    }

    /** Pôsteres, piso e forro (opacos, com escrita de profundidade). */
    private void drawDecorQuads() {
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(texProg);
        GLES20.glUniform1i(tTex, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        for (DecorQuad q : decorQuads) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, decorTex[q.tex]);
            drawQuad(q.uv, q.o, q.ax, q.ay, new Vec3(0, 0, 1), q.tint, q.tint, q.tint, 1f);
        }
        GLES20.glEnable(GLES20.GL_CULL_FACE);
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
