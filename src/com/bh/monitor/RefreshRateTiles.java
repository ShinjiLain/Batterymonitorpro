package com.bh.monitor;

import android.content.ComponentName;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Separate Quick Settings buttons for direct display selection. */
public final class RefreshRateTiles {
    public static final String ACTION_TILE_APPLIED = "com.bh.monitor.DISPLAY_TILE_APPLIED";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final Class<?>[] TILES = {Hz60.class, Hz90.class, Hz120.class, DefaultHz.class};

    private RefreshRateTiles() {}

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
            boolean supported = target == 0 || DisplayRefreshController.supported(this, target);
            tile.setLabel(target == 0 ? "Hz Bawaan" : target + " Hz");
            tile.setState(!supported ? Tile.STATE_UNAVAILABLE
                    : selected == target ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            if (Build.VERSION.SDK_INT >= 29) {
                int physical = DisplayRefreshController.activeHz(this);
                String subtitle;
                if (!supported) subtitle = "Tidak didukung";
                else if (target == 0 && selected == 0) subtitle = "Auto · fisik " + physical + " Hz";
                else if (selected == target) subtitle = "Pilihan tersimpan · fisik " + physical + " Hz";
                else subtitle = physical > 0 ? "Fisik " + physical + " Hz" : "Mode layar";
                tile.setSubtitle(subtitle);
            }
            tile.updateTile();
        }

        @Override public void onClick() {
            super.onClick();
            final Context app = getApplicationContext();
            final int choice = target;
            final int sequence = SEQUENCE.incrementAndGet();
            if (choice != 0 && !DisplayRefreshController.supported(app, choice)) {
                Toast.makeText(app, "Mode " + choice + " Hz tidak didukung.", Toast.LENGTH_SHORT).show();
                return;
            }
            WORK.execute(new Runnable() {
                @Override public void run() {
                    if (sequence != SEQUENCE.get()) return;
                    RootShell shell = new RootShell();
                    boolean ok;
                    try {
                        ok = choice == 0 ? DisplayRefreshController.restoreAuto(app, shell)
                                : DisplayRefreshController.apply(app, shell, choice);
                    } catch (RuntimeException failure) {
                        ok = false;
                    } finally {
                        shell.disconnect();
                    }
                    if (ok) {
                        app.sendBroadcast(new android.content.Intent(ACTION_TILE_APPLIED).setPackage(app.getPackageName()));
                    }
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            for (Class<?> cls : TILES) {
                                TileService.requestListeningState(app, new ComponentName(app, cls));
                            }
                        }
                    });
                    final boolean applied = ok;
                    MAIN.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (sequence != SEQUENCE.get()) return;
                            int actual = DisplayRefreshController.activeHz(app);
                            String msg = !applied ? "Gagal mengubah Hz. Periksa akses root dan dukungan ROM."
                                    : choice == 0 ? "Setelan refresh bawaan dipulihkan. Mode fisik Android " + actual + " Hz."
                                    : DisplayRefreshController.usesVendorPolicy(app)
                                        ? "Pilihan HyperOS disetel ke " + choice + " Hz. Mode fisik Android "
                                            + actual + " Hz; angka fisik bukan batas render VRR."
                                        : actual == choice ? "Layar aktif " + actual + " Hz."
                                        : "Target " + choice + " Hz tersimpan. Mode fisik Android " + actual
                                            + " Hz; kebijakan sistem dapat membatasi.";
                            Toast.makeText(app, msg, Toast.LENGTH_LONG).show();
                        }
                    }, 1500L);
                }
            });
            sync();
        }
    }
}
