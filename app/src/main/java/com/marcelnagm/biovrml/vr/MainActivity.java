package com.marcelnagm.biovrml.vr;

import android.Manifest;
import android.app.Activity;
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

/**
 * Tela única do app. Controles:
 *  - Toque curto na tela (ou o botão do Cardboard / botão A de um controle) = pegar, posicionar, apertar botões do
 *    painel e, olhando para o chão, ir até o ponto marcado.
 *  - Segurar a tela (ou o botão A) = andar na direção do olhar. O direcional analógico de um controle também anda.
 *  - Andar de verdade: o GPS acompanha seu deslocamento e move o examinador na sala (precisa de permissão de
 *    localização e céu aberto/janela). Volume -: liga/pausa o GPS.
 *  - Volume +: alterna entre VR estéreo (lado a lado) e tela única.
 */
public class MainActivity extends Activity {
    private GLSurfaceView surface;
    private HeadTracker tracker;
    private VrRenderer renderer;
    private GpsWalker gps;
    private static final int REQ_LOCATION = 7;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        tracker = new HeadTracker(this);
        if (!tracker.isAvailable()) {
            Toast.makeText(this, R.string.no_gyroscope, Toast.LENGTH_LONG).show();
        }
        renderer = new VrRenderer(tracker, getResources().getConfiguration().fontScale);
        gps = new GpsWalker(this);
        renderer.setGps(gps);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
        }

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
        surface.onResume();
        tracker.start();
        startGps();
    }

    @Override
    protected void onPause() {
        tracker.stop();
        gps.stop();
        surface.onPause();
        super.onPause();
    }

    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (gps.start()) {
            Toast.makeText(this, R.string.gps_waiting, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, R.string.gps_off, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startGps();
            } else {
                Toast.makeText(this, R.string.gps_denied, Toast.LENGTH_LONG).show();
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
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                if (!gps.isRunning()) {
                    startGps();
                    return true;
                }
                Toast.makeText(this, gps.toggleEnabled() ? R.string.gps_on : R.string.gps_paused,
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
