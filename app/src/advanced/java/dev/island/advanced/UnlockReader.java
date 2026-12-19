package dev.island.advanced;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Runs inside Shizuku's process, with the shell's rights, only while the island asks it to. It
 * can do exactly two things: find the system server's process id, and read the biometric
 * services' lines from the system log for the few seconds around an unlock. It runs no other
 * command, takes no command from its caller and writes nothing to disk. Each line is parsed and
 * dropped; only "face" or "fingerprint" and a time go back to the island.
 */
public final class UnlockReader extends Binder {
    public static final String DESCRIPTOR = "dev.island.advanced.UnlockReader";
    /** Starts reading from a wall-clock time. Parcel: callback binder, long since. */
    public static final int START = 1;
    public static final int STOP = 2;
    /** Sent to the callback. Parcel: int method, long elapsedRealtime. */
    public static final int SIGNAL = 1;
    /** Sent to the callback when the log cannot be read on this phone. */
    public static final int UNAVAILABLE = 2;
    /** Shizuku's own code for removing a user service. */
    private static final int DESTROY = 16777115;
    /** A reader that nobody stops ends on its own after this long. */
    static final long LIMIT = 15_000L;

    private final int owner;
    private Process process;
    private Thread worker;
    private int generation;

    /** Shizuku creates the service with the app's context, so only the app's own calls are taken. */
    public UnlockReader(Context context) {
        owner = context.getApplicationInfo().uid;
    }

    public UnlockReader() {
        owner = -1;
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == DESTROY) {
            stop();
            System.exit(0);
            return true;
        }
        if (owner >= 0 && Binder.getCallingUid() != owner) return false;
        switch (code) {
            case START: {
                data.enforceInterface(DESCRIPTOR);
                IBinder callback = data.readStrongBinder();
                long since = data.readLong();
                if (callback != null) start(callback, since);
                if (reply != null) reply.writeNoException();
                return true;
            }
            case STOP:
                data.enforceInterface(DESCRIPTOR);
                stop();
                if (reply != null) reply.writeNoException();
                return true;
            default:
                return super.onTransact(code, data, reply, flags);
        }
    }

    private synchronized void start(IBinder callback, long since) {
        stop();
        int token = ++generation;
        worker = new Thread(() -> read(callback, since, token), "island-unlock-reader");
        worker.setDaemon(true);
        worker.start();
    }

    private synchronized void stop() {
        generation++;
        if (process != null) process.destroy();
        process = null;
        if (worker != null) worker.interrupt();
        worker = null;
    }

    private synchronized boolean current(int token) {
        return token == generation;
    }

    private void read(IBinder callback, long since, int token) {
        long started = SystemClock.elapsedRealtime();
        long offset = System.currentTimeMillis() - started;
        int server = systemServer();
        if (server <= 0) {
            send(callback, UNAVAILABLE, 0, 0L);
            return;
        }
        Process logcat;
        try {
            logcat = new ProcessBuilder(UnlockSignals.command(since))
                    .redirectError(ProcessBuilder.Redirect.to(new java.io.File("/dev/null"))).start();
        } catch (Exception unavailable) {
            send(callback, UNAVAILABLE, 0, 0L);
            return;
        }
        synchronized (this) {
            if (!current(token)) {
                logcat.destroy();
                return;
            }
            process = logcat;
        }
        try (BufferedReader lines = new BufferedReader(
                new InputStreamReader(logcat.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (current(token) && (line = lines.readLine()) != null) {
                if (SystemClock.elapsedRealtime() - started > LIMIT) break;
                UnlockSignals.Signal signal = UnlockSignals.parse(line, server, since);
                line = null;
                if (signal == null) continue;
                send(callback, SIGNAL, signal.method, signal.wallTime - offset);
            }
        } catch (Exception ended) {
            // The log closed or the reader was stopped. Nothing about the log is reported.
        } finally {
            logcat.destroy();
            synchronized (this) {
                if (process == logcat) process = null;
            }
        }
    }

    /** The system server's process id, so a line that another app logs under the same tag is ignored. */
    private static int systemServer() {
        Process pidof = null;
        try {
            pidof = new ProcessBuilder("/system/bin/pidof", "system_server")
                    .redirectError(ProcessBuilder.Redirect.to(new java.io.File("/dev/null"))).start();
            try (BufferedReader out = new BufferedReader(
                    new InputStreamReader(pidof.getInputStream(), StandardCharsets.UTF_8))) {
                String value = out.readLine();
                if (value == null) return -1;
                String[] ids = value.trim().split("\\s+");
                return ids.length == 1 ? Integer.parseInt(ids[0]) : -1;
            }
        } catch (Exception unavailable) {
            return -1;
        } finally {
            if (pidof != null) pidof.destroy();
        }
    }

    private static void send(IBinder callback, int code, int method, long elapsed) {
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(method);
            data.writeLong(elapsed);
            callback.transact(code, data, null, IBinder.FLAG_ONEWAY);
        } catch (Exception gone) {
            // The island went away; the reader stops with the next check.
        } finally {
            data.recycle();
        }
    }
}
