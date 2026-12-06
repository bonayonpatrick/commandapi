package com.example.commandapi;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class Permissions {

    private Permissions() {}

    /** Works on every API level: before Android 6 manifest permissions are granted at install time. */
    static boolean has(Context context, String permission) {
        return context.checkPermission(permission, Process.myPid(), Process.myUid()) == PackageManager.PERMISSION_GRANTED;
    }

    /** Runtime permissions the app wants and does not have yet. */
    static String[] missing(Context context) {
        List<String> wanted = new ArrayList<>(Arrays.asList(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) wanted.add(Manifest.permission.POST_NOTIFICATIONS);

        List<String> missing = new ArrayList<>();
        for (String permission : wanted) if (!has(context, permission)) missing.add(permission);
        return missing.toArray(new String[0]);
    }
}
