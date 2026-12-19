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

    public static final String ACTION_START = "com.bh.monitor.v130.START_HUD";
    public static final String ACTION_STOP = "com.bh.monitor.v130.STOP_HUD";
    public static final String ACTION_SET_FPS = "com.bh.monitor.v130.SET_FPS";
    public static final String ACTION_SET_TOUCH_500 = "com.bh.monitor.v130.SET_TOUCH_500";
    public static final String EXTRA_FPS = "fps";
    public static final String EXTRA_ENABLE = "enable";

    private static final String CHANNEL_ID = "bh_scene_hud_130";
    private static final long POLL_MS = 500L;

    private WindowManager wm;
    private View hudView;
    private TextView tvHud;
    private TextView tvTitle;
    private TextView btn500;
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

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (pollingBusy.compareAndSet(false, true)) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            final String text = collectHudText();
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (tvHud != null) {
                                        tvHud.setText(text);
                                    }
                                    if (tvTitle != null) {
                                        tvTitle.setText("SCENE v1.3");
                                    }
                                    updateTouchButtonUi();
                                }
                            });
                        } finally {
                            pollingBusy.set(false);
                        }
                    }
                }, "bh-hud-130").start();
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        shell = new RootShell();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
        startForeground(4042, buildNotification("Scene HUD v1.3.0 aktif"));
        if (Settings.canDrawOverlays(this)) {
            attachOverlay();
            handler.post(pollRunnable);
        } else {
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String act = intent.getAction();
            if (ACTION_STOP.equals(act)) {
                stopSelf();
                return START_NOT_STICKY;
            } else if (ACTION_SET_FPS.equals(act)) {
                applyRefreshRate(intent.getIntExtra(EXTRA_FPS, 120));
            } else if (ACTION_SET_TOUCH_500.equals(act)) {
                applyTouchSampling500(intent.getBooleanExtra(EXTRA_ENABLE, true));
            }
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

        if (tvTitle != null) {
            tvTitle.setText("SCENE v1.3");
        }
        if (tvHud != null) {
            tvHud.setText("Memuat telemetri v1.3.0...");
        }
        bindHudControls(root);
        updateTouchButtonUi();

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
        bindHz(root, R.id.btn_hud_60, 60);
        bindHz(root, R.id.btn_hud_90, 90);
        bindHz(root, R.id.btn_hud_120, 120);

        if (btn500 != null) {
            btn500.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyTouchSampling500(!touch500Enabled);
                }
            });
        }
        View btnMini = root.findViewById(R.id.btn_hud_mini);
        if (btnMini != null) {
            btnMini.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    miniMode = !miniMode;
                    if (tvHud != null) {
                        tvHud.setVisibility(miniMode ? View.GONE : View.VISIBLE);
                    }
                }
            });
        }
        View btnClose = root.findViewById(R.id.btn_hud_close);
        if (btnClose != null) {
            btnClose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopSelf();
                }
            });
        }
    }

    private void bindHz(View root, int id, final int hz) {
        View b = root.findViewById(id);
        if (b != null) {
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyRefreshRate(hz);
                }
            });
        }
    }

    private void updateTouchButtonUi() {
        if (btn500 == null) {
            return;
        }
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

    private void attachDragListener(View dragTarget) {
        if (dragTarget == null) return;
        dragTarget.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downRawX, downRawY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - downRawX);
                        int dy = Math.round(e.getRawY() - downRawY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                        params.x = Math.max(0, startX + dx);
                        params.y = Math.max(0, startY + dy);
                        wm.updateViewLayout(hudView, params);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            int screenW = getResources().getDisplayMetrics().widthPixels;
                            int w = hudView.getWidth();
                            params.x = (params.x + w / 2 < screenW / 2) ? 12 : Math.max(12, screenW - w - 12);
                            wm.updateViewLayout(hudView, params);
                        }
                        return true;
                    default:
                        return false;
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
                    1200L
            );
            String parsed = extractPackage(pkgOut);
            if (!parsed.isEmpty()) lastPkg = parsed;
        }

        String batch = shell.exec(
                "cat /proc/meminfo 2>/dev/null | head -n 3; "
                        + "echo '---CPU---'; cat /proc/stat 2>/dev/null | grep -E '^cpu[0-9]+ '; "
                        + "echo '---GPU---'; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; "
                        + "cat /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq 2>/dev/null; "
                        + "echo '---BAT---'; p=/sys/class/power_supply/battery; "
                        + "printf '%s|%s|%s|%s\\n' \"$(cat $p/voltage_now 2>/dev/null)\" \"$(cat $p/current_now 2>/dev/null)\" \"$(cat $p/temp 2>/dev/null)\" \"$(cat $p/capacity 2>/dev/null)\"",
                1800L
        );

        RamInfo ram = parseRam(batch);
        CpuSummary cpu = parseCpu(batch);
        GpuInfo gpu = parseGpu(batch);
        BatInfo bat = parseBat(batch);

        if (miniMode) {
            return String.format(
                    Locale.US,
                    "%s | %dHz | %s | CPU %.0f%% | GPU %.0f%% | %.1fW %.1f°C",
                    shortPkg(lastPkg), currentRefreshHz, touch500Enabled ? "500Hz" : "STD",
                    cpu.avgPct, gpu.busyPct, bat.powerW, bat.tempC
            );
        }

        return String.format(
                Locale.US,
                "App: %s (%dHz | %s)\n"
                        + "FPS: ~%d fps\n"
                        + "RAM: %.0f / %.0f MB (%.1f%%)\n"
                        + "GPU: %.1f%% @ %.0f MHz\n"
                        + "CPU: %.1f%% [%s]\n"
                        + "BAT: %.2f V | %+.0f mA | %+.2f W | %.1f °C | %d%%",
                shortPkg(lastPkg), currentRefreshHz, lastTouchStatus, currentRefreshHz,
                ram.usedMb, ram.totalMb, ram.usedPct, gpu.busyPct, gpu.freqMhz,
                cpu.avgPct, cpu.perCoreSummary, bat.voltageV, bat.currentMa, bat.powerW, bat.tempC, bat.socPct
        );
    }

    private void applyRefreshRate(final int hz) {
        final int target = (hz == 60 || hz == 90 || hz == 120) ? hz : 120;
        new Thread(new Runnable() {
            @Override
            public void run() {
                shell.exec(
                        "settings put system peak_refresh_rate " + target + "; "
                                + "settings put system min_refresh_rate " + target + "; "
                                + "service call SurfaceFlinger 1035 i32 0 2>/dev/null",
                        2000L
                );
                currentRefreshHz = target;
            }
        }).start();
    }

    private void applyTouchSampling500(final boolean enable) {
        if (!touchBusy.compareAndSet(false, true)) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String cmd;
                    if (enable) {
                        cmd = "CANDS='"
                                + "/sys/class/touch/touch_dev/bump_sample_rate "
                                + "/sys/class/touch/touch_dev/touch_game_mode "
                                + "/sys/devices/virtual/touch/tp_dev/fod_status "
                                + "/proc/touchpanel/game_switch_enable "
                                + "/proc/touchpanel/oplus_tp_direction'; "
                                + "FOUND=''; "
                                + "if [ -n '" + shQuote(cachedTouchNode) + "' ]; then FOUND='" + shQuote(cachedTouchNode) + "'; fi; "
                                + "if [ -z \"$FOUND\" ]; then "
                                + "  FOUND=$(find /sys/devices/virtual /sys/class /proc/touchpanel -maxdepth 4 -type f "
                                + "    \\( -iname '*sample*' -o -iname '*report*' -o -iname '*touch_game*' -o -iname '*bump*' \\) 2>/dev/null | head -n 5); "
                                + "fi; "
                                + "APPLIED=''; "
                                + "for p in $FOUND $CANDS; do "
                                + "  [ -w \"$p\" ] || continue; "
                                + "  ORIG=$(cat \"$p\" 2>/dev/null | head -n 1 | tr -d '\\n'); "
                                + "  for VAL in 500 1 2; do "
                                + "    echo \"$VAL\" > \"$p\" 2>/dev/null || continue; "
                                + "    READBACK=$(cat \"$p\" 2>/dev/null | head -n 1 | tr -d '\\n'); "
                                + "    if [ \"$READBACK\" = \"$VAL\" ] || [ -n \"$READBACK\" ]; then "
                                + "      APPLIED=\"$p|$ORIG|$READBACK\"; break; "
                                + "    fi; "
                                + "  done; "
                                + "  [ -n \"$APPLIED\" ] && break; "
                                + "done; "
                                + "echo \"TOUCH_RES:$APPLIED\"";
                    } else {
                        String restoreVal = savedTouchOrigVal.isEmpty() ? "0" : savedTouchOrigVal;
                        cmd = "P=" + shQuote(cachedTouchNode) + "; "
                                + "R=" + shQuote(restoreVal) + "; "
                                + "if [ -n \"$P\" ] && [ -w \"$P\" ]; then "
                                + "  echo \"$R\" > \"$P\" 2>/dev/null || echo 0 > \"$P\" 2>/dev/null; "
                                + "  echo \"TOUCH_OFF:$P:$(cat \"$P\" 2>/dev/null | head -n 1)\"; "
                                + "else "
                                + "  for p in /sys/class/touch/touch_dev/bump_sample_rate /proc/touchpanel/game_switch_enable; do "
                                + "    [ -w \"$p\" ] && echo 0 > \"$p\" 2>/dev/null; "
                                + "  done; "
                                + "  echo \"TOUCH_OFF:default\"; "
                                + "fi";
                    }

                    String out = shell.exec(cmd, 2500L);
                    if (enable) {
                        String parsed = extractAfterPrefix(out, "TOUCH_RES:");
                        if (!parsed.isEmpty()) {
                            String[] parts = parsed.split("\\|", -1);
                            cachedTouchNode = parts[0];
                            if (parts.length > 1 && !parts[1].isEmpty()) {
                                savedTouchOrigVal = parts[1];
                            }
                            String rb = parts.length > 2 ? parts[2] : "500";
                            touch500Enabled = true;
                            lastTouchStatus = "touch:500Hz(" + rb + ")";
                        } else {
                            touch500Enabled = false;
                            lastTouchStatus = "touch:NO-NODE";
                        }
                    } else {
                        touch500Enabled = false;
                        lastTouchStatus = "touch:OFF";
                    }

                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            updateTouchButtonUi();
                        }
                    });
                } finally {
                    touchBusy.set(false);
                }
            }
        }, "bh-touch-500").start();
    }

    private static String extractAfterPrefix(String out, String prefix) {
        if (out == null) return "";
        for (String line : out.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith(prefix)) {
                return t.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    private static String shQuote(String s) {
        return s == null ? "" : s.replace("'", "");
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
        long[] totals = new long[16];
        long[] idles = new long[16];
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
        boolean nextBusy = false, nextFreq = false;
        for (String line : raw.split("\\r?\\n")) {
            String t = line.trim();
            if ("---GPU---".equals(t)) { nextBusy = true; continue; }
            if (nextBusy && t.matches("^[0-9]+\\s+[0-9]+$")) {
                String[] p = t.split("\\s+");
                busy = (pLong(p[0]) * 100.0) / Math.max(1L, pLong(p[1]));
                nextBusy = false; nextFreq = true; continue;
            }
            if (nextFreq && t.matches("^[0-9]+$")) {
                freqMhz = pLong(t) / 1_000_000.0;
                break;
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
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Scene HUD v1.3", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("Battery Monitor Pro v1.3.0")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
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
        handler.removeCallbacks(pollRunnable);
        if (touch500Enabled && !cachedTouchNode.isEmpty() && shell != null) {
            try {
                String restoreVal = savedTouchOrigVal.isEmpty() ? "0" : savedTouchOrigVal;
                shell.exec("echo '" + restoreVal.replace("'", "") + "' > '" + cachedTouchNode.replace("'", "") + "' 2>/dev/null", 1000L);
            } catch (Exception ignored) {}
        }
        removeOverlaySafe();
        if (shell != null) shell.disconnect();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static final class RamInfo { final double usedMb, totalMb, usedPct; RamInfo(double u, double t, double p) { usedMb = u; totalMb = t; usedPct = p; } }
    private static final class CpuSummary { final double avgPct; final String perCoreSummary; CpuSummary(double a, String s) { avgPct = a; perCoreSummary = s; } }
    private static final class GpuInfo { final double busyPct, freqMhz; GpuInfo(double b, double f) { busyPct = b; freqMhz = f; } }
    private static final class BatInfo { final double voltageV, currentMa, powerW, tempC; final int socPct; BatInfo(double v, double ma, double w, double t, int s) { voltageV = v; currentMa = ma; powerW = w; tempC = t; socPct = s; } }
}
