package dev.island;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** A local, persistent switch. Enabling privacy is always allowed, revealing needs unlock. */
public final class PrivacyTile extends TileService implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override public void onStartListening() {
        super.onStartListening();
        IslandConfig.prefs(this).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }

    @Override public void onStopListening() {
        IslandConfig.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onStopListening();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (IslandConfig.PRIVACY.equals(key)) refresh();
    }

    @Override public void onClick() {
        super.onClick();
        boolean next = !IslandConfig.privateSharing(this);
        if (!next && isLocked()) unlockAndRun(() -> {
            if (IslandConfig.unlocked(this)) setPrivacy(false);
        });
        else setPrivacy(next);
    }

    private void setPrivacy(boolean enabled) {
        IslandConfig.prefs(this).edit().putBoolean(IslandConfig.PRIVACY, enabled).apply();
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean hidden = IslandConfig.privateSharing(this);
        tile.setState(hidden ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        String label = getString(R.string.privacy_tile);
        String status = getString(hidden ? R.string.privacy_hidden : R.string.privacy_off);
        tile.setLabel(label);
        tile.setSubtitle(status);
        tile.setContentDescription(getString(R.string.privacy_description, label, status));
        tile.updateTile();
    }
}
