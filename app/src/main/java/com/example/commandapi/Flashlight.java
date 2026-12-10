package com.example.commandapi;

import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;

/** Torch built on the Camera API. Holds the camera open while the torch is on. */
@SuppressWarnings("deprecation")
final class Flashlight {

    private static final String TAG = "Flashlight";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoOff = this::turnOff;
    private Camera camera;

    synchronized boolean turnOn() throws IOException {
        try {
            if (camera == null) {
                int cameraId = MediaUtils.findCamera(Camera.CameraInfo.CAMERA_FACING_BACK);
                if (cameraId < 0) return false;
                camera = Camera.open(cameraId);
                camera.setPreviewTexture(new SurfaceTexture(0)); // some devices won't light the torch without a preview surface
                camera.startPreview();
            }
            Camera.Parameters params = camera.getParameters();
            if (!MediaUtils.enableFlash(params, false)) {
                release(); // no torch on this device: don't keep the camera locked for nothing
                return false;
            }
            camera.setParameters(params);
            scheduleAutoOff();
            return true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Could not turn the torch on", e);
            release();
            throw e;
        }
    }

    /** Switches the torch off and frees the camera. Returns false if the torch was not on. Never throws: it also runs from a timer. */
    synchronized boolean turnOff() {
        boolean wasOn = camera != null;
        if (wasOn) {
            try {
                Camera.Parameters params = camera.getParameters();
                params.setFlashMode(Camera.Parameters.FLASH_MODE_OFF);
                camera.setParameters(params);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not switch the torch off cleanly", e); // releasing the camera below turns it off anyway
            }
        }
        release();
        return wasOn;
    }

    synchronized void release() {
        handler.removeCallbacks(autoOff);
        MediaUtils.release(camera);
        camera = null;
    }

    /** A torch someone forgot about would drain the battery for hours. Sending "torch on" again restarts the timer. */
    private void scheduleAutoOff() {
        handler.removeCallbacks(autoOff);
        if (Config.TORCH_TIMEOUT_MS > 0) handler.postDelayed(autoOff, Config.TORCH_TIMEOUT_MS);
    }
}
