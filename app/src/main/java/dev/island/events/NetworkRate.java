package dev.island.events;

import android.net.TrafficStats;
import android.os.Handler;
import android.os.SystemClock;

import java.util.Locale;

/**
 * The phone's total download and upload speed, sampled once a second only while a download is on
 * the island. Android doesn't say how fast one app downloads, so this covers every app.
 */
final class NetworkRate {
    private final Handler handler;
    private final Runnable changed;
    private final Runnable sample = this::sample;
    private boolean running;
    private long rx = -1;
    private long tx = -1;
    private long at;
    private String text = "";

    NetworkRate(Handler handler, Runnable changed) {
        this.handler = handler;
        this.changed = changed;
    }

    String text() {
        return text;
    }

    void setRunning(boolean active) {
        if (active == running) return;
        running = active;
        handler.removeCallbacks(sample);
        rx = -1;
        tx = -1;
        text = "";
        if (active) sample();
    }

    private void sample() {
        long nowRx = TrafficStats.getTotalRxBytes();
        long nowTx = TrafficStats.getTotalTxBytes();
        long now = SystemClock.elapsedRealtime();
        if (nowRx == TrafficStats.UNSUPPORTED || nowTx == TrafficStats.UNSUPPORTED) {
            running = false;
            return;
        }
        if (rx >= 0 && now > at) {
            float seconds = (now - at) / 1000f;
            String next = "↓ " + format((nowRx - rx) / seconds) + "  ↑ " + format((nowTx - tx) / seconds);
            if (!next.equals(text)) {
                text = next;
                changed.run();
            }
        }
        rx = nowRx;
        tx = nowTx;
        at = now;
        handler.postDelayed(sample, 1_000L);
    }

    static String format(float bytesPerSecond) {
        float value = Math.max(0f, bytesPerSecond);
        if (value < 1_000f) return Math.round(value) + " B/s";
        if (value < 1_000_000f) return Math.round(value / 1_000f) + " KB/s";
        return String.format(Locale.ROOT, "%.1f MB/s", value / 1_000_000f);
    }
}
