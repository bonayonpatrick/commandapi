package com.example.commandapi;

import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.util.Log;

import java.io.IOException;

/** Torch built on the Camera API. Holds the camera open while the torch is on. */
@SuppressWarnings("deprecation")
final class Flashlight {

    private static final String TAG = "Flashlight";

    private Camera camera;

    synchronized boolean turnOn() {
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
            return true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Could not turn the torch on", e);
            release();
            return false;
        }
    }

    synchronized void turnOff() {
        if (camera != null) {
            try {
                Camera.Parameters params = camera.getParameters();
                params.setFlashMode(Camera.Parameters.FLASH_MODE_OFF);
                camera.setParameters(params);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not switch the torch off cleanly", e);
            }
        }
        release();
    }

    synchronized void release() {
        MediaUtils.release(camera);
        camera = null;
    }
}
