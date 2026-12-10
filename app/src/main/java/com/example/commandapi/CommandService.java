package com.example.commandapi;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/** Foreground service that keeps the command server alive: notification plus the wake and Wi-Fi locks. */
public class CommandService extends Service implements CommandServer.Listener, SharedPreferences.OnSharedPreferenceChangeListener {

    private static final String TAG = "CommandService";
    private static final String CHANNEL_ID = "command_server";
    private static final int NOTIFICATION_ID = 1;

    private CommandServer server;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private boolean destroyed;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (server != null) return START_STICKY; // already running: starting the service again changes nothing
        try {
            createChannel();
            startForegroundCompat(buildNotification("Starting server..."));
            acquireLocks();
            Settings.prefs(this).registerOnSharedPreferenceChangeListener(this); // the "Keep CPU awake" button applies without a restart

            server = new CommandServer(new CommandHandler(this, new DeviceOrientation(this)), this);
            server.start();
            return START_STICKY; // Android restarts the service if it gets killed
        } catch (Exception e) {
            Log.e(TAG, "Could not start the command server", e); // e.g. a permission was refused
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public synchronized void onDestroy() {
        destroyed = true;
        Settings.prefs(this).unregisterOnSharedPreferenceChangeListener(this); // before releaseLocks(), so nothing re-acquires the CPU lock
        if (server != null) server.stop();
        releaseLocks();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; } // not a bound service

    /** Shows the addresses the server can be reached on. Called from the server thread. */
    @Override
    public synchronized void onListening(String addresses) {
        if (destroyed) return; // would leave a stuck notification behind
        String text = addresses + " | port " + Config.PORT;
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION_ID, buildNotification(text));
    }

    /** Called on the main thread when a setting changes on the main screen. The key is null when all settings are cleared (Android 11+). */
    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (key == null || Settings.KEEP_CPU_AWAKE.equals(key)) applyCpuLock();
    }

    // Keeps Wi-Fi connected while the screen is off. The CPU lock follows the "Keep CPU awake" button: it is the biggest battery drain
    @SuppressWarnings("deprecation") // Wi-Fi lock modes are deprecated on new Android, where they hardly matter in the background
    private void acquireLocks() {
        wakeLock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CommandService:wake");
        wakeLock.setReferenceCounted(false); // one acquire() or release() decides the state, however often the button is pressed
        applyCpuLock();

        // FULL keeps the connection but leaves Wi-Fi power saving on; HIGH_PERF turned it off and kept the radio fully awake
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "CommandService:wifi");
        wifiLock.setReferenceCounted(false);
        wifiLock.acquire();
    }

    /** Holds the CPU lock while the button is ON, drops it when OFF. */
    private void applyCpuLock() {
        if (Settings.keepCpuAwake(this)) wakeLock.acquire();
        else if (wakeLock.isHeld()) wakeLock.release();
    }

    private void releaseLocks() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
    }

    // Notification channel is required on Android 8.0 and newer
    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        // IMPORTANCE_LOW: the notification stays quiet
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Command server", NotificationManager.IMPORTANCE_LOW);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(channel);
    }

    @SuppressWarnings("deprecation") // Builder(Context) is still needed below Android 8
    private Notification buildNotification(String text) {
        boolean hasChannels = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
        Notification.Builder builder = hasChannels ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setContentTitle("Command server running")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)) // expandable, so a long address list is not cut off
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(NOTIFICATION_ID, notification, foregroundType());
        else startForeground(NOTIFICATION_ID, notification);
    }

    /** Declares only the types whose permission is granted: Android 14 refuses a type without its permission. */
    @TargetApi(Build.VERSION_CODES.R)
    private int foregroundType() {
        int type = 0;
        if (Permissions.has(this, Manifest.permission.CAMERA)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        if (Permissions.has(this, Manifest.permission.RECORD_AUDIO)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        return type;
    }
}
