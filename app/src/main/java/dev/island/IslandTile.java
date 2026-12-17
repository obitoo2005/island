package dev.island;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import dev.island.events.IslandListener;

/** A Quick Settings tile that turns the island on and off. */
public final class IslandTile extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        show();
    }

    @Override
    public void onClick() {
        super.onClick();
        SharedPreferences preferences = IslandConfig.prefs(this);
        preferences.edit().putBoolean("enabled", !preferences.getBoolean("enabled", false)).apply();
        IslandListener.refreshIfConnected();
        IslandListener.reconnect(this);
        IslandHub.refresh();
        show();
    }

    private void show() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(IslandConfig.prefs(this).getBoolean("enabled", false) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
