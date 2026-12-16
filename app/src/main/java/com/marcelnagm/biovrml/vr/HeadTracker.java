package com.marcelnagm.biovrml.vr;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

import com.marcelnagm.biovrml.core.Vec3;

/**
 * Orientação da cabeça a partir do giroscópio (vetor de rotação). Devolve os eixos da cabeça
 * (direita, cima, trás) no sistema da cena (x = esquerda do paciente, y = cima, z = pés),
 * já com o "recentrar" aplicado para o usuário olhar para o paciente ao trocar de posição.
 */
final class HeadTracker implements SensorEventListener {
    private final SensorManager sensorManager;
    private final Sensor sensor;
    private final Object lock = new Object();
    private final float[] r9 = new float[9];
    private final float[] values4 = new float[4];

    private int displayRotation = Surface.ROTATION_90;
    // Eixos "crus" na cena, antes do deslocamento de guinada.
    private Vec3 rawRight = new Vec3(1, 0, 0);
    private Vec3 rawUp = new Vec3(0, 1, 0);
    private Vec3 rawBack = new Vec3(0, 0, 1);
    private boolean haveSample;
    private double yaw;
    private boolean recenterPending = true;
    private double desiredHx = 1, desiredHz = 0;

    HeadTracker(Context context) {
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor s = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (s == null) {
            s = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        }
        sensor = s;
    }

    boolean isAvailable() {
        return sensor != null;
    }

    void setDisplayRotation(int rotation) {
        synchronized (lock) {
            displayRotation = rotation;
        }
    }

    void start() {
        if (sensor != null) {
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST);
        }
    }

    void stop() {
        sensorManager.unregisterListener(this);
    }

    /** Faz a direção atual do olhar passar a apontar para (hx, hz) na cena. */
    void recenter(double hx, double hz) {
        synchronized (lock) {
            desiredHx = hx;
            desiredHz = hz;
            recenterPending = true;
            applyRecenterIfPossible();
        }
    }

    private void applyRecenterIfPossible() {
        if (!haveSample || !recenterPending) {
            return;
        }
        Vec3 f = rawBack.scale(-1);
        double phi = Math.atan2(f.z, f.x);
        double psi = Math.atan2(desiredHz, desiredHx);
        yaw = phi - psi;
        recenterPending = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        int n = Math.min(4, event.values.length);
        System.arraycopy(event.values, 0, values4, 0, n);
        SensorManager.getRotationMatrixFromVector(r9, values4);

        // Eixos do aparelho no mundo do sensor (Z para cima), linhas de R x colunas.
        double[] dx = {r9[0], r9[3], r9[6]};
        double[] dy = {r9[1], r9[4], r9[7]};
        double[] dz = {r9[2], r9[5], r9[8]};

        double[] right, up;
        synchronized (lock) {
            switch (displayRotation) {
                // ROTATION_90: aparelho girado 90° anti-horário (topo para a esquerda do usuário):
                // o lado "direita" da tela é -Y do aparelho e o "cima" da tela é +X.
                case Surface.ROTATION_90:
                    right = neg(dy);
                    up = dx;
                    break;
                // ROTATION_270: girado 90° horário (topo para a direita): direita = +Y, cima = -X.
                case Surface.ROTATION_270:
                    right = dy;
                    up = neg(dx);
                    break;
                case Surface.ROTATION_180:
                    right = neg(dx);
                    up = neg(dy);
                    break;
                default:
                    right = dx;
                    up = dy;
                    break;
            }
            // Sensor (X, Y, Z-cima) -> cena (x, y-cima, z) = (X, Z, -Y); mantém a lateralidade.
            rawRight = toScene(right);
            rawUp = toScene(up);
            rawBack = toScene(dz);
            haveSample = true;
            applyRecenterIfPossible();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** Copia os eixos atuais da cabeça (com guinada de recentralização) para os vetores de saída. */
    void getAxes(Vec3[] out) {
        synchronized (lock) {
            out[0] = rotateY(rawRight, yaw);
            out[1] = rotateY(rawUp, yaw);
            out[2] = rotateY(rawBack, yaw);
        }
    }

    private static double[] neg(double[] v) {
        return new double[]{-v[0], -v[1], -v[2]};
    }

    private static Vec3 toScene(double[] v) {
        return new Vec3(v[0], v[2], -v[1]);
    }

    /** Gira em torno do eixo y por "a" de modo que o rumo atan2(z, x) passe de phi para phi - a. */
    private static Vec3 rotateY(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }
}
