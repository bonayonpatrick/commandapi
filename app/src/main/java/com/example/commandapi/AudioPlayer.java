package com.example.commandapi;

import android.media.MediaPlayer;
import android.util.Log;

import java.io.File;
import java.io.IOException;

/** Plays one clip at a time. Called from the server thread; MediaPlayer callbacks arrive on the main thread. */
final class AudioPlayer {

    private static final String TAG = "AudioPlayer";

    private MediaPlayer player;

    synchronized boolean play(File file) {
        stop();
        MediaPlayer newPlayer = new MediaPlayer();
        player = newPlayer;
        try {
            newPlayer.setDataSource(file.getAbsolutePath());
            newPlayer.setOnPreparedListener(MediaPlayer::start);
            newPlayer.setOnCompletionListener(this::release);
            newPlayer.setOnErrorListener((mp, what, extra) -> {
                Log.e(TAG, "Playback error: " + what + ", " + extra);
                release(mp);
                return true;
            });
            newPlayer.prepareAsync();
            return true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Could not play " + file, e);
            release(newPlayer);
            return false;
        }
    }

    synchronized void stop() { release(player); }

    /** Releases only the given player, so a late callback from an old clip can't kill the new one. */
    private synchronized void release(MediaPlayer target) {
        if (target == null) return;
        target.release();
        if (player == target) player = null;
    }
}
