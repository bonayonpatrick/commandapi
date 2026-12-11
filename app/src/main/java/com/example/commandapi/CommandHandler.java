package com.example.commandapi;

import android.content.Context;
import android.hardware.Camera;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Runs commands and builds their JSON answer: {"success":true,"command":"camera","filename":"camera.jpg","filesize":48213}.
 * To add a command: add a case to execute() and write the method. Throw to fail: the exception text becomes "message".
 */
@SuppressWarnings("deprecation")
final class CommandHandler {

    /** Keeps the CPU awake until closed. */
    interface AwakeLock extends AutoCloseable {
        @Override
        void close();
    }

    private static final String TAG = "CommandHandler";

    private final Context context;
    private final PowerManager.WakeLock requestLock;
    private final Flashlight flashlight = new Flashlight();
    private final AudioPlayer audioPlayer = new AudioPlayer();
    private final PhotoCapture photoCapture;
    private final VideoCapture videoCapture;
    private final AudioRecorder audioRecorder;

    CommandHandler(Context context, DeviceOrientation orientation) {
        this.context = context;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        this.requestLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CommandService:request");
        this.requestLock.setReferenceCounted(false);
        this.photoCapture = new PhotoCapture(orientation);
        this.videoCapture = new VideoCapture(context, orientation);
        this.audioRecorder = new AudioRecorder(context);
    }

    /** Hold this while a request is served, even when Config.KEEP_CPU_AWAKE is off. The timeout means a bug can never keep the CPU awake forever. */
    AwakeLock keepAwake() {
        requestLock.acquire(Config.REQUEST_WAKE_LOCK_MS);
        return requestLock::release;
    }

    /** Frees the torch and the player. Called once, when the server stops. */
    void release() {
        flashlight.release();
        audioPlayer.stop();
    }

    /** A file in the cache folder, or null if the name is not a plain file name (no folders, no ".."). */
    File cacheFile(String name) {
        boolean plain = !name.isEmpty() && !name.equals(".") && !name.equals("..") && name.indexOf('/') < 0 && name.indexOf('\\') < 0;
        return plain ? new File(context.getCacheDir(), name) : null;
    }

    /** Runs one command and always returns the answer. "in" is the connection: audio_play reads the audio from it. */
    JSONObject execute(JSONObject cmd, InputStream in) throws InterruptedException {
        String command = cmd.optString("command");
        JSONObject response = new JSONObject();
        try {
            response.put("success", false).put("command", command);
            Log.d(TAG, "Command: " + command);
            switch (command) {
                case "camera":       saved(response, camera(cmd)); break;
                case "camera_get_exposure": response.put("message", cameraGetExposure(cmd)).put("success", true); break;
                case "video_record": saved(response, videoRecord(cmd)); break;
                case "audio_record": saved(response, audioRecord(cmd)); break;
                case "torch":        torch(cmd.getBoolean("state")); response.put("success", true); break;
                case "audio_play":   audioPlay(cmd, in); response.put("success", true); break;
                case "battery_info": response.put("message", BatteryInfoHelper.getBatteryInfo(context)).put("success", true); break;
                case "volume_get":   response.put("message", VolumeHelper.getVolume(context)).put("success", true); break;
                case "volume_set":   response.put("message", volumeSet(cmd)).put("success", true); break;
                default:             Log.w(TAG, "Unknown command: " + command);
            }
        } catch (InterruptedException e) {
            throw e; // the service is stopping
        } catch (Exception e) {
            Log.e(TAG, command + " failed", e);
            fail(response, e.getMessage());
        }
        return response;
    }

    // ---- commands: return the saved file name or nothing, and throw to fail ----

    private File camera(JSONObject cmd) throws IOException, InterruptedException {
        int facing = facingOf(cmd);
        flashlight.release(); // the torch holds the camera
        byte[] jpeg = photoCapture.take(facing, cmd.optBoolean("flash"), cmd.optInt("exposure"));
        if (jpeg == null) throw new IllegalStateException("Photo failed: the camera is busy, blocked or has no permission");
        File file = cacheFile("camera.jpg");
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(jpeg);
        } catch (IOException e) {
            file.delete(); // don't leave half a photo behind
            throw e;
        }
        return file;
    }

    /** The minimum and maximum exposure values the camera accepts for "exposure" in the camera command. */
    private JSONObject cameraGetExposure(JSONObject cmd) throws JSONException {
        int facing = facingOf(cmd);
        flashlight.release(); // the torch holds the camera
        return photoCapture.exposureRange(facing);
    }

    private File videoRecord(JSONObject cmd) throws IOException, JSONException, InterruptedException {
        int facing = facingOf(cmd);
        int seconds = seconds(cmd);
        flashlight.release();
        File file = cacheFile("video.mp4");
        if (!videoCapture.record(file, facing, seconds, cmd.optBoolean("flash"))) {
            throw new IllegalStateException("Recording failed: the camera or microphone is unavailable");
        }
        return file;
    }

    private File audioRecord(JSONObject cmd) throws IOException, JSONException, InterruptedException {
        File file = cacheFile("recording.m4a");
        if (!audioRecorder.record(file, seconds(cmd))) throw new IllegalStateException("Recording failed: the microphone is unavailable");
        return file;
    }

    private void torch(boolean on) throws IOException {
        if (on) {
            if (!flashlight.turnOn()) throw new IllegalStateException("This phone has no torch");
            return;
        }
        if (!flashlight.turnOff()) throw new IllegalStateException("The torch was not on");
    }

    /** Everything after the command line is the audio file; the client signals the end by closing its side. */
    private void audioPlay(JSONObject cmd, InputStream in) throws IOException, JSONException {
        File file = cacheFile(cmd.getString("filename"));
        if (file == null) throw new IllegalArgumentException("Invalid filename: use a plain file name");
        audioPlayer.stop(); // the previous clip may still be reading the file we are about to overwrite
        long size;
        try (OutputStream out = new FileOutputStream(file)) {
            size = IoUtils.copy(in, out, Config.MAX_UPLOAD_BYTES, Config.UPLOAD_TIMEOUT_MS);
        } catch (IOException e) {
            file.delete();
            throw e;
        }
        if (size == 0) {
            file.delete();
            throw new IllegalStateException("No audio received");
        }
        if (!audioPlayer.play(file)) throw new IllegalStateException("Could not play the audio");
    }

    private JSONObject volumeSet(JSONObject cmd) throws JSONException {
        if (cmd.has("percent")) return VolumeHelper.setVolumePercent(context, cmd.getInt("percent"));
        return VolumeHelper.setVolume(context, cmd.getInt("level"));
    }

    // ---- helpers ----

    /** Adds the saved file's name and its size in bytes ("filesize"). */
    private static void saved(JSONObject response, File file) throws JSONException {
        response.put("filename", file.getName()).put("filesize", file.length()).put("success", true);
    }

    private static void fail(JSONObject response, String message) {
        try {
            if (message != null) response.put("message", message);
        } catch (JSONException ignored) { }
    }

    private static int facingOf(JSONObject cmd) {
        String face = cmd.optString("face", "back");
        if (face.equals("back")) return Camera.CameraInfo.CAMERA_FACING_BACK;
        if (face.equals("front")) return Camera.CameraInfo.CAMERA_FACING_FRONT;
        throw new IllegalArgumentException("Unknown face \"" + face + "\", use \"back\" or \"front\"");
    }

    /** The requested duration, kept between 1 second and the configured maximum. */
    private static int seconds(JSONObject cmd) throws JSONException {
        return Math.max(1, Math.min(cmd.getInt("duration"), Config.MAX_RECORD_SECONDS));
    }
}
