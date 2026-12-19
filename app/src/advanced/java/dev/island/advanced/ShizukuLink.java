package dev.island.advanced;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;

import dev.island.IslandConfig;
import dev.island.ui.UnlockMethod;
import rikka.shizuku.Shizuku;

/**
 * The island's only use of Shizuku: telling a face unlock from a fingerprint unlock, so the
 * unlock motif can show the right symbol. It is off until the person turns it on and grants
 * Shizuku's own permission. Each time the lock screen shows, it reads the biometric log lines
 * for a few seconds and then stops. When Shizuku stops, is denied or its process dies, the
 * island goes back to the generic unlock motif without asking again. Main thread only.
 */
public final class ShizukuLink {
    public static final int REQUEST = 4207;
    /** Set once a face or fingerprint signal has been seen on this phone, so settings can say so. */
    public static final String SEEN = "unlock_method_seen";
    /** Set when this phone's log does not show which method unlocked it. */
    public static final String UNSUPPORTED = "unlock_method_unsupported";
    /** Wall-clock time of the last face or fingerprint signal, for the dashboard. Nothing else is kept. */
    public static final String LAST_SIGNAL = "unlock_method_last";

    public enum State { OFF, NOT_RUNNING, TOO_OLD, NEEDS_PERMISSION, CONNECTING, READY, UNSUPPORTED }

    private static final String SHIZUKU_APP = "moe.shizuku.privileged.api";
    private static final long SINCE = 1_500L;
    private static final long AFTER_UNLOCK = 3_000L;

    private static Context app;
    private static IBinder reader;
    private static boolean bound, listening, reading;
    private static Runnable onChange = () -> {};
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable stopReading = ShizukuLink::stopReading;

    private static final Shizuku.OnBinderReceivedListener received = () -> main.post(ShizukuLink::refresh);
    private static final Shizuku.OnBinderDeadListener dead = () -> main.post(() -> {
        UnlockMethod.clear();
        reader = null;
        bound = false;
        reading = false;
        onChange.run();
    });
    private static final Shizuku.OnRequestPermissionResultListener permission =
            (code, result) -> main.post(ShizukuLink::refresh);

