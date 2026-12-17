package dev.island.events;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import java.time.LocalDate;

import dev.island.Prefs;

/**
 * Today's steps from the phone's step counter. The counter only knows steps since the phone
 * started, so the first reading each day is kept as that day's starting point.
 */
final class Steps implements SensorEventListener {
    private static final String DAY = "steps_day";
    private static final String START = "steps_start";

    private final SensorManager sensors;
    private final Context context;
    private final SharedPreferences preferences;
    private boolean listening;
    private long latest = -1;

    Steps(Context context, SharedPreferences preferences) {
        this.context = context;
        this.preferences = preferences;
        sensors = context.getSystemService(SensorManager.class);
    }

    void setWatching(boolean watch) {
        watch &= Prefs.on(preferences, Prefs.STEPS) && sensors != null
                && context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                == PackageManager.PERMISSION_GRANTED;
        if (watch == listening) {
            return;
        }
        Sensor counter = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (watch && counter != null) {
            // Batched for up to a minute, so the sensor hub, not the phone, does the counting.
            listening = sensors.registerListener(this, counter, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000);
        } else if (listening) {
            sensors.unregisterListener(this);
            listening = false;
        }
    }

    /** Steps taken today, or -1 if unknown. */
    int today() {
        if (!listening || latest < 0) {
            return -1;
        }
        long start = preferences.getLong(START, latest);
        return (int) Math.max(0L, latest - start);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        long value = (long) event.values[0];
        String day = LocalDate.now().toString();
        long start = preferences.getLong(START, -1L);
        // A new day, or a restart that reset the counter below its starting point.
        if (!day.equals(preferences.getString(DAY, "")) || start < 0 || value < start) {
            preferences.edit().putString(DAY, day).putLong(START, value).apply();
        }
        latest = value;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
