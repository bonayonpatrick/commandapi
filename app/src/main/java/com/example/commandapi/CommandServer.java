package com.example.commandapi;

import android.util.Log;

import java.io.Closeable;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.Enumeration;

/**
 * TCP server on its own thread. Clients are served one at a time, which also keeps two requests from
 * fighting over the camera. If the Wi-Fi address changes the server re-binds to the new one.
 */
final class CommandServer {

    interface Listener {
        /** Called each time the server starts listening. The address is "" when bound to every interface. */
        void onBound(String address);
    }

    private static final String TAG = "CommandServer";

    private final CommandHandler handler;
    private final Listener listener;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private Thread thread;

    CommandServer(CommandHandler handler, Listener listener) {
        this.handler = handler;
        this.listener = listener;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::serveForever, "CommandServer");
        thread.start();
    }

    synchronized void stop() {
        running = false;
        closeQuietly(serverSocket); // unblocks accept()
        if (thread != null) thread.interrupt(); // wakes a recording or a retry pause
    }

    // Keeps the server alive: if binding or accepting fails, wait and retry
    private void serveForever() {
        try {
            while (running) {
                String address = wifiAddress();
                try (ServerSocket server = new ServerSocket()) {
                    serverSocket = server;
                    server.setReuseAddress(true); // must be set before bind()
                    server.bind(bindAddress(address), Config.BACKLOG);
                    server.setSoTimeout(Config.ADDRESS_CHECK_MS);
                    Log.i(TAG, "Listening on " + server.getLocalSocketAddress());
                    if (running) listener.onBound(address);

                    while (running && address.equals(wifiAddress())) acceptOne(server);
                } catch (IOException e) {
                    if (!running) break; // closed on purpose by stop()
                    Log.e(TAG, "Server error, retrying", e);
                    if (!sleep(Config.RETRY_DELAY_MS)) break;
                }
            }
        } finally {
            handler.release(); // after the last request, so nothing can re-open the camera behind our back
        }
    }

    private static InetSocketAddress bindAddress(String address) {
        return address.isEmpty() ? new InetSocketAddress(Config.PORT) : new InetSocketAddress(address, Config.PORT);
    }

    private void acceptOne(ServerSocket server) throws IOException {
        try {
            handler.handle(server.accept());
        } catch (SocketTimeoutException e) {
            // no client yet: loop around and re-check the Wi-Fi address
        }
    }

    /** The Wi-Fi IPv4 address, or "" if there is none. */
    private static String wifiAddress() {
//        try {
//            // Returns null (not an empty list) when the device has no interfaces
//            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
//            if (interfaces == null) return "";
//            for (NetworkInterface ni : Collections.list(interfaces)) {
//                if (!ni.isUp() || ni.isLoopback() || !ni.getName().startsWith("wlan")) continue;
//                for (InetAddress address : Collections.list(ni.getInetAddresses())) {
//                    if (address instanceof Inet4Address) return address.getHostAddress();
//                }
//            }
//        } catch (SocketException e) {
//            Log.w(TAG, "Could not read the network interfaces", e);
//        }
        return "0.0.0.0";  // address is changing when i use vpn
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            if (closeable != null) closeable.close();
        } catch (IOException ignored) { }
    }

    /** Returns false if the thread was interrupted, which means the server is being stopped. */
    private static boolean sleep(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            return false;
        }
    }
}