    private static final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            reader = service != null && service.pingBinder() ? service : null;
            onChange.run();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            reader = null;
            reading = false;
            bound = false;
            UnlockMethod.clear();
            main.removeCallbacks(stopReading);
            onChange.run();
        }
    };

    /** Receives signals from the reader in Shizuku's process. Only its two codes are accepted. */
    private static final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code != UnlockReader.SIGNAL && code != UnlockReader.UNAVAILABLE) return false;
            data.enforceInterface(UnlockReader.DESCRIPTOR);
            int method = data.readInt();
            long elapsed = data.readLong();
            main.post(() -> deliver(code, method, elapsed));
            return true;
        }
    };

    private ShizukuLink() {}

    private static Shizuku.UserServiceArgs args() {
        return new Shizuku.UserServiceArgs(new ComponentName(app.getPackageName(), UnlockReader.class.getName()))
                .daemon(false).processNameSuffix("unlock").version(1).debuggable(false);
    }

    /** Called when the island's service starts. Binds only when the feature is on and allowed. */
    public static void attach(Context context, Runnable changed) {
        app = context.getApplicationContext();
        onChange = changed == null ? () -> {} : changed;
        if (!listening) {
            listening = true;
            Shizuku.addBinderReceivedListenerSticky(received);
            Shizuku.addBinderDeadListener(dead);
            Shizuku.addRequestPermissionResultListener(permission);
        }
        refresh();
    }

    public static void detach() {
        stopReading();
        unbind();
        if (listening) {
            listening = false;
            Shizuku.removeBinderReceivedListener(received);
            Shizuku.removeBinderDeadListener(dead);
            Shizuku.removeRequestPermissionResultListener(permission);
        }
    }

    public static boolean enabled(Context context) {
        return IslandConfig.prefs(context).getBoolean(UnlockMethod.KEY, false);
    }

    public static boolean installed(Context context) {
        try {
            context.getPackageManager().getPackageInfo(SHIZUKU_APP, 0);
            return true;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        }
    }

    public static State state(Context context) {
        if (!enabled(context)) return State.OFF;
        if (IslandConfig.prefs(context).getBoolean(UNSUPPORTED, false)) return State.UNSUPPORTED;
        if (!ping()) return State.NOT_RUNNING;
        try {
            if (Shizuku.isPreV11() || Shizuku.getVersion() < 11) return State.TOO_OLD;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return State.NEEDS_PERMISSION;
        } catch (RuntimeException gone) {
            return State.NOT_RUNNING;
        }
        return reader == null ? State.CONNECTING : State.READY;
    }

    /** Shizuku's server version, or -1 when it is not running. Read-only, for the dashboard. */
    public static boolean permitted() {
        try {
            return ping() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException gone) { return false; }
    }

    public static int serverVersion() {
        if (!ping()) return -1;
        try {
            return Shizuku.getVersion();
        } catch (RuntimeException gone) {
            return -1;
        }
    }

    /** True when Shizuku runs as root, false for adb or wireless debugging, null when unknown. */
    public static Boolean rootMode() {
        if (!ping()) return null;
        try {
            return Shizuku.getUid() == 0;
        } catch (RuntimeException gone) {
            return null;
        }
    }

    /** True while the reader is bound and reading the log, for the dashboard. */
    public static boolean readingNow() {
        return reading;
    }

    /** Asks Shizuku for its permission. Only called from settings, after the person turned this on. */
    public static boolean requestPermission() {
        if (!ping()) return false;
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true;
            Shizuku.requestPermission(REQUEST);
        } catch (RuntimeException gone) {
            return false;
        }
        return false;
    }

    /** Turning the feature off unbinds and removes the reader at once. */
    public static void setEnabled(Context context, boolean on) {
        IslandConfig.prefs(context).edit().putBoolean(UnlockMethod.KEY, on).remove(UNSUPPORTED)
                .remove(LAST_SIGNAL).apply();
        if (!on) UnlockMethod.clear();
        if (app != null) refresh();
    }

    private static boolean ping() {
        try {
            return Shizuku.pingBinder();
        } catch (RuntimeException absent) {
            return false;
        }
    }

    private static void refresh() {
        if (app == null) return;
        State current = state(app);
        if (current == State.CONNECTING && !bound) {
            try {
                Shizuku.bindUserService(args(), connection);
                bound = true;
            } catch (RuntimeException failed) {
                bound = false;
            }
        } else if (current != State.READY && current != State.CONNECTING) {
            UnlockMethod.clear();
            stopReading();
            unbind();
        }
        onChange.run();
    }

    private static void unbind() {
        if (!bound) return;
        bound = false;
        reader = null;
        try {
            Shizuku.unbindUserService(args(), connection, true);
        } catch (RuntimeException gone) {
            // Shizuku already stopped; its process took the reader with it.
        }
    }

    /** The screen came on with the lock screen up: read the log until the unlock, briefly. */
    public static void lockScreenShown() {
        if (app == null || reading || !enabled(app)) return;
        UnlockMethod.clear();
        refresh();
        if (reader == null || state(app) != State.READY) return;
        main.removeCallbacks(stopReading);
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken(UnlockReader.DESCRIPTOR);
            data.writeStrongBinder(callback);
            data.writeLong(System.currentTimeMillis() - SINCE);
            reader.transact(UnlockReader.START, data, null, IBinder.FLAG_ONEWAY);
            reading = true;
            main.postDelayed(stopReading, UnlockReader.LIMIT);
        } catch (Exception gone) {
            reader = null;
            bound = false;
        } finally {
            data.recycle();
        }
    }

    /** Android confirmed the unlock, or the screen went off. Reading stops shortly after. */
    public static void unlocked() {
        if (!reading) return;
        main.removeCallbacks(stopReading);
        main.postDelayed(stopReading, AFTER_UNLOCK);
    }

    public static void stopReading() {
        main.removeCallbacks(stopReading);
        if (!reading) return;
        reading = false;
        IBinder target = reader;
        if (target == null) return;
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken(UnlockReader.DESCRIPTOR);
            target.transact(UnlockReader.STOP, data, null, IBinder.FLAG_ONEWAY);
        } catch (Exception gone) {
            reader = null;
            bound = false;
        } finally {
            data.recycle();
        }
    }

    private static void deliver(int code, int method, long elapsed) {
        if (app == null || !reading || state(app) != State.READY) return;
        if (code == UnlockReader.UNAVAILABLE) {
            IslandConfig.prefs(app).edit().putBoolean(UNSUPPORTED, true).apply();
            refresh();
            return;
        }
        if (method != UnlockSignals.FACE && method != UnlockSignals.FINGERPRINT) return;
        long age = SystemClock.elapsedRealtime() - elapsed;
        if (age < 0 || age > 10_000L) return;
        UnlockMethod.report(method, SystemClock.uptimeMillis() - age);
        IslandConfig.prefs(app).edit().putBoolean(SEEN, true)
                .putLong(LAST_SIGNAL, System.currentTimeMillis() - age).apply();
    }
}
