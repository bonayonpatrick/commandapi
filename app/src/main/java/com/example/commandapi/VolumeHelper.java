package com.example.commandapi;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

/** Reads and sets the media (music) volume. Every method returns a JSON string and never throws. */
final class VolumeHelper {

    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static final String STREAM_NAME = "music";

    private VolumeHelper() {}

    static JSONObject getVolume(Context context) throws JSONException {
        AudioManager am = audioManager(context);
        if (am == null) return JsonUtils.error("AudioManager unavailable");
        try {
            int current = am.getStreamVolume(STREAM);
            int max = am.getStreamMaxVolume(STREAM);

            JSONObject json = new JSONObject();
            json.put("stream", STREAM_NAME);
            json.put("current", current);
            json.put("max", max);
            json.put("min", minVolume(am));
            json.put("percent", percent(current, max));
            json.put("volumeFixed", isVolumeFixed(am));
            return json;
        } catch (Exception e) {
            return JsonUtils.error(e);
        }
    }

    /** Sets the volume to a level, clamped to what the device supports. */
    static JSONObject setVolume(Context context, int level) throws JSONException {
        AudioManager am = audioManager(context);
        if (am == null) return JsonUtils.error("AudioManager unavailable");
        if (isVolumeFixed(am)) return JsonUtils.error("Device volume is fixed");
        try {
            int max = am.getStreamMaxVolume(STREAM);
            int applied = Math.max(minVolume(am), Math.min(level, max));
            am.setStreamVolume(STREAM, applied, AudioManager.FLAG_SHOW_UI);
            int actual = am.getStreamVolume(STREAM); // Android can refuse, so read it back

            JSONObject json = new JSONObject();
            json.put("stream", STREAM_NAME);
            json.put("requested", level);
            json.put("applied", applied);
            json.put("actual", actual);
            json.put("max", max);
            json.put("percent", percent(actual, max));
            json.put("success", actual == applied);
            if (actual != applied) json.put("error", "Android did not apply requested volume");
            return json;
        } catch (SecurityException e) {
            return JsonUtils.error("Permission denied: " + e.getMessage());
        } catch (Exception e) {
            return JsonUtils.error(e);
        }
    }

    /** Sets the volume as a percentage (0-100). */
    static JSONObject setVolumePercent(Context context, int percent) throws JSONException {
        AudioManager am = audioManager(context);
        if (am == null) return JsonUtils.error("AudioManager unavailable");
        int clamped = Math.max(0, Math.min(percent, 100));
        return setVolume(context, Math.round(am.getStreamMaxVolume(STREAM) * clamped / 100f));
    }

    private static AudioManager audioManager(Context context) {
        return (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    /** isVolumeFixed() needs Android 5.0; older versions have no fixed-volume devices to report. */
    private static boolean isVolumeFixed(AudioManager am) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && am.isVolumeFixed();
    }

    private static int minVolume(AudioManager am) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? am.getStreamMinVolume(STREAM) : 0;
    }

    private static double percent(int value, int max) { return max > 0 ? value * 100.0 / max : 0; }
}
