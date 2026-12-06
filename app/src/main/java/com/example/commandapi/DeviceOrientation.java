package com.example.commandapi;

import android.content.Context;
import android.hardware.SensorManager;
import android.view.OrientationEventListener;

/** Tracks how the phone is held, snapped to 0/90/180/270, so photos and videos come out upright. */
final class DeviceOrientation extends OrientationEventListener {

    private volatile int degrees = 0;

    DeviceOrientation(Context context) { super(context, SensorManager.SENSOR_DELAY_NORMAL); }

    @Override
    public void onOrientationChanged(int orientation) {
        if (orientation != ORIENTATION_UNKNOWN) degrees = ((orientation + 45) / 90 * 90) % 360; // phone flat: keep the last value
    }

    int get() { return degrees; }
}
