package com.bh.monitor;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Toggle the independent Pulse overlay from Android/HyperOS Quick Settings. */
public final class PulseHudTile extends TileService {
    @Override public void onStartListening() {super.onStartListening();sync();}
    private void sync() {
        Tile t=getQsTile();if (t==null) return;
        t.setLabel("Pulse Mini HUD");
        t.setState(PulseHudService.running?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT>=29) t.setSubtitle(PulseHudService.running?"Aktif":"Tap untuk mulai");
        t.updateTile();
    }
    private void openPermissionScreen() {
        Intent i=new Intent(this,PulseHudPermissionActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (Build.VERSION.SDK_INT>=34) {
            PendingIntent pi=PendingIntent.getActivity(this,44,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            // This overload is required on Android 13 and earlier.
            startActivityAndCollapse(i);
        }
    }
    @Override public void onClick() {
        super.onClick();
        if (PulseHudService.running) {
            stopService(new Intent(this,PulseHudService.class));sync();return;
        }
        if (!Settings.canDrawOverlays(this)) {openPermissionScreen();return;}
        try {
            Intent i=new Intent(this,PulseHudService.class);
            if (Build.VERSION.SDK_INT>=26) startForegroundService(i);else startService(i);
        } catch (RuntimeException denied) {openPermissionScreen();}
        sync();
    }
}
