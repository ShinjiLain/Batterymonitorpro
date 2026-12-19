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

    public static final String ACTION_START = "com.bh.monitor.action.START_HUD";
    public static final String ACTION_STOP = "com.bh.monitor.action.STOP_HUD";
    public static final String ACTION_SET_FPS = "com.bh.monitor.action.SET_FPS";
    public static final String ACTION_SET_TOUCH_500 = "com.bh.monitor.action.SET_TOUCH_500";
    public static final String EXTRA_FPS = "fps";
    public static final String EXTRA_ENABLE = "enable";

    private static final String CHANNEL_ID = "bh_scene_hud";
    private static final long POLL_MS = 500L;

    private WindowManager wm;
    private View hudView;
    private TextView tvHud;
    private WindowManager.LayoutParams params;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean pollingBusy = new AtomicBoolean(false);
    private RootShell shell;

    private boolean miniMode = false;
    private String lastPkg = "unknown";
    private long lastPkgCheckMs = 0L;

    private long[] prevCpuTotal = null;
    private long[] prevCpuIdle = null;
    private String lastTouchStatus = "touch:default";
    private int currentRefreshHz = 120;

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
                                }
                            });
                        } finally {
                            pollingBusy.set(false);
                        }
                    }
                }, "bh-hud-poll").start();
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
        startForeground(4041, buildNotification("Scene HUD aktif"));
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
                int hz = intent.getIntExtra(EXTRA_FPS, 120);
                applyRefreshRate(hz);
            } else if (ACTION_SET_TOUCH_500.equals(act)) {
                boolean enable = intent.getBooleanExtra(EXTRA_ENABLE, true);
                applyTouchSampling500(enable);
            }
        }
        return START_STICKY;
    }

    private void attachOverlay() {
        LayoutInflater inflater = LayoutInflater.from(this);
        View root = inflater.inflate(R.layout.scene_hud_overlay, null);

        hudView = root;
        tvHud = root.findViewById(R.id.tv_hud_body);
        tvHud.setText("Memuat telemetri Scene...");

        bindHudControls(root);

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
        View btn60 = root.findViewById(R.id.btn_hud_60);
        View btn90 = root.findViewById(R.id.btn_hud_90);
        View btn120 = root.findViewById(R.id.btn_hud_120);
        View btn500 = root.findViewById(R.id.btn_hud_500hz);
        View btnMini = root.findViewById(R.id.btn_hud_mini);
        View btnClose = root.findViewById(R.id.btn_hud_close);

        if (btn60 != null) {
            btn60.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyRefreshRate(60);
                }
            });
        }
        if (btn90 != null) {
            btn90.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyRefreshRate(90);
                }
            });
        }
        if (btn120 != null) {
            btn120.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyRefreshRate(120);
                }
            });
        }
        if (btn500 != null) {
            btn500.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean nextEnable = !"touch:500Hz*".equals(lastTouchStatus);
                    applyTouchSampling500(nextEnable);
                }
            });
        }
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
        if (btnClose != null) {
            btnClose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopSelf();
                }
            });
        }
    }

    private void attachDragListener(View dragTarget) {
        if (dragTarget == null) {
            return;
        }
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
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
                            moved = true;
                        }
                        params.x = Math.max(0, startX + dx);
                        params.y = Math.max(0, startY + dy);
                        wm.updateViewLayout(hudView, params);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            int screenW = getResources().getDisplayMetrics().widthPixels;
                            int w = hudView.getWidth();
                            params.x = (params.x + w / 2 < screenW / 2)
                                    ? 12
                                    : Math.max(12, screenW - w - 12);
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
            if (!parsed.isEmpty()) {
                lastPkg = parsed;
            }
        }

        String batch = shell.exec(
                "cat /proc/meminfo 2>/dev/null | head -n 3; "
                        + "echo '---CPU---'; cat /proc/stat 2>/dev/null | grep -E '^cpu[0-9]+ '; "
                        + "echo '---FREQ---'; for c in /sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq; do "
                        + "[ -r \"$c\" ] && printf '%s:%s ' \"${c%/cpufreq/*}\" \"$(cat $c 2>/dev/null)\"; done; echo; "
                        + "echo '---GPU---'; "
                        + "cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; "
                        + "cat /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq 2>/dev/null; "
                        + "echo '---BAT---'; "
                        + "p=/sys/class/power_supply/battery; "
                        + "printf '%s|%s|%s|%s\\n' \"$(cat $p/voltage_now 2>/dev/null)\" \"$(cat $p/current_now 2>/dev/null)\" \"$(cat $p/temp 2>/dev/null)\" \"$(cat $p/capacity 2>/dev/null)\"; "
                        + "echo '---FPS---'; dumpsys SurfaceFlinger --latency-clear 2>/dev/null >/dev/null; "
                        + "cmd display get-displays 2>/dev/null | head -n 3",
                1800L
        );

        RamInfo ram = parseRam(batch);
        CpuSummary cpu = parseCpu(batch);
        GpuInfo gpu = parseGpu(batch);
        BatInfo bat = parseBat(batch);

        if (miniMode) {
            return String.format(
                    Locale.US,
                    "%s | %dHz | CPU %.0f%% | GPU %.0f%% | %.1fW %.1f°C",
                    shortPkg(lastPkg), currentRefreshHz, cpu.avgPct, gpu.busyPct, bat.powerW, bat.tempC
            );
        }

        return String.format(
                Locale.US,
                "App: %s (%dHz | %s)\n"
                        + "FPS: ~%d fps (target %d Hz)\n"
                        + "RAM: %.0f / %.0f MB (%.1f%%)\n"
                        + "GPU: %.1f%% @ %.0f MHz\n"
                        + "CPU: %.1f%% [%s]\n"
                        + "BAT: %.2f V | %+.0f mA | %+.2f W | %.1f °C | %d%%",
                shortPkg(lastPkg),
                currentRefreshHz,
                lastTouchStatus,
                currentRefreshHz,
                currentRefreshHz,
                ram.usedMb,
                ram.totalMb,
                ram.usedPct,
                gpu.busyPct,
                gpu.freqMhz,
                cpu.avgPct,
                cpu.perCoreSummary,
                bat.voltageV,
                bat.currentMa,
                bat.powerW,
                bat.tempC,
                bat.socPct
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
                                + "service call SurfaceFlinger 1035 i32 0 2>/dev/null; "
                                + "cmd display set-user-preferred-display-mode 0 2>/dev/null",
                        2000L
                );
                currentRefreshHz = target;
            }
        }).start();
    }

    private void applyTouchSampling500(final boolean enable) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String val = enable ? "1" : "0";
                String out = shell.exec(
                        "for p in /sys/class/touch/touch_dev/bump_sample_rate /sys/devices/virtual/touch/tp_dev/fod_status /proc/touchpanel/game_switch_enable; do "
                                + "[ -w \"$p\" ] && echo " + val + " > \"$p\" 2>/dev/null && echo \"OK:$p\"; "
                                + "done; "
                                + "for p in /sys/class/touch/touch_dev/touch_game_mode /sys/touchpanel/oplus_tp_direction; do "
                                + "[ -w \"$p\" ] && echo " + (enable ? "500" : "0") + " > \"$p\" 2>/dev/null && echo \"OK:$p\"; "
                                + "done",
                        2000L
                );
                if (enable) {
                    lastTouchStatus = (out != null && out.contains("OK:")) ? "touch:500Hz*" : "touch:500Hz(sysfs-n/a)";
                } else {
                    lastTouchStatus = "touch:default";
                }
            }
        }).start();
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
        StringBuilder freqs = new StringBuilder();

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

        double sumPct = 0.0;
        for (int i = 0; i < count; i++) {
            long dt = Math.max(1L, totals[i] - prevCpuTotal[i]);
            long di = Math.max(0L, idles[i] - prevCpuIdle[i]);
            double util = Math.max(0.0, Math.min(100.0, ((dt - di) * 100.0) / dt));
            sumPct += util;
            if (i > 0) freqs.append(' ');
            freqs.append(String.format(Locale.US, "c%d:%.0f%%", i, util));
        }
        prevCpuTotal = totals;
        prevCpuIdle = idles;
        double avg = count > 0 ? sumPct / count : 0.0;
        return new CpuSummary(avg, freqs.toString());
    }

    private GpuInfo parseGpu(String raw) {
        double busy = 0.0, freqMhz = 0.0;
        boolean nextBusy = false, nextFreq = false;
        for (String line : raw.split("\\r?\\n")) {
            String t = line.trim();
            if ("---GPU---".equals(t)) {
                nextBusy = true;
                continue;
            }
            if (nextBusy && t.matches("^[0-9]+\\s+[0-9]+$")) {
                String[] p = t.split("\\s+");
                long b = pLong(p[0]), tot = Math.max(1L, pLong(p[1]));
                busy = (b * 100.0) / tot;
                nextBusy = false;
                nextFreq = true;
                continue;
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
            if ("---BAT---".equals(t)) {
                nextBat = true;
                continue;
            }
            if (nextBat && t.contains("|")) {
                String[] p = t.split("\\|", -1);
                double v = pLong(p[0]) / 1_000_000.0;
                double ma = pLong(p[1]) / 1000.0;
                double temp = pLong(p[2]) / 10.0;
                int soc = (int) pLong(p[3]);
                double w = (v * ma) / 1000.0;
                return new BatInfo(v, ma, w, temp, soc);
            }
        }
        return new BatInfo(0, 0, 0, 0, 0);
    }

    private static double parseNum(String line) {
        String digits = line.replaceAll("[^0-9.]", "");
        try { return Double.parseDouble(digits); } catch (Exception e) { return 0; }
    }

    private static long pLong(String s) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0L; }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Scene HUD", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("Battery Monitor Pro")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(pollRunnable);
        if (hudView != null && wm != null) {
            try { wm.removeView(hudView); } catch (Exception ignored) {}
        }
        if (shell != null) {
            shell.disconnect();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static final class RamInfo {
        final double usedMb, totalMb, usedPct;
        RamInfo(double u, double t, double p) { usedMb = u; totalMb = t; usedPct = p; }
    }
    private static final class CpuSummary {
        final double avgPct;
        final String perCoreSummary;
        CpuSummary(double a, String s) { avgPct = a; perCoreSummary = s; }
    }
    private static final class GpuInfo {
        final double busyPct, freqMhz;
        GpuInfo(double b, double f) { busyPct = b; freqMhz = f; }
    }
    private static final class BatInfo {
        final double voltageV, currentMa, powerW, tempC;
        final int socPct;
        BatInfo(double v, double ma, double w, double t, int s) {
            voltageV = v; currentMa = ma; powerW = w; tempC = t; socPct = s;
        }
    }
}
