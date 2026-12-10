package com.example.commandapi;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.ToggleButton;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQUEST_PERMISSIONS = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        setupKeepAwakeButton();
        if (savedInstanceState != null) return; // recreated (e.g. rotated): the first instance already asked and gets the answer

        String[] missing = Permissions.missing(this);
        if (missing.length > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) requestPermissions(missing, REQUEST_PERMISSIONS);
        else startServer();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode != REQUEST_PERMISSIONS) return;
        // The camera is the core feature. Without the microphone only audio and video recording fail.
        if (Permissions.has(this, Manifest.permission.CAMERA)) startServer();
        else Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show();
    }

    // The running service picks up the change itself (it listens to Settings), so nothing needs restarting
    private void setupKeepAwakeButton() {
        ToggleButton button = findViewById(R.id.keep_cpu_awake);
        button.setChecked(Settings.keepCpuAwake(this)); // before the listener, so showing the saved value does not save it again
        button.setOnCheckedChangeListener((view, on) -> Settings.setKeepCpuAwake(this, on));
    }

    private void startServer() {
        Intent intent = new Intent(this, CommandService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
        else startService(intent);
        Toast.makeText(this, "Command server started", Toast.LENGTH_SHORT).show();
    }
}
