package com.example.commandapi;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class IoUtils {

    private IoUtils() {}

    /** Copies in to out and returns the byte count. Throws if more than limit bytes arrive or it takes longer than timeoutMs overall. */
    static long copy(InputStream in, OutputStream out, long limit, long timeoutMs) throws IOException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        byte[] buffer = new byte[Config.BUFFER_SIZE];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > limit) throw new IOException("More than " + limit + " bytes received");
            if (System.nanoTime() > deadline) throw new IOException("Too slow: more than " + timeoutMs / 1000 + " seconds");
            out.write(buffer, 0, n);
        }
        return total;
    }
}
