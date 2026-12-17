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
        SharedPreferences preferences = Prefs.of(this);
        preferences.edit().putBoolean(Prefs.ENABLED, !Prefs.on(preferences, Prefs.ENABLED)).apply();
        IslandListener.refreshIfConnected();
        show();
    }

    private void show() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        tile.setState(Prefs.on(Prefs.of(this), Prefs.ENABLED) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
