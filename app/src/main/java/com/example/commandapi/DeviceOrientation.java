package com.example.commandapi;

import android.content.Context;
import android.hardware.SensorManager;
import android.view.OrientationEventListener;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Tells how the phone is held (0/90/180/270) so photos and videos come out upright. The sensor is on only while reading. */
final class DeviceOrientation extends OrientationEventListener {

    private static final int SENSOR_TIMEOUT_MS = 500;

    private volatile int degrees = 0;
    private volatile CountDownLatch gotReading = new CountDownLatch(0);

    DeviceOrientation(Context context) { super(context, SensorManager.SENSOR_DELAY_UI); }

    @Override
    public void onOrientationChanged(int orientation) {
        if (orientation != ORIENTATION_UNKNOWN) degrees = ((orientation + 45) / 90 * 90) % 360; // phone flat: keep the last value
        gotReading.countDown();
    }

    /** Switches the sensor on just long enough for one reading and off again, so it costs no battery in between. */
    int read() throws InterruptedException {
        if (!canDetectOrientation()) return degrees;
        gotReading = new CountDownLatch(1);
        enable();
        try {
            gotReading.await(SENSOR_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } finally {
            disable();
        }
        return degrees;
    }
}