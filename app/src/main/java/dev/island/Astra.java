package dev.island;

import android.content.Context;
import android.content.SharedPreferences;
import android.app.KeyguardManager;
import android.os.PowerManager;

import java.util.Collections;

/** Shared preferences and display gates used by both services. */
public final class Astra {
    private Astra() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("island", Context.MODE_PRIVATE);
    }

    public static boolean unlocked(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        KeyguardManager guard = c.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && guard != null
                && !guard.isKeyguardLocked() && !guard.isDeviceLocked();
    }

    public static boolean blocked(SharedPreferences prefs, String pkg) {
        return prefs.getStringSet("excluded", Collections.emptySet()).contains(pkg);
    }

    public static boolean geometry(String key) {
        return key != null && key.startsWith("shape_");
    }
}
