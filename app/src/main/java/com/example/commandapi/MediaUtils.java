package com.example.commandapi;

import android.content.Context;
import android.hardware.Camera;
import android.media.MediaRecorder;
import android.os.Build;

import java.util.List;

/** Small helpers shared by the photo, video, audio and torch classes. */
@SuppressWarnings("deprecation")
final class MediaUtils {

    private MediaUtils() {}

    /** Index of the first camera facing the given way, or -1. */
    static int findCamera(int facing) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        int count = Camera.getNumberOfCameras();
        for (int i = 0; i < count; i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == facing) return i;
        }
        return -1;
    }

    /** Rotation (0/90/180/270) that makes a photo or video come out upright for the current device orientation. */
    static int captureRotation(int cameraId, int deviceOrientation) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(cameraId, info);
        boolean front = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
        return (front ? info.orientation - deviceOrientation + 360 : info.orientation + deviceOrientation) % 360;
    }

    /** Switches the torch on, or the normal flash when allowed. Returns false if the camera has neither. */
    static boolean enableFlash(Camera.Parameters params, boolean allowFlashOn) {
        List<String> modes = params.getSupportedFlashModes(); // null when there is no flash
        if (modes == null) return false;
        if (modes.contains(Camera.Parameters.FLASH_MODE_TORCH)) params.setFlashMode(Camera.Parameters.FLASH_MODE_TORCH);
        else if (allowFlashOn && modes.contains(Camera.Parameters.FLASH_MODE_ON)) params.setFlashMode(Camera.Parameters.FLASH_MODE_ON);
        else return false;
        return true;
    }

    /** Stops the preview and releases the camera. Safe to call with null or a camera in a bad state. */
    static void release(Camera camera) {
        if (camera == null) return;
        try {
            camera.stopPreview();
        } catch (RuntimeException ignored) { }
        camera.release();
    }

    static MediaRecorder newMediaRecorder(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new MediaRecorder(context) : new MediaRecorder();
    }
}
