package com.example.commandapi;

import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

@SuppressWarnings("deprecation")
final class PhotoCapture {

    private static final String TAG = "PhotoCapture";

    private final DeviceOrientation orientation;

    PhotoCapture(DeviceOrientation orientation) { this.orientation = orientation; }

    /** Takes one photo with the camera facing the given way. Returns the JPEG bytes, or null on failure. */
    byte[] take(int facing, boolean useFlash, int exposure) throws InterruptedException, IOException {
        int cameraId = MediaUtils.findCamera(facing);
        if (cameraId < 0) {
            Log.w(TAG, "No camera facing " + facing);
            return null;
        }

        Camera camera = null;
        try {
            camera = Camera.open(cameraId); // throws RuntimeException if the camera is busy or blocked
            camera.setPreviewTexture(new SurfaceTexture(0)); // hidden preview target
            camera.setParameters(buildParameters(camera, cameraId, useFlash, exposure));
            camera.startPreview();
            Thread.sleep(Config.PREVIEW_SETTLE_MS);

            BlockingQueue<byte[]> result = new ArrayBlockingQueue<>(1);
            // The callback runs on the main thread, so it only hands the bytes over
            camera.takePicture(null, null, (data, cam) -> result.offer(data != null ? data : new byte[0])); // null would throw on the main thread
            byte[] jpeg = result.poll(Config.CAPTURE_TIMEOUT_SEC, TimeUnit.SECONDS);
            return jpeg != null && jpeg.length > 0 ? jpeg : null;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Photo failed", e);
            MediaUtils.release(camera);
            throw e;
        } finally {
            MediaUtils.release(camera);
        }
    }

    /** The exposure compensation range of the camera facing the given way: {"min":-12,"max":12,"step":0.166...}. Throws if there is no such camera or it is busy. */
    JSONObject exposureRange(int facing) throws JSONException {
        int cameraId = MediaUtils.findCamera(facing);
        if (cameraId < 0) throw new IllegalStateException("No camera facing that way");

        Camera camera = null;
        try {
            camera = Camera.open(cameraId); // throws RuntimeException if the camera is busy or blocked
            Camera.Parameters params = camera.getParameters();
            return new JSONObject()
                    .put("min", params.getMinExposureCompensation())
                    .put("max", params.getMaxExposureCompensation())
                    .put("step", params.getExposureCompensationStep());
        } finally {
            MediaUtils.release(camera);
        }
    }

    private Camera.Parameters buildParameters(Camera camera, int cameraId, boolean useFlash, int exposure) throws InterruptedException {
        Camera.Parameters params = camera.getParameters();
        if (useFlash) MediaUtils.enableFlash(params, true);

        // Exposure is applied only when it is inside the range this camera supports
        boolean exposureInRange = exposure >= params.getMinExposureCompensation() && exposure <= params.getMaxExposureCompensation();
        if (exposureInRange) params.setExposureCompensation(exposure);

        String focus = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE;
        List<String> focusModes = params.getSupportedFocusModes();
        if (focusModes != null && focusModes.contains(focus)) params.setFocusMode(focus);

        Camera.Size size = closestPictureSize(params.getSupportedPictureSizes());
        params.setPictureSize(size.width, size.height);
        params.setRotation(MediaUtils.captureRotation(cameraId, orientation.read()));
        return params;
    }

    /** The supported size nearest to the target, because setting an unsupported size makes setParameters() fail. */
    private static Camera.Size closestPictureSize(List<Camera.Size> sizes) {
        return Collections.min(sizes, (a, b) -> Integer.compare(distance(a), distance(b)));
    }

    private static int distance(Camera.Size size) {
        return Math.abs(size.width - Config.PHOTO_WIDTH) + Math.abs(size.height - Config.PHOTO_HEIGHT);
    }
}
