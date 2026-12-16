package com.marcelnagm.biovrml.vr;

import android.app.Activity;
import android.Manifest;
import android.content.pm.PackageManager;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import com.marcelnagm.biovrml.R;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Config;
import com.google.ar.core.Session;

/**
 * Tela única do app. Controles:
 *  - Toque curto na tela (ou o botão do Cardboard / botão A de um controle) = pegar, posicionar, apertar botões do
 *    painel e, olhando para o chão, ir até o ponto marcado.
 *  - Segurar a tela (ou o botão A) = andar na direção do olhar. O direcional analógico de um controle também anda.
 *  - Volume +: alterna entre VR estéreo (lado a lado) e tela única.
 */
public class MainActivity extends Activity {
    private static final int CAMERA_PERMISSION_REQUEST = 7001;
    private GLSurfaceView surface;
    private HeadTracker tracker;
    private VrRenderer renderer;
    private Session arSession;
    private boolean userRequestedInstall = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        tracker = new HeadTracker(this);
        if (!tracker.isAvailable()) {
            Toast.makeText(this, R.string.no_gyroscope, Toast.LENGTH_LONG).show();
        }
        renderer = new VrRenderer(tracker, getResources().getConfiguration().fontScale);

        surface = new GLSurfaceView(this);
        surface.setEGLContextClientVersion(2);
        surface.setPreserveEGLContextOnPause(true);
        surface.setRenderer(renderer);
        surface.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        renderer.onTouchDown();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        renderer.onTouchUp();
                        break;
                    default:
                        break;
                }
                return true;
            }
        });
        setContentView(surface);
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersive();
        tracker.setDisplayRotation(getWindowManager().getDefaultDisplay().getRotation());
        if (!startArCore()) {
            tracker.start();
        }
        surface.onResume();
    }

    @Override
    protected void onPause() {
        if (arSession != null) {
            arSession.pause();
            renderer.setArSession(null);
        }
        tracker.stop();
        surface.onPause();
        super.onPause();
    }

    private boolean startArCore() {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST);
            return false;
        }
        try {
            ArCoreApk.InstallStatus status = ArCoreApk.getInstance().requestInstall(this, userRequestedInstall);
            if (status == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                userRequestedInstall = false;
                return false;
            }
            if (arSession == null) {
                arSession = new Session(this);
                Config config = new Config(arSession);
                config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
                arSession.configure(config);
            }
            arSession.resume();
            renderer.setArSession(arSession);
            return true;
        } catch (Exception e) {
            Toast.makeText(this, "ARCore indisponível; usando sensores: " + e.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_PERMISSION_REQUEST
                && (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this, "A câmera é necessária para rastrear sua caminhada com ARCore.",
                    Toast.LENGTH_LONG).show();
        } else if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (startArCore()) {
                tracker.stop();
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersive();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
                renderer.toggleStereo();
                Toast.makeText(this, renderer.isStereo() ? R.string.mode_stereo : R.string.mode_mono,
                        Toast.LENGTH_SHORT).show();
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount() == 0) {
                    renderer.onTouchDown();
                }
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                renderer.onTouchUp();
                return true;
            default:
                return super.onKeyUp(keyCode, event);
        }
    }

    /** Direcional analógico de um controle Bluetooth: anda pela sala. */
    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            renderer.setStick(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y));
            return true;
        }
        return super.onGenericMotionEvent(event);
    }

    private void enterImmersive() {
        surface.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
}
