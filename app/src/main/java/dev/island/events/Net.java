package dev.island.events;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.net.ssl.HttpsURLConnection;

/** Small HTTPS reads for lyrics, weather and update checks. Only https addresses are allowed. */
public final class Net {
    private static final String TAG = "Island";
    private static final int LIMIT = 512 * 1024;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "island-net");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Net() {}

    /** Reads {@code url} off the main thread and hands the body, or null, back on the main thread. */
    public static void get(String url, Consumer<String> done) {
        WORKER.execute(() -> {
            String body = read(url);
            MAIN.post(() -> done.accept(body));
        });
    }

    /** Runs {@code work} on the network thread. */
    static void run(Runnable work) {
        WORKER.execute(work);
    }

    static void post(Runnable work) {
        MAIN.post(work);
    }

    /** Blocking read. Call only from the network thread. */
    static String read(String address) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!"https".equals(url.getProtocol())) {
                return null;
            }
            connection = (HttpsURLConnection) url.openConnection();
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(10_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Island for Android");
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = in.read(buffer)) > 0) {
                    total += count;
                    if (total > LIMIT) {
                        return null;
                    }
                    out.write(buffer, 0, count);
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } catch (IOException | RuntimeException failure) {
            Log.d(TAG, "Request failed: " + failure);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException impossible) {
            return "";
        }
    }
}
