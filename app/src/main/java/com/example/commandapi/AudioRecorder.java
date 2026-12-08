package com.example.commandapi;

import android.content.Context;
import android.media.MediaRecorder;
import android.util.Log;

import java.io.File;
import java.io.IOException;

final class AudioRecorder {

    private static final String TAG = "AudioRecorder";

    private final Context context;

    AudioRecorder(Context context) { this.context = context; }

    /** Records the microphone into the file (AAC in .m4a), blocking until done. Returns true if the file is complete. */
    boolean record(File file, int seconds) throws InterruptedException, IOException {
        MediaRecorder recorder = MediaUtils.newMediaRecorder(context);
        boolean success = false;
        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(file.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            Thread.sleep(seconds * 1000L);
            recorder.stop(); // throws if nothing valid was recorded
            success = true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Recording failed", e); // e.g. microphone permission missing or microphone busy
            recorder.release();
            file.delete();
            throw e;
        } finally {
            recorder.release();
            if (!success) file.delete();
        }
        return success;
    }
}
