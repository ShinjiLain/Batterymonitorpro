package com.bh.monitor;

import android.content.ComponentName;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Separate Quick Settings buttons for display selection. */
public final class RefreshRateTiles {
    public static final String ACTION_TILE_APPLIED = "com.bh.monitor.DISPLAY_TILE_APPLIED";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Class<?>[] TILES = {Hz60.class, Hz90.class, Hz120.class, DefaultHz.class};

    private RefreshRateTiles() {}

    public static void requestSync(Context context) {
        for (Class<?> tile : TILES) {
            try {
                TileService.requestListeningState(context, new ComponentName(context, tile));
            } catch (RuntimeException ignored) {}
        }
    }

    public static final class Hz60 extends Base { public Hz60() { super(60); } }
    public static final class Hz90 extends Base { public Hz90() { super(90); } }
    public static final class Hz120 extends Base { public Hz120() { super(120); } }
    public static final class DefaultHz extends Base { public DefaultHz() { super(0); } }

    public abstract static class Base extends TileService implements DisplayManager.DisplayListener {
        private final int target;
        private DisplayManager displays;

        public Base(int target) { this.target = target; }

        @Override public void onStartListening() {
            super.onStartListening();
            displays = (DisplayManager) getSystemService(DISPLAY_SERVICE);
            if (displays != null) displays.registerDisplayListener(this, MAIN);
            sync();
        }

        @Override public void onStopListening() {
            if (displays != null) displays.unregisterDisplayListener(this);
            displays = null;
            super.onStopListening();
        }

        @Override public void onDisplayAdded(int id) { sync(); }
        @Override public void onDisplayRemoved(int id) { sync(); }
        @Override public void onDisplayChanged(int id) {
            if (id == android.view.Display.DEFAULT_DISPLAY) sync();
        }

        private void sync() {
            Tile tile = getQsTile();
            if (tile == null) return;
            int selected = DisplayRefreshController.selectedHz(this);
            int active = DisplayRefreshController.activeHz(this);
            boolean supported = target == 0 || DisplayRefreshController.supported(this, target);
            boolean isActive = target == 0 ? selected == 0 : selected == target && active == target;
            tile.setLabel(target == 0 ? "Hz Bawaan" : target + " Hz");
            tile.setState(!supported ? Tile.STATE_UNAVAILABLE
                    : isActive ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            if (Build.VERSION.SDK_INT >= 29) {
                String mode = active > 0 ? active + " Hz" : "belum terbaca";
                tile.setSubtitle(!supported ? "Tidak didukung"
                        : selected == target && target != 0 && active != target
                        ? "Diminta · mode " + mode : "Mode " + mode);
            }
            tile.updateTile();
        }

        @Override public void onClick() {
            super.onClick();
            Context app = getApplicationContext();
            if (target != 0 && !DisplayRefreshController.supported(app, target)) return;
            SceneOverlayController.setRefreshRate(app, target);
        }
    }
}
