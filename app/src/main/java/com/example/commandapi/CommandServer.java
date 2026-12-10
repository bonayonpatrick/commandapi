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
 * fighting over the camera. It listens on every interface (0.0.0.0) and reports which addresses reach the phone.
 */
final class CommandServer {

    interface Listener {
        /** Called when the server starts listening and whenever the addresses it can be reached on change. */
        void onListening(String addresses);
    }

    private static final String TAG = "CommandServer";

    private final CommandHandler handler;
    private final TcpSession session;
    private final Listener listener;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private Thread thread;
    private String lastAddresses = ""; // only used by the server thread

    CommandServer(CommandHandler handler, Listener listener) {
        this.handler = handler;
        this.session = new TcpSession(handler);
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
        session.shutdown();
    }

    // Keeps the server alive: if binding or accepting fails, wait and retry
    private void serveForever() {
        try {
            while (running) {
                try (ServerSocket server = new ServerSocket()) {
                    serverSocket = server;
                    server.setReuseAddress(true); // must be set before bind()
                    server.bind(new InetSocketAddress(Config.PORT), Config.BACKLOG); // 0.0.0.0: every interface
                    server.setSoTimeout(Config.ADDRESS_CHECK_MS);
                    Log.i(TAG, "Listening on 0.0.0.0, port " + Config.PORT);

                    while (running) {
                        announce();
                        acceptOne(server);
                    }
                } catch (IOException | RuntimeException e) { // e.g. a SecurityException from bind() must not kill the server thread
                    if (!running) break; // closed on purpose by stop()
                    Log.e(TAG, "Server error, retrying", e);
                    if (!sleep(Config.RETRY_DELAY_MS)) break;
                }
            }
        } finally {
            handler.release(); // after the last request, so nothing can re-open the camera behind our back
        }
    }

    private void acceptOne(ServerSocket server) throws IOException {
        try {
            session.handle(server.accept());
        } catch (SocketTimeoutException e) {
            // no client yet: loop around so announce() can pick up address changes
        }
    }

    /** Tells the listener where the phone can be reached, but only when that changed (VPN connected, Wi-Fi lost, ...). */
    private void announce() {
        String addresses = reachableAddresses();
        if (addresses.equals(lastAddresses)) return;
        lastAddresses = addresses;
        Log.i(TAG, "Reachable on " + addresses + ", port " + Config.PORT);
        listener.onListening(addresses);
    }

    /** Every IPv4 address the phone can be reached on right now, e.g. "tun0=10.8.0.2, wlan0=192.168.1.50". */
    static String reachableAddresses() {
        StringBuilder result = new StringBuilder();
        try {
            // Returns null (not an empty list) when the device has no interfaces
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                for (NetworkInterface ni : Collections.list(interfaces)) {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    for (InetAddress address : Collections.list(ni.getInetAddresses())) {
                        if (!(address instanceof Inet4Address)) continue;
                        if (result.length() > 0) result.append(", ");
                        result.append(ni.getName()).append('=').append(address.getHostAddress());
                    }
                }
            }
        } catch (SocketException e) {
            Log.w(TAG, "Could not read the network interfaces", e);
        }
        return result.length() > 0 ? result.toString() : "no network";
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