package com.example.commandapi;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URISyntaxException;

import io.socket.client.IO;
import io.socket.client.Socket;

/**
 * Alternative to TcpSession: instead of listening for incoming connections, connects out to a Socket.IO
 * relay (the address saved on the main screen, Settings.socketIoUrl) and answers commands addressed to this device's id. Every command runs
 * through the same CommandHandler the TCP transport uses, so both transports share the same bug fixes.
 */
final class SocketIoSession {

    /** Told about connection state, so the service can show it in the notification. */
    interface Listener {
        void onStatus(String text);
    }

    private static final String TAG = "SocketIoSession";

    private final Context context;
    private final CommandHandler handler;
    private final Listener listener;
    private final String deviceId;
    private final FileTransfer fileTransfer = new FileTransfer();
    private final String url;
    private Socket socket;

    SocketIoSession(Context context, CommandHandler handler, Listener listener, String deviceId) {
        this.context = context;
        this.handler = handler;
        this.listener = listener;
        this.deviceId = deviceId;
        this.url = Settings.socketIoUrl(context); // read once: a new address restarts the session
    }

    void start() throws URISyntaxException {
        okhttp3.OkHttpClient client = TlsCompat.apply(new okhttp3.OkHttpClient.Builder()).build();
        IO.Options options = new IO.Options();
        options.callFactory = client;
        options.webSocketFactory = client;
        socket = IO.socket(url, options);

        socket.on(Socket.EVENT_CONNECT, args -> {
            Log.i(TAG, "Connected");
            listener.onStatus("Connected to Socket.IO");
            socket.emit("chat", deviceId + " is connected.");
        });
        socket.on(Socket.EVENT_DISCONNECT, args -> {
            Log.i(TAG, "Disconnected");
            listener.onStatus("Disconnected — reconnecting...");
        });
        socket.on(Socket.EVENT_CONNECT_ERROR, args -> {
            Log.e(TAG, "Connect error", args.length > 0 && args[0] instanceof Exception ? (Exception) args[0] : null);
            listener.onStatus("Connection error — retrying...");
        });
        socket.on("response", this::onMessage);
        socket.connect();
    }

    /** Releases the camera/audio resources (via handler) the same way the TCP transport does when it stops. */
    void stop() {
        if (socket != null) { socket.off(); socket.disconnect(); socket.close(); socket = null; }
        handler.release();
    }

    private void onMessage(Object[] args) {
        try {
            if (args.length == 0 || !(args[0] instanceof JSONObject)) return;
            JSONObject msg = parseMessage(((JSONObject) args[0]).opt("message"));
            if (msg == null) return; // not a command (e.g. a relayed chat reply from a device), ignore it

            // echo is a broadcast query: every device answers it, whatever its "target"
            if ("echo".equals(msg.optString("command"))) {
                emitChat(new JSONObject().put("command", "echo").put("success", true));
            }
            if (!deviceId.equals(msg.optString("target"))) return;

            JSONObject body = runCommand(msg.getJSONObject("message"));
            uploadFileIfAny(body);
            emitChat(body);
        } catch (Exception e) {
            Log.e(TAG, "Command failed", e);
            emitError(e.getMessage());
        }
    }

    /** Returns the command envelope, or null when the payload isn't one (missing, empty, or not JSON). */
    private static JSONObject parseMessage(Object raw) {
        if (raw instanceof JSONObject) return (JSONObject) raw;
        if (!(raw instanceof String) || ((String) raw).trim().isEmpty()) return null;
        try {
            return new JSONObject((String) raw);
        } catch (JSONException e) {
            return null; // plain chat text like "<id> is connected."
        }
    }

    /** Runs one command through CommandHandler, downloading the audio first for audio_play (there is no live connection to stream it from). */
    private JSONObject runCommand(JSONObject command) throws Exception {
        try (CommandHandler.AwakeLock ignored = handler.keepAwake()) {
            if (!"audio_play".equals(command.optString("command"))) return handler.execute(command, new ByteArrayInputStream(new byte[0]));

            String filename = command.getString("filename");
            File staging = handler.cacheFile(filename + ".download");
            if (staging == null) throw new IllegalArgumentException("Invalid filename: use a plain file name");
            fileTransfer.download(deviceId, socket, url + "/download/" + filename, staging.getAbsolutePath());
            try (FileInputStream in = new FileInputStream(staging)) {
                return handler.execute(command, in);
            } finally {
                staging.delete(); // only a staging copy; handler.execute() wrote its own cacheFile(filename)
            }
        }
    }

    private void uploadFileIfAny(JSONObject body) throws IOException {
        String filename = body.optString("filename");
        if (filename.isEmpty()) return;
        File file = handler.cacheFile(filename);
        if (file != null) fileTransfer.upload(deviceId, socket, url + "/upload", file);
    }

    private void emitChat(JSONObject body) throws Exception {
        if (socket == null || !socket.connected()) return;
        socket.emit("chat", body.put("sender", deviceId));
    }

    private void emitError(String message) {
        if (socket == null) return;
        try {
            socket.emit("error", new JSONObject().put("success", false).put("message", message).put("sender", deviceId));
        } catch (Exception ignored) { }
    }
}