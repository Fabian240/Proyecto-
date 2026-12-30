package com.chomelo.panel;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Boca abajo pausa la música. */
final class Flip implements SensorEventListener {
    private final Context context;
    private boolean faceUp;
    private long since;

    Flip(Context context) {
        this.context = context;
        SensorManager sensors = context.getSystemService(SensorManager.class);
        Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor != null) sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL);
    }

    void stop() {
        context.getSystemService(SensorManager.class).unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (turned(event.values[2], event.timestamp / 1_000_000) && Music.playing(context)) Music.order(context, "pause");
    }

    /** Verdadero una vez, cuando lleva casi un segundo boca abajo después de haber estado boca arriba. */
    boolean turned(float z, long ms) {
        if (z > -7) {
            since = 0;
            if (z > 3) faceUp = true;
            return false;
        }
        if (!faceUp) return false;
        if (since == 0) since = ms;
        if (ms - since < 800) return false;
        faceUp = false;
        return true;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
