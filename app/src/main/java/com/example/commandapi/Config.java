package com.example.commandapi;

/** Every tunable value in one place. */
final class Config {
    static final int PORT = 8080;
    /** Set a secret here to require {"token": "..."} in every command. Empty means no authentication. */
    static final String AUTH_TOKEN = "";

    static final int BACKLOG = 50;
    static final int ADDRESS_CHECK_MS = 3000;    // how often the server re-checks the Wi-Fi address
    static final int RETRY_DELAY_MS = 1000;      // pause before retrying after a socket error
    static final int SOCKET_TIMEOUT_MS = 15000;  // longest a client may stay silent before it is dropped
    static final int MAX_COMMAND_BYTES = 4096;
    static final int REQUEST_LINE_TIMEOUT_MS = 10000;  // the whole command line must arrive within this time
    static final int UPLOAD_TIMEOUT_MS = 120000;       // an audio_play upload must finish within this time
    static final long MAX_UPLOAD_BYTES = 32L * 1024 * 1024;
    static final int BUFFER_SIZE = 64 * 1024;

    static final int MAX_RECORD_SECONDS = 300;
    static final int CAPTURE_TIMEOUT_SEC = 10;
    static final int PREVIEW_SETTLE_MS = 500;    // lets auto-exposure settle before a photo is taken
    static final int PHOTO_WIDTH = 1280;
    static final int PHOTO_HEIGHT = 720;

    // Battery
    /** Default of the "Keep CPU awake" button on the main screen, used until it is first pressed.
     *  true: the CPU never sleeps, so the phone always answers but drains the battery.
     *  false: it sleeps when idle, so a request may arrive late or not at all. */
    static final boolean KEEP_CPU_AWAKE = false;
    static final long TORCH_TIMEOUT_MS = 10 * 60 * 1000;                         // the torch switches itself off after this long (0 = never)
    static final long REQUEST_WAKE_LOCK_MS = (MAX_RECORD_SECONDS + 60) * 1000L;  // the CPU stays awake while one request is served

    // Transport
    /** Default of the "Socket.IO" button on the main screen, used until it is first pressed.
     *  false (default): run the local TCP server on PORT, reachable directly on the network.
     *  true: connect out to a Socket.IO relay instead (SOCKET_IO_ADDRESS) — for when the phone has no address others can reach, e.g. behind carrier-grade NAT. */
    static final boolean USE_SOCKET_IO = false;
    static final String SOCKET_IO_ADDRESS = "https://socketio-test-21039120938120.onrender.com";

    private Config() {}
}
