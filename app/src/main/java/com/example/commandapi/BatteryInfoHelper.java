package com.example.commandapi;

import android.os.Build;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

final class BatteryInfoHelper {
    // Where the kernel exposes the battery current (microamperes) on most phones. Used below Android 5.0, which has no API for it
    private static final String[] CURRENT_FILES = {
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/bms/current_now",
            "/sys/class/power_supply/Battery/current_now"};

    private BatteryInfoHelper() {
    }

    /**
     * Compact JSON string of the current battery state. Never null.
     */
    static JSONObject getBatteryInfo(Context context) throws JSONException {
        // A sticky broadcast: passing no receiver just returns the latest value
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return JsonUtils.error("battery status intent is null");

        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        int health = battery.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
        int temperature = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1); // tenths of a degree C
        int voltage = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);         // mV
        String technology = battery.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);

        try {
            JSONObject json = new JSONObject();
            json.put("level", scale > 0 ? level * 100.0 / scale : 0.0);
            json.put("levelRaw", level);
            json.put("scale", scale);
            json.put("status", statusName(status));
            json.put("statusCode", status);
            json.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);

            JSONObject pluggedJson = new JSONObject();
            pluggedJson.put("usb", plugged == BatteryManager.BATTERY_PLUGGED_USB);
            pluggedJson.put("ac", plugged == BatteryManager.BATTERY_PLUGGED_AC);
            pluggedJson.put("wireless", plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS);
            json.put("plugged", pluggedJson);

            json.put("health", healthName(health));
            json.put("healthCode", health);
            json.put("temperatureC", temperature / 10.0);
            json.put("temperatureRaw", temperature);
            json.put("voltageMv", voltage);

            // Battery current. null when the device does not report it
            // Battery current. null when the device does not report it
            Integer current = readCurrent(context);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING;
            json.put("currentRaw", current == null ? JSONObject.NULL : current);                          // exactly what the device reports
            json.put("currentMa", current == null ? JSONObject.NULL : toMilliAmps(current, charging));    // milliamperes

            json.put("technology", technology == null ? JSONObject.NULL : technology);
            json.put("present", battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true));
            return json;
        } catch (JSONException e) {
            return JsonUtils.error(e);
        }
    }

    /**
     * Battery current exactly as the device reports it, or null if it does not. The unit is microamperes on most phones
     * and milliamperes on some (see toMilliAmps). Android documents positive as charging and negative as discharging,
     * but some manufacturers flip the sign.
     */
    private static Integer readCurrent(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            BatteryManager manager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
            if (manager == null) return null;
            int value = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            return value == Integer.MIN_VALUE ? null : value; // MIN_VALUE = not supported
        }
        return readFirstNumber(CURRENT_FILES);
    }

    /**
     * Converts the raw reading to milliamperes. Most phones report microamperes, but some (many Samsung models) report
     * milliamperes, and dividing those by 1000 would give 0.3 instead of 300. A phone never carries more than about 3 A
     * while discharging or 10 A while charging, so a bigger number must be microamperes and a smaller one is taken
     * as milliamperes. A phone that is full and idle is treated like a discharging one: its numbers are small.
     */
    private static double toMilliAmps(int raw, boolean charging) {
        int limit = charging ? 50000 : 3000;
        return Math.abs(raw) >= limit ? raw / 1000.0 : raw;
    }

    /**
     * The number in the first of these files that exists and holds one, or null.
     */
    private static Integer readFirstNumber(String... paths) {
        for (String path : paths) {
            try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                return Integer.parseInt(reader.readLine().trim());
            } catch (IOException | RuntimeException e) {
                // missing, unreadable or not a number: try the next file
            }
        }
        return null;
    }

    private static String statusName(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return "CHARGING";
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                return "DISCHARGING";
            case BatteryManager.BATTERY_STATUS_FULL:
                return "FULL";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return "NOT_CHARGING";
            case BatteryManager.BATTERY_STATUS_UNKNOWN:
                return "UNKNOWN";
            default:
                return "STATUS_" + status;
        }
    }

    private static String healthName(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD:
                return "GOOD";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:
                return "OVERHEAT";
            case BatteryManager.BATTERY_HEALTH_DEAD:
                return "DEAD";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
                return "OVER_VOLTAGE";
            case BatteryManager.BATTERY_HEALTH_COLD:
                return "COLD";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:
                return "FAILURE";
            default:
                return "HEALTH_" + health;
        }
    }
}
