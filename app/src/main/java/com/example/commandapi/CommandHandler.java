package com.example.commandapi;

import android.content.Context;
import android.hardware.Camera;
import android.util.Log;
import android.os.PowerManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Handles one request per connection: one JSON line, e.g. {"command":"torch","state":true},
 * optionally followed by raw data (audio_play). The reply (JPEG, video, audio or JSON text) is written
 * back and the socket is closed. Commands without a reply write nothing.
 */
@SuppressWarnings("deprecation")
final class CommandHandler {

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

    void handle(Socket socket) {
        requestLock.acquire(Config.REQUEST_WAKE_LOCK_MS); // the CPU must stay awake until this request is finished, even without the service-wide lock

        try (Socket s = socket) {
            s.setSoTimeout(Config.SOCKET_TIMEOUT_MS); // a silent client must not block the server forever
            InputStream in = new BufferedInputStream(s.getInputStream(), Config.BUFFER_SIZE);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), Config.BUFFER_SIZE);

            String line = readLine(in);
            if (line == null) return;
            JSONObject cmd = new JSONObject(line);
            if (!isAuthorized(cmd)) {
                Log.w(TAG, "Rejected a command with a missing or wrong token");
                return;
            }
            dispatch(cmd.getString("command"), cmd, in, out);
            out.flush();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // the service is stopping
        } catch (Exception e) {
            Log.e(TAG, "Request failed", e); // affects only this client
        } finally {
            requestLock.release();
        }
    }

    /** Frees the torch and the player. Called once, when the server stops. */
    void release() {
        flashlight.release();
        audioPlayer.stop();
    }

    private void dispatch(String command, JSONObject cmd, InputStream in, OutputStream out)
            throws IOException, JSONException, InterruptedException {
        Log.d(TAG, "Command: " + command);
        switch (command) {
            case "camera": camera(cmd, out); break;
            case "torch": torch(cmd.getBoolean("state")); break;
            case "video_record": videoRecord(cmd, out); break;
            case "audio_record": audioRecord(cmd, out); break;
            case "audio_play": audioPlay(in); break;
            case "battery_info": writeText(out, BatteryInfoHelper.getBatteryInfoJson(context)); break;
            case "volume_get": writeText(out, VolumeHelper.getVolumeJson(context)); break;
            case "volume_set": volumeSet(cmd, out); break;
            default: Log.w(TAG, "Unknown command: " + command);
        }
    }

    // ---- commands ----

    private void camera(JSONObject cmd, OutputStream out) throws IOException, InterruptedException {
        int facing = facingOf(cmd.optString("face", "back"));
        if (facing < 0) return;
        flashlight.release(); // the torch holds the camera
        byte[] jpeg = photoCapture.take(facing, cmd.optBoolean("flash"), cmd.optInt("exposure"));
        if (jpeg != null) out.write(jpeg);
    }

    private void torch(boolean on) {
        if (on) flashlight.turnOn();
        else flashlight.turnOff();
    }

    private void videoRecord(JSONObject cmd, OutputStream out) throws IOException, JSONException, InterruptedException {
        int facing = facingOf(cmd.optString("face", "back"));
        if (facing < 0) return;
        int seconds = seconds(cmd);
        flashlight.release();
        File file = cacheFile("video.mp4");
        if (videoCapture.record(file, facing, seconds, cmd.optBoolean("flash"))) sendAndDelete(file, out);
    }

    private void audioRecord(JSONObject cmd, OutputStream out) throws IOException, JSONException, InterruptedException {
        File file = cacheFile("recording.m4a");
        if (audioRecorder.record(file, seconds(cmd))) sendAndDelete(file, out);
    }

    /** Everything after the command line is the audio file; the client signals the end by closing its side. */
    private void audioPlay(InputStream in) throws IOException {
        audioPlayer.stop(); // the previous clip may still be reading the file we are about to overwrite
        File file = cacheFile("playback.audio");
        long size;
        try (OutputStream fileOut = new FileOutputStream(file)) {
            size = copy(in, fileOut, Config.MAX_UPLOAD_BYTES);
        } catch (IOException e) {
            file.delete();
            throw e;
        }
        if (size > 0) audioPlayer.play(file);
    }

    private void volumeSet(JSONObject cmd, OutputStream out) throws IOException, JSONException {
        String result = cmd.has("percent")
                ? VolumeHelper.setVolumePercentJson(context, cmd.getInt("percent"))
                : VolumeHelper.setVolumeJson(context, cmd.getInt("level"));
        writeText(out, result);
    }

    // ---- helpers ----

    private static int facingOf(String face) {
        switch (face) {
            case "back": return Camera.CameraInfo.CAMERA_FACING_BACK;
            case "front": return Camera.CameraInfo.CAMERA_FACING_FRONT;
            default:
                Log.w(TAG, "Unknown camera face: " + face);
                return -1;
        }
    }

    /** The requested duration, kept between 1 second and the configured maximum. */
    private static int seconds(JSONObject cmd) throws JSONException {
        return Math.max(1, Math.min(cmd.getInt("duration"), Config.MAX_RECORD_SECONDS));
    }

    private File cacheFile(String name) { return new File(context.getCacheDir(), name); }

    private static boolean isAuthorized(JSONObject cmd) {
        if (Config.AUTH_TOKEN.isEmpty()) return true;
        byte[] expected = Config.AUTH_TOKEN.getBytes(StandardCharsets.UTF_8);
        byte[] given = cmd.optString("token").getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, given);
    }

    private static void writeText(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Streams the file to the client, then deletes it so recordings don't pile up on the phone. */
    private static void sendAndDelete(File file, OutputStream out) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            copy(in, out, Long.MAX_VALUE);
        } finally {
            file.delete();
        }
    }

    /**
     * Reads one line byte by byte. A BufferedReader would read ahead and swallow the start of any data
     * that follows the command line (the audio in audio_play). Returns null if the client sent nothing.
     */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
            if (line.size() >= Config.MAX_COMMAND_BYTES) throw new IOException("Command line too long");
            line.write(b);
        }
        if (b == -1 && line.size() == 0) return null;
        return new String(line.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    /** Copies in to out and returns the byte count. Throws if more than limit bytes arrive. */
    private static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[Config.BUFFER_SIZE];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > limit) throw new IOException("More than " + limit + " bytes received");
            out.write(buffer, 0, n);
        }
        return total;
    }
}
