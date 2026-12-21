package com.bh.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ResultReceiver;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.Gravity;
import android.view.WindowManager;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Independent overlay; the original Scene HUD keeps its own service and settings. */
public final class PulseHudService extends Service implements PulseHudView.Host {
    public static final String STOP = "com.bh.monitor.PULSE_STOP";
    static final String EXTRA_START_RESULT = "pulse_start_result";
    static final int RESULT_READY = 1;
    static final int RESULT_PERMISSION_REQUIRED = 2;
    static final int RESULT_FAILED = 3;
    private static final String CHANNEL = "pulse_mini_hud";
    private static final int NOTIFICATION = 8044;
    public static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<ResultReceiver> waiting = new ArrayList<ResultReceiver>();
    private WindowManager wm;
    private WindowManager.LayoutParams layout;
    private PulseHudView view;
    private PulseHudMode mode = PulseHudMode.GRAPH;
    private SharedPreferences prefs;
    private SharedPreferences optionPrefs;
    private ScheduledExecutorService worker;
    private PulseTelemetry telemetry;
    private volatile boolean ended;
    private float x, y;

    private final android.content.BroadcastReceiver refreshReceiver = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (intent == null || !RefreshRateTiles.ACTION_TILE_APPLIED.equals(intent.getAction())) return;
            String status = intent.getStringExtra(DisplayRefreshController.EXTRA_STATUS);
            int target = intent.getIntExtra(DisplayRefreshController.EXTRA_TARGET, 0);
            int rate = DisplayRefreshController.CHECKING.equals(status) && target != 0
                    ? target : DisplayRefreshController.selectedHz(PulseHudService.this);
            requestWindowRate(rate);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        android.content.IntentFilter filter = new android.content.IntentFilter(RefreshRateTiles.ACTION_TILE_APPLIED);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(refreshReceiver, filter,
                android.content.Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(refreshReceiver, filter);
    }

    private void requestWindowRate(int rate) {
        if (layout == null || wm == null || view == null || !view.isAttachedToWindow()) return;
        layout.preferredDisplayModeId = 0;
        layout.preferredRefreshRate = rate;
        try { wm.updateViewLayout(view, layout); } catch (RuntimeException ignored) {}
    }

