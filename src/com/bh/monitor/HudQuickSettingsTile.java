package com.bh.monitor;

import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * User-invoked Quick Settings entry point for the persistent floating HUD.
 * The tile never bypasses overlay permission or starts a background service
 * without a direct tile interaction.
 */
public final class HudQuickSettingsTile extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        syncTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!Settings.canDrawOverlays(this)) {
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivityAndCollapse(launch);
            return;
        }

        Intent service = new Intent(this, SceneOverlayService.class);
        if (SceneOverlayService.isHudRunning) {
            service.setAction(SceneOverlayService.ACTION_STOP);
        } else {
            service.setAction(SceneOverlayService.ACTION_START);
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
        } catch (RuntimeException denied) {
            // The user can reopen the app to review overlay and notification access.
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivityAndCollapse(launch);
        }
        getQsTile().setState(SceneOverlayService.isHudRunning
                ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        getQsTile().updateTile();
    }

    private void syncTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel(getString(R.string.tile_hud));
        tile.setState(SceneOverlayService.isHudRunning
                ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
