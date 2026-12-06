package com.example.commandapi;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import org.json.JSONException;
import org.json.JSONObject;

final class BatteryInfoHelper {

    private BatteryInfoHelper() {}

    /** Compact JSON string of the current battery state. Never null. */
    static String getBatteryInfoJson(Context context) {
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
            json.put("technology", technology == null ? JSONObject.NULL : technology);
            json.put("present", battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true));
            return json.toString();
        } catch (JSONException e) {
            return JsonUtils.error(e);
        }
    }

    private static String statusName(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:     return "CHARGING";
            case BatteryManager.BATTERY_STATUS_DISCHARGING:  return "DISCHARGING";
            case BatteryManager.BATTERY_STATUS_FULL:         return "FULL";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "NOT_CHARGING";
            case BatteryManager.BATTERY_STATUS_UNKNOWN:      return "UNKNOWN";
            default:                                         return "STATUS_" + status;
        }
    }

    private static String healthName(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD:                return "GOOD";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:            return "OVERHEAT";
            case BatteryManager.BATTERY_HEALTH_DEAD:                return "DEAD";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:        return "OVER_VOLTAGE";
            case BatteryManager.BATTERY_HEALTH_COLD:                return "COLD";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "FAILURE";
            default:                                                return "HEALTH_" + health;
        }
    }
}
