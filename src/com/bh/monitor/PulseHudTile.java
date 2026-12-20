package com.bh.monitor;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Toggle Pulse from Quick Settings through a visible, user-initiated launch. */
public final class PulseHudTile extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        sync();
    }

    private void sync() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel("Pulse Mini HUD");
        tile.setState(PulseHudService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(PulseHudService.running ? "Aktif" : "Tap untuk mulai");
        }
        tile.updateTile();
    }

    @Override public void onClick() {
        super.onClick();
        if (PulseHudService.running) {
            stopService(new Intent(this, PulseHudService.class));
            sync();
            return;
        }

        // The activity stays visible until the overlay is attached or startup fails.
        Intent launch = new Intent(this, PulseHudPermissionActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pending = PendingIntent.getActivity(this, 44, launch,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pending);
            } else {
                startActivityAndCollapse(launch);
            }
        } catch (RuntimeException error) {
            android.util.Log.w("PulseHud", "Could not open Pulse launcher", error);
            Toast.makeText(this, "Pulse tidak dapat dibuka dari Pusat Kontrol.",
                    Toast.LENGTH_LONG).show();
        }
    }
}
