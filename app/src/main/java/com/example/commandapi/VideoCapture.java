package com.example.commandapi;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.media.CamcorderProfile;
import android.media.MediaRecorder;
import android.util.Log;

import java.io.File;
import java.io.IOException;

@SuppressWarnings("deprecation")
final class VideoCapture {

    private static final String TAG = "VideoCapture";

    private final Context context;
    private final DeviceOrientation orientation;

    VideoCapture(Context context, DeviceOrientation orientation) {
        this.context = context;
        this.orientation = orientation;
    }

    /** Records video into the file, blocking until it is finished. Returns true if the file is complete. */
    boolean record(File file, int facing, int seconds, boolean useFlash) throws InterruptedException, IOException {
        int cameraId = MediaUtils.findCamera(facing);
        CamcorderProfile profile = cameraId < 0 ? null : pickProfile(cameraId);
        if (profile == null) {
            Log.w(TAG, "No camera or recording profile for facing " + facing);
            return false;
        }

        Camera camera = null;
        MediaRecorder recorder = null;
        boolean success = false;
        try {
            camera = Camera.open(cameraId);
            Camera.Parameters params = camera.getParameters();
            if (useFlash && !MediaUtils.enableFlash(params, false)) Log.w(TAG, "Torch not supported on this camera");
            camera.setParameters(params);

            camera.setPreviewTexture(new SurfaceTexture(10)); // hidden preview while the app still owns the camera
            camera.startPreview();
            camera.unlock(); // only now hand the camera to the recorder

            recorder = MediaUtils.newMediaRecorder(context);
            recorder.setCamera(camera);
            recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            recorder.setVideoSource(MediaRecorder.VideoSource.CAMERA);
            recorder.setProfile(profile);
            recorder.setOrientationHint(MediaUtils.captureRotation(cameraId, orientation.read()));
            recorder.setOutputFile(file.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            Thread.sleep(seconds * 1000L);
            recorder.stop(); // throws if nothing valid was recorded
            success = true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Recording failed", e);
            release(recorder, camera);
            file.delete();
            throw e;
        } finally {
            release(recorder, camera);
            if (!success) file.delete();
        }
        return success;
    }

    /** 480p if the camera has it, otherwise the lowest quality it offers. */
    private static CamcorderProfile pickProfile(int cameraId) {
        for (int quality : new int[] {CamcorderProfile.QUALITY_480P, CamcorderProfile.QUALITY_LOW}) {
            if (CamcorderProfile.hasProfile(cameraId, quality)) return CamcorderProfile.get(cameraId, quality);
        }
        return null;
    }

    private static void release(MediaRecorder recorder, Camera camera) {
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (RuntimeException e) {
                Log.w(TAG, "reset() failed", e);
            }
            recorder.release();
        }
        MediaUtils.release(camera);
    }
}
