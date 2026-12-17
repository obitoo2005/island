package dev.island.events;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

import dev.island.Prefs;
import dev.island.ui.Glyphs;

/**
 * Current weather from Open-Meteo, a free forecast service with no account. It is asked for the
 * temperature at a city you type, or at your phone's rough location when you allow that. Readings
 * are refreshed at most every 30 minutes, and only while the dashboard is in use.
 */
final class Weather {
    private static final long FRESH = 30L * 60_000L;

    private final Context context;
    private final SharedPreferences preferences;
    private final Runnable changed;
    private long fetchedAt = -FRESH;
    private boolean fetching;
    private String place = "";
    private int temperature = Integer.MIN_VALUE;
    private int code = -1;
    private boolean day = true;

    Weather(Context context, SharedPreferences preferences, Runnable changed) {
        this.context = context;
        this.preferences = preferences;
        this.changed = changed;
    }

    /** "21°", or empty when nothing is known yet. Starts a refresh when the reading is old. */
    String summary() {
        if (!Prefs.on(preferences, Prefs.WEATHER)) {
            return "";
        }
        refreshIfOld();
        return temperature == Integer.MIN_VALUE ? "" : temperature + "°";
    }

    int symbol() {
        if (code < 0) return Glyphs.SUN;
        if (code <= 1) return day ? Glyphs.SUN : Glyphs.MOON;
        if (code <= 48) return Glyphs.CLOUD;
        if (code >= 95) return Glyphs.STORM;
        if (code >= 71 && code <= 86 && code != 80 && code != 81 && code != 82) return Glyphs.SNOW;
        return Glyphs.RAIN;
    }

    private void refreshIfOld() {
        String city = preferences.getString(Prefs.WEATHER_CITY, "").trim();
        if (!city.equals(place)) {
            // A new city makes the old reading meaningless.
            place = city;
            fetchedAt = -FRESH;
            temperature = Integer.MIN_VALUE;
        }
        if (fetching || SystemClock.elapsedRealtime() - fetchedAt < FRESH) {
            return;
        }
        Location here = city.isEmpty() ? lastLocation() : null;
        if (city.isEmpty() && here == null) {
            return;
        }
        fetching = true;
        boolean fahrenheit = Prefs.on(preferences, Prefs.WEATHER_FAHRENHEIT);
        double latitude = here == null ? 0 : here.getLatitude();
        double longitude = here == null ? 0 : here.getLongitude();
        Net.run(() -> {
            double[] at = city.isEmpty() ? new double[] {latitude, longitude} : geocode(city);
            JSONObject current = at == null ? null : current(at[0], at[1], fahrenheit);
            Net.post(() -> {
                fetching = false;
                fetchedAt = SystemClock.elapsedRealtime();
                if (current != null) {
                    temperature = (int) Math.round(current.optDouble("temperature_2m", 0));
                    code = current.optInt("weather_code", -1);
                    day = current.optInt("is_day", 1) == 1;
                    changed.run();
                }
            });
        });
    }

    private Location lastLocation() {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager locations = context.getSystemService(LocationManager.class);
        if (locations == null) {
            return null;
        }
        Location best = null;
        try {
            for (String provider : locations.getProviders(true)) {
                Location candidate = locations.getLastKnownLocation(provider);
                if (candidate != null && (best == null || candidate.getTime() > best.getTime())) {
                    best = candidate;
                }
            }
        } catch (SecurityException revoked) {
            return null;
        }
        return best;
    }

    private static double[] geocode(String city) {
        String body = Net.read("https://geocoding-api.open-meteo.com/v1/search?count=1&format=json&name="
                + Net.encode(city));
        if (body == null) {
            return null;
        }
        try {
            JSONArray results = new JSONObject(body).optJSONArray("results");
            if (results == null || results.length() == 0) {
                return null;
            }
            JSONObject first = results.getJSONObject(0);
            return new double[] {first.getDouble("latitude"), first.getDouble("longitude")};
        } catch (JSONException malformed) {
            return null;
        }
    }

    private static JSONObject current(double latitude, double longitude, boolean fahrenheit) {
        // Two decimals is about a kilometre: enough for weather, no more precise than needed.
        String url = String.format(Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                        + "&current=temperature_2m,weather_code,is_day%s",
                latitude, longitude, fahrenheit ? "&temperature_unit=fahrenheit" : "");
        String body = Net.read(url);
        if (body == null) {
            return null;
        }
        try {
            return new JSONObject(body).optJSONObject("current");
        } catch (JSONException malformed) {
            return null;
        }
    }
}
