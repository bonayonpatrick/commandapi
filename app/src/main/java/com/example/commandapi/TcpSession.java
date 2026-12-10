package com.example.commandapi;

import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One TCP client, one request per connection: a JSON line, e.g. {"command":"torch","state":true}, answered by one JSON object.
 * audio_play is followed by the raw audio. request_file is answered with a status byte (1 found, 0 not found) and the raw file.
 */
final class TcpSession {

    private static final String TAG = "TcpSession";

    private final CommandHandler handler;
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "TcpWatchdog");
        thread.setDaemon(true);
        return thread;
    });

    TcpSession(CommandHandler handler) { this.handler = handler; }

    void shutdown() { watchdog.shutdownNow(); }

    void handle(Socket socket) {
        try (Socket s = socket; CommandHandler.AwakeLock ignored = handler.keepAwake()) {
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

            if (cmd.getString("command").equals("request_file")) sendFile(s, out, cmd.getString("filename"));
            else out.write(handler.execute(cmd, in).toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // the service is stopping
        } catch (Exception e) {
            Log.e(TAG, "Request failed", e); // affects only this client
        }
    }

    /** One status byte (1 = found, 0 = not found), then the file. The file stays on the phone. */
    private void sendFile(Socket socket, OutputStream out, String filename) throws IOException {
        File path = handler.cacheFile(filename);
        FileInputStream file = null;
        try {
            if (path != null) file = new FileInputStream(path);
        } catch (FileNotFoundException e) {
            Log.w(TAG, "request_file: " + e.getMessage());
        }
        if (file == null) {
            out.write(0);
            return;
        }

        // Socket timeouts only cover reads. A client that stops reading would block this write, and every other client, forever.
        AtomicLong lastProgress = new AtomicLong(System.nanoTime());
        long limit = TimeUnit.MILLISECONDS.toNanos(Config.SOCKET_TIMEOUT_MS);
        ScheduledFuture<?> guard = watchdog.scheduleWithFixedDelay(() -> {
            if (System.nanoTime() - lastProgress.get() > limit) closeQuietly(socket);
        }, 1, 1, TimeUnit.SECONDS);

        try (InputStream in = file) {
            out.write(1);
            byte[] buffer = new byte[Config.BUFFER_SIZE];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                lastProgress.set(System.nanoTime());
            }
        } finally {
            guard.cancel(false);
        }
    }

    private static boolean isAuthorized(JSONObject cmd) {
        if (Config.AUTH_TOKEN.isEmpty()) return true;
        byte[] expected = Config.AUTH_TOKEN.getBytes(StandardCharsets.UTF_8);
        byte[] given = cmd.optString("token").getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, given);
    }

    /**
     * Reads one line byte by byte. A BufferedReader would read ahead and swallow the start of any data
     * that follows the command line (the audio in audio_play). Returns null if the client sent nothing.
     */
    private static String readLine(InputStream in) throws IOException {
        // A client that sends one byte at a time must not be able to hold the server
        long deadline = System.nanoTime() + Config.REQUEST_LINE_TIMEOUT_MS * 1_000_000L;
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
            if (line.size() >= Config.MAX_COMMAND_BYTES) throw new IOException("Command line too long");
            if (System.nanoTime() > deadline) throw new IOException("Command line too slow");
            line.write(b);
        }
        if (b == -1 && line.size() == 0) return null;
        return new String(line.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) { }
    }
}
