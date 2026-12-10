package com.example.commandapi;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings changed from the main screen. They survive app and phone restarts. */
final class Settings {
    static final String KEEP_CPU_AWAKE = "keep_cpu_awake";

    private Settings() {}

    static SharedPreferences prefs(Context context) { return context.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    /** Config.KEEP_CPU_AWAKE is only the value used before the button is ever pressed. */
    static boolean keepCpuAwake(Context context) { return prefs(context).getBoolean(KEEP_CPU_AWAKE, Config.KEEP_CPU_AWAKE); }

    static void setKeepCpuAwake(Context context, boolean on) { prefs(context).edit().putBoolean(KEEP_CPU_AWAKE, on).apply(); }
}
