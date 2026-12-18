package dev.island.advanced;

import dev.island.ui.IslandItem;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import dev.island.IslandConfig;
import dev.island.IslandHub;
import dev.island.R;

/**
 * Optional weather on the at-a-glance card, from Open-Meteo, which needs no account or key.
 * Off by default. It uses a place the person chose by name, or this phone's approximate
 * location read once when the person asks; it never follows the phone's location. Only the
 * place's coordinates, rounded to about a kilometre, and the unit are sent, at most every
 * 30 minutes while the card is shown.
 */
public final class Weather {
    public static final String ENABLED = "weather_on";
    public static final String FAHRENHEIT = "weather_fahrenheit";
    static final String PLACE = "weather_place", LAT = "weather_lat", LON = "weather_lon";
    private static final String LINE = "weather_line", AT = "weather_at", FOR = "weather_for";
    private static final long FRESH_MS = 30 * 60_000L;
    /** Older weather is not shown at all, so the card never presents it as current. */
    private static final long SHOWN_MS = 3 * 60 * 60_000L;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile boolean fetching;
    private static long lastTry;

    private Weather() {}

    /** One place from a name search. */
    public static final class Place {
        public final String name, area;
        public final double latitude, longitude;

        Place(String name, String area, double latitude, double longitude) {
            this.name = name;
            this.area = area;
            this.latitude = latitude;
            this.longitude = longitude;
        }
    }

    /** Coordinates rounded to two decimals, about a kilometre, before they are kept or sent. */
    static String rounded(double degrees) {
        return String.format(Locale.ROOT, "%.2f", degrees);
    }

    public static boolean on(SharedPreferences prefs) {
        return prefs.getBoolean(ENABLED, false);
    }

    public static String placeName(SharedPreferences prefs) {
        return prefs.getString(PLACE, null);
    }

    /**
     * The weather line for the card, such as "Lahore 22° · Partly cloudy · 25° / 14°", or null.
     * Starts a refresh in the background when the line is older than 30 minutes.
     */
    public static String line(Context context) {
        SharedPreferences prefs = IslandConfig.prefs(context);
        if (!on(prefs) || prefs.getString(LAT, null) == null) return null;
        long now = System.currentTimeMillis();
        long at = prefs.getLong(AT, 0);
        String place = prefs.getString(LAT, "") + "," + prefs.getString(LON, "") + "," + prefs.getBoolean(FAHRENHEIT, false);
        boolean current = place.equals(prefs.getString(FOR, null));
        if ((!current || now < at || now - at > FRESH_MS) && !fetching && (now < lastTry || now - lastTry > 60_000L)) {
            lastTry = now;
            fetching = true;
            Context app = context.getApplicationContext();
            new Thread(() -> {
                try {
                    refresh(app);
                } finally {
                    fetching = false;
                }
            }, "andronymic-weather").start();
        }
        if (!current || now - at > SHOWN_MS || now < at) return null;
        return prefs.getString(LINE, null);
    }

    private static void refresh(Context context) {
        SharedPreferences prefs = IslandConfig.prefs(context);
        String lat = prefs.getString(LAT, null), lon = prefs.getString(LON, null);
        if (!on(prefs) || lat == null || lon == null) return;
        boolean fahrenheit = prefs.getBoolean(FAHRENHEIT, false);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("latitude", lat);
        params.put("longitude", lon);
        params.put("current", "temperature_2m,weather_code,is_day");
        params.put("daily", "temperature_2m_max,temperature_2m_min");
        params.put("forecast_days", "1");
        params.put("timezone", "auto");
        if (fahrenheit) params.put("temperature_unit", "fahrenheit");
        try {
            Https.Reply reply = Https.get("api.open-meteo.com", "/v1/forecast", params);
            if (reply.status != 200) return;
            JSONObject json = new JSONObject(reply.body);
            JSONObject now = json.getJSONObject("current");
            JSONObject daily = json.optJSONObject("daily");
            long temperature = Math.round(now.getDouble("temperature_2m"));
            int code = now.optInt("weather_code", -1);
            StringBuilder line = new StringBuilder();
            String name = prefs.getString(PLACE, "");
            if (!name.isEmpty()) line.append(name).append(' ');
            line.append(temperature).append('°');
            int description = describe(code);
            if (description != 0) line.append(" · ").append(context.getString(description));
            if (daily != null) {
                JSONArray high = daily.optJSONArray("temperature_2m_max"), low = daily.optJSONArray("temperature_2m_min");
                if (high != null && low != null && high.length() > 0 && low.length() > 0) {
                    line.append(" · ").append(Math.round(high.getDouble(0))).append("° / ")
                            .append(Math.round(low.getDouble(0))).append('°');
                }
            }
            int icon = code == 0 || code == 1 ? (now.optInt("is_day", 1) == 1 ? IslandItem.SYMBOL_SUN : IslandItem.SYMBOL_MOON)
                    : code >= 95 ? IslandItem.SYMBOL_STORM
                    : code >= 71 && code <= 77 || code == 85 || code == 86 ? IslandItem.SYMBOL_SNOW
                    : code >= 51 ? IslandItem.SYMBOL_RAIN : IslandItem.SYMBOL_CLOUD;
            main.post(() -> {
                if (!on(prefs) || !lat.equals(prefs.getString(LAT, null)) || !lon.equals(prefs.getString(LON, null))
                        || fahrenheit != prefs.getBoolean(FAHRENHEIT, false)) return;
                prefs.edit().putString(LINE, line.toString()).putLong(AT, System.currentTimeMillis())
                        .putInt("weather_symbol", icon).putString(FOR, lat + "," + lon + "," + fahrenheit).apply();
                IslandHub.refresh();
            });
        } catch (IOException | JSONException unavailable) {
            // No network or an unexpected reply: keep the last line until it is too old to show.
        }
    }

