package dev.island;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** A local, persistent switch. Enabling privacy is always allowed, revealing needs unlock. */
public final class PrivacyTile extends TileService implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override public void onStartListening() {
        super.onStartListening();
        Astra.prefs(this).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }

    @Override public void onStopListening() {
        Astra.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onStopListening();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (Astra.PRIVACY.equals(key)) refresh();
    }

    @Override public void onClick() {
        super.onClick();
        boolean next = !Astra.privateSharing(this);
        if (!next && isLocked()) unlockAndRun(() -> {
            if (Astra.unlocked(this)) setPrivacy(false);
        });
        else setPrivacy(next);
    }

    private void setPrivacy(boolean enabled) {
        Astra.prefs(this).edit().putBoolean(Astra.PRIVACY, enabled).apply();
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean hidden = Astra.privateSharing(this);
        tile.setState(hidden ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.privacy_tile));
        tile.setSubtitle(hidden ? "Content hidden" : "Off");
        tile.setContentDescription(hidden ? "Astra privacy on" : "Astra privacy off");
        tile.updateTile();
    }
}
