package com.bh.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class SceneOverlayService extends Service {

    public static final String ACTION_START = "com.bh.monitor.v140.START_HUD";
    public static final String ACTION_STOP = "com.bh.monitor.v140.STOP_HUD";
    public static final String ACTION_SET_FPS = "com.bh.monitor.v140.SET_FPS";
    public static final String ACTION_SET_TOUCH_500 = "com.bh.monitor.v140.SET_TOUCH_500";
    public static final String EXTRA_FPS = "fps";
    public static final String EXTRA_ENABLE = "enable";

    private static final String CHANNEL_ID = "bh_scene_hud_140";
    private static final long POLL_MS = 500L;

    private WindowManager wm;
    private View hudView;
    private TextView tvHud;
    private TextView tvTitle;
    private TextView btn500;
    private TextView btn60;
    private TextView btn90;
    private TextView btn120;
    private WindowManager.LayoutParams params;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean pollingBusy = new AtomicBoolean(false);
    private final AtomicBoolean touchBusy = new AtomicBoolean(false);
    private RootShell shell;

    private boolean miniMode = false;
    private String lastPkg = "unknown";
    private long lastPkgCheckMs = 0L;

    private long[] prevCpuTotal = null;
    private long[] prevCpuIdle = null;
    private int currentRefreshHz = 120;

    private boolean touch500Enabled = false;
    private String cachedTouchNode = "";
    private String savedTouchOrigVal = "";
    private String lastTouchStatus = "touch:OFF";

    public static final String ACTION_HUD_STATE = "com.bh.monitor.ACTION_HUD_STATE";
    public static final String EXTRA_RUNNING = "running";
    public static volatile boolean isHudRunning = false;
    private volatile boolean overlayAttached = false;
    private volatile boolean destroyed = false;
    private final java.util.concurrent.ExecutorService hudExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
                @Override public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "bh-hud-worker");
                    t.setDaemon(true);
                    return t;
                }
            });

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (!destroyed && overlayAttached && pollingBusy.compareAndSet(false, true)) {
                try {
                    hudExecutor.execute(new Runnable() {
                        @Override public void run() {
                            try {
                                final String text = collectHudText();
                                handler.post(new Runnable() {
                                    @Override public void run() {
                                        if (destroyed) return;
                                        if (tvHud != null) tvHud.setText(text);
                                        if (tvTitle != null) tvTitle.setText("SCENE v1.4");
                                        updateControlsUi();
                                    }
                                });
                            } finally { pollingBusy.set(false); }
                        }
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {
                    pollingBusy.set(false);
                }
            }
            if (!destroyed && overlayAttached) handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        destroyed = false;
        overlayAttached = false;
        shell = new RootShell();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
        startForeground(4043, buildNotification("Scene HUD v1.4.0 aktif"));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String act = intent.getAction();
            if (ACTION_STOP.equals(act)) { stopSelf(); return START_NOT_STICKY; }
            if (ACTION_SET_FPS.equals(act)) {
                applyRefreshRate(intent.getIntExtra(EXTRA_FPS, 120));
                if (!overlayAttached) {
                    try {
                        hudExecutor.execute(new Runnable() {
                            @Override public void run() {
                                handler.post(new Runnable() {
                                    @Override public void run() {
                                        if (!overlayAttached) { stopForeground(true); stopSelfResult(startId); }
                                    }
                                });
                            }
                        });
                    } catch (java.util.concurrent.RejectedExecutionException ignored) {
                        stopForeground(true); stopSelfResult(startId);
                    }
                    return START_NOT_STICKY;
                }
                return START_STICKY;
            }
            if (ACTION_SET_TOUCH_500.equals(act)) {
                applyTouchSampling500(intent.getBooleanExtra(EXTRA_ENABLE, true));
                if (!overlayAttached) { stopForeground(true); stopSelfResult(startId); return START_NOT_STICKY; }
                return START_STICKY;
            }
        }
        if (!Settings.canDrawOverlays(this)) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
        if (!overlayAttached) {
            attachOverlay();
            overlayAttached = true;
            notifyHudState(true);
            handler.removeCallbacks(pollRunnable);
            handler.post(pollRunnable);
        }
        return START_STICKY;
    }

    private void attachOverlay() {
        removeOverlaySafe();
        View root = LayoutInflater.from(this).inflate(R.layout.scene_hud_overlay, null);
        hudView = root;
        tvTitle = root.findViewById(R.id.tv_hud_title);
        tvHud = root.findViewById(R.id.tv_hud_body);
        btn500 = root.findViewById(R.id.btn_hud_500hz);
        btn60 = root.findViewById(R.id.btn_hud_60);
        btn90 = root.findViewById(R.id.btn_hud_90);
        btn120 = root.findViewById(R.id.btn_hud_120);

        if (tvTitle != null) tvTitle.setText("SCENE v1.4");
        if (tvHud != null) tvHud.setText("Memuat telemetri v1.4.0...");
        bindHudControls(root);
        updateControlsUi();

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 24;
        params.y = 140;

        attachDragListener(root.findViewById(R.id.scene_hud_root));
        wm.addView(hudView, params);
    }

    private void bindHudControls(View root) {
        if (btn60 != null) btn60.setOnClickListener(hzListener(60));
        if (btn90 != null) btn90.setOnClickListener(hzListener(90));
        if (btn120 != null) btn120.setOnClickListener(hzListener(120));
        if (btn500 != null) {
            btn500.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { applyTouchSampling500(!touch500Enabled); }
            });
        }
        View btnMini = root.findViewById(R.id.btn_hud_mini);
        if (btnMini != null) {
            btnMini.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    miniMode = !miniMode;
                    if (tvHud != null) {
                        tvHud.setVisibility(View.VISIBLE);
                        tvHud.setSingleLine(miniMode);
                        tvHud.setMaxLines(miniMode ? 1 : 20);
                    }
                    handler.removeCallbacks(pollRunnable);
                    handler.post(pollRunnable);
                }
            });
        }
        View btnClose = root.findViewById(R.id.btn_hud_close);
        if (btnClose != null) {
            btnClose.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { stopSelf(); }
            });
        }
    }

    private View.OnClickListener hzListener(final int hz) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyRefreshRate(hz);
            }
        };
    }

    private void updateControlsUi() {
        styleHz(btn60, currentRefreshHz == 60);
        styleHz(btn90, currentRefreshHz == 90);
        styleHz(btn120, currentRefreshHz == 120);

        if (btn500 != null) {
            if (touch500Enabled) {
                btn500.setText("500Hz ON");
                btn500.setTextColor(0xFF6EE7A8);
                btn500.setBackgroundColor(0xFF133A2A);
            } else {
                btn500.setText("500Hz OFF");
                btn500.setTextColor(0xFFFBBF24);
                btn500.setBackgroundColor(0xFF2A1E10);
            }
        }
    }

    private void styleHz(TextView tv, boolean active) {
        if (tv == null) return;
        tv.setTextColor(active ? 0xFF6EE7A8 : 0xFFDCE7F3);
        tv.setBackgroundColor(active ? 0xFF133A2A : 0xFF152638);
    }

    private void attachDragListener(View dragTarget) {
        if (dragTarget == null) return;
        dragTarget.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downRawX, downRawY;
            private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (hudView == null || wm == null || params == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x; startY = params.y;
                        downRawX = e.getRawX(); downRawY = e.getRawY();
                        moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - downRawX);
                        int dy = Math.round(e.getRawY() - downRawY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                        params.x = Math.max(0, startX + dx);
                        params.y = Math.max(0, startY + dy);
                        try { wm.updateViewLayout(hudView, params); } catch (IllegalArgumentException | IllegalStateException ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            int sw = getResources().getDisplayMetrics().widthPixels;
                            int w = hudView.getWidth();
                            params.x = (params.x + w / 2 < sw / 2) ? 12 : Math.max(12, sw - w - 12);
                            try { wm.updateViewLayout(hudView, params); } catch (IllegalArgumentException | IllegalStateException ignored) {}
                        }
                        return true;
                    default: return false;
                }
            }
        });
    }

    private String collectHudText() {
        long now = System.currentTimeMillis();
        if (now - lastPkgCheckMs > 1500L) {
            lastPkgCheckMs = now;
            String pkgOut = shell.exec(
                    "dumpsys window displays 2>/dev/null | grep -E 'mCurrentFocus|mFocusedApp' | head -n 1",
                    1200L);
            String parsed = extractPackage(pkgOut);
            if (!parsed.isEmpty()) lastPkg = parsed;
        }
        String batch = shell.exec(
                "cat /proc/meminfo 2>/dev/null | head -n 3; "
                        + "echo '---CPU---'; cat /proc/stat 2>/dev/null | grep -E '^cpu[0-9]+ '; "
                        + "echo '---GPU---'; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; "
                        + "cat /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null; "
                        + "echo '---FPS---'; cat /sys/class/drm/sde-crtc-0/measured_fps 2>/dev/null; "
                        + "echo '---HZ---'; cat /sys/class/mi_display/disp-DSI-0/dynamic_fps 2>/dev/null; "
                        + "echo '---BAT---'; p=/sys/class/power_supply/battery; "
                        + "printf '%s|%s|%s|%s\\n' \"$(cat $p/voltage_now 2>/dev/null)\" \"$(cat $p/current_now 2>/dev/null)\" \"$(cat $p/temp 2>/dev/null)\" \"$(cat $p/capacity 2>/dev/null)\"",
                1800L);
        RamInfo ram = parseRam(batch);
        CpuSummary cpu = parseCpu(batch);
        GpuInfo gpu = parseGpu(batch);
        BatInfo bat = parseBat(batch);
        String realFps = parseMeasuredFpsSafe(batch);
        int realHz = parseDynamicHzSafe(batch, currentRefreshHz);
        if (miniMode) {
            return String.format(Locale.US,
                    "%s | %s fps %dHz | %s | CPU %.0f%% | GPU %.0f%% | %.1fW %.1f°C",
                    shortPkg(lastPkg), realFps, realHz, touch500Enabled ? "500Hz" : "STD",
                    cpu.avgPct, gpu.busyPct, bat.powerW, bat.tempC);
        }
        return String.format(Locale.US,
                "App: %s (%dHz | %s)\nFPS: %s fps (%dHz)\nRAM: %.0f / %.0f MB (%.1f%%)\n"
                        + "GPU: %.1f%% @ %.0f MHz\nCPU: %.1f%% [%s]\nBAT: %.2f V | %+.0f mA | %+.2f W | %.1f °C | %d%%",
                shortPkg(lastPkg), realHz, lastTouchStatus, realFps, realHz,
                ram.usedMb, ram.totalMb, ram.usedPct, gpu.busyPct, gpu.freqMhz,
                cpu.avgPct, cpu.perCoreSummary, bat.voltageV, bat.currentMa, bat.powerW, bat.tempC, bat.socPct);
    }

    private void applyRefreshRate(final int hz) {
        final int target = (hz == 60 || hz == 90 || hz == 120) ? hz : 120;
        // Provisional order Poco F6 (peridot): 0=60Hz, 1=120Hz, 2=90Hz
        final int sfModeIdx = (target == 60) ? 0 : (target == 120 ? 1 : 2);
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    shell.exec(
                            "settings put system peak_refresh_rate " + target + ".0; "
                                    + "settings put system min_refresh_rate " + target + ".0; "
                                    + "service call SurfaceFlinger 1035 i32 " + sfModeIdx + " 2>/dev/null",
                            2000L);
                    currentRefreshHz = target;
                    handler.post(new Runnable() {
                        @Override public void run() { if (!destroyed) updateControlsUi(); }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private void applyTouchSampling500(final boolean enable) {
        android.util.Log.w("SceneOverlay", "Touch 500Hz dinonaktifkan sementara: node /sys/class/touch/touch_dev/ belum terverifikasi.");
    }

    private static String cleanPath(String s) {
        return s == null ? "" : s.replace("'", "");
    }

    private static String extractAfterPrefix(String out, String prefix) {
        if (out == null) return "";
        for (String line : out.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith(prefix)) return t.substring(prefix.length()).trim();
        }
        return "";
    }

    private static String extractPackage(String line) {
        if (line == null) return "";
        int idx = line.indexOf("u0 ");
        if (idx < 0) return "";
        String sub = line.substring(idx + 3).trim();
        int slash = sub.indexOf('/');
        return slash > 0 ? sub.substring(0, slash) : sub;
    }

    private static String shortPkg(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "app";
        int last = pkg.lastIndexOf('.');
        return last > 0 ? pkg.substring(last + 1) : pkg;
    }

    private RamInfo parseRam(String raw) {
        double totalKb = 0, availKb = 0;
        for (String line : raw.split("\\r?\\n")) {
            if (line.startsWith("MemTotal:")) totalKb = parseNum(line);
            else if (line.startsWith("MemAvailable:")) availKb = parseNum(line);
        }
        double totalMb = totalKb / 1024.0;
        double usedMb = Math.max(0.0, (totalKb - availKb) / 1024.0);
        double pct = totalMb > 0 ? (usedMb / totalMb) * 100.0 : 0.0;
        return new RamInfo(usedMb, totalMb, pct);
    }

    private CpuSummary parseCpu(String raw) {
        long[] totals = new long[Math.max(16, Runtime.getRuntime().availableProcessors())];
        long[] idles = new long[Math.max(16, Runtime.getRuntime().availableProcessors())];
        int count = 0;
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\\r?\\n")) {
            if (line.matches("^cpu[0-9]+\\s+.*")) {
                String[] tok = line.trim().split("\\s+");
                if (tok.length >= 5 && count < 16) {
                    long user = pLong(tok[1]), nice = pLong(tok[2]), sys = pLong(tok[3]), idle = pLong(tok[4]);
                    long iow = tok.length > 5 ? pLong(tok[5]) : 0;
                    totals[count] = user + nice + sys + idle + iow;
                    idles[count] = idle + iow;
                    count++;
                }
            }
        }
        totals = java.util.Arrays.copyOf(totals, count);
        idles = java.util.Arrays.copyOf(idles, count);
        if (prevCpuTotal == null || prevCpuTotal.length != count) {
            prevCpuTotal = totals;
            prevCpuIdle = idles;
            return new CpuSummary(0.0, "init");
        }
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            long dt = Math.max(1L, totals[i] - prevCpuTotal[i]);
            long di = Math.max(0L, idles[i] - prevCpuIdle[i]);
            double util = Math.max(0.0, Math.min(100.0, ((dt - di) * 100.0) / dt));
            sum += util;
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "c%d:%.0f%%", i, util));
        }
        prevCpuTotal = totals;
        prevCpuIdle = idles;
        return new CpuSummary(count > 0 ? sum / count : 0.0, sb.toString());
    }

    private GpuInfo parseGpu(String raw) {
        double busy = 0.0, freqMhz = 0.0;
        boolean inGpu = false;
        for (String line : raw.split("\\r?\\n")) {
            String t = line.trim();
            if ("---GPU---".equals(t)) { inGpu = true; continue; }
            if (inGpu && t.startsWith("---")) break;
            if (!inGpu || t.isEmpty()) continue;
            if (t.matches("^[0-9]+\\s+[0-9]+$")) {
                String[] ps = t.split("\\s+");
                busy = (pLong(ps[0]) * 100.0) / Math.max(1L, pLong(ps[1]));
            } else if (t.matches("^[0-9]+$")) {
                long val = pLong(t);
                freqMhz = val >= 1_000_000L ? (val / 1_000_000.0) : (double) val;
            }
        }
        return new GpuInfo(busy, freqMhz);
    }

    private BatInfo parseBat(String raw) {
        boolean nextBat = false;
        for (String line : raw.split("\\r?\\n")) {
            String t = line.trim();
            if ("---BAT---".equals(t)) { nextBat = true; continue; }
            if (nextBat && t.contains("|")) {
                String[] p = t.split("\\|", -1);
                double v = pLong(p[0]) / 1_000_000.0;
                double ma = pLong(p[1]) / 1000.0;
                double temp = pLong(p[2]) / 10.0;
                int soc = (int) pLong(p[3]);
                return new BatInfo(v, ma, (v * ma) / 1000.0, temp, soc);
            }
        }
        return new BatInfo(0, 0, 0, 0, 0);
    }

    private static double parseNum(String line) {
        try { return Double.parseDouble(line.replaceAll("[^0-9.]", "")); } catch (Exception e) { return 0; }
    }

    private static long pLong(String s) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0L; }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Scene HUD v1.4", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("Battery Monitor Pro v1.4.0")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_launcher)
                .build();
    }

    private void removeOverlaySafe() {
        if (hudView != null && wm != null) {
            try { wm.removeView(hudView); } catch (Exception ignored) {}
            hudView = null;
        }
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(pollRunnable);
        final boolean restoreTouch = touch500Enabled && !cachedTouchNode.isEmpty() && shell != null;
        final String nodeCopy = cachedTouchNode;
        final String valCopy = savedTouchOrigVal;
        final RootShell shellRef = shell;
        shell = null;
        hudExecutor.shutdownNow();
        overlayAttached = false;
        removeOverlaySafe();
        notifyHudState(false);
        if (shellRef != null) {
            Thread cleanup = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        if (restoreTouch) {
                            String rv = valCopy.isEmpty() ? "0" : cleanPath(valCopy);
                            shellRef.exec("echo '" + rv + "' > '" + cleanPath(nodeCopy) + "' 2>/dev/null", 1000L);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        try { shellRef.disconnect(); } catch (Exception ignored) {}
                    }
                }
            }, "bh-hud-cleanup");
            cleanup.setDaemon(true);
            cleanup.start();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static final class RamInfo { final double usedMb, totalMb, usedPct; RamInfo(double u, double t, double p) { usedMb = u; totalMb = t; usedPct = p; } }
    private static final class CpuSummary { final double avgPct; final String perCoreSummary; CpuSummary(double a, String s) { avgPct = a; perCoreSummary = s; } }
    private static final class GpuInfo { final double busyPct, freqMhz; GpuInfo(double b, double f) { busyPct = b; freqMhz = f; } }
    private static final class BatInfo { final double voltageV, currentMa, powerW, tempC; final int socPct; BatInfo(double v, double ma, double w, double t, int s) { voltageV = v; currentMa = ma; powerW = w; tempC = t; socPct = s; } }

    private void notifyHudState(boolean running) {
        isHudRunning = running;
        try {
            Intent i = new Intent(ACTION_HUD_STATE);
            i.setPackage(getPackageName());
            i.putExtra(EXTRA_RUNNING, running);
            sendBroadcast(i);
        } catch (Exception ignored) {}
    }

    private String parseMeasuredFpsSafe(String batch) {
        if (batch == null) return "--";
        boolean inFps = false;
        for (String line : batch.split("\\r?\\n")) {
            String t = line.trim();
            if ("---FPS---".equals(t)) { inFps = true; continue; }
            if (inFps && t.startsWith("---")) break;
            if (!inFps || t.isEmpty()) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("fps\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)").matcher(t);
            if (m.find()) {
                try { return String.format(Locale.US, "%.1f", Double.parseDouble(m.group(1))); }
                catch (NumberFormatException ignored) {}
            }
        }
        return "--";
    }

    private int parseDynamicHzSafe(String batch, int fallback) {
        if (batch == null) return fallback;
        boolean inHz = false;
        for (String line : batch.split("\\r?\\n")) {
            String t = line.trim();
            if ("---HZ---".equals(t)) { inHz = true; continue; }
            if (inHz && t.startsWith("---")) break;
            if (!inHz || t.isEmpty()) continue;
            String d = t.replaceAll("[^0-9]", "");
            if (!d.isEmpty()) {
                try {
                    int hz = Integer.parseInt(d);
                    if (hz > 0 && hz <= 240) return hz;
                } catch (NumberFormatException ignored) {}
            }
        }
        return fallback;
    }
}