    @Override public void refreshRate(int hz) {
        SceneOverlayController.setRefreshRate(this, hz);
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void syncTile() {
        try {
            TileService.requestListeningState(this, new ComponentName(this, PulseHudTile.class));
        } catch (RuntimeException ignored) {}
    }

    private void reportStartResult(int result) {
        for (ResultReceiver receiver : waiting) {
            try {
                receiver.send(result, null);
            } catch (RuntimeException ignored) {}
        }
        waiting.clear();
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Pulse Mini HUD", NotificationManager.IMPORTANCE_LOW));
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, PulseHudService.class).setAction(STOP), flags);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP), flags);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_pulse_hud)
                .setContentTitle("Pulse Mini HUD")
                .setContentText("Ketuk untuk membuka Battery Monitor Pro")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_pulse_hud, "Tutup", stop).build())
                .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            ResultReceiver receiver = (ResultReceiver) intent.getParcelableExtra(EXTRA_START_RESULT);
            if (receiver != null) waiting.add(receiver);
        }
        if (view != null) {
            if (running && view.isAttachedToWindow()) reportStartResult(RESULT_READY);
            return START_NOT_STICKY;
        }
        try {
            startForeground(NOTIFICATION, notification());
            if (!Settings.canDrawOverlays(this)) {
                reportStartResult(RESULT_PERMISSION_REQUIRED);
                stopSelf();
                return START_NOT_STICKY;
            }
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            prefs = getSharedPreferences("pulse_hud_layout", MODE_PRIVATE);
            optionPrefs = getSharedPreferences(PulseHudOptions.PREFS, MODE_PRIVATE);
            mode = PulseHudMode.restore(prefs.contains("mode"),
                    prefs.getInt("mode", PulseHudMode.GRAPH.ordinal()),
                    prefs.contains("expanded"), prefs.getBoolean("expanded", true));
            PulseHudOptions options = new PulseHudOptions(this);
            mode = PulseHudMode.fromIndex(options.number("mode", mode.ordinal()));
            view = new PulseHudView(this, this, mode);
            optionPrefs.registerOnSharedPreferenceChangeListener(optionListener);
            layout = new WindowManager.LayoutParams(windowWidth(), -2,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            layout.preferredRefreshRate = DisplayRefreshController.selectedHz(this);
            layout.gravity = Gravity.TOP | Gravity.LEFT;
            x = prefs.getFloat("x", dp(12));
            y = prefs.getFloat("y", dp(80));
            layout.x = Math.round(x);
            layout.y = Math.round(y);
            view.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(android.view.View changed, int left, int top,
                        int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                        changed.post(new Runnable() {
                            @Override public void run() {
                                clamp(true);
                            }
                        });
                    }
                }
            });
            wm.addView(view, layout);
            telemetry = new PulseTelemetry(this);
            worker = Executors.newSingleThreadScheduledExecutor();
            worker.scheduleWithFixedDelay(new Runnable() {
                @Override public void run() {
                    if (ended) return;
                    final PulseTelemetry.Sample sample;
                    try {
                        sample = telemetry.sample();
                    } catch (RuntimeException error) {
                        android.util.Log.w("PulseHud", "Telemetry sample unavailable", error);
                        return;
                    }
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (!ended && view != null) view.update(sample);
                        }
                    });
                }
            }, 0, 2000, TimeUnit.MILLISECONDS);
            // View.post runs after attachment when the view has not attached yet.
            view.post(new Runnable() {
                @Override public void run() {
                    if (view != null && view.isAttachedToWindow() && !ended) {
                        running = true;
                        clamp(true);
                        syncTile();
                        reportStartResult(RESULT_READY);
                    } else {
                        reportStartResult(RESULT_FAILED);
                        stopSelf();
                    }
                }
            });
        } catch (RuntimeException error) {
            android.util.Log.w("PulseHud", "Overlay could not start", error);
            reportStartResult(RESULT_FAILED);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int windowWidth() {
        int desired = dp(view.preferredWidthDp());
        int screen = getResources().getDisplayMetrics().widthPixels;
        return screen > 0 ? Math.max(1, Math.min(desired, Math.max(1, screen - dp(8)))) : desired;
    }

    private void resizeForMode() {
        if (layout == null || view == null) return;
        layout.width = windowWidth();
        clamp(true);
        view.post(new Runnable() {
            @Override public void run() {
                clamp(true);
            }
        });
    }

    private void clamp(boolean update) {
        if (wm == null || view == null || layout == null || !running) return;
        int width = getResources().getDisplayMetrics().widthPixels;
        int height = getResources().getDisplayMetrics().heightPixels;
        x = Math.max(0, Math.min(x, Math.max(0, width - layout.width)));
        y = Math.max(0, Math.min(y, Math.max(0, height - view.getHeight())));
        layout.x = Math.round(x);
        layout.y = Math.round(y);
        if (update) {
            try {
                wm.updateViewLayout(view, layout);
            } catch (RuntimeException ignored) {}
        }
    }

    @Override public void drag(float dx, float dy, boolean finished) {
        x += dx;
        y += dy;
        clamp(true);
        if (finished && prefs != null) prefs.edit().putFloat("x", x).putFloat("y", y).apply();
    }

    @Override public void close() {
        stopSelf();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener optionListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences shared, String key) {
            if (view == null || ended) return;
            if ("mode".equals(key)) {
                PulseHudMode next = PulseHudMode.fromIndex(new PulseHudOptions(PulseHudService.this)
                        .number("mode", PulseHudMode.GRAPH.ordinal()));
                if (next != mode) {
                    mode = next;
                    if (prefs != null) prefs.edit().putInt("mode", mode.ordinal()).apply();
                    view.setExternalMode(mode);
                    resizeForMode();
                }
            } else {
                view.updateOptions();
            }
        }
    };

    @Override public void modeChanged(PulseHudMode next) {
        mode = next;
        if (prefs != null) prefs.edit().putInt("mode", mode.ordinal()).remove("expanded").apply();
        new PulseHudOptions(this).set("mode", Integer.toString(mode.ordinal()));
        resizeForMode();
    }

    @Override public void layoutChanged() {
        resizeForMode();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        resizeForMode();
    }

    @Override public void onDestroy() {
        ended = true;
        try { unregisterReceiver(refreshReceiver); } catch (RuntimeException ignored) {}
        if (optionPrefs != null) optionPrefs.unregisterOnSharedPreferenceChangeListener(optionListener);
        running = false;
        reportStartResult(RESULT_FAILED);
        main.removeCallbacksAndMessages(null);
        if (worker != null) worker.shutdownNow();
        final PulseTelemetry old = telemetry;
        if (old != null) {
            new Thread(new Runnable() {
                @Override public void run() {
                    old.close();
                }
            }, "pulse-close").start();
        }
        if (wm != null && view != null) {
            try {
                wm.removeView(view);
            } catch (RuntimeException ignored) {}
        }
        view = null;
        syncTile();
        stopForeground(true);
        super.onDestroy();
    }
}
