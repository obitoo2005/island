package dev.island.advanced;

import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;

/**
 * The Advanced build's only way to the network. It makes HTTPS GET requests to a short list of
 * reviewed hosts, sends no cookies and no identifiers, and returns at most a small body. Each
 * feature that calls it is off until the person turns it on, and says what it sends before it does.
 */
public final class Https {
    /** Every host the app may contact. Adding one is a deliberate review decision. */
    static final Set<String> HOSTS = Set.of("lrclib.net", "api.open-meteo.com", "geocoding-api.open-meteo.com");
    /** Identifies the app, as LRCLIB asks clients to, without anything about the person or the phone. */
    static final String AGENT = "Andronymic/7.3.0";
    private static final int MAX_BYTES = 512 * 1024;
    private static final int TIMEOUT_MS = 8000;

    private Https() {}

    /** The status and body of one GET request. */
    public static final class Reply {
        public final int status;
        public final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    /** Builds the address on a reviewed host, or throws for any other host. */
    static Uri address(String host, String path, Map<String, String> query) {
        if (!HOSTS.contains(host)) throw new IllegalArgumentException("Unreviewed host");
        Uri.Builder builder = new Uri.Builder().scheme("https").authority(host).path(path);
        if (query != null) {
            for (Map.Entry<String, String> entry : query.entrySet()) {
                if (entry.getValue() != null) builder.appendQueryParameter(entry.getKey(), entry.getValue());
            }
        }
        return builder.build();
    }

    /** One GET request. Must not run on the main thread. */
    public static Reply get(String host, String path, Map<String, String> query) throws IOException {
        Uri address = address(host, path, query);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address.toString()).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", AGENT);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (in == null) return new Reply(status, "");
            try (InputStream body = in) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = body.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    if (out.size() > MAX_BYTES) throw new IOException("Reply too large");
                }
                return new Reply(status, out.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            connection.disconnect();
        }
    }
}
