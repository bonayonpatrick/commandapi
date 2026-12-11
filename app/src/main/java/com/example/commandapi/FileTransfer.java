package com.example.commandapi;

import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import io.socket.client.Socket;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSink;

/** HTTP upload/download to the Socket.IO relay, with upload and download progress reported back over the socket. */
final class FileTransfer {

    private static final String TAG = "FileTransfer";
    private static final long PROGRESS_INTERVAL_NS = TimeUnit.MILLISECONDS.toNanos(250);

    private final OkHttpClient client = TlsCompat.apply(new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS))
            .build();

    void upload(String deviceId, Socket socket, String url, File file) throws IOException {
        RequestBody fileBody = new ProgressRequestBody(deviceId, socket, file);
        MultipartBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", file.getName(), fileBody).build();
        Request request = new Request.Builder().url(url).post(body).build();

        Log.i(TAG, "Uploading " + file.getName());
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new IOException("Upload failed: HTTP " + response.code());
        }
    }

    void download(String deviceId, Socket socket, String url, String savePath) throws IOException {
        Request request = new Request.Builder().url(url).get().build();
        Log.i(TAG, "Downloading " + url);
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) throw new IOException("Download failed: HTTP " + response.code());
            if (response.body() == null) throw new IOException("Empty response body");

            File destination = new File(savePath);
            File parent = destination.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();

            try (InputStream in = new ProgressInputStream(response.body().byteStream(), response.body().contentLength(), deviceId, socket);
                 FileOutputStream out = new FileOutputStream(destination)) {
                IoUtils.copy(in, out, Config.MAX_UPLOAD_BYTES, Config.UPLOAD_TIMEOUT_MS);
            }
        }
    }

    /** RequestBody that emits throttled upload-speed events over the socket, read by the web UI. */
    private static final class ProgressRequestBody extends RequestBody {

        private final String deviceId;
        private final Socket socket;
        private final File file;

        ProgressRequestBody(String deviceId, Socket socket, File file) {
            this.deviceId = deviceId;
            this.socket = socket;
            this.file = file;
        }

        @Override public MediaType contentType() { return MediaType.parse("application/octet-stream"); }
        @Override public long contentLength() { return file.length(); }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            byte[] buffer = new byte[Config.BUFFER_SIZE];
            long uploaded = 0, total = file.length();
            long startTime = System.nanoTime(), lastEmit = 0;

            try (FileInputStream in = new FileInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    sink.write(buffer, 0, read);
                    uploaded += read;

                    long now = System.nanoTime();
                    if (now - lastEmit < PROGRESS_INTERVAL_NS && uploaded < total) continue;
                    lastEmit = now;
                    emitProgress(uploaded, total, now - startTime);
                }
            }
        }

        private void emitProgress(long uploaded, long total, long elapsedNs) {
            FileTransfer.emitProgress(deviceId, socket, "upload_speed", uploaded, total, elapsedNs);
        }
    }

    /** InputStream that emits throttled download-speed events over the socket, read by the web UI. total is -1 when unknown. */
    private static final class ProgressInputStream extends FilterInputStream {

        private final long total;
        private final String deviceId;
        private final Socket socket;
        private final long startTime = System.nanoTime();
        private long downloaded, lastEmit;

        ProgressInputStream(InputStream in, long total, String deviceId, Socket socket) {
            super(in);
            this.total = total;
            this.deviceId = deviceId;
            this.socket = socket;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            progress(b == -1 ? -1 : 1);
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            progress(n);
            return n;
        }

        private void progress(int read) {
            if (read > 0) downloaded += read;
            boolean finished = read == -1 || (total > 0 && downloaded >= total);
            long now = System.nanoTime();
            if (!finished && now - lastEmit < PROGRESS_INTERVAL_NS) return;
            lastEmit = now;
            FileTransfer.emitProgress(deviceId, socket, "download_speed", downloaded, total, now - startTime);
        }
    }

    /** Sends one progress event: percent, MB done, MB total, MB/s and seconds left. */
    private static void emitProgress(String deviceId, Socket socket, String status, long done, long total, long elapsedNs) {
        if (socket == null || !socket.connected()) return;
        try {
            double elapsed = elapsedNs / 1e9;
            double doneMB = done / 1024.0 / 1024.0;
            double totalMB = Math.max(total, 0) / 1024.0 / 1024.0;
            double speed = elapsed > 0 ? doneMB / elapsed : 0;
            double eta = speed > 0 && totalMB > 0 ? Math.max(totalMB - doneMB, 0) / speed : 0;

            JSONObject progress = new JSONObject();
            progress.put("status", status).put("percent", total > 0 ? done * 100.0 / total : 0)
                    .put(status.equals("upload_speed") ? "uploaded" : "downloaded", doneMB)
                    .put("total", totalMB).put("speed", speed).put("eta", eta);

            JSONObject chat = new JSONObject().put("message", progress).put("sender", deviceId);
            socket.emit("chat", chat);
        } catch (Exception e) {
            Log.w(TAG, "Progress emit failed", e);
        }
    }
}