    /** Open-Meteo's WMO weather codes, grouped into plain words. */
    static int describe(int code) {
        if (code == 0) return R.string.weather_clear;
        if (code == 1) return R.string.weather_mostly_clear;
        if (code == 2) return R.string.weather_partly_cloudy;
        if (code == 3) return R.string.weather_overcast;
        if (code == 45 || code == 48) return R.string.weather_fog;
        if (code >= 51 && code <= 57) return R.string.weather_drizzle;
        if (code >= 61 && code <= 67 || code >= 80 && code <= 82) return R.string.weather_rain;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return R.string.weather_snow;
        if (code >= 95 && code <= 99) return R.string.weather_thunder;
        return 0;
    }

    /** Searches places by name. Sends only the name typed and the phone's language. Not on the main thread. */
    public static List<Place> search(String name) throws IOException, JSONException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("name", name);
        params.put("count", "8");
        params.put("language", Locale.getDefault().getLanguage());
        params.put("format", "json");
        Https.Reply reply = Https.get("geocoding-api.open-meteo.com", "/v1/search", params);
        List<Place> places = new ArrayList<>();
        if (reply.status != 200) return places;
        JSONArray results = new JSONObject(reply.body).optJSONArray("results");
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r == null || !r.has("latitude") || !r.has("longitude")) continue;
            String area = String.join(", ", nonEmpty(r.optString("admin1", ""), r.optString("country", "")));
            places.add(new Place(r.optString("name", ""), area, r.getDouble("latitude"), r.getDouble("longitude")));
        }
        return places;
    }

    private static List<String> nonEmpty(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) if (v != null && !v.isEmpty()) out.add(v);
        return out;
    }

    /** Keeps a place, with its coordinates rounded, and drops the old weather line. */
    public static void choose(Context context, String name, double latitude, double longitude) {
        IslandConfig.prefs(context).edit().putString(PLACE, name).putString(LAT, rounded(latitude))
                .putString(LON, rounded(longitude)).remove(LINE).remove(AT).remove(FOR).apply();
        lastTry = 0;
    }

    /** Forgets the place and the last weather. */
    public static void forget(Context context) {
        IslandConfig.prefs(context).edit().remove(PLACE).remove(LAT).remove(LON).remove(LINE).remove(AT)
                .remove(FOR).putBoolean(ENABLED, false).apply();
    }

    /**
     * Reads this phone's approximate location once, with coarse location only, and keeps it as
     * the weather place. Never asks for updates; Android 10 uses the last approximate fix.
     */
    public static void locateOnce(Context context, Consumer<Boolean> done) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            done.accept(false);
            return;
        }
        LocationManager manager = context.getSystemService(LocationManager.class);
        if (manager == null || !manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            done.accept(false);
            return;
        }
        Consumer<Location> keep = location -> {
            if (location == null) {
                done.accept(false);
                return;
            }
            choose(context, context.getString(R.string.weather_near_you), location.getLatitude(), location.getLongitude());
            done.accept(true);
        };
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                manager.getCurrentLocation(LocationManager.NETWORK_PROVIDER, new android.os.CancellationSignal(),
                        context.getMainExecutor(), keep);
            } else {
                keep.accept(manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER));
            }
        } catch (SecurityException | IllegalArgumentException refused) {
            done.accept(false);
        }
    }
}
