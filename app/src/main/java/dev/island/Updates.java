package dev.island;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import dev.island.events.Net;

/** Checks Island's GitHub releases for a newer version, only when asked from Settings. */
final class Updates {
    private static final String LATEST = "https://api.github.com/repos/obitoo2005/island/releases/latest";

    private Updates() {}

    static void check(Context context) {
        Toast.makeText(context, R.string.update_checking, Toast.LENGTH_SHORT).show();
        Net.get(LATEST, body -> {
            String tag = null;
            String page = null;
            if (body != null) {
                try {
                    JSONObject release = new JSONObject(body);
                    tag = release.optString("tag_name", null);
                    page = release.optString("html_url", null);
                } catch (JSONException ignored) {
                    // Treated as no answer below.
                }
            }
            if (tag == null || page == null || !page.startsWith("https://github.com/")) {
                Toast.makeText(context, R.string.update_unknown, Toast.LENGTH_LONG).show();
                return;
            }
            if (newer(tag, installed(context))) {
                Toast.makeText(context, context.getString(R.string.update_found, tag), Toast.LENGTH_LONG).show();
                try {
                    context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(page)));
                } catch (RuntimeException noBrowser) {
                    // The toast above still says a new version exists.
                }
            } else {
                Toast.makeText(context, R.string.update_none, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String installed(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null ? "0" : name;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** True when version {@code tag}, such as "v0.3.0", is later than {@code current}. */
    static boolean newer(String tag, String current) {
        int[] a = parts(tag);
        int[] b = parts(current);
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }

    private static int[] parts(String version) {
        String[] pieces = version.replaceAll("[^0-9.]", "").split("\\.");
        int[] numbers = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            try {
                numbers[i] = pieces[i].isEmpty() ? 0 : Integer.parseInt(pieces[i]);
            } catch (NumberFormatException e) {
                numbers[i] = 0;
            }
        }
        return numbers;
    }
}
