package com.bh.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.media.AudioManager;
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
    public static final String ACTION_SET_STYLE = "com.bh.monitor.v140.SET_STYLE";
    public static final String EXTRA_STYLE = "style";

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
    private android.content.SharedPreferences hudLayoutPrefs;
    private android.content.SharedPreferences refreshSettingsPrefs;
    private boolean supports60Hz, supports90Hz, supports120Hz;
    private int materialPrimary = 0xFF7DD3FC, materialSecondary = 0xFFD8B4FE;
    private int materialSurface = 0xFF1E293B, materialContainer = 0xFF263449;
    private int materialOutline = 0xFF64748B, materialOnSurface = 0xFFE0E7FF;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean pollingBusy = new AtomicBoolean(false);
    private final AtomicBoolean touchBusy = new AtomicBoolean(false);
    private RootShell shell;

    private boolean miniMode = false;
    private String lastPkg = "unknown";
    private long lastPkgCheckMs = 0L;
    private volatile boolean sfTimestatsEnabled = false;
    private long lastFpsDumpMs = 0L;
    private long lastFpsHistogramMs = 0L;
    private String lastFpsPackage = "";
    private static final int FRAME_INTERVAL_BUCKETS = 5001;
    private long[] previousFpsHistogram = new long[FRAME_INTERVAL_BUCKETS];
    private boolean hasPreviousFpsHistogram = false;
    private double surfaceFlingerFps = -1.0;

    private long[] prevCpuTotal = null;
    private final java.util.ArrayDeque<FrameStatsBatch> frameStatsWindow =
            new java.util.ArrayDeque<>();
    private static final long FPS_WINDOW_MS = 60000L;
    private static final long FRAME_STATS_POLL_MS = 2500L;
    private static final int MAX_FRAME_STATS_BATCHES = 32;
    private long lastSurfaceFlingerFpsMs = 0L;
    private long[] prevCpuIdle = null;
    private int currentRefreshHz = 120;
    private long lastRefreshPolicyReadMs = 0L;

    private boolean touch500Enabled = false;
    private volatile boolean touchModifiedByApp = false;
    private String cachedTouchNode = "";
    private String savedTouchOrigVal = "";
    private String lastTouchStatus = "touch:OFF";

    public static final String ACTION_HUD_STATE = "com.bh.monitor.ACTION_HUD_STATE";
    public static final String EXTRA_RUNNING = "running";
    public static final String ACTION_TOUCH_STATE = "com.bh.monitor.ACTION_TOUCH_STATE";
    public static final String EXTRA_TOUCH_ENABLED = "touch_enabled";
    public static final String EXTRA_TOUCH_STATUS = "touch_status";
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

    private boolean isRecordingSession = false;
    private long recStartMs = 0L, recLastSampleMs = 0L;
    private String recPrimaryPkg = "";
    private double recTotalMahUsed = 0.0, recTotalWhUsed = 0.0;
    private double recStartTempC = 0.0, recMaxTempC = 0.0;
    private double recSumCpu = 0.0, recSumGpu = 0.0, recSumWatt = 0.0;
    private double recMaxCpu = 0.0, recMaxGpu = 0.0, recMaxWatt = 0.0;
    private int recStartSoc = 0;
    private final java.util.List<RecPoint> recPoints = new java.util.ArrayList<>();
    private android.widget.TextView btnRecRef;

    private static final int MODE_FULL = 0;
    private static final int MODE_MINI = 1;
    private static final int MODE_STRIP = 2;
    private static final int MODE_BUBBLE = 3;
    private MiniBarView miniBarView;
    private android.view.View stripContainer;
    private android.widget.TextView tvStripText;
    private static final int HIST_MAX = 40;
    private int hudMode = MODE_FULL;
    private final float[] cpuHist = new float[HIST_MAX];
    private final float[] gpuHist = new float[HIST_MAX];
    private final float[] wattHist = new float[HIST_MAX];
    private int histCount = 0;
    private boolean hasPrevSample = false;
    private double prevCpuPct = 0.0, prevGpuPct = 0.0, prevPowerW = 0.0;
    private android.widget.LinearLayout graphContainer;
    private android.widget.TextView tvGraphLegend;
    private MiniTrendView miniGraphView;
    private android.widget.FrameLayout bubbleView;
    private android.graphics.drawable.GradientDrawable bubbleBg;
    private android.widget.TextView tvBubbleFps;
    private android.widget.TextView tvBubbleSub;
    private android.view.WindowManager.LayoutParams bubbleParams;
    private android.widget.TextView btnModeRef;
    private android.widget.TextView btnThemeRef;
    private boolean cleanTheme = false;
    private boolean hudLocked = false;
    private int hudAlphaStep = 9;
    private int renderedRefreshHz = -1;
    private String renderedTouchStatus = "";
    private boolean renderedLockState = false;
    private boolean hudHeightCustom = false;
    private SceneStyleOverlay styleOverlay;
    private int hudStyle = 0;
    private TextView btnStyleRef;
    private final SceneStyleOverlay.Host styleHost = new SceneStyleOverlay.Host() {
        @Override public void onNext() { setHudStyle(hudStyle % 3 + 1); }
        @Override public void onClassic() { setHudStyle(0); }
    };
    private android.widget.TextView btnCloseRef, btnGraphRef, btnAlphaRef, btnResizeRef, btnLockRef, btnResetSizeRef;
    private android.widget.TextView btnRebootRef, btnShutdownRef, btnSilentRef, btnDndRef;
    private android.widget.SeekBar alphaSliderRef;
    private android.widget.LinearLayout rowHudAlphaSettings, rowHudDisplay, rowHudActions;
    private android.widget.LinearLayout rowHudLock, rowHudQuick, rowHudPower, rowHudRootTools;
    private android.widget.LinearLayout rowHudResizeHandles;
    // Temporary extra window height required while the resize handles are visible.
    private int resizePanelExtraHeight = 0;
    private android.widget.TextView labelHudDisplay, labelHudTelemetry, labelHudQuick, labelHudPower;
    private android.widget.TextView txtHudAlphaValue;
    private boolean silentEnabled = false, dndEnabled = false;
    private volatile int chargeLimit = 0;
    private volatile boolean limitHeld = false;
    private String limitNode = "", limitStop = "", limitAllow = "";
    private TextView btnLimitRef, btnStatsRef;
    private long statsConfirmAt = 0L;
    private boolean graphVisible = true;
    private float hudScale = 1.0f, hudAlpha = 0.90f;
    private long rebootConfirmAt = 0L, shutdownConfirmAt = 0L;
    private long lastAudioRefreshMs = 0L;

    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (!destroyed && overlayAttached && pollingBusy.compareAndSet(false, true)) {
                try {
                    hudExecutor.execute(new Runnable() {
                        @Override public void run() {
                            try {
                                final HudSample sample = collectHudSample();
                                handler.post(new Runnable() {
                                    @Override public void run() {
                                        if (destroyed) return;
                                        ensureVisualWidgets();
                                        // Highlight the selected refresh policy, not
                                        // Display.Mode (which can stay at 120Hz when a
                                        // vendor VRR range is capped at 60/90Hz).
                                        int configuredHz = readConfiguredRefreshRate();
                                        if (configuredHz == 60 || configuredHz == 90 || configuredHz == 120) {
                                            currentRefreshHz = configuredHz;
                                        }
                                        recordHist(sample.cpuPct, sample.gpuPct, sample.powerWMag);
                                        pushRecSample(sample, sample.tempC, sample.socPct, lastPkg);
                                        if (tvHud != null) tvHud.setText(cleanTheme ? buildCleanHudText(sample) : sample.hudText);
                                        if (tvTitle != null) {
                                            tvTitle.setText(cleanTheme ? "CLEAN PERFORMANCE HUD" :
                                                    (hudMode == MODE_STRIP ? "FPS STRIP" :
                                                    (hudMode == MODE_MINI ? "MINI HUD" : "SCENE PERFORMANCE HUD")));
                                        }
                                        if (tvGraphLegend != null) tvGraphLegend.setText(buildLegendText(sample));
                                        if (miniBarView != null) {
                                            miniBarView.setValues(sample.cpuPct, sample.gpuPct, sample.ramPct);
                                        }
                                        updateBubbleUi(sample);
                                        pushStyleSample(sample);
                                        ensureStyleButton();
                                        ensureRootButtons();
                                        updateControlsUi();
                                        updateRootButtonLabels();
                                        if (System.currentTimeMillis() - lastAudioRefreshMs >= 1500L) refreshAudioControls();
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
        hudLayoutPrefs = getSharedPreferences("scene_hud_layout_v2", MODE_PRIVATE);
        refreshSettingsPrefs = getSharedPreferences("scene_refresh_restore_v1", MODE_PRIVATE);
        cleanTheme = hudLayoutPrefs.getBoolean("clean_theme", false);
        hudLocked = hudLayoutPrefs.getBoolean("hud_locked", false);
        hudHeightCustom = hudLayoutPrefs.getBoolean("height_customized", false);
        hudAlphaStep = Math.max(3, Math.min(10, hudLayoutPrefs.getInt("opacity_step", 9)));
        hudAlpha = hudAlphaStep / 10.0f;
        hudMode = Math.max(MODE_FULL, Math.min(MODE_BUBBLE, hudLayoutPrefs.getInt("hud_mode", MODE_FULL)));
        int storedStyle = hudLayoutPrefs.getInt("hud_style", 0);
        boolean styleFamilyV2 = hudLayoutPrefs.getBoolean("style_family_v2", false);
        // Migrate values saved by the temporary five-style family back to the
        // original BAR/CARD/DOCK indices. STRIPBAR/MODERN fall back to SCENE.
        hudStyle = styleFamilyV2
                ? (storedStyle == 3 ? 1 : (storedStyle == 4 ? 2 : (storedStyle == 5 ? 3 : 0)))
                : Math.max(0, Math.min(3, storedStyle));
        hudLayoutPrefs.edit().putBoolean("style_family_v2", false)
                .putInt("hud_style", hudStyle).apply();
        if (styleFamilyV2) {
            // Keep the user's BAR/CARD/DOCK positions when returning from the five-style index.
            android.content.SharedPreferences stylePos = getSharedPreferences("scene_style_pos", MODE_PRIVATE);
            android.content.SharedPreferences.Editor posEdit = stylePos.edit();
            if (stylePos.contains("x3")) posEdit.putInt("x1", stylePos.getInt("x3", 0));
            if (stylePos.contains("y3")) posEdit.putInt("y1", stylePos.getInt("y3", 0));
            if (stylePos.contains("x4")) posEdit.putInt("x2", stylePos.getInt("x4", 0));
            if (stylePos.contains("y4")) posEdit.putInt("y2", stylePos.getInt("y4", 0));
            if (stylePos.contains("x5")) posEdit.putInt("x3", stylePos.getInt("x5", 0));
            if (stylePos.contains("y5")) posEdit.putInt("y3", stylePos.getInt("y5", 0));
            posEdit.apply();
        }
        graphVisible = hudLayoutPrefs.getBoolean("graph_visible", true);
        resolveMaterialYouColors();
        createChannel();
        startForeground(4043, buildNotification("Scene HUD v1.4.0 aktif"));
        if (refreshSettingsPrefs.getBoolean("pending", false)) {
            try {
                hudExecutor.execute(new Runnable() {
                    @Override public void run() {
                        restorePendingRefreshSettings(shell);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) {}
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String act = intent.getAction();
            if (ACTION_STOP.equals(act)) { stopSelf(); return START_NOT_STICKY; }
            if (ACTION_SET_STYLE.equals(act)) {
                int st = intent.getIntExtra(EXTRA_STYLE, 0);
                if (overlayAttached) { setHudStyle(st); return START_STICKY; }
                if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("hud_style", st).apply();
                stopForeground(true); stopSelfResult(startId); return START_NOT_STICKY;
            }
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
                // Keep a small foreground service alive while a root touch-rate
                // override is active, even when the HUD overlay itself is off.
                // postTouchState stops this service after a verified disable/failure.
                return START_NOT_STICKY;
            }
        }
        if (!Settings.canDrawOverlays(this)) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
        if (!overlayAttached) {
            if (!attachOverlay()) {
                overlayAttached = false;
                notifyHudState(false);
                stopForeground(true);
                stopSelfResult(startId);
                return START_NOT_STICKY;
            }
            overlayAttached = true;
            notifyHudState(true);
            syncTouchStateAsync();
            try {
                hudExecutor.execute(new Runnable() {
                    @Override public void run() { startFrameStatsCapture(); }
                });
            } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            handler.removeCallbacks(pollRunnable);
            handler.post(pollRunnable);
        }
        return START_STICKY;
    }

    private boolean attachOverlay() {
        removeBubbleSafe();
        removeOverlaySafe();
        View root = LayoutInflater.from(this).inflate(R.layout.scene_hud_overlay, null);
        hudView = root;
        tvTitle = root.findViewById(R.id.tv_hud_title);
        tvHud = root.findViewById(R.id.tv_hud_body);
        btn500 = root.findViewById(R.id.btn_hud_500hz);
        btn60 = root.findViewById(R.id.btn_hud_60);
        btn90 = root.findViewById(R.id.btn_hud_90);
        btn120 = root.findViewById(R.id.btn_hud_120);

        supports60Hz = isDisplayRefreshRateSupported(60);
        supports90Hz = isDisplayRefreshRateSupported(90);
        supports120Hz = isDisplayRefreshRateSupported(120);
        int actualHz = getCurrentDisplayRefreshRate();
        if (actualHz > 0) currentRefreshHz = actualHz;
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
        params.x = hudLayoutPrefs != null ? hudLayoutPrefs.getInt("x", 24) : 24;
        params.y = hudLayoutPrefs != null ? hudLayoutPrefs.getInt("y", 140) : 140;
        if (hudLayoutPrefs != null) {
            int savedWidth = hudLayoutPrefs.getInt("width", WindowManager.LayoutParams.WRAP_CONTENT);
            int savedHeight = hudLayoutPrefs.getInt("height", 0);
            if (savedWidth > 0) params.width = savedWidth;
            if (hudHeightCustom && savedHeight > 0) params.height = savedHeight;
        }
        // Mini HUD always starts from the safe XML size and a reachable position.
        // This also recovers a Mini HUD that was accidentally resized off-screen.
        if (hudMode == MODE_MINI) {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT;
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.x = dpPx(24);
            params.y = dpPx(140);
            hudHeightCustom = false;
            if (hudLayoutPrefs != null) {
                hudLayoutPrefs.edit()
                        .putInt("width", 0)
                        .putInt("height", 0)
                        .putBoolean("height_customized", false)
                        .putInt("x", params.x)
                        .putInt("y", params.y)
                        .apply();
            }
        }

        attachDragListener(root.findViewById(R.id.tv_hud_title));
        attachPinchResizeListener(root.findViewById(R.id.tv_hud_body));
        try {
            if (wm == null) throw new IllegalStateException("WindowManager unavailable");
            wm.addView(hudView, params);
        } catch (Exception attachError) {
            removeOverlaySafe();
            uiToast("Scene HUD gagal dipasang: " + attachError.getClass().getSimpleName());
            return false;
        }
        applyHudModeVisibility();
        applyHudTheme();
        hudView.post(new Runnable() {
            @Override public void run() {
                clampHudSize();
                clampHudPosition();
                try { if (wm != null && hudView != null && params != null) wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
            }
        });
        if (hudMode == MODE_BUBBLE && hudStyle == 0) {
            hudView.setVisibility(View.GONE);
            showBubble();
        }
        if (hudStyle != 0) setHudStyle(hudStyle);
        return true;
    }

    private void bindHudControls(View root) {
        btn60 = root.findViewById(R.id.btn_hud_60);
        btn90 = root.findViewById(R.id.btn_hud_90);
        btn120 = root.findViewById(R.id.btn_hud_120);
        btn500 = root.findViewById(R.id.btn_hud_500hz);
        btnModeRef = root.findViewById(R.id.btn_hud_mini);
        btnThemeRef = root.findViewById(R.id.btn_hud_theme);
        btnCloseRef = root.findViewById(R.id.btn_hud_close);
        btnGraphRef = root.findViewById(R.id.btn_hud_graph);
        btnRecRef = root.findViewById(R.id.btn_hud_rec);
        btnStyleRef = root.findViewById(R.id.btn_hud_style);
        btnAlphaRef = root.findViewById(R.id.btn_hud_alpha);
        btnResizeRef = root.findViewById(R.id.btn_hud_resize);
        btnResetSizeRef = root.findViewById(R.id.btn_hud_reset_size);
        btnLockRef = root.findViewById(R.id.btn_hud_lock);
        btnRebootRef = root.findViewById(R.id.btn_hud_reboot);
        btnShutdownRef = root.findViewById(R.id.btn_hud_shutdown);
        btnSilentRef = root.findViewById(R.id.btn_hud_silent);
        btnDndRef = root.findViewById(R.id.btn_hud_dnd);
        alphaSliderRef = root.findViewById(R.id.seek_hud_alpha);
        txtHudAlphaValue = root.findViewById(R.id.txt_hud_alpha_value);
        rowHudAlphaSettings = root.findViewById(R.id.row_hud_alpha_settings);
        rowHudDisplay = root.findViewById(R.id.row_hud_display);
        rowHudActions = root.findViewById(R.id.row_hud_actions);
        rowHudLock = root.findViewById(R.id.row_hud_lock);
        rowHudQuick = root.findViewById(R.id.row_hud_quick);
        rowHudPower = root.findViewById(R.id.row_hud_power);
        rowHudRootTools = root.findViewById(R.id.row_hud_root_tools);
        rowHudResizeHandles = root.findViewById(R.id.row_hud_resize_handles);
        labelHudDisplay = root.findViewById(R.id.label_hud_display);
        labelHudTelemetry = root.findViewById(R.id.label_hud_telemetry);
        labelHudQuick = root.findViewById(R.id.label_hud_quick);
        labelHudPower = root.findViewById(R.id.label_hud_power);

        if (btn60 != null) {
            btn60.setVisibility(supports60Hz ? View.VISIBLE : View.GONE);
            btn60.setContentDescription("Atur refresh rate layar ke 60 hertz");
        }
        if (btn90 != null) {
            btn90.setVisibility(supports90Hz ? View.VISIBLE : View.GONE);
            btn90.setContentDescription("Atur refresh rate layar ke 90 hertz");
        }
        if (btn120 != null) {
            btn120.setVisibility(supports120Hz ? View.VISIBLE : View.GONE);
            btn120.setContentDescription("Atur refresh rate layar ke 120 hertz");
        }
        describeControl(btn500, "Aktifkan atau nonaktifkan touch sampling boost jika didukung kernel");
        describeControl(btnModeRef, "Ganti mode tampilan HUD");
        describeControl(btnThemeRef, "Ganti tema HUD");
        describeControl(btnCloseRef, "Tutup HUD");
        describeControl(btnGraphRef, "Tampilkan atau sembunyikan grafik");
        describeControl(btnRecRef, "Mulai atau hentikan rekaman sesi");
        describeControl(btnStyleRef, "Ganti gaya visual HUD");
        describeControl(btnAlphaRef, "Atur transparansi HUD");
        describeControl(btnResizeRef, "Tampilkan atau sembunyikan pengendali ukuran HUD");
        describeControl(btnResetSizeRef, "Kembalikan ukuran dan posisi HUD ke ukuran standar");
        describeControl(btnLockRef, "Kunci atau buka kunci posisi HUD");
        describeControl(btnModeRef, "Ganti mode HUD. Tekan dan tahan untuk reset ukuran Mini HUD");
        describeControl(btnRebootRef, "Reboot perangkat, konfirmasi dengan ketukan kedua");
        describeControl(btnShutdownRef, "Matikan perangkat, konfirmasi dengan ketukan kedua");
        describeControl(btnSilentRef, "Aktifkan atau nonaktifkan mode senyap");
        describeControl(btnDndRef, "Aktifkan atau nonaktifkan Jangan Ganggu");
        describeControl(alphaSliderRef, "Transparansi HUD, 30 hingga 100 persen");

        if (btn60 != null) btn60.setOnClickListener(hzListener(60));
        if (btn90 != null) btn90.setOnClickListener(hzListener(90));
        if (btn120 != null) btn120.setOnClickListener(hzListener(120));
        if (btn500 != null) btn500.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { applyTouchSampling500(!touch500Enabled); }
        });
        if (btnModeRef != null) {
            btnModeRef.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cycleHudMode(); }
            });
            btnModeRef.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    resetHudSizeToDefault(true);
                    return true;
                }
            });
        }
        if (btnResetSizeRef != null) btnResetSizeRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { resetHudSizeToDefault(true); }
        });
        if (btnThemeRef != null) btnThemeRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                cleanTheme = !cleanTheme;
                if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putBoolean("clean_theme", cleanTheme).apply();
                applyHudTheme();
            }
        });
        if (btnCloseRef != null) btnCloseRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stopSelf(); }
        });
        if (btnGraphRef != null) btnGraphRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                graphVisible = !graphVisible;
                if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putBoolean("graph_visible", graphVisible).apply();
                updateGraphVisibility();
            }
        });
        if (btnRecRef != null) btnRecRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSessionRecord(); }
        });
        if (btnStyleRef != null) btnStyleRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setHudStyle(1); }
        });
        if (btnAlphaRef != null) btnAlphaRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (rowHudAlphaSettings == null) return;
                boolean show = rowHudAlphaSettings.getVisibility() != View.VISIBLE;
                rowHudAlphaSettings.setVisibility(show ? View.VISIBLE : View.GONE);
                btnAlphaRef.setText(show ? "ALPHA ▲" : String.format(Locale.US, "%d%%", hudAlphaStep * 10));
                applyMaterialButton(btnAlphaRef);
                applyHudModeVisibility();
            }
        });
        if (btnResizeRef != null) btnResizeRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (hudLocked) {
                    uiToast("HUD terkunci. Buka LOCK untuk mengubah ukuran.");
                    return;
                }
                if (rowHudResizeHandles == null) return;
                boolean show = rowHudResizeHandles.getVisibility() != View.VISIBLE;
                setResizePanelVisible(show);
                btnResizeRef.setText(show ? "DONE" : "RESIZE");
                applyMaterialButton(btnResizeRef);
                applyHudModeVisibility();
            }
        });
        if (btnLockRef != null) btnLockRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setHudLocked(!hudLocked); }
        });
        if (alphaSliderRef != null) {
            alphaSliderRef.setMax(7);
            alphaSliderRef.setProgress(hudAlphaStep - 3);
            alphaSliderRef.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
                @Override public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) setHudAlphaStep(progress + 3, true);
                }
            });
        }
        if (btnSilentRef != null) btnSilentRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSilentMode(); }
        });
        if (btnDndRef != null) btnDndRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleDndMode(); }
        });
        if (btnRebootRef != null) btnRebootRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - rebootConfirmAt < 5000L) {
                    rebootConfirmAt = 0L;
                    executeConfirmedPowerAction("reboot", "Reboot");
                } else {
                    rebootConfirmAt = now;
                    android.widget.Toast.makeText(SceneOverlayService.this,
                            "Ketuk REBOOT sekali lagi dalam 5 detik untuk konfirmasi",
                            android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });
        if (btnShutdownRef != null) btnShutdownRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - shutdownConfirmAt < 5000L) {
                    shutdownConfirmAt = 0L;
                    executeConfirmedPowerAction("reboot -p", "Power off");
                } else {
                    shutdownConfirmAt = now;
                    android.widget.Toast.makeText(SceneOverlayService.this,
                            "Ketuk POWER OFF sekali lagi dalam 5 detik untuk konfirmasi",
                            android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });
        View leftEdge = root.findViewById(R.id.hud_resize_left);
        View rightEdge = root.findViewById(R.id.hud_resize_right);
        View topEdge = root.findViewById(R.id.hud_resize_top);
        View bottomEdge = root.findViewById(R.id.hud_resize_bottom);
        if (leftEdge != null) {
            leftEdge.setContentDescription("Tarik ke kiri untuk memperlebar HUD");
            attachEdgeResizeListener(leftEdge, true);
        }
        if (rightEdge != null) {
            rightEdge.setContentDescription("Tarik ke kanan untuk memperlebar HUD");
            attachEdgeResizeListener(rightEdge, false);
        }
        if (topEdge != null) {
            topEdge.setContentDescription("Tarik ke atas untuk menambah tinggi HUD");
            attachVerticalResizeListener(topEdge, true);
        }
        if (bottomEdge != null) {
            bottomEdge.setContentDescription("Tarik ke bawah untuk mengurangi tinggi HUD");
            attachVerticalResizeListener(bottomEdge, false);
        }

        if (rowHudResizeHandles != null) rowHudResizeHandles.setVisibility(View.GONE);
        if (rowHudAlphaSettings != null) rowHudAlphaSettings.setVisibility(View.GONE);
        refreshAudioControls();
        syncModeButtonLabel();
        updateRecordButtonUi();
        updateControlsUi();
    }

    private int measureResizePanelExtraHeight() {
        if (rowHudResizeHandles == null || hudView == null) return dpPx(120);
        int width = hudView.getWidth();
        if (width <= 0) {
            width = params != null && params.width > 0
                    ? params.width
                    : Math.max(dpPx(210), getResources().getDisplayMetrics().widthPixels - dpPx(16));
        }
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        rowHudResizeHandles.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(screenHeight, View.MeasureSpec.AT_MOST));
        int measured = rowHudResizeHandles.getMeasuredHeight();
        android.view.ViewGroup.LayoutParams rawLp = rowHudResizeHandles.getLayoutParams();
        if (rawLp instanceof android.view.ViewGroup.MarginLayoutParams) {
            android.view.ViewGroup.MarginLayoutParams lp =
                    (android.view.ViewGroup.MarginLayoutParams) rawLp;
            measured += lp.topMargin + lp.bottomMargin;
        }
        return Math.max(dpPx(80), measured);
    }

    /**
     * Resize controls are part of the HUD layout. When a fixed-height HUD is used,
     * reserve their measured height while the panel is open so the handles are not
     * clipped by the WindowManager window. Persisted HUD height excludes this panel.
     */
    private void setResizePanelVisible(boolean visible) {
        if (rowHudResizeHandles == null) return;
        boolean currentlyVisible = rowHudResizeHandles.getVisibility() == View.VISIBLE;
        if (visible == currentlyVisible
                && (visible ? resizePanelExtraHeight > 0 : resizePanelExtraHeight == 0)) return;

        int oldParamHeight = params != null ? params.height : WindowManager.LayoutParams.WRAP_CONTENT;
        int oldY = params != null ? params.y : 0;
        int oldExtra = resizePanelExtraHeight;
        int currentWindowHeight = params != null && params.height > 0
                ? params.height
                : (hudView != null ? hudView.getHeight() : 0);

        if (visible) {
            rowHudResizeHandles.setVisibility(View.VISIBLE);
            resizePanelExtraHeight = measureResizePanelExtraHeight();
            if (params != null && currentWindowHeight > 0) {
                params.height = currentWindowHeight + resizePanelExtraHeight;
            }
        } else {
            rowHudResizeHandles.setVisibility(View.GONE);
            if (params != null && currentWindowHeight > 0 && resizePanelExtraHeight > 0) {
                params.height = Math.max(dpPx(120), currentWindowHeight - resizePanelExtraHeight);
            }
            resizePanelExtraHeight = 0;
        }

        if (params != null && wm != null && hudView != null) {
            clampHudPosition();
            try {
                wm.updateViewLayout(hudView, params);
            } catch (Exception ex) {
                rowHudResizeHandles.setVisibility(currentlyVisible ? View.VISIBLE : View.GONE);
                params.height = oldParamHeight;
                params.y = oldY;
                resizePanelExtraHeight = oldExtra;
                android.util.Log.w("SceneOverlayService", "Resize panel layout update failed", ex);
                uiToast("Panel RESIZE gagal diperbarui. Coba buka kembali.");
            }
        }
    }

    private void setHudLocked(boolean locked) {
        hudLocked = locked;
        if (locked && rowHudResizeHandles != null) setResizePanelVisible(false);
        if (locked && btnResizeRef != null) {
            btnResizeRef.setText("RESIZE");
            applyMaterialButton(btnResizeRef);
        }
        if (btnLockRef != null) {
            btnLockRef.setText(locked ? "LOCKED · POSITION FIXED" : "UNLOCKED · DRAG ENABLED");
            applyMaterialButton(btnLockRef);
        }
        if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putBoolean("hud_locked", locked).apply();
        saveHudLayout();
        applyHudModeVisibility();
    }

    private void describeControl(View view, String description) {
        if (view != null) view.setContentDescription(description);
    }

    private void setHudAlphaStep(int step, boolean persist) {
        hudAlphaStep = Math.max(3, Math.min(10, step));
        hudAlpha = hudAlphaStep / 10.0f;
        if (txtHudAlphaValue != null) txtHudAlphaValue.setText((hudAlphaStep * 10) + "%");
        if (btnAlphaRef != null && (rowHudAlphaSettings == null || rowHudAlphaSettings.getVisibility() != View.VISIBLE)) {
            btnAlphaRef.setText((hudAlphaStep * 10) + "%");
            applyMaterialButton(btnAlphaRef);
        }
        if (persist && hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("opacity_step", hudAlphaStep).apply();
        applyCardPolish();
    }

    private void applyHudModeVisibility() {
        if (hudView == null) return;
        boolean full = hudMode == MODE_FULL;
        boolean mini = hudMode == MODE_MINI;
        boolean strip = hudMode == MODE_STRIP;
        setVisible(labelHudDisplay, full);
        setVisible(rowHudDisplay, full);
        setVisible(rowHudActions, !strip);
        setVisible(rowHudLock, full || mini);
        setVisible(rowHudQuick, full);
        setVisible(labelHudQuick, full);
        setVisible(rowHudPower, full);
        setVisible(labelHudPower, full);
        setVisible(rowHudRootTools, full && rowHudRootTools != null && rowHudRootTools.getChildCount() > 0);
        if (rowHudAlphaSettings != null && strip) rowHudAlphaSettings.setVisibility(View.GONE);
        if (rowHudResizeHandles != null && (strip || hudLocked)
                && rowHudResizeHandles.getVisibility() == View.VISIBLE) {
            setResizePanelVisible(false);
        }
        if (tvHud != null) {
            tvHud.setSingleLine(strip);
            tvHud.setMaxLines(strip ? 1 : (mini ? 2 : 7));
            tvHud.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if (miniGraphView != null) {
            android.view.ViewGroup.LayoutParams lp = miniGraphView.getLayoutParams();
            if (lp != null) {
                lp.height = dpPx(mini ? 34 : 56);
                miniGraphView.setLayoutParams(lp);
            }
            miniGraphView.setVisibility(strip ? View.GONE : View.VISIBLE);
        }
        if (tvGraphLegend != null) tvGraphLegend.setVisibility(strip ? View.GONE : View.VISIBLE);
        if (miniBarView != null) miniBarView.setVisibility(strip ? View.GONE : View.VISIBLE);
        updateGraphVisibility();
        syncModeButtonLabel();
    }

    private void setVisible(View view, boolean visible) {
        if (view != null) view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private int systemMaterialColor(String name, int fallback) {
        if (Build.VERSION.SDK_INT < 31) return fallback;
        try {
            int id = getResources().getIdentifier(name, "color", "android");
            if (id != 0) return getResources().getColor(id);
        } catch (Exception ignored) {}
        return fallback;
    }

    private void resolveMaterialYouColors() {
        materialPrimary = systemMaterialColor("system_accent1_200", 0xFF7DD3FC);
        materialSecondary = systemMaterialColor("system_accent2_200", 0xFFD8B4FE);
        materialSurface = systemMaterialColor("system_neutral1_900", 0xFF1E293B);
        materialContainer = systemMaterialColor("system_neutral2_800", 0xFF263449);
        materialOutline = systemMaterialColor("system_neutral2_500", 0xFF64748B);
        materialOnSurface = systemMaterialColor("system_neutral1_100", 0xFFE0E7FF);
    }

    private void clampHudSize() {
        if (params == null) return;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int minW = dpPx(210), minH = dpPx(120);
        int maxW = Math.max(minW, sw - dpPx(16));
        int maxH = Math.max(minH, (int) (sh * 0.72f));
        // WRAP_CONTENT stays WRAP_CONTENT unless the user manually resizes that axis.
        if (params.width > 0) params.width = Math.max(minW, Math.min(maxW, params.width));
        if (params.height > 0) params.height = Math.max(minH, Math.min(maxH, params.height));
    }

    private void clampHudPosition() {
        if (params == null || hudView == null) return;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int width = params.width > 0 ? params.width : hudView.getWidth();
        int height = params.height > 0 ? params.height : hudView.getHeight();
        int maxX = Math.max(0, sw - Math.max(0, width));
        int maxY = Math.max(0, sh - Math.max(0, height));
        params.x = Math.max(0, Math.min(maxX, params.x));
        params.y = Math.max(0, Math.min(maxY, params.y));
    }

    private void saveHudLayout() {
        if (params == null || hudLayoutPrefs == null) return;
        int width = params.width > 0 ? params.width : 0;
        int height = hudHeightCustom && params.height > 0
                ? Math.max(dpPx(120), params.height - resizePanelExtraHeight) : 0;
        hudLayoutPrefs.edit().putInt("x", params.x).putInt("y", params.y)
                .putInt("width", width).putInt("height", height)
                .putBoolean("height_customized", hudHeightCustom)
                .putInt("opacity_step", hudAlphaStep)
                .putBoolean("hud_locked", hudLocked)
                .putInt("hud_mode", hudMode)
                .putBoolean("graph_visible", graphVisible)
                .apply();
    }

    /**
     * Emergency recovery path for accidental or inaccessible HUD resizing.
     * It is intentionally independent of the resize handles and lock state.
     * WRAP_CONTENT restores the dimensions declared by scene_hud_overlay.xml.
     */
    private void resetHudSizeToDefault(boolean notifyUser) {
        if (params == null || hudView == null || wm == null) return;

        if (rowHudResizeHandles != null) rowHudResizeHandles.setVisibility(View.GONE);
        resizePanelExtraHeight = 0;
        params.width = WindowManager.LayoutParams.WRAP_CONTENT;
        params.height = WindowManager.LayoutParams.WRAP_CONTENT;
        params.x = dpPx(24);
        params.y = dpPx(140);
        hudHeightCustom = false;

        if (btnResizeRef != null) {
            btnResizeRef.setText("RESIZE");
            applyMaterialButton(btnResizeRef);
        }
        // Persist the recovery before updating WindowManager. If an OEM rejects
        // the live relayout, the next HUD start still loads the safe defaults.
        saveHudLayout();
        try {
            wm.updateViewLayout(hudView, params);
        } catch (Exception ex) {
            android.util.Log.w("SceneOverlayService", "HUD size reset relayout failed", ex);
            if (notifyUser) uiToast("Ukuran standar tersimpan. Tutup lalu buka HUD lagi untuk memulihkan tampilan.");
            return;
        }
        hudView.post(new Runnable() {
            @Override public void run() {
                if (hudView == null || params == null || wm == null) return;
                clampHudPosition();
                try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                saveHudLayout();
            }
        });
        if (notifyUser) uiToast("Ukuran Mini HUD dikembalikan ke standar.");
    }

    private void attachPinchResizeListener(View target) {
        if (target == null) return;
        final android.view.ScaleGestureDetector detector = new android.view.ScaleGestureDetector(this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                        if (hudLocked || params == null || wm == null || hudView == null) return false;
                        int sw = getResources().getDisplayMetrics().widthPixels;
                        int sh = getResources().getDisplayMetrics().heightPixels;
                        int baseW = params.width > 0 ? params.width : hudView.getWidth();
                        int minH = dpPx(120);
                        int currentWindowHeight = params.height > 0 ? params.height : hudView.getHeight();
                        int baseH = Math.max(minH, currentWindowHeight - resizePanelExtraHeight);
                        int minW = dpPx(210), maxW = Math.max(minW, sw - dpPx(16));
                        int maxH = Math.max(minH, (int) (sh * 0.72f) - resizePanelExtraHeight);
                        params.width = Math.max(minW, Math.min(maxW, Math.round(baseW * d.getScaleFactor())));
                        int nextBodyHeight = Math.max(minH, Math.min(maxH, Math.round(baseH * d.getScaleFactor())));
                        params.height = nextBodyHeight + resizePanelExtraHeight;
                        hudHeightCustom = true;
                        clampHudPosition();
                        try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                        return true;
                    }
                });
        target.setOnTouchListener(new View.OnTouchListener() {
            private float lastX, lastY;
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (hudLocked || params == null || wm == null || hudView == null) return false;
                detector.onTouchEvent(event);
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = event.getRawX(); lastY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (event.getPointerCount() == 1 && !detector.isInProgress()) {
                            float x = event.getRawX(), y = event.getRawY();
                            params.x += Math.round(x - lastX);
                            params.y += Math.round(y - lastY);
                            clampHudPosition();
                            lastX = x; lastY = y;
                            try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        clampHudPosition();
                        saveHudLayout();
                        return true;
                }
                return true;
            }
        });
    }

    private CharSequence buildCleanHudText(HudSample s) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        int fpsColor = cleanTheme ? (s.fpsNum >= 55 ? 0xFF4ADE80 : (s.fpsNum >= 30 ? 0xFFFBBF24 : 0xFFF87171)) : (s.fpsNum >= 55 ? 0xFF087A43 : (s.fpsNum >= 30 ? 0xFF9A5B00 : 0xFFB42335));
        if (hudMode == MODE_STRIP) {
            appendColored(b, String.format(Locale.US, "FPS %s", s.fpsStr), fpsColor, true);
            appendColored(b, "  │  ", cleanTheme ? 0xFF94A3B8 : 0xFF426B65, false);
            appendColored(b, String.format(Locale.US, "CPU %.0f%%", s.cpuPct), cleanTheme ? materialPrimary : 0xFF075B78, true);
            appendColored(b, "  │  ", 0xFF94A3B8, false);
            appendColored(b, String.format(Locale.US, "GPU %.0f%%", s.gpuPct), cleanTheme ? materialSecondary : 0xFF5C3B91, true);
            return b;
        }
        if (hudMode == MODE_MINI) {
            appendColored(b, String.format(Locale.US, "FPS %s / %dHz", s.fpsStr, s.hz), fpsColor, true);
            appendColored(b, "  │  ", 0xFF94A3B8, false);
            appendColored(b, String.format(Locale.US, "CPU %.0f%%\n", s.cpuPct), cleanTheme ? 0xFF7DD3FC : 0xFF075B78, true);
            appendColored(b, String.format(Locale.US, "GPU %.0f%%", s.gpuPct), cleanTheme ? 0xFFD8B4FE : 0xFF5C3B91, true);
            appendColored(b, "  │  ", 0xFF94A3B8, false);
            appendColored(b, String.format(Locale.US, "BAT %d%%", s.socPct), cleanTheme ? 0xFFFBBF24 : 0xFF805000, true);
            return b;
        }
        appendColored(b, String.format(Locale.US, "FPS %s  ·  %d Hz\n", s.fpsStr, s.hz), fpsColor, true);
        appendColored(b, String.format(Locale.US, "CPU %5.1f%% @ %.0f MHz", s.cpuPct, s.cpuFreqMhz), cleanTheme ? materialPrimary : 0xFF075B78, true);
        appendColored(b, "   │   ", cleanTheme ? 0xFF64748B : 0xFF426B65, false);
        appendColored(b, String.format(Locale.US, "GPU %5.1f%% @ %.0f MHz\n", s.gpuPct, s.gpuFreqMhz), cleanTheme ? materialSecondary : 0xFF5C3B91, true);
        appendColored(b, String.format(Locale.US, "RAM %5.1f%%", s.ramPct), cleanTheme ? 0xFFBFDBFE : 0xFF155E45, true);
        appendColored(b, "   │   ", 0xFF64748B, false);
        appendColored(b, String.format(Locale.US, "PWR %6.2fW\n", s.powerWMag), cleanTheme ? 0xFFFED7AA : 0xFF854A12, true);
        appendColored(b, String.format(Locale.US, "BAT %3d%% | %.2f V | %+.0f mA | %.2f W | %.1f °C", s.socPct, s.voltageV, s.currentMa, s.powerWMag, s.tempC), cleanTheme ? 0xFFFBBF24 : 0xFF805000, true);
        return b;
    }

    private void applyHudTheme() {
        if (tvTitle != null) tvTitle.setText(cleanTheme ? "CLEAN PERFORMANCE HUD" : "SCENE PERFORMANCE HUD");
        if (btnThemeRef != null) btnThemeRef.setText(cleanTheme ? "CLASSIC" : "CLEAN");
        if (tvHud != null) tvHud.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, cleanTheme ? 12f : 10.5f);
        applyHudModeVisibility();
        applyCardPolish();
    }

    private void attachResizeListener(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private int startW, startH; private float sx, sy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (hudLocked || params == null || wm == null || hudView == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    startW = hudView.getWidth(); startH = hudView.getHeight();
                    sx = e.getRawX(); sy = e.getRawY(); return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    params.width = startW + Math.round(e.getRawX() - sx);
                    params.height = startH + Math.round(e.getRawY() - sy);
                    hudHeightCustom = true;
                    clampHudSize(); clampHudPosition();
                    try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    saveHudLayout(); return true;
                }
                return true;
            }
        });
    }

    private void attachEdgeResizeListener(View handle, final boolean fromLeft) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX; private int startWidth, startX;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (hudLocked || params == null || wm == null || hudView == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX();
                    startWidth = Math.max(dpPx(210), hudView.getWidth());
                    startX = params.x;
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = Math.round(e.getRawX() - downX);
                    int maxW = Math.max(dpPx(210), getResources().getDisplayMetrics().widthPixels - dpPx(16));
                    int width = fromLeft ? startWidth - dx : startWidth + dx;
                    params.width = Math.max(dpPx(210), Math.min(maxW, width));
                    if (fromLeft) params.x = startX + startWidth - params.width;
                    clampHudSize(); clampHudPosition();
                    try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    saveHudLayout(); return true;
                }
                return true;
            }
        });
    }

    private boolean hasNotificationPolicyAccess() {
        if (Build.VERSION.SDK_INT < 23) return true;
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    private void requestNotificationPolicyAccess() {
        try {
            Intent i=new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            android.widget.Toast.makeText(this,"Izinkan akses Jangan Ganggu agar tombol Silent dan DND dapat bekerja langsung.",android.widget.Toast.LENGTH_LONG).show();
        } catch(Exception ex) {
            android.widget.Toast.makeText(this,"Pengaturan akses senyap/DND tidak tersedia di perangkat ini.",android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void attachVerticalResizeListener(View handle, final boolean fromTop) {
        if (handle == null) return;
        handle.setClickable(true);
        handle.setFocusable(true);
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downY;
            private int startBodyHeight, startWindowHeight, startY, fixedBottom;

            @Override public boolean onTouch(View v, MotionEvent e) {
                if (hudLocked || params == null || wm == null || hudView == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        startWindowHeight = params.height > 0 ? params.height : hudView.getHeight();
                        startBodyHeight = Math.max(dpPx(120), startWindowHeight - resizePanelExtraHeight);
                        startY = params.y;
                        fixedBottom = startY + startWindowHeight;
                        v.setPressed(true);
                        return true;

                    case MotionEvent.ACTION_MOVE: {
                        int dy = Math.round(e.getRawY() - downY);
                        int minBodyHeight = dpPx(120);
                        int screenHeight = getResources().getDisplayMetrics().heightPixels;
                        int maxWindowHeight = Math.max(minBodyHeight + resizePanelExtraHeight,
                                (int) (screenHeight * 0.72f));
                        int availableWindowHeight = fromTop
                                ? fixedBottom - dpPx(8)
                                : screenHeight - startY - dpPx(8);
                        int allowedWindowHeight = Math.max(minBodyHeight + resizePanelExtraHeight,
                                Math.min(maxWindowHeight, availableWindowHeight));
                        int maxBodyHeight = Math.max(minBodyHeight,
                                allowedWindowHeight - resizePanelExtraHeight);
                        int targetBodyHeight = fromTop
                                ? startBodyHeight - dy
                                : startBodyHeight + dy;
                        int nextBodyHeight = Math.max(minBodyHeight,
                                Math.min(maxBodyHeight, targetBodyHeight));

                        int oldHeight = params.height;
                        int oldY = params.y;
                        params.height = nextBodyHeight + resizePanelExtraHeight;
                        if (fromTop) params.y = Math.max(0, fixedBottom - params.height);
                        try {
                            wm.updateViewLayout(hudView, params);
                            hudHeightCustom = true;
                        } catch (Exception ex) {
                            params.height = oldHeight;
                            params.y = oldY;
                            android.util.Log.w("SceneOverlayService", "Vertical HUD resize failed", ex);
                        }
                        return true;
                    }

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        saveHudLayout();
                        return true;
                }
                return true;
            }
        });
    }

    private void uiToast(final String m) {
        handler.post(new Runnable() { @Override public void run() {
            if (!destroyed) android.widget.Toast.makeText(SceneOverlayService.this, m, android.widget.Toast.LENGTH_LONG).show();
        }});
    }

    /** Cari node kontrol charging yang bisa ditulis. Hanya node ini yang disentuh. */
    private void discoverLimitNode() {
        if (shell == null) return;
        String out = shell.exec("for n in /sys/class/power_supply/battery/input_suspend /sys/class/qcom-battery/input_suspend "
                + "/sys/class/power_supply/battery/charging_enabled /sys/class/power_supply/battery/battery_charging_enabled; "
                + "do [ -w \"$n\" ] && { echo \"$n\"; break; }; done", 2000L);
        String n = out == null ? "" : out.trim().split("\\r?\\n")[0];
        if (!n.startsWith("/sys/")) return;
        boolean inverted = n.endsWith("input_suspend");
        limitNode = n;
        limitStop = inverted ? "1" : "0";
        limitAllow = inverted ? "0" : "1";
    }

    /** Tulis nilai lalu baca balik; true hanya jika node benar-benar menerima. */
    private boolean writeLimit(String val) {
        if (shell == null || limitNode.isEmpty()) return false;
        String out = shell.exec("echo " + val + " > '" + limitNode + "' 2>/dev/null; cat '" + limitNode + "' 2>/dev/null | head -n 1", 1500L);
        return out != null && out.trim().equals(val);
    }

    /** Dipanggil di thread worker setiap polling. Jeda di batas, lanjut 3% di bawahnya. */
    private void enforceChargeLimit(int soc, boolean charging) {
        if (chargeLimit <= 0) {
            if (limitHeld && writeLimit(limitAllow)) limitHeld = false;
            return;
        }
        if (limitNode.isEmpty()) {
            discoverLimitNode();
            if (limitNode.isEmpty()) { chargeLimit = 0; uiToast("Node kontrol charging tidak ditemukan. LIMIT dimatikan."); return; }
        }
        if (!limitHeld && charging && soc >= chargeLimit) {
            if (writeLimit(limitStop)) { limitHeld = true; uiToast("Charging dijeda di " + soc + "%"); }
            else { chargeLimit = 0; uiToast("Node menolak perintah. LIMIT dimatikan."); }
        } else if (limitHeld && soc <= chargeLimit - 3) {
            if (writeLimit(limitAllow)) { limitHeld = false; uiToast("Charging dilanjutkan di " + soc + "%"); }
        }
    }

    private void resetBatteryStats() {
        try {
            hudExecutor.execute(new Runnable() { @Override public void run() {
                if (destroyed || shell == null) return;
                String o = shell.exec("dumpsys batterystats --reset 2>&1", 6000L);
                String t = o == null ? "" : o.trim();
                if (t.length() > 80) t = t.substring(0, 80);
                uiToast(t.isEmpty() ? "Perintah reset terkirim, tanpa keluaran." : "batterystats: " + t);
            }});
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private TextView rootBtn(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(android.view.Gravity.CENTER);
        t.setMinHeight(dpPx(48));
        t.setPadding(dpPx(4), dpPx(3), dpPx(4), dpPx(3));
        applyMaterialButton(t);
        return t;
    }

    private void ensureRootButtons() {
        if (rowHudRootTools == null) return;
        if (btnLimitRef == null) {
            btnLimitRef = rootBtn("LIMIT OFF", 0xFF287B48);
            btnLimitRef.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    chargeLimit = chargeLimit == 0 ? 90 : (chargeLimit == 90 ? 80 : 0);
                    updateRootButtonLabels();
                }
            });
            btnStatsRef = rootBtn("RESET STATS", 0xFF8A641B);
            btnStatsRef.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    long now = System.currentTimeMillis();
                    if (now - statsConfirmAt < 5000L) {
                        statsConfirmAt = 0L;
                        resetBatteryStats();
                    } else {
                        statsConfirmAt = now;
                        uiToast("Ketuk RESET STATS sekali lagi dalam 5 detik untuk konfirmasi");
                    }
                }
            });
            rowHudRootTools.addView(btnLimitRef, new android.widget.LinearLayout.LayoutParams(0,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.leftMargin = dpPx(5);
            rowHudRootTools.addView(btnStatsRef, lp);
        }
        updateRootButtonLabels();
        rowHudRootTools.setVisibility(hudMode == MODE_FULL ? View.VISIBLE : View.GONE);
    }

    private void updateRootButtonLabels() {
        if (btnLimitRef != null) {
            String label = chargeLimit > 0 ? "LIMIT " + chargeLimit + (limitHeld ? " · HOLD" : "") : "LIMIT OFF";
            if (!label.contentEquals(btnLimitRef.getText())) {
                btnLimitRef.setText(label);
                applyMaterialButton(btnLimitRef);
            }
        }
    }

    private void refreshAudioControls() {
        lastAudioRefreshMs = System.currentTimeMillis();
        AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);
        if(am!=null) {
            silentEnabled=am.getRingerMode()==AudioManager.RINGER_MODE_SILENT;
            if(btnSilentRef!=null) {
            btnSilentRef.setText(hasNotificationPolicyAccess()?(silentEnabled?"SILENT ON":"SILENT OFF"):"SILENT SETUP");
            applyMaterialButton(btnSilentRef);
        }
        }
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(nm!=null && Build.VERSION.SDK_INT>=23 && nm.isNotificationPolicyAccessGranted()) {
            dndEnabled=nm.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL;
            if(btnDndRef!=null) {
                btnDndRef.setText(dndEnabled?"DND ON":"DND OFF");
                applyMaterialButton(btnDndRef);
            }
        } else if(btnDndRef!=null) {
            btnDndRef.setText("DND SETUP");
            applyMaterialButton(btnDndRef);
        }
    }

    private void toggleSilentMode() {
        if(Build.VERSION.SDK_INT>=23 && !hasNotificationPolicyAccess()) { requestNotificationPolicyAccess(); return; }
        AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);
        if(am==null)return;
        try {
            am.setRingerMode(am.getRingerMode()==AudioManager.RINGER_MODE_SILENT?AudioManager.RINGER_MODE_NORMAL:AudioManager.RINGER_MODE_SILENT);
            refreshAudioControls();
        } catch(SecurityException ex) {
            android.widget.Toast.makeText(this,"Akses mode senyap ditolak. Aktifkan Notification Policy Access.",android.widget.Toast.LENGTH_LONG).show();
            requestNotificationPolicyAccess();
        }
    }

    private void toggleDndMode() {
        if(Build.VERSION.SDK_INT<23)return;
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(nm==null)return;
        if(!nm.isNotificationPolicyAccessGranted()){ requestNotificationPolicyAccess(); return; }
        try {
            int current=nm.getCurrentInterruptionFilter();
            nm.setInterruptionFilter(current==NotificationManager.INTERRUPTION_FILTER_ALL
                    ? NotificationManager.INTERRUPTION_FILTER_NONE
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
            refreshAudioControls();
        } catch(SecurityException ex) {
            android.widget.Toast.makeText(this,"Sistem menolak perubahan DND. Periksa akses khusus aplikasi.",android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void updateGraphVisibility() {
        boolean visible = graphVisible && (hudMode == MODE_FULL || hudMode == MODE_MINI);
        if (graphContainer != null) graphContainer.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (btnGraphRef != null) {
            btnGraphRef.setText(graphVisible ? "GRAPH ON" : "GRAPH OFF");
            applyMaterialButton(btnGraphRef);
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
        if (currentRefreshHz != renderedRefreshHz) {
            styleHz(btn60, currentRefreshHz == 60);
            styleHz(btn90, currentRefreshHz == 90);
            styleHz(btn120, currentRefreshHz == 120);
            renderedRefreshHz = currentRefreshHz;
        }
        boolean touchNodeMissing = lastTouchStatus != null
                && lastTouchStatus.startsWith("touch:NO-NODE");
        if (btn500 != null) {
            btn500.setVisibility(touchNodeMissing ? View.GONE : View.VISIBLE);
            String touchStatus = "TOUCH " + getTouchStatusLabel();
            if (!touchStatus.equals(renderedTouchStatus)) {
                btn500.setText(touchStatus);
                applyMaterialButton(btn500);
                renderedTouchStatus = touchStatus;
            }
        }
        if (btnLockRef != null && renderedLockState != hudLocked) {
            btnLockRef.setText(hudLocked ? "LOCKED · POSITION FIXED" : "UNLOCKED · DRAG ENABLED");
            applyMaterialButton(btnLockRef);
            renderedLockState = hudLocked;
        }
        // Resize and opacity buttons repaint only from their own click/slider callbacks.
    }

    private String getTouchStatusLabel() {
        if (touch500Enabled) {
            int rate = parseTouchRateHz(lastTouchStatus);
            return rate >= 480 ? rate + "Hz" : "BOOST ON";
        }
        return lastTouchStatus == null ? "OFF" : lastTouchStatus.replace("touch:", "");
    }

    private void styleHz(TextView tv, boolean active) {
        if (tv == null) return;
        String label = tv == btn60 ? "60 Hz" : (tv == btn90 ? "90 Hz" : "120 Hz");
        tv.setText(active ? "✓ " + label : label);
        applyMaterialButton(tv);
    }

    private void attachDragListener(View dragTarget) {
        if (dragTarget == null) return;
        dragTarget.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downRawX, downRawY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (hudLocked || hudView == null || wm == null || params == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x; startY = params.y;
                        downRawX = e.getRawX(); downRawY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = startX + Math.round(e.getRawX() - downRawX);
                        params.y = startY + Math.round(e.getRawY() - downRawY);
                        clampHudPosition();
                        try { wm.updateViewLayout(hudView, params); }
                        catch (IllegalArgumentException | IllegalStateException ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        saveHudLayout();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private android.text.SpannableStringBuilder buildPerformanceMetricsLine(double fps, int hz, long now) {
        while (!frameStatsWindow.isEmpty()
                && now - frameStatsWindow.peekFirst().timeMs > FPS_WINDOW_MS) {
            frameStatsWindow.removeFirst();
        }

        long[] combinedBins = new long[FRAME_INTERVAL_BUCKETS];
        long totalFrames = 0L;
        double totalFrameTimeMs = 0.0;
        double stutterFrames = 0.0;
        double frameBudgetMs = hz > 0 ? 1000.0 / hz : -1.0;

        for (FrameStatsBatch batch : frameStatsWindow) {
            for (int ms = 1; ms < batch.intervalCounts.length; ms++) {
                long count = batch.intervalCounts[ms];
                if (count <= 0L) continue;
                if (Long.MAX_VALUE - combinedBins[ms] < count) {
                    combinedBins[ms] = Long.MAX_VALUE;
                } else {
                    combinedBins[ms] += count;
                }
            }
        }

        for (int ms = 1; ms < combinedBins.length; ms++) {
            long count = combinedBins[ms];
            if (count <= 0L) continue;
            if (Long.MAX_VALUE - totalFrames < count) totalFrames = Long.MAX_VALUE;
            else totalFrames += count;
            totalFrameTimeMs += (double) ms * count;
            if (frameBudgetMs > 0.0 && ms > frameBudgetMs * 1.5) {
                stutterFrames += count;
            }
        }

        double avgFps = -1.0, lowFps = -1.0, stutterPct = -1.0, avgFrameMs = -1.0;
        if (totalFrames > 0L && totalFrameTimeMs > 0.0) {
            avgFps = (totalFrames * 1000.0) / totalFrameTimeMs;
            avgFrameMs = totalFrameTimeMs / totalFrames;
            stutterPct = (stutterFrames * 100.0) / totalFrames;

            long lowCount = Math.max(1L, (long) Math.ceil(totalFrames * 0.01d));
            long remaining = lowCount;
            double slowestFrameTimeMs = 0.0;
            for (int ms = combinedBins.length - 1; ms >= 1 && remaining > 0L; ms--) {
                long available = combinedBins[ms];
                if (available <= 0L) continue;
                long take = Math.min(remaining, available);
                slowestFrameTimeMs += (double) ms * take;
                remaining -= take;
            }
            if (remaining == 0L && slowestFrameTimeMs > 0.0) {
                lowFps = 1000.0 / (slowestFrameTimeMs / lowCount);
            }
        }

        String avgText = avgFps >= 0.0 ? String.format(Locale.US, "%.1f", avgFps) : "--";
        String lowText = lowFps >= 0.0 ? String.format(Locale.US, "%.1f", lowFps) : "--";
        String stutterText = stutterPct >= 0.0 ? String.format(Locale.US, "%.1f%%", stutterPct) : "--";
        String frameText = avgFrameMs >= 0.0 ? String.format(Locale.US, "%.1fms", avgFrameMs) : "--";
        android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder();
        int start = line.length();
        appendMetricPart(line, "AVG ", avgText, 0xFF7DD3FC);
        appendMetricPart(line, " | 1% LOW ", lowText, 0xFFFBBF24);
        appendMetricPart(line, " | STUTTER ", stutterText, 0xFFFB7185);
        appendMetricPart(line, " | FT ", frameText, 0xFF67E8F9);
        line.setSpan(new android.text.style.RelativeSizeSpan(1.1f), start, line.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return line;
    }

    private static void appendMetricPart(android.text.SpannableStringBuilder line, String label,
                                         String value, int color) {
        int labelStart = line.length();
        line.append(label);
        line.setSpan(new android.text.style.ForegroundColorSpan(0xFF94A3B8), labelStart, line.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), labelStart, line.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int valueStart = line.length();
        line.append(value);
        line.setSpan(new android.text.style.ForegroundColorSpan(color), valueStart, line.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), valueStart, line.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static final class FrameStats {
        final long[] intervalCounts;
        final long frameCount;
        final double totalFrameTimeMs;

        FrameStats(long[] counts, long count, double totalMs) {
            intervalCounts = counts;
            frameCount = count;
            totalFrameTimeMs = totalMs;
        }

        double getFps() {
            return frameCount > 0L && totalFrameTimeMs > 0.0
                    ? frameCount * 1000.0 / totalFrameTimeMs : -1.0;
        }
    }

    private static final class FrameStatsBatch {
        final long timeMs;
        final long[] intervalCounts;

        FrameStatsBatch(long time, long[] counts) {
            timeMs = time;
            intervalCounts = counts;
        }
    }

    private String collectHudText() {
        return collectHudSample().hudText.toString();
    }

    private HudSample collectHudSample() {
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
                        + "echo '---CPUFREQ---'; cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq 2>/dev/null; "
                        + "echo '---GPU---'; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; "
                        + "cat /sys/class/kgsl/kgsl-3d0/gpuclk 2>/dev/null; "
                        + "echo '---FPS---'; cat /sys/class/drm/sde-crtc-0/measured_fps 2>/dev/null; "
                        + "echo '---HZ---'; cat /sys/class/mi_display/disp-DSI-0/dynamic_fps 2>/dev/null; "
                        + "echo '---BAT---'; p=/sys/class/power_supply/battery; "
                        + "printf '%s|%s|%s|%s\n' \"$(cat $p/voltage_now 2>/dev/null)\" \"$(cat $p/current_now 2>/dev/null)\" \"$(cat $p/temp 2>/dev/null)\" \"$(cat $p/capacity 2>/dev/null)\"; "
                        + "echo '---BATST---'; cat $p/status 2>/dev/null",
                1800L);
        RamInfo ram = parseRam(batch);
        CpuSummary cpu = parseCpu(batch);
        double cpuFreqMhz = parseCpuFreqMhz(batch);
        GpuInfo gpu = parseGpu(batch);
        BatInfo bat = parseBat(batch);
        // Frutiger Aero FPS source: kernel measured_fps node (same method as the original HUD).
        String realFps = parseMeasuredFpsSafe(batch);
        int realHz = parseDynamicHzSafe(batch, currentRefreshHz);
        double fpsNum = -1.0;
        try { fpsNum = Double.parseDouble(realFps); } catch (Exception ignored) {}

        if (!lastPkg.equals(lastFpsPackage)) {
            frameStatsWindow.clear();
            hasPreviousFpsHistogram = false;
            surfaceFlingerFps = -1.0;
            lastSurfaceFlingerFpsMs = 0L;
            lastFpsPackage = lastPkg;
        }
        if (sfTimestatsEnabled && now - lastFpsDumpMs >= FRAME_STATS_POLL_MS) {
            lastFpsDumpMs = now;
            String frameDump = shell.exec(
                    "dumpsys SurfaceFlinger --timestats -dump 2>/dev/null", 3000L);
            FrameStats frameStats = parseSurfaceFlingerFrameStats(frameDump, lastPkg, now);
            if (frameStats != null && frameStats.frameCount > 0L) {
                frameStatsWindow.addLast(new FrameStatsBatch(now, frameStats.intervalCounts));
                while (frameStatsWindow.size() > MAX_FRAME_STATS_BATCHES) {
                    frameStatsWindow.removeFirst();
                }
                surfaceFlingerFps = frameStats.getFps();
                lastSurfaceFlingerFpsMs = now;
            }
        }
        while (!frameStatsWindow.isEmpty()
                && now - frameStatsWindow.peekFirst().timeMs > FPS_WINDOW_MS) {
            frameStatsWindow.removeFirst();
        }
        // If no fresh frame intervals arrive, fall back to the device's measured_fps node.
        if (lastSurfaceFlingerFpsMs > 0L && now - lastSurfaceFlingerFpsMs > 5000L) {
            surfaceFlingerFps = -1.0;
        }
        if (surfaceFlingerFps > 0.0) {
            fpsNum = surfaceFlingerFps;
            realFps = String.format(Locale.US, "%.1f", surfaceFlingerFps);
        }

        String stLow = parseSectionFirstLine(batch, "---BATST---").toLowerCase(Locale.US);
        boolean isChg = "charging".equals(stLow);
        boolean isDis = "discharging".equals(stLow);
        enforceChargeLimit(bat.socPct, isChg);
        double showMa = isChg ? Math.abs(bat.currentMa) : (isDis ? -Math.abs(bat.currentMa) : bat.currentMa);
        double showW = isChg ? Math.abs(bat.powerW) : (isDis ? -Math.abs(bat.powerW) : bat.powerW);
        double pwrMag = Math.abs(bat.powerW);

        double dCpu = hasPrevSample ? (cpu.avgPct - prevCpuPct) : 0.0;
        double dGpu = hasPrevSample ? (gpu.busyPct - prevGpuPct) : 0.0;
        double dW = hasPrevSample ? (pwrMag - prevPowerW) : 0.0;
        hasPrevSample = true;
        prevCpuPct = cpu.avgPct;
        prevGpuPct = gpu.busyPct;
        prevPowerW = pwrMag;

        int fpsCol = fpsNum >= 55.0 ? 0xFF4ADE80 : (fpsNum >= 30.0 ? 0xFFFBBF24 : (fpsNum >= 0.0 ? 0xFFF87171 : 0xFF94A3B8));
        int tCol = touch500Enabled ? 0xFF34D399 : (lastTouchStatus.contains("NO-") || lastTouchStatus.contains("FAIL") ? 0xFFF87171 : 0xFF94A3B8);
        int tempCol = bat.tempC >= 42.0 ? 0xFFFB7185 : (bat.tempC >= 38.0 ? 0xFFFBBF24 : 0xFF6EE7B7);
        String touchLabel = getTouchStatusLabel();
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();

        if (hudMode == MODE_STRIP) {
            appendColored(sb, "● ", fpsCol, true);
            appendColored(sb, realFps + "fps", fpsCol, true);
            appendColored(sb, " " + realHz + "Hz  ", 0xFF94A3B8, false);
            appendColored(sb, "⚡", 0xFF38BDF8, true);
            appendColored(sb, String.format(Locale.US, "%.0f%% ", cpu.avgPct), 0xFFE0F2FE, false);
            appendColored(sb, "🎨", 0xFFC084FC, true);
            appendColored(sb, String.format(Locale.US, "%.0f%% ", gpu.busyPct), 0xFFF3E8FF, false);
            appendColored(sb, isChg ? "🔌" : "🔋", 0xFFFBBF24, true);
            appendColored(sb, String.format(Locale.US, "%.1fW ", pwrMag), 0xFFFED7AA, false);
            appendColored(sb, String.format(Locale.US, "%.0f°C", bat.tempC), tempCol, true);
        } else if (hudMode == MODE_MINI) {
            // Baris 1: Game / Display / Touch
            appendColored(sb, "🎮 FPS ", fpsCol, true);
            appendColored(sb, realFps + " fps", fpsCol, true);
            appendColored(sb, " (" + realHz + "Hz) · ", 0xFF94A3B8, false);
            appendColored(sb, "👆" + touchLabel, tCol, true);
            appendColored(sb, " · 📱 " + shortPkg(lastPkg) + "\n", 0xFF67E8F9, false);
            // Baris 2: CPU + GPU + RAM + Power + Temp
            appendColored(sb, "⚡", 0xFF38BDF8, true);
            appendColored(sb, String.format(Locale.US, "%.0f%% ", cpu.avgPct), 0xFFE0F2FE, false);
            appendColored(sb, "🎨", 0xFFC084FC, true);
            appendColored(sb, String.format(Locale.US, "%.0f%% ", gpu.busyPct), 0xFFF3E8FF, false);
            appendColored(sb, "🧠", 0xFF93C5FD, true);
            appendColored(sb, String.format(Locale.US, "%.0f%% ", ram.usedPct), 0xFFDBEAFE, false);
            appendColored(sb, isChg ? "🔌" : "🔋", 0xFFFBBF24, true);
            appendColored(sb, String.format(Locale.US, "%.1fW ", pwrMag), 0xFFFED7AA, false);
            appendColored(sb, String.format(Locale.US, "%.1f°C %d%%", bat.tempC, bat.socPct), tempCol, true);
        } else {
            android.text.SpannableStringBuilder metricsLine = buildPerformanceMetricsLine(fpsNum, realHz, now);
            sb.append(metricsLine).append("\n");
            appendColored(sb, "📱 App  : ", 0xFF67E8F9, true);
            appendColored(sb, shortPkg(lastPkg) + " (" + realHz + "Hz | ", 0xFFE2E8F0, false);
            appendColored(sb, "👆" + touchLabel, tCol, true);
            appendColored(sb, ")\n", 0xFFE2E8F0, false);

            appendColored(sb, "🎮 FPS  : ", 0xFF4ADE80, true);
            appendColored(sb, realFps + " fps", fpsCol, true);
            appendColored(sb, " (" + realHz + "Hz)\n", 0xFFCBD5E1, false);

            appendColored(sb, "🧠 RAM  : ", 0xFF93C5FD, true);
            appendColored(sb, String.format(Locale.US, "%.0f / %.0f MB (%.1f%%)\n", ram.usedMb, ram.totalMb, ram.usedPct), 0xFFDBEAFE, false);

            appendColored(sb, "🎨 GPU  : ", 0xFFC084FC, true);
            appendColored(sb, String.format(Locale.US, "%.1f%% @ %.0f MHz ", gpu.busyPct, gpu.freqMhz), 0xFFF3E8FF, false);
            appendColored(sb, "(" + fmtDelta(dGpu, "%") + ")\n", deltaColor(dGpu, 0.5), true);

            appendColored(sb, "⚡ CPU  : ", 0xFF38BDF8, true);
            appendColored(sb, String.format(Locale.US, "%5.1f%% @ %.0f MHz ", cpu.avgPct, cpuFreqMhz), 0xFFE0F2FE, false);
            appendColored(sb, fmtDelta(dCpu, "%") + " | 8C\n", deltaColor(dCpu, 0.5), true);

            appendColored(sb, isChg ? "🔌 BAT  : " : "🔋 BAT  : ", 0xFFFBBF24, true);
            appendColored(sb, String.format(Locale.US, "%.2f V | %+.0f mA | %+.2f W | %.1f °C | %d%%", bat.voltageV, showMa, showW, bat.tempC, bat.socPct), 0xFFFEF3C7, false);
        }
        return new HudSample(sb, realFps, fpsNum, realHz, cpu.avgPct, gpu.busyPct, cpuFreqMhz, gpu.freqMhz, ram.usedPct, bat.voltageV, showMa, pwrMag, dCpu, dGpu, dW, bat.tempC, bat.socPct);
    }

    private boolean isXiaomiRefreshPolicy() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String brand = Build.BRAND == null ? "" : Build.BRAND;
        String identity = (manufacturer + " " + brand).toLowerCase(Locale.US);
        return identity.contains("xiaomi") || identity.contains("redmi") || identity.contains("poco");
    }

    /**
     * Xiaomi's Display.Mode is the physical timing mode. HyperOS can keep
     * reporting 120Hz there while its render-rate policy is capped at 60/90Hz.
     * Use the vendor policy setting for the selector state.
     */
    private int readConfiguredRefreshRate() {
        long now = System.currentTimeMillis();
        if (now - lastRefreshPolicyReadMs < 1200L) return currentRefreshHz;
        lastRefreshPolicyReadMs = now;
        if (shell == null) return -1;
        String setting = isXiaomiRefreshPolicy()
                ? "secure miui_refresh_rate" : "system peak_refresh_rate";
        String out = shell.exec("printf 'BH_CONFIG=%s\\\\n' \\"$(settings get "
                + setting + " 2>/dev/null)\\"", 1200L);
        String value = extractAfterPrefix(out, "BH_CONFIG=");
        int rate = (int) Math.round(parseDouble(value));
        return (rate == 60 || rate == 90 || rate == 120) ? rate : -1;
    }

    private boolean isDisplayRefreshRateSupported(int hz) {
        android.hardware.display.DisplayManager manager =
                (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
        android.view.Display display = manager != null
                ? manager.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
        if (display == null) return false;
        android.view.Display.Mode[] modes = display.getSupportedModes();
        if (modes != null) {
            for (android.view.Display.Mode mode : modes) {
                if (Math.round(mode.getRefreshRate()) == hz) return true;
            }
        }
        // Some Xiaomi firmwares expose 90Hz as a vendor-selected rate without
        // advertising a separate Android Display.Mode.
        return isXiaomiRefreshPolicy();
    }

    private int getCurrentDisplayRefreshRate() {
        android.hardware.display.DisplayManager manager =
                (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
        android.view.Display display = manager != null
                ? manager.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
        return display != null && display.getMode() != null
                ? Math.round(display.getMode().getRefreshRate()) : -1;
    }

    private boolean isSafeRefreshSetting(String value) {
        return value != null && ("null".equalsIgnoreCase(value)
                || value.matches("[0-9]+(?:\\.[0-9]+)?"));
    }

    private boolean ensureRefreshSettingsBackup() {
        if (refreshSettingsPrefs == null || shell == null) return false;
        boolean pending = refreshSettingsPrefs.getBoolean("pending", false);
        if (pending && refreshSettingsPrefs.getBoolean("secure_backup", false)) return true;
        String result = shell.exec(
                "printf 'BH_PEAK=%s\\n' \"$(settings get system peak_refresh_rate 2>/dev/null)\"; "
                        + "printf 'BH_MIN=%s\\n' \"$(settings get system min_refresh_rate 2>/dev/null)\"; "
                        + "printf 'BH_MIUI=%s\\n' \"$(settings get secure miui_refresh_rate 2>/dev/null)\"; "
                        + "printf 'BH_USER=%s\\n' \"$(settings get secure user_refresh_rate 2>/dev/null)\"",
                2500L);
        String peak = pending ? refreshSettingsPrefs.getString("peak", "null") : extractAfterPrefix(result, "BH_PEAK=");
        String min = pending ? refreshSettingsPrefs.getString("min", "null") : extractAfterPrefix(result, "BH_MIN=");
        String miui = extractAfterPrefix(result, "BH_MIUI=");
        String user = extractAfterPrefix(result, "BH_USER=");
        if (!isSafeRefreshSetting(peak) || !isSafeRefreshSetting(min)
                || !isSafeRefreshSetting(miui) || !isSafeRefreshSetting(user)) return false;
        return refreshSettingsPrefs.edit()
                .putString("peak", peak)
                .putString("min", min)
                .putString("miui_refresh_rate", miui)
                .putString("user_refresh_rate", user)
                .putBoolean("secure_backup", true)
                .putBoolean("pending", true)
                .commit();
    }

    private String restoreRefreshSettingCommand(String key, String value) {
        if ("null".equalsIgnoreCase(value)) return "settings delete system " + key + " 2>/dev/null";
        if (!isSafeRefreshSetting(value)) return "";
        return "settings put system " + key + " " + value + " 2>/dev/null";
    }

    private String restoreSecureRefreshSettingCommand(String key, String value) {
        if ("null".equalsIgnoreCase(value)) return "settings delete secure " + key + " 2>/dev/null";
        if (!isSafeRefreshSetting(value)) return "";
        return "settings put secure " + key + " " + value + " 2>/dev/null";
    }

    private void restorePendingRefreshSettings(RootShell rootShell) {
        if (rootShell == null || refreshSettingsPrefs == null
                || !refreshSettingsPrefs.getBoolean("pending", false)) return;
        String oldPeak = refreshSettingsPrefs.getString("peak", "null");
        String oldMin = refreshSettingsPrefs.getString("min", "null");
        String peakCommand = restoreRefreshSettingCommand("peak_refresh_rate", oldPeak);
        String minCommand = restoreRefreshSettingCommand("min_refresh_rate", oldMin);
        if (peakCommand.isEmpty() || minCommand.isEmpty()) return;
        boolean secureBackup = refreshSettingsPrefs.getBoolean("secure_backup", false);
        String miuiCommand = secureBackup ? restoreSecureRefreshSettingCommand("miui_refresh_rate",
                refreshSettingsPrefs.getString("miui_refresh_rate", "null")) : "";
        String userCommand = secureBackup ? restoreSecureRefreshSettingCommand("user_refresh_rate",
                refreshSettingsPrefs.getString("user_refresh_rate", "null")) : "";
        String restoreCommands = peakCommand + "; " + minCommand;
        if (secureBackup) restoreCommands += "; " + miuiCommand + "; " + userCommand;

        String result = rootShell.exec(restoreCommands + "; "
                + "printf 'BH_PEAK=%s\\n' \"$(settings get system peak_refresh_rate 2>/dev/null)\"; "
                + "printf 'BH_MIN=%s\\n' \"$(settings get system min_refresh_rate 2>/dev/null)\"; "
                + "printf 'BH_MIUI=%s\\n' \"$(settings get secure miui_refresh_rate 2>/dev/null)\"; "
                + "printf 'BH_USER=%s\\n' \"$(settings get secure user_refresh_rate 2>/dev/null)\"",
                3000L);
        String actualPeak = extractAfterPrefix(result, "BH_PEAK=");
        String actualMin = extractAfterPrefix(result, "BH_MIN=");
        boolean restored = oldPeak.equalsIgnoreCase(actualPeak) && oldMin.equalsIgnoreCase(actualMin);
        if (secureBackup) {
            restored &= refreshSettingsPrefs.getString("miui_refresh_rate", "null")
                            .equalsIgnoreCase(extractAfterPrefix(result, "BH_MIUI="))
                    && refreshSettingsPrefs.getString("user_refresh_rate", "null")
                            .equalsIgnoreCase(extractAfterPrefix(result, "BH_USER="));
        }
        if (restored) {
            refreshSettingsPrefs.edit().clear().commit();
        } else {
            android.util.Log.w("SceneOverlayService", "Refresh rate restore did not verify; backup retained for retry.");
        }
    }

    private void executeConfirmedPowerAction(final String command, final String label) {
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    RootShell rootShell = shell;
                    if (destroyed || rootShell == null || !rootShell.connect()
                            || !"0".equals(rootShell.getUid())) {
                        uiToast(label + " dibatalkan: akses root tidak tersedia.");
                        return;
                    }
                    String result = rootShell.exec(command, 1500L);
                    if (result != null && result.startsWith("__ERR__")
                            && !result.contains("EOF") && !result.contains("timeout")) {
                        uiToast(label + " gagal: " + result);
                    } else {
                        uiToast("Perintah " + label + " telah dikirim.");
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            uiToast(label + " tidak dapat dijalankan karena layanan sedang berhenti.");
        }
    }

    /**
     * Ask Android's display policy for this window's preferred refresh rate.
     * This complements peak/min Settings values and avoids relying on Settings
     * read-back alone. The framework may still override the request for policy
     * reasons such as Battery Saver or thermal constraints.
     */
    private boolean requestPreferredRefreshRate(int hz) {
        if (Build.VERSION.SDK_INT < 21 || params == null || wm == null
                || hudView == null || !overlayAttached) return false;
        params.preferredDisplayModeId = 0;
        params.preferredRefreshRate = (float) hz;
        try {
            wm.updateViewLayout(hudView, params);
            return true;
        } catch (Exception e) {
            android.util.Log.w("SceneOverlayService",
                    "Window preferred refresh-rate request failed", e);
            return false;
        }
    }

    private boolean isBatterySaverEnabled() {
        try {
            return Settings.Global.getInt(getContentResolver(),
                    "low_power", 0) != 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void applyRefreshRate(final int hz) {
        final int target = (hz == 60 || hz == 90 || hz == 120) ? hz : 120;
        if (!isDisplayRefreshRateSupported(target)) {
            uiToast("Refresh rate " + target + " Hz tidak didukung mode layar perangkat ini.");
            return;
        }
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    if (overlayAttached && !ensureRefreshSettingsBackup()) {
                        uiToast("Setelan refresh rate awal tidak dapat dicadangkan; perubahan dibatalkan.");
                        return;
                    }
                    final boolean xiaomiPolicy = isXiaomiRefreshPolicy();
                    if (overlayAttached && !xiaomiPolicy) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (!destroyed) requestPreferredRefreshRate(target);
                            }
                        });
                    }
                    // On Xiaomi/HyperOS, secure.miui_refresh_rate changes the
                    // allowed render-rate range. Avoid conflicting AOSP min/peak
                    // writes and do not force user_refresh_rate to the magic value 1.
                    String command = xiaomiPolicy
                            ? "settings put secure miui_refresh_rate " + target + "; "
                                + "sleep 0.20; printf 'BH_RR=%s\\\\n' \\"$(settings get secure miui_refresh_rate 2>/dev/null)\\""
                            : "settings put system peak_refresh_rate " + target + ".0; "
                                + "settings put system min_refresh_rate " + target + ".0; "
                                + "sleep 0.20; printf 'BH_RR=%s|%s\\\\n' "
                                + "\\"$(settings get system peak_refresh_rate 2>/dev/null)\\" "
                                + "\\"$(settings get system min_refresh_rate 2>/dev/null)\\"";
                    String out = shell.exec(command, 2500L);
                    String values = extractAfterPrefix(out, "BH_RR=");
                    String[] pair = values.split("\\\\|", -1);
                    final boolean settingsVerified = xiaomiPolicy
                            ? Math.abs(parseDouble(values) - target) < 0.5d
                            : pair.length == 2
                                && Math.abs(parseDouble(pair[0]) - target) < 0.5d
                                && Math.abs(parseDouble(pair[1]) - target) < 0.5d;
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (destroyed) return;
                            handler.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (destroyed) return;
                                    int actualHz = getCurrentDisplayRefreshRate();
                                    if (actualHz == 60 || actualHz == 90 || actualHz == 120) {
                                        currentRefreshHz = actualHz;
                                    } else {
                                        actualHz = currentRefreshHz;
                                    }
                                    updateControlsUi();
                                    final String status;
                                    if (xiaomiPolicy && settingsVerified) {
                                        currentRefreshHz = target;
                                        status = "Kebijakan refresh HyperOS berhasil diatur ke " + target
                                                + " Hz. Mode fisik Display masih melaporkan " + actualHz
                                                + " Hz; indikator ini tidak selalu sama dengan render rate VRR.";
                                    } else if (actualHz == target) {
                                        status = "Layar berhasil berpindah ke " + target + " Hz.";
                                    } else if (isBatterySaverEnabled()) {
                                        status = "Target " + target + " Hz tersimpan, tetapi Battery Saver membatasi layar ke "
                                                + actualHz + " Hz. Matikan Penghemat Baterai lalu coba lagi.";
                                    } else if (settingsVerified) {
                                        status = "Target " + target + " Hz tersimpan, tetapi mode panel aktual masih "
                                                + actualHz + " Hz. ROM/thermal policy dapat membatasi perpindahan.";
                                    } else {
                                        status = "Gagal menerapkan " + target + " Hz. Mode panel aktual "
                                                + actualHz + " Hz; periksa izin root dan kebijakan ROM.";
                                    }
                                    android.widget.Toast.makeText(SceneOverlayService.this, status,
                                            android.widget.Toast.LENGTH_LONG).show();
                                }
                            }, 1400L);
                        }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private void applyTouchSampling500(final boolean enable) {
        if (!touchBusy.compareAndSet(false, true)) {
            uiToast("Touch Write sedang diproses. Tunggu hasil verifikasi.");
            return;
        }
        final boolean target = enable;
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    try {
                        if (destroyed || shell == null) return;
                        String node = cachedTouchNode;
                        if (node == null || node.isEmpty() || !node.startsWith("/sys/")) {
                            node = discoverTouchNode();
                        }
                        if (node == null || node.isEmpty() || node.startsWith("__ERR__")) {
                            postTouchState(false, "touch:NO-NODE", null, null);
                            return;
                        }
                        final String safeNode = node.replace("'", "");
                        String old = shell.exec("cat '" + safeNode + "' 2>/dev/null", 1200L);
                        if (old == null || old.startsWith("__ERR__") || old.trim().isEmpty()) {
                            cachedTouchNode = "";
                            postTouchState(false, "touch:READ-FAIL", null, null);
                            return;
                        }
                        final String oldValue = old.trim();
                        String originalValue = savedTouchOrigVal.isEmpty()
                                ? ((isTouchBoostEnabled(oldValue)) ? "0" : oldValue)
                                : savedTouchOrigVal;
                        String desired = target ? "1" : originalValue;
                        String cmd = "printf '%s\\n' '" + desired + "' > '" + safeNode + "' 2>/dev/null; RC=$?; "
                                + "RB=$(cat '" + safeNode + "' 2>/dev/null | head -n 1 | tr -d '\\r\\n'); "
                                + "printf 'BH_TR=%d|%s|%s\\n' \"$RC\" \"$RB\" '" + originalValue + "'";
                        String output = shell.exec(cmd, 2500L);
                        String line = extractAfterPrefix(output, "BH_TR=");
                        String[] fields = line.split("\\|", -1);
                        String readBack = fields.length >= 2 ? fields[1].trim() : "";
                        boolean writeOk = fields.length >= 3 && "0".equals(fields[0].trim());
                        boolean semanticOk = target
                                ? isTouchBoostEnabled(readBack)
                                : (readBack.equals(originalValue) || isTouchBoostOff(readBack));
                        boolean ok = writeOk && semanticOk;
                        boolean enabledNow = ok ? isTouchBoostEnabled(readBack) : touch500Enabled;
                        String status;
                        if (!writeOk) status = "touch:WRITE-FAIL";
                        else if (!semanticOk) status = "touch:VERIFY-FAIL";
                        else if (enabledNow) {
                            int rate = parseTouchRateHz(readBack);
                            status = "touch:" + (rate >= 480 ? rate + "Hz" : "BOOST ON");
                        } else status = "touch:OFF";
                        if (ok) touchModifiedByApp = target;
                        postTouchState(enabledNow, status, safeNode, originalValue);
                    } catch (Exception e) {
                        postTouchState(touch500Enabled, "touch:WRITE-FAIL", null, null);
                    } finally {
                        touchBusy.set(false);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            touchBusy.set(false);
            postTouchState(touch500Enabled, "touch:WRITE-FAIL", null, null);
        }
    }

    /** Resolve the Poco/Goodix node first, then check common vendor input paths. */
    private String discoverTouchNode() {
        if (shell == null) return "";
        String command = "BH_TOUCH_NODE=''; for n in "
                + "/sys/devices/platform/goodix_ts.0/switch_report_rate "
                + "/sys/devices/platform/*/switch_report_rate "
                + "/sys/bus/platform/devices/*/switch_report_rate "
                + "/sys/class/input/input*/device/switch_report_rate "
                + "/sys/devices/virtual/input/*/switch_report_rate; do "
                + "[ -f \"$n\" ] && [ -r \"$n\" ] && { BH_TOUCH_NODE=\"$n\"; break; }; "
                + "done; if [ -z \"$BH_TOUCH_NODE\" ]; then "
                + "BH_TOUCH_NODE=$(find /sys/devices/platform /sys/bus/platform/devices /sys/class/input "
                + "-type f -name switch_report_rate 2>/dev/null | head -n 1); fi; "
                + "printf '%s\\n' \"$BH_TOUCH_NODE\"";
        String out = shell.exec(command, 5000L);
        String node = out == null ? "" : out.trim();
        if (node.isEmpty() || node.startsWith("__ERR__") || !node.startsWith("/sys/")) return "";
        return node.replace("'", "");
    }

    private static int parseTouchRateHz(String val) {
        if (val == null) return -1;
        String raw = val.trim();
        if (raw.isEmpty()) return -1;
        java.util.regex.Matcher hz = java.util.regex.Pattern
                .compile("(?i)([0-9]{2,4})\\s*hz").matcher(raw);
        if (hz.find()) {
            try { return Integer.parseInt(hz.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        java.util.regex.Matcher numeric = java.util.regex.Pattern
                .compile("^([0-9]{2,4})$").matcher(raw);
        if (numeric.matches()) {
            try { return Integer.parseInt(numeric.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    private static boolean isTouchBoostEnabled(String raw) {
        if (raw == null) return false;
        String value = raw.trim().toLowerCase(Locale.US);
        return "1".equals(value) || "true".equals(value) || "on".equals(value)
                || parseTouchRateHz(value) >= 480;
    }

    private static boolean isTouchBoostOff(String raw) {
        if (raw == null) return false;
        String value = raw.trim().toLowerCase(Locale.US);
        return "0".equals(value) || "false".equals(value) || "off".equals(value)
                || (parseTouchRateHz(value) >= 0 && parseTouchRateHz(value) < 480);
    }

    private void postTouchState(final boolean enabled, final String status,
                                final String node, final String original) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (destroyed) return;
                if (node != null && original != null) {
                    cachedTouchNode = node;
                    savedTouchOrigVal = original;
                }
                touch500Enabled = enabled;
                lastTouchStatus = status;
                updateControlsUi();
                notifyTouchState(enabled, status);
                if (!overlayAttached) {
                    if (enabled) {
                        startForeground(4043, buildNotification("Touch boost aktif"));
                    } else {
                        stopForeground(true);
                        stopSelf();
                    }
                }
                if (status.contains("FAIL") || status.contains("NO-NODE"))
                    android.widget.Toast.makeText(SceneOverlayService.this,
                            "Touch Write tidak berhasil: " + status,
                            android.widget.Toast.LENGTH_LONG).show();
                else
                    android.widget.Toast.makeText(SceneOverlayService.this,
                            "Touch Write terverifikasi: " + status,
                            android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void notifyTouchState(boolean enabled, String status) {
        try {
            Intent i = new Intent(ACTION_TOUCH_STATE);
            i.setPackage(getPackageName());
            i.putExtra(EXTRA_TOUCH_ENABLED, enabled);
            i.putExtra(EXTRA_TOUCH_STATUS, status == null ? "touch:UNKNOWN" : status);
            sendBroadcast(i);
        } catch (Exception ignored) {}
    }

    private static double parseDouble(String value) {
        try { return Double.parseDouble(value == null ? "" : value.trim()); }
        catch (Exception ignored) { return -1.0d; }
    }

    private static String cleanPath(String s) {
        return s == null ? "" : s.replace("'", "");
    }

    private static String extractAfterPrefix(String out, String prefix) {
        if (out == null) return "";
        for (String line : out.split("\\r?\n")) {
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
        for (String line : raw.split("\\r?\n")) {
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
        for (String line : raw.split("\\r?\n")) {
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

    private double parseCpuFreqMhz(String raw) {
        String value = parseSectionFirstLine(raw, "---CPUFREQ---");
        long khz = pLong(value);
        if (khz <= 0L) return 0.0;
        return khz >= 100000L ? khz / 1000.0 : (double) khz;
    }

    private GpuInfo parseGpu(String raw) {
        double busy = 0.0, freqMhz = 0.0;
        boolean inGpu = false;
        for (String line : raw.split("\\r?\n")) {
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
        for (String line : raw.split("\\r?\n")) {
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

    private void setHudStyle(int s) {
        hudStyle = (s < 0 || s > 3) ? 0 : s;
        if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("hud_style", hudStyle).apply();

        if (hudStyle == 0) {
            if (styleOverlay != null) styleOverlay.hide();
            if (hudMode == MODE_BUBBLE) {
                if (hudView != null) hudView.setVisibility(View.GONE);
                showBubble();
            } else {
                removeBubbleSafe();
                if (hudView != null) hudView.setVisibility(View.VISIBLE);
                applyHudModeVisibility();
            }
            return;
        }

        removeBubbleSafe();
        if (hudView != null) hudView.setVisibility(View.GONE);
        if (styleOverlay == null) styleOverlay = new SceneStyleOverlay(this, wm, styleHost);
        try {
            styleOverlay.show(hudStyle);
            if (!styleOverlay.isShowing()) {
                String reason = styleOverlay.getLastShowError();
                throw new IllegalStateException(reason.isEmpty() ? "WindowManager menolak overlay" : reason);
            }
        } catch (Exception e) {
            android.util.Log.e("SceneOverlayService", "Tidak dapat mengaktifkan HUD style " + hudStyle, e);
            if (styleOverlay != null) styleOverlay.hide();
            hudStyle = 0;
            if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("hud_style", 0).apply();
            if (hudMode == MODE_BUBBLE) {
                if (hudView != null) hudView.setVisibility(View.GONE);
                showBubble();
            } else {
                removeBubbleSafe();
                if (hudView != null) hudView.setVisibility(View.VISIBLE);
                applyHudModeVisibility();
            }
            uiToast("HUD style gagal dipasang. HUD utama dipulihkan: " + e.getMessage());
        }
    }

    private void pushStyleSample(HudSample s) {
        if (styleOverlay != null && hudStyle != 0)
            styleOverlay.update(s.fpsNum, s.hz, s.cpuPct, s.gpuPct, s.powerWMag, s.tempC, s.socPct,
                    cpuHist, gpuHist, wattHist, histCount);
    }

    private void ensureStyleButton() {
        // The selector is kept beside MINI in the header, as in the original #27 HUD.
        if (btnStyleRef == null && hudView != null) {
            btnStyleRef = hudView.findViewById(R.id.btn_hud_style);
            if (btnStyleRef != null) {
                btnStyleRef.setText("STYLE");
                btnStyleRef.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { setHudStyle(1); }
                });
                applyMaterialButton(btnStyleRef);
            }
        }
    }

    private void removeOverlaySafe() {
        if (hudView != null && wm != null) {
            try { wm.removeView(hudView); } catch (Exception ignored) {}
        }
        hudView = null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        if (styleOverlay != null) styleOverlay.hide();
        removeBubbleSafe();
        if (isRecordingSession) {
            try { stopAndSaveSessionRecord(); } catch (Exception ignored) {}
        }
        handler.removeCallbacks(pollRunnable);
        final boolean restoreTouch = touch500Enabled && touchModifiedByApp && !cachedTouchNode.isEmpty() && shell != null;
        final String nodeCopy = cachedTouchNode;
        final String valCopy = savedTouchOrigVal;
        final RootShell shellRef = shell;
        final boolean stopFrameStats = sfTimestatsEnabled;
        sfTimestatsEnabled = false;
        final boolean heldCopy = limitHeld;
        final String limNode = limitNode, limAllow = limitAllow;
        chargeLimit = 0;
        // Keep the shared root-shell reference alive until in-flight telemetry/REC
        // work has drained from the single-thread worker.
        hudExecutor.shutdown();
        overlayAttached = false;
        saveHudLayout();
        removeOverlaySafe();
        notifyHudState(false);
        if (shellRef != null) {
            Thread cleanup = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        try {
                            if (!hudExecutor.awaitTermination(10L, java.util.concurrent.TimeUnit.SECONDS)) {
                                hudExecutor.shutdownNow();
                            }
                        } catch (InterruptedException interrupted) {
                            hudExecutor.shutdownNow();
                            Thread.currentThread().interrupt();
                        }
                        restorePendingRefreshSettings(shellRef);
                        if (stopFrameStats) shellRef.exec("dumpsys SurfaceFlinger --timestats -disable 2>/dev/null", 2500L);
                        if (restoreTouch) {
                            String rv = valCopy.isEmpty() ? "0" : cleanPath(valCopy);
                            shellRef.exec("echo '" + rv + "' > '" + cleanPath(nodeCopy) + "' 2>/dev/null", 1000L);
                        }
                        if (heldCopy && !limNode.isEmpty()) {
                            shellRef.exec("echo '" + cleanPath(limAllow) + "' > '" + cleanPath(limNode) + "' 2>/dev/null", 1000L);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        if (shell == shellRef) shell = null;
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

    private void startFrameStatsCapture() {
        if (destroyed || shell == null) return;
        String out = shell.exec("dumpsys SurfaceFlinger --timestats -clear -enable 2>/dev/null", 3500L);
        sfTimestatsEnabled = out != null && !out.startsWith("__ERR__");
        lastFpsDumpMs = 0L;
        lastFpsHistogramMs = 0L;
        lastFpsPackage = "";
        hasPreviousFpsHistogram = false;
        frameStatsWindow.clear();
        lastSurfaceFlingerFpsMs = 0L;
        surfaceFlingerFps = -1.0;
    }

    private FrameStats parseSurfaceFlingerFrameStats(String dump, String pkg, long nowMs) {
        if (dump == null || dump.startsWith("__ERR__") || pkg == null || pkg.isEmpty()) {
            return null;
        }

        String[] lines = dump.split("\\r?\\n");
        long[] bestBins = null;
        long bestFrames = -1L;
        String layerName = "";
        long[] bins = null;
        long frames = 0L;
        boolean inHistogram = false;

        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i].trim() : "layerName = __END__";
            if (line.startsWith("layerName")) {
                if (!layerName.isEmpty()
                        && layerName.toLowerCase(Locale.US).contains(pkg.toLowerCase(Locale.US))
                        && bins != null && frames > bestFrames) {
                    bestBins = bins;
                    bestFrames = frames;
                }
                int equals = line.indexOf('=');
                layerName = equals >= 0 ? line.substring(equals + 1).trim() : "";
                bins = new long[FRAME_INTERVAL_BUCKETS];
                frames = 0L;
                inHistogram = false;
                continue;
            }
            if (layerName.isEmpty()) continue;
            if (line.startsWith("presentToPresent histogram")) {
                inHistogram = true;
                continue;
            }
            if (line.startsWith("averageFPS") || line.startsWith("presentToPresent")) {
                if (!line.startsWith("presentToPresent histogram")) inHistogram = false;
            }
            if (line.startsWith("totalFrames")) {
                java.util.regex.Matcher fm = java.util.regex.Pattern
                        .compile("(\\d+)").matcher(line);
                if (fm.find()) {
                    try { frames = Long.parseLong(fm.group(1)); }
                    catch (Exception ignored) {}
                }
            }
            if (inHistogram) {
                java.util.regex.Matcher hm = java.util.regex.Pattern
                        .compile("(\\d+)\\s*ms\\s*=\\s*(\\d+)").matcher(line);
                while (hm.find()) {
                    try {
                        int ms = Integer.parseInt(hm.group(1));
                        long count = Long.parseLong(hm.group(2));
                        if (ms > 0 && ms < bins.length) bins[ms] = count;
                    } catch (Exception ignored) {}
                }
            }
        }

        if (bestBins == null || bestFrames <= 0L) {
            hasPreviousFpsHistogram = false;
            lastFpsPackage = pkg;
            frameStatsWindow.clear();
            surfaceFlingerFps = -1.0;
            lastSurfaceFlingerFpsMs = 0L;
            return null;
        }

        if (!pkg.equals(lastFpsPackage) || !hasPreviousFpsHistogram
                || nowMs <= lastFpsHistogramMs) {
            System.arraycopy(bestBins, 0, previousFpsHistogram, 0,
                    previousFpsHistogram.length);
            hasPreviousFpsHistogram = true;
            lastFpsPackage = pkg;
            lastFpsHistogramMs = nowMs;
            return null;
        }

        long[] deltaBins = new long[bestBins.length];
        long frameCount = 0L;
        double totalFrameTimeMs = 0.0;
        boolean resetDetected = false;
        for (int ms = 1; ms < bestBins.length; ms++) {
            long current = bestBins[ms];
            long previous = previousFpsHistogram[ms];
            if (current < previous) {
                resetDetected = true;
                break;
            }
            long delta = current - previous;
            if (delta > 0L) {
                deltaBins[ms] = delta;
                if (Long.MAX_VALUE - frameCount < delta) frameCount = Long.MAX_VALUE;
                else frameCount += delta;
                totalFrameTimeMs += (double) ms * delta;
            }
        }

        System.arraycopy(bestBins, 0, previousFpsHistogram, 0,
                previousFpsHistogram.length);
        lastFpsHistogramMs = nowMs;
        if (resetDetected) {
            frameStatsWindow.clear();
            surfaceFlingerFps = -1.0;
            lastSurfaceFlingerFpsMs = 0L;
            return null;
        }
        if (frameCount <= 0L || totalFrameTimeMs <= 0.0) return null;
        return new FrameStats(deltaBins, frameCount, totalFrameTimeMs);
    }

    private String parseMeasuredFpsSafe(String batch) {
        if (batch == null) return "--";
        boolean inFps = false;
        for (String line : batch.split("\\r?\n")) {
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
        for (String line : batch.split("\\r?\n")) {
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

    private int dpPx(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void syncModeButtonLabel() {
        if (btnModeRef == null) return;
        String label = hudMode == MODE_FULL ? "MINI"
                : hudMode == MODE_MINI ? "STRIP"
                : hudMode == MODE_STRIP ? "BULAT" : "FULL";
        btnModeRef.setText(label);
    }

    private void cycleHudMode() {
        hudMode = (hudMode + 1) % 4;
        if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("hud_mode", hudMode).apply();
        miniMode = hudMode == MODE_MINI || hudMode == MODE_STRIP;
        if (hudMode == MODE_MINI) resetHudSizeToDefault(false);
        if (hudMode == MODE_BUBBLE) {
            if (hudView != null) hudView.setVisibility(View.GONE);
            showBubble();
        } else {
            removeBubbleSafe();
            if (hudView != null) hudView.setVisibility(View.VISIBLE);
            if (tvHud != null) tvHud.setVisibility(View.VISIBLE);
            applyHudModeVisibility();
            if (hudView != null && params != null && wm != null) {
                clampHudPosition();
                try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
            }
        }
        syncModeButtonLabel();
        saveHudLayout();
        handler.removeCallbacks(pollRunnable);
        handler.post(pollRunnable);
    }

    private void ensureVisualWidgets() {
        if (hudView == null) return;
        if (graphContainer != null && tvHud != null && graphContainer.getParent() == tvHud.getParent()) return;
        android.view.ViewGroup host = null;
        int idx = -1;
        if (tvHud != null && tvHud.getParent() instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout p = (android.widget.LinearLayout) tvHud.getParent();
            if (p.getOrientation() == android.widget.LinearLayout.VERTICAL) { host = p; idx = p.indexOfChild(tvHud) + 1; }
        }
        if (host == null && hudView instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout r = (android.widget.LinearLayout) hudView;
            if (r.getOrientation() == android.widget.LinearLayout.VERTICAL) { host = r; idx = r.getChildCount(); }
        }
        if (host == null) return;
        graphContainer = new android.widget.LinearLayout(this);
        graphContainer.setOrientation(android.widget.LinearLayout.VERTICAL);
        graphContainer.setPadding(0, dpPx(4), 0, 0);
        tvGraphLegend = new android.widget.TextView(this);
        tvGraphLegend.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvGraphLegend.setTextColor(0xFFCBD5E1);
        tvGraphLegend.setPadding(dpPx(2), 0, dpPx(2), dpPx(2));
        miniGraphView = new MiniTrendView(this);
        miniGraphView.setSeries(cpuHist, gpuHist, wattHist, histCount);
        miniGraphView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { graphVisible = !graphVisible; updateGraphVisibility(); }
        });
        miniBarView = new MiniBarView(this);
        miniBarView.setVisibility(hudMode == MODE_STRIP ? View.GONE : View.VISIBLE);
        graphContainer.addView(miniBarView, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, dpPx(14)));
        graphContainer.addView(tvGraphLegend, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        graphContainer.addView(miniGraphView, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, dpPx(56)));
        updateGraphVisibility();
        host.addView(graphContainer, idx, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showBubble() {
        if (bubbleView != null || wm == null || params == null) return;
        int sz = dpPx(62);
        bubbleBg = new android.graphics.drawable.GradientDrawable();
        bubbleBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bubbleBg.setColor(0xE60F172A);
        bubbleBg.setStroke(dpPx(2), 0xFF4ADE80);
        bubbleView = new android.widget.FrameLayout(this);
        bubbleView.setBackground(bubbleBg);
        if (android.os.Build.VERSION.SDK_INT >= 21) bubbleView.setElevation(dpPx(6));
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setGravity(android.view.Gravity.CENTER);
        tvBubbleFps = new android.widget.TextView(this);
        tvBubbleFps.setText("--");
        tvBubbleFps.setTextColor(0xFFFFFFFF);
        tvBubbleFps.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f);
        tvBubbleFps.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tvBubbleFps.setGravity(android.view.Gravity.CENTER);
        tvBubbleFps.setIncludeFontPadding(false);
        tvBubbleSub = new android.widget.TextView(this);
        tvBubbleSub.setText("FPS");
        tvBubbleSub.setTextColor(0xFF94A3B8);
        tvBubbleSub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 8.5f);
        tvBubbleSub.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tvBubbleSub.setGravity(android.view.Gravity.CENTER);
        tvBubbleSub.setIncludeFontPadding(false);
        col.addView(tvBubbleFps);
        col.addView(tvBubbleSub);
        bubbleView.addView(col, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        bubbleParams = new WindowManager.LayoutParams(sz, sz, params.type, params.flags, params.format);
        bubbleParams.gravity = params.gravity;
        bubbleParams.x = hudLayoutPrefs != null ? hudLayoutPrefs.getInt("bubble_x", params.x) : params.x;
        bubbleParams.y = hudLayoutPrefs != null ? hudLayoutPrefs.getInt("bubble_y", params.y) : params.y;
        clampBubblePosition();
        bubbleView.setOnTouchListener(new View.OnTouchListener() {
            private int sx, sy; private float dx0, dy0; private boolean mv;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (bubbleView == null || wm == null || bubbleParams == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = bubbleParams.x; sy = bubbleParams.y;
                        dx0 = e.getRawX(); dy0 = e.getRawY(); mv = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        if (hudLocked) return true;
                        int dx = Math.round(e.getRawX() - dx0);
                        int dy = Math.round(e.getRawY() - dy0);
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) mv = true;
                        bubbleParams.x = Math.max(0, sx + dx);
                        bubbleParams.y = Math.max(0, sy + dy);
                        clampBubblePosition();
                        try { wm.updateViewLayout(bubbleView, bubbleParams); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!mv) { cycleHudMode(); return true; }
                        int sw = getResources().getDisplayMetrics().widthPixels;
                        int bw = bubbleView.getWidth() > 0 ? bubbleView.getWidth() : dpPx(62);
                        bubbleParams.x = (bubbleParams.x + bw / 2 < sw / 2) ? 12 : Math.max(12, sw - bw - 12);
                        if (params != null) { params.x = bubbleParams.x; params.y = bubbleParams.y; }
                        if (hudLayoutPrefs != null) hudLayoutPrefs.edit()
                                .putInt("bubble_x", bubbleParams.x).putInt("bubble_y", bubbleParams.y).apply();
                        try { wm.updateViewLayout(bubbleView, bubbleParams); } catch (Exception ignored) {}
                        return true;
                    default: return false;
                }
            }
        });
        try {
            if (wm == null) throw new IllegalStateException("WindowManager unavailable");
            wm.addView(bubbleView, bubbleParams);
        } catch (Exception bubbleError) {
            removeBubbleSafe();
            hudMode = MODE_FULL;
            if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putInt("hud_mode", MODE_FULL).apply();
            if (hudView != null) hudView.setVisibility(View.VISIBLE);
            applyHudModeVisibility();
            syncModeButtonLabel();
            uiToast("Bubble HUD tidak didukung saat ini. Kembali ke FULL.");
        }
    }

    private void clampBubblePosition() {
        if (bubbleParams == null || bubbleView == null) return;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int width = bubbleView.getWidth() > 0 ? bubbleView.getWidth() : dpPx(62);
        int height = bubbleView.getHeight() > 0 ? bubbleView.getHeight() : dpPx(62);
        bubbleParams.x = Math.max(0, Math.min(Math.max(0, sw - width), bubbleParams.x));
        bubbleParams.y = Math.max(0, Math.min(Math.max(0, sh - height), bubbleParams.y));
    }

    private void updateBubbleUi(HudSample s) {
        if (bubbleView == null || tvBubbleFps == null || tvBubbleSub == null) return;
        tvBubbleFps.setText(s.fpsNum >= 0.0 ? String.format(Locale.US, "%.0f", s.fpsNum) : "--");
        tvBubbleSub.setText("FPS " + s.hz);
        int ring = s.fpsNum >= 55.0 ? 0xFF4ADE80 : (s.fpsNum >= 30.0 ? 0xFFFBBF24 : (s.fpsNum >= 0.0 ? 0xFFF87171 : 0xFF64748B));
        if (bubbleBg != null) bubbleBg.setStroke(dpPx(2), ring);
        tvBubbleFps.setTextColor(s.fpsNum >= 0.0 ? ring : 0xFFE2E8F0);
    }

    private void removeBubbleSafe() {
        if (bubbleView != null && wm != null) {
            try { wm.removeView(bubbleView); } catch (Exception ignored) {}
        }
        bubbleView = null;
        tvBubbleFps = null;
        tvBubbleSub = null;
        bubbleBg = null;
        bubbleParams = null;
    }

    private void recordHist(double cpu, double gpu, double watt) {
        float c = (float) Math.max(0.0, Math.min(100.0, cpu));
        float g = (float) Math.max(0.0, Math.min(100.0, gpu));
        float w = (float) Math.max(0.0, watt);
        if (histCount < HIST_MAX) {
            cpuHist[histCount] = c; gpuHist[histCount] = g; wattHist[histCount] = w; histCount++;
        } else {
            System.arraycopy(cpuHist, 1, cpuHist, 0, HIST_MAX - 1);
            System.arraycopy(gpuHist, 1, gpuHist, 0, HIST_MAX - 1);
            System.arraycopy(wattHist, 1, wattHist, 0, HIST_MAX - 1);
            cpuHist[HIST_MAX - 1] = c; gpuHist[HIST_MAX - 1] = g; wattHist[HIST_MAX - 1] = w;
        }
        if (miniGraphView != null) miniGraphView.setSeries(cpuHist, gpuHist, wattHist, histCount);
    }

    private CharSequence buildLegendText(HudSample s) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        appendColored(sb, "⚡CPU ", 0xFF38BDF8, true);
        appendColored(sb, String.format(Locale.US, "%.0f%% %s  ", s.cpuPct, fmtDelta(s.dCpu, "%")), deltaColor(s.dCpu, 0.5), false);
        appendColored(sb, "🎨GPU ", 0xFFC084FC, true);
        appendColored(sb, String.format(Locale.US, "%.0f%% %s  ", s.gpuPct, fmtDelta(s.dGpu, "%")), deltaColor(s.dGpu, 0.5), false);
        appendColored(sb, "🔋", 0xFFFB923C, true);
        appendColored(sb, String.format(Locale.US, "%.2fW %s", s.powerWMag, fmtDeltaW(s.dW)), deltaColor(s.dW, 0.05), false);
        return sb;
    }

    private static void appendColored(android.text.SpannableStringBuilder sb, String txt, int col, boolean bold) {
        int st = sb.length(); sb.append(txt); int en = sb.length();
        sb.setSpan(new android.text.style.ForegroundColorSpan(col), st, en, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, en, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static String fmtDelta(double d, String u) {
        if (Math.abs(d) < 0.05) return "•0.0" + u;
        return String.format(Locale.US, "%s%+.1f%s", d > 0 ? "▲" : "▼", d, u);
    }

    private static String fmtDeltaW(double d) {
        if (Math.abs(d) < 0.01) return "•0.00W";
        return String.format(Locale.US, "%s%+.2fW", d > 0 ? "▲" : "▼", d);
    }

    private static int deltaColor(double d, double eps) {
        return d > eps ? 0xFFFB7185 : (d < -eps ? 0xFF4ADE80 : 0xFFCBD5E1);
    }

    private static String parseSectionFirstLine(String batch, String marker) {
        if (batch == null) return "";
        boolean hit = false;
        for (String line : batch.split("\\r?\n")) {
            String t = line.trim();
            if (marker.equals(t)) { hit = true; continue; }
            if (hit && t.startsWith("---")) break;
            if (hit && !t.isEmpty()) return t;
        }
        return "";
    }

    private static final class HudSample {
        final CharSequence hudText;
        final String fpsStr;
        final double fpsNum;
        final int hz;
        final double cpuPct, gpuPct, cpuFreqMhz, gpuFreqMhz, ramPct, voltageV, currentMa, powerWMag, dCpu, dGpu, dW, tempC;
        final int socPct;
        HudSample(CharSequence hudText, String fpsStr, double fpsNum, int hz,
                  double cpuPct, double gpuPct, double cpuFreqMhz, double gpuFreqMhz, double ramPct,
                  double voltageV, double currentMa, double powerWMag, double dCpu, double dGpu, double dW, double tempC, int socPct) {
            this.hudText = hudText; this.fpsStr = fpsStr; this.fpsNum = fpsNum; this.hz = hz;
            this.cpuPct = cpuPct; this.gpuPct = gpuPct; this.cpuFreqMhz = cpuFreqMhz; this.gpuFreqMhz = gpuFreqMhz;
            this.ramPct = ramPct; this.voltageV = voltageV; this.currentMa = currentMa; this.powerWMag = powerWMag;
            this.dCpu = dCpu; this.dGpu = dGpu; this.dW = dW; this.tempC = tempC; this.socPct = socPct;
        }
    }

    private static final class MiniTrendView extends android.view.View {
        private final float dp;
        private final android.graphics.Paint bgP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint bdP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint grP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint lnP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint flP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint dtP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint txP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint wxP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rc = new android.graphics.RectF();
        private final android.graphics.Path lp = new android.graphics.Path();
        private final android.graphics.Path fp = new android.graphics.Path();
        private float[] cpu, gpu, watt;
        private int count = 0;

        MiniTrendView(android.content.Context ctx) {
            super(ctx);
            dp = ctx.getResources().getDisplayMetrics().density;
            bgP.setColor(0xB3020617);
            bdP.setStyle(android.graphics.Paint.Style.STROKE); bdP.setStrokeWidth(dp); bdP.setColor(0xFF334155);
            grP.setStyle(android.graphics.Paint.Style.STROKE); grP.setStrokeWidth(dp * 0.7f); grP.setColor(0xFF1E293B);
            lnP.setStyle(android.graphics.Paint.Style.STROKE); lnP.setStrokeWidth(dp * 1.6f); lnP.setStrokeJoin(android.graphics.Paint.Join.ROUND); lnP.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            flP.setStyle(android.graphics.Paint.Style.FILL);
            dtP.setStyle(android.graphics.Paint.Style.FILL);
            txP.setColor(0x9994A3B8); txP.setTextSize(dp * 7.5f);
            wxP.setColor(0xCCFB923C); wxP.setTextSize(dp * 7.5f); wxP.setTextAlign(android.graphics.Paint.Align.RIGHT);
        }

        void setSeries(float[] c, float[] g, float[] w, int n) {
            cpu = c; gpu = g; watt = w; count = n; invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w < 8f || h < 8f) return;
            float l = dp, t = dp, r = w - dp, b = h - dp, cw = r - l, ch = b - t;
            rc.set(l, t, r, b);
            cv.drawRoundRect(rc, dp * 6f, dp * 6f, bgP);
            cv.drawRoundRect(rc, dp * 6f, dp * 6f, bdP);
            for (int i = 1; i <= 3; i++) {
                float gy = t + ch * (i / 4f);
                cv.drawLine(l, gy, r, gy, grP);
            }
            float maxW = 8f;
            if (watt != null) {
                for (int i = 0; i < count; i++) if (watt[i] * 1.15f > maxW) maxW = watt[i] * 1.15f;
            }
            if (count >= 2 && cpu != null && gpu != null && watt != null) {
                drawLine(cv, cpu, 100f, l, t, cw, ch, b, 0xFF38BDF8, 0x2638BDF8);
                drawLine(cv, gpu, 100f, l, t, cw, ch, b, 0xFFC084FC, 0x26C084FC);
                drawLine(cv, watt, maxW, l, t, cw, ch, b, 0xFFFB923C, 0x26FB923C);
            }
            cv.drawText("100%", l + dp * 3f, t + dp * 9f, txP);
            cv.drawText(String.format(Locale.US, "%.0fW", maxW), r - dp * 3f, t + dp * 9f, wxP);
        }

        private void drawLine(android.graphics.Canvas cv, float[] d, float mx,
                              float l, float t, float cw, float ch, float b, int sc, int fc) {
            float step = cw / Math.max(1, count - 1), lx = l, ly = b;
            lp.reset(); fp.reset();
            for (int i = 0; i < count; i++) {
                float x = l + i * step;
                float n = Math.max(0f, Math.min(1f, d[i] / Math.max(1f, mx)));
                float y = b - n * (ch - dp * 4f) - dp * 2f;
                if (i == 0) { lp.moveTo(x, y); fp.moveTo(x, b); fp.lineTo(x, y); }
                else { lp.lineTo(x, y); fp.lineTo(x, y); }
                lx = x; ly = y;
            }
            fp.lineTo(lx, b); fp.close();
            flP.setColor(fc); cv.drawPath(fp, flP);
            lnP.setColor(sc); cv.drawPath(lp, lnP);
            dtP.setColor(sc); cv.drawCircle(lx, ly, dp * 2.3f, dtP);
        }
    }

    private void applyCardPolish() {
        if (hudView == null) return;
        int alpha = Math.round(hudAlpha * 255f);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xF52B3548, 0xF51E293B, 0xF5263449});
        int radius = cleanTheme ? dpPx(18) : (hudMode == MODE_STRIP ? dpPx(16) : dpPx(13));
        bg.setCornerRadius(radius);
        bg.setStroke(dpPx(1), materialOutline);
        bg.setAlpha(alpha);
        hudView.setBackground(bg);
        // Opacity affects surfaces, not labels and telemetry text.
        hudView.setAlpha(1.0f);
        if (tvTitle != null) {
            tvTitle.setTextColor(materialPrimary);
            tvTitle.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
            tvTitle.setShadowLayer(0, 0, 0, 0x00000000);
            android.graphics.drawable.GradientDrawable titleBg = new android.graphics.drawable.GradientDrawable();
            titleBg.setColor(materialContainer);
            titleBg.setCornerRadius(dpPx(8));
            titleBg.setStroke(dpPx(1), materialOutline);
            titleBg.setAlpha(alpha);
            tvTitle.setBackground(titleBg);
            tvTitle.setPadding(dpPx(9), dpPx(5), dpPx(9), dpPx(5));
        }
        if (tvHud != null) {
            android.graphics.drawable.GradientDrawable bodyBg = new android.graphics.drawable.GradientDrawable();
            bodyBg.setColor(materialContainer);
            bodyBg.setCornerRadius(dpPx(12));
            bodyBg.setStroke(dpPx(1), materialOutline);
            bodyBg.setAlpha(alpha);
            tvHud.setBackground(bodyBg);
            tvHud.setPadding(dpPx(10), dpPx(8), dpPx(10), dpPx(8));
            tvHud.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
            tvHud.setTextColor(materialOnSurface);
            tvHud.setShadowLayer(0, 0, 0, 0x00000000);
            tvHud.setLineSpacing(dpPx(3), 1.04f);
        }
        applyMaterialControls();
        hudView.setScaleX(hudScale);
        hudView.setScaleY(hudScale);
        if (txtHudAlphaValue != null) txtHudAlphaValue.setText((hudAlphaStep * 10) + "%");
        if (btnAlphaRef != null && (rowHudAlphaSettings == null || rowHudAlphaSettings.getVisibility() != View.VISIBLE))
            btnAlphaRef.setText((hudAlphaStep * 10) + "%");
        if (android.os.Build.VERSION.SDK_INT >= 21) hudView.setElevation(dpPx(8));
    }

    private void applyMaterialButton(TextView tv) {
        if (tv == null) return;
        int id = tv.getId();
        int bg = materialContainer;
        int fg = materialOnSurface;
        int stroke = materialOutline;

        // Aksen semantik: warna latar dan teks selalu berpasangan dengan kontras tinggi.
        if (id == R.id.btn_hud_close || id == R.id.btn_hud_shutdown) {
            bg = 0xFF4A2028; fg = 0xFFFFB4AB; stroke = 0xFFB85C68;
        } else if (id == R.id.btn_hud_reboot || id == R.id.btn_hud_500hz
                || id == R.id.btn_hud_dnd) {
            bg = 0xFF493516; fg = 0xFFFFD580; stroke = 0xFFB88735;
        } else if (id == R.id.btn_hud_silent || id == R.id.btn_hud_graph
                || id == R.id.btn_hud_lock || id == R.id.hud_resize_left
                || id == R.id.hud_resize_right || id == R.id.hud_resize_top
                || id == R.id.hud_resize_bottom || id == R.id.btn_hud_60
                || id == R.id.btn_hud_90 || id == R.id.btn_hud_120) {
            bg = 0xFF153A55; fg = 0xFFB8E6FF; stroke = 0xFF39769A;
        } else if (id == R.id.btn_hud_theme || id == R.id.btn_hud_mini
                || id == R.id.btn_hud_style || tv == btnStyleRef) {
            bg = 0xFF382B52; fg = 0xFFE0C7FF; stroke = 0xFF8062B5;
        } else if (id == R.id.btn_hud_reset_size) {
            bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666;
        } else if (id == R.id.btn_hud_resize || id == R.id.btn_hud_alpha) {
            bg = 0xFF303B4D; fg = 0xFFE2E8F0; stroke = 0xFF718096;
        }

        // Recording and telemetry controls use stateful semantic surfaces.
        if (tv == btnRecRef) {
            if (isRecordingSession) {
                bg = 0xFF4A2028; fg = 0xFFFFB4AB; stroke = 0xFFB85C68;
            } else {
                bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666;
            }
        } else if (tv == btnGraphRef && graphVisible) {
            bg = 0xFF153A55; fg = 0xFFB8E6FF; stroke = 0xFF39769A;
        }

        // Dynamic controls show their actual state, not just their function.
        if (tv == btnLimitRef && chargeLimit > 0) {
            bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666;
        } else if (tv == btnLimitRef) {
            bg = 0xFF303B4D; fg = 0xFFE2E8F0; stroke = 0xFF718096;
        } else if (tv == btnStatsRef) {
            bg = 0xFF493516; fg = 0xFFFFD580; stroke = 0xFFB88735;
        } else if (tv == btn500) {
            if (touch500Enabled) { bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666; }
            else { bg = 0xFF303B4D; fg = 0xFFE2E8F0; stroke = 0xFF718096; }
        } else if (tv == btnSilentRef && silentEnabled) {
            bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666;
        } else if (tv == btnDndRef && dndEnabled) {
            bg = 0xFF493516; fg = 0xFFFFD580; stroke = 0xFFB88735;
        } else if (tv == btn60 || tv == btn90 || tv == btn120) {
            boolean active = (tv == btn60 && currentRefreshHz == 60)
                    || (tv == btn90 && currentRefreshHz == 90)
                    || (tv == btn120 && currentRefreshHz == 120);
            if (active) { bg = 0xFF174532; fg = 0xFF9AF0B8; stroke = 0xFF3D9666; }
        }

        android.graphics.drawable.GradientDrawable button = new android.graphics.drawable.GradientDrawable();
        button.setColor(bg);
        button.setCornerRadius(dpPx(7));
        button.setStroke(dpPx(1), stroke);
        button.setAlpha(Math.round(hudAlpha * 255f));
        tv.setBackground(button);
        tv.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        tv.setTextColor(fg);
        tv.setShadowLayer(0, 0, 0, 0x00000000);
    }

    private void applyMaterialControls() {
        if (hudView == null) return;
        int[] ids = { R.id.btn_hud_60, R.id.btn_hud_90, R.id.btn_hud_120, R.id.btn_hud_500hz,
                R.id.btn_hud_mini, R.id.btn_hud_theme, R.id.btn_hud_close, R.id.btn_hud_graph,
                R.id.btn_hud_rec, R.id.btn_hud_style, R.id.btn_hud_resize, R.id.btn_hud_reset_size,
                R.id.btn_hud_alpha, R.id.btn_hud_lock, R.id.btn_hud_reboot, R.id.btn_hud_shutdown,
                R.id.btn_hud_silent,
                R.id.btn_hud_dnd, R.id.hud_resize_left, R.id.hud_resize_right,
                R.id.hud_resize_top, R.id.hud_resize_bottom };
        for (int id : ids) {
            View v = hudView.findViewById(id);
            if (v instanceof TextView) applyMaterialButton((TextView) v);
        }
        if (btnLimitRef != null) applyMaterialButton(btnLimitRef);
        if (btnStatsRef != null) applyMaterialButton(btnStatsRef);
        if (btnStyleRef != null) applyMaterialButton(btnStyleRef);
        if (alphaSliderRef != null && Build.VERSION.SDK_INT >= 21) {
            alphaSliderRef.setProgressTintList(android.content.res.ColorStateList.valueOf(materialPrimary));
            alphaSliderRef.setThumbTintList(android.content.res.ColorStateList.valueOf(materialOnSurface));
        }
    }

    private static final class MiniBarView extends android.view.View {
        private final float dp;
        private final android.graphics.Paint trP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint flP = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rc = new android.graphics.RectF();
        private float cpu = 0f, gpu = 0f, ram = 0f;

        MiniBarView(android.content.Context ctx) {
            super(ctx);
            dp = ctx.getResources().getDisplayMetrics().density;
            trP.setColor(0xFF1E293B);
        }

        void setValues(double c, double g, double r) {
            cpu = (float) Math.max(0.0, Math.min(100.0, c));
            gpu = (float) Math.max(0.0, Math.min(100.0, g));
            ram = (float) Math.max(0.0, Math.min(100.0, r));
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w < 12f || h < 6f) return;
            float gap = dp * 4f;
            float bw = (w - gap * 2f) / 3f;
            float bh = Math.max(dp * 4f, h * 0.48f);
            float ty = (h - bh) / 2f;
            drawSeg(cv, 0f, ty, bw, bh, cpu, 0xFF38BDF8);
            drawSeg(cv, bw + gap, ty, bw, bh, gpu, 0xFFC084FC);
            drawSeg(cv, (bw + gap) * 2f, ty, bw, bh, ram, 0xFF67E8F9);
        }

        private void drawSeg(android.graphics.Canvas cv, float x, float y, float w, float h, float pct, int col) {
            float rad = h / 2f;
            rc.set(x, y, x + w, y + h);
            cv.drawRoundRect(rc, rad, rad, trP);
            float fw = w * (pct / 100f);
            if (fw > rad * 2f) {
                flP.setColor(col);
                rc.set(x, y, x + fw, y + h);
                cv.drawRoundRect(rc, rad, rad, flP);
            }
        }
    }

    private static final class RecPoint {
        final double sec, fps, cpu, gpu, watt, tempC, mahCum;
        final int hz; final String pkg;
        RecPoint(double sec, double fps, double cpu, double gpu, double watt, double tempC, double mahCum, int hz, String pkg) {
            this.sec = sec; this.fps = fps; this.cpu = cpu; this.gpu = gpu;
            this.watt = watt; this.tempC = tempC; this.mahCum = mahCum; this.hz = hz; this.pkg = pkg;
        }
    }

    private void updateRecordButtonUi() {
        if (btnRecRef == null) return;
        btnRecRef.setText(isRecordingSession ? "■ STOP" : "● REC");
        btnRecRef.setTextColor(isRecordingSession ? 0xFFFF7185 : 0xFF86EFAC);
        applyMaterialButton(btnRecRef);
    }

    private void toggleSessionRecord() {
        if (isRecordingSession) {
            stopAndSaveSessionRecord();
            updateRecordButtonUi();
            return;
        }
        isRecordingSession = true;
        recStartMs = System.currentTimeMillis();
        recLastSampleMs = recStartMs;
        recPrimaryPkg = shortPkg(lastPkg);
        recTotalMahUsed = 0; recTotalWhUsed = 0;
        recStartTempC = 0; recMaxTempC = 0;
        recSumCpu = 0; recSumGpu = 0; recSumWatt = 0;
        recMaxCpu = 0; recMaxGpu = 0; recMaxWatt = 0; recStartSoc = 0;
        synchronized (recPoints) { recPoints.clear(); }
        updateRecordButtonUi();
        android.widget.Toast.makeText(this, "REC dimulai: " + recPrimaryPkg, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void pushRecSample(HudSample s, double tempC, int socPct, String pkg) {
        if (!isRecordingSession) return;
        long now = System.currentTimeMillis();
        double dtSec = Math.max(0.05, (now - recLastSampleMs) / 1000.0);
        recLastSampleMs = now;
        double elapsedSec = (now - recStartMs) / 1000.0;
        if (recPoints.isEmpty()) {
            recStartTempC = tempC; recMaxTempC = tempC; recStartSoc = socPct;
            if (pkg != null && !pkg.isEmpty()) recPrimaryPkg = pkg;
        } else if (tempC > recMaxTempC) { recMaxTempC = tempC; }
        double whDelta = (s.powerWMag * dtSec) / 3600.0;
        recTotalWhUsed += whDelta;
        recTotalMahUsed += (whDelta / 3.85) * 1000.0;
        recSumCpu += s.cpuPct; recSumGpu += s.gpuPct; recSumWatt += s.powerWMag;
        if (s.cpuPct > recMaxCpu) recMaxCpu = s.cpuPct;
        if (s.gpuPct > recMaxGpu) recMaxGpu = s.gpuPct;
        if (s.powerWMag > recMaxWatt) recMaxWatt = s.powerWMag;
        synchronized (recPoints) {
            recPoints.add(new RecPoint(elapsedSec, s.fpsNum >= 0 ? s.fpsNum : -1.0,
                    s.cpuPct, s.gpuPct, s.powerWMag, tempC, recTotalMahUsed, s.hz, pkg));
        }
    }

    private void stopAndSaveSessionRecord() {
        isRecordingSession = false;
        updateRecordButtonUi();
        final java.util.List<RecPoint> snap;
        synchronized (recPoints) { snap = new java.util.ArrayList<>(recPoints); }
        if (snap.isEmpty()) {
            android.widget.Toast.makeText(this, "REC dibatalkan: kosong.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        final String pkgSafe = (recPrimaryPkg == null || recPrimaryPkg.isEmpty()) ? "app" : recPrimaryPkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        final RootShell sessionShell = shell;
        final long startMs = recStartMs, endMs = System.currentTimeMillis();
        final double totalMah = recTotalMahUsed, totalWh = recTotalWhUsed, tStart = recStartTempC, tMax = recMaxTempC;
        final double sCpu = recSumCpu, sGpu = recSumGpu, sWatt = recSumWatt, mCpu = recMaxCpu, mGpu = recMaxGpu, mWatt = recMaxWatt;
        hudExecutor.execute(new Runnable() {
            @Override public void run() {
                try {
                    String ts = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new java.util.Date(startMs));
                    java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US);
                    String base = "bh_" + ts + "_" + pkgSafe + "_rec";
                    int n = snap.size(), targetHz = snap.get(n - 1).hz > 0 ? snap.get(n - 1).hz : 60, stutters = 0;
                    double dur = Math.max(0.1, (endMs - startMs) / 1000.0), sumFps = 0, minFps = Double.POSITIVE_INFINITY, maxFps = 0;
                    double[] fa = new double[n];
                    int fpsN = 0;
                    for (int i = 0; i < n; i++) {
                        double f = snap.get(i).fps;
                        if (f < 0.0 || Double.isNaN(f) || Double.isInfinite(f)) continue;
                        fa[fpsN++] = f; sumFps += f;
                        if (f < minFps) minFps = f; if (f > maxFps) maxFps = f;
                        if (f > 0 && f < targetHz * 0.8) stutters++;
                    }
                    java.util.Arrays.sort(fa, 0, fpsN);
                    double avgFps = fpsN > 0 ? sumFps / fpsN : 0.0, lowSum = 0, var = 0;
                    int lc = fpsN > 0 ? Math.max(1, (int) Math.ceil(fpsN * 0.01)) : 0;
                    for (int i = 0; i < lc; i++) lowSum += fa[i];
                    for (int i = 0; i < fpsN; i++) var += (fa[i] - avgFps) * (fa[i] - avgFps);
                    double low1 = lc > 0 ? lowSum / lc : 0.0, std = fpsN > 0 ? Math.sqrt(var / fpsN) : 0.0;
                    if (fpsN == 0) { minFps = 0.0; maxFps = 0.0; }
                    double aCpu = sCpu / n, aGpu = sGpu / n, aW = sWatt / n;
                    StringBuilder h = new StringBuilder();
                    h.append("<!DOCTYPE html><html lang='id'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>")
                     .append("<title>REC ").append(pkgSafe).append("</title><style>")
                     .append("body{margin:0;padding:14px;background:#020617;color:#e2e8f0;font-family:system-ui,sans-serif}")
                     .append(".c{background:#0f172a;border:1px solid #334155;border-radius:12px;padding:14px;margin-bottom:12px}")
                     .append(".g{display:grid;grid-template-columns:repeat(auto-fit,minmax(125px,1fr));gap:8px}")
                     .append(".k{background:#020617;border:1px solid #1e293b;border-radius:8px;padding:8px}.l{font-size:10px;color:#94a3b8}.v{font-size:16px;font-weight:700}")
                     .append(".fps{color:#4ade80}.cpu{color:#38bdf8}.gpu{color:#c084fc}.bat{color:#fb923c}.tmp{color:#fb7185}")
                     .append("table{width:100%;border-collapse:collapse;font-size:11px}th,td{padding:5px;border-bottom:1px solid #1e293b;text-align:right}")
                     .append("svg{width:100%;height:auto;background:#020617;border-radius:8px;border:1px solid #1e293b}</style></head><body>");
                    h.append("<div class='c'><h2 style='margin:0;color:#38bdf8'>📱 ").append(pkgSafe).append("</h2>")
                     .append("<div class='l'>").append(df.format(new java.util.Date(startMs))).append(" | ").append(String.format(Locale.US, "%.1fs (%d sampel) | %dHz", dur, n, targetHz)).append("</div><br><div class='g'>")
                     .append(kpi("Avg FPS", fpsN > 0 ? String.format(Locale.US, "%.1f", avgFps) : "N/A", "fps"))
                     .append(kpi("1% Low", fpsN > 0 ? String.format(Locale.US, "%.1f", low1) : "N/A", "fps"))
                     .append(kpi("Min/Max", fpsN > 0 ? String.format(Locale.US, "%.0f/%.0f", minFps, maxFps) : "N/A", "fps"))
                     .append(kpi("StdDev σ", fpsN > 0 ? String.format(Locale.US, "±%.2f", std) : "N/A", "fps"))
                     .append(kpi("Stutter", stutters + "x", "tmp"))
                     .append(kpi("Δ mAh", String.format(Locale.US, "%.2f", totalMah), "bat"))
                     .append(kpi("mAh/min", String.format(Locale.US, "%.1f", (totalMah/dur)*60.0), "bat"))
                     .append(kpi("Avg/Pk W", String.format(Locale.US, "%.2f/%.2f", aW, mWatt), "bat"))
                     .append(kpi("FPS/Watt", fpsN > 0 && aW > 0.05 ? String.format(Locale.US, "%.2f", avgFps/aW) : "N/A", "fps"))
                     .append(kpi("CPU Avg/Pk", String.format(Locale.US, "%.0f/%.0f%%", aCpu, mCpu), "cpu"))
                     .append(kpi("GPU Avg/Pk", String.format(Locale.US, "%.0f/%.0f%%", aGpu, mGpu), "gpu"))
                     .append(kpi("Temp", String.format(Locale.US, "%.1f→%.1f°C", tStart, tMax), "tmp"))
                     .append("</div></div>");
                    h.append("<div class='c'><h3>🎮 Fluktuasi FPS</h3>").append(buildSvgFps(snap, 720, 200)).append("</div>");
                    h.append("<div class='c'><h3>⚡ CPU / GPU / Watt</h3>").append(buildSvgDual(snap, 720, 180)).append("</div>");
                    h.append("<div class='c' style='max-height:260px;overflow:auto'><table><tr><th>t</th><th>FPS</th><th>CPU%</th><th>GPU%</th><th>W</th><th>°C</th><th>ΔmAh</th></tr>");
                    for (RecPoint rp : snap) {
                        h.append(String.format(Locale.US, "<tr><td>%.1fs</td><td class='fps'>%.1f</td><td class='cpu'>%.0f</td><td class='gpu'>%.0f</td><td class='bat'>%.2f</td><td class='tmp'>%.1f</td><td>%.2f</td></tr>",
                                rp.sec, rp.fps, rp.cpu, rp.gpu, rp.watt, rp.tempC, rp.mahCum));
                    }
                    h.append("</table></div></body></html>");
                    StringBuilder csv = new StringBuilder("sec,app,fps,hz,cpu,gpu,watt,temp_c,mah\n");
                    for (RecPoint rp : snap) csv.append(String.format(Locale.US, "%.2f,%s,%.2f,%d,%.1f,%.1f,%.3f,%.1f,%.4f\n", rp.sec, rp.pkg, rp.fps, rp.hz, rp.cpu, rp.gpu, rp.watt, rp.tempC, rp.mahCum));
                    String dir = "/storage/emulated/0/pengetesan baterai";
                    StringBuilder txt = new StringBuilder();
                    txt.append("BATTERY MONITOR PRO - SESSION RECORD\nApp: ").append(pkgSafe).append("\nMulai: ").append(df.format(new java.util.Date(startMs))).append("\nDurasi: ").append(String.format(Locale.US, "%.1f detik", dur)).append("\nSampel: ").append(n).append("\nAvg FPS: ").append(String.format(Locale.US, "%.1f", avgFps)).append("\n1% Low: ").append(String.format(Locale.US, "%.1f", low1)).append("\nCPU avg/max: ").append(String.format(Locale.US, "%.1f/%.1f%%", aCpu, mCpu)).append("\nGPU avg/max: ").append(String.format(Locale.US, "%.1f/%.1f%%", aGpu, mGpu)).append("\nPower avg/max: ").append(String.format(Locale.US, "%.2f/%.2f W", aW, mWatt)).append("\nBattery used: ").append(String.format(Locale.US, "%.2f mAh (%.3f Wh)", totalMah, totalWh)).append("\nTemperature: ").append(String.format(Locale.US, "%.1f -> %.1f C", tStart, tMax)).append("\n\nsec\\tapp\\tfps\\thz\\tcpu\\tgpu\\twatt\\ttemp_c\\tmah\n");
                    for (RecPoint rp : snap) txt.append(String.format(Locale.US, "%.2f\\t%s\\t%.2f\\t%d\\t%.1f\\t%.1f\\t%.3f\\t%.1f\\t%.4f\n", rp.sec, rp.pkg, rp.fps, rp.hz, rp.cpu, rp.gpu, rp.watt, rp.tempC, rp.mahCum));
                    java.io.File th = new java.io.File(getCacheDir(), base + ".html"), tc = new java.io.File(getCacheDir(), base + ".csv"), tt = new java.io.File(getCacheDir(), base + ".txt");
                    writeUtf8File(th, h.toString()); writeUtf8File(tc, csv.toString()); writeUtf8File(tt, txt.toString());
                    String cmd = "mkdir -p '" + dir + "' && cp -f '" + th.getAbsolutePath() + "' '" + dir + "/" + base + ".html' && cp -f '" + tc.getAbsolutePath() + "' '" + dir + "/" + base + ".csv' && cp -f '" + tt.getAbsolutePath() + "' '" + dir + "/" + base + ".txt' && chmod 0664 '" + dir + "/" + base + ".html' '" + dir + "/" + base + ".csv' '" + dir + "/" + base + ".txt' && test -s '" + dir + "/" + base + ".html' && test -s '" + dir + "/" + base + ".csv' && test -s '" + dir + "/" + base + ".txt' && echo BH_SAVE_OK || echo BH_SAVE_FAIL";
                    String saveResult = sessionShell == null ? "BH_SAVE_FAIL" : sessionShell.exec(cmd, 10000L);
                    final String out = dir + "/" + base;
                    final boolean saved = saveResult != null && saveResult.contains("BH_SAVE_OK") && !saveResult.contains("__ERR__");
                    handler.post(new Runnable() { @Override public void run() { android.widget.Toast.makeText(SceneOverlayService.this, saved ? "Tersimpan HTML/TXT/CSV: " + out : "Gagal menyimpan laporan. Periksa akses root/storage.", android.widget.Toast.LENGTH_LONG).show(); } });
                } catch (Exception e) {
                    final String m = e.getMessage();
                    handler.post(new Runnable() { @Override public void run() { android.widget.Toast.makeText(SceneOverlayService.this, "REC err: " + m, android.widget.Toast.LENGTH_LONG).show(); } });
                }
            }
        });
    }
    private static void writeUtf8File(java.io.File f, String s) throws Exception { java.io.FileOutputStream o = new java.io.FileOutputStream(f); o.write(s.getBytes("UTF-8")); o.close(); }
    private static String kpi(String l, String v, String c) { return "<div class='k'><div class='l'>" + l + "</div><div class='v " + c + "'>" + v + "</div></div>"; }
    private static String buildSvgFps(java.util.List<RecPoint> pts, int W, int H) {
        int pL=38,pR=14,pT=14,pB=24,cw=W-pL-pR,ch=H-pT-pB; double mxS=Math.max(1.0, pts.get(pts.size()-1).sec), mxY=120.0;
        StringBuilder s=new StringBuilder("<svg viewBox='0 0 "+W+" "+H+"'>"), p=new StringBuilder(), a=new StringBuilder();
        for(int i=0;i<=4;i++){ int y=pT+ch-(int)Math.round((i/4.0)*ch); s.append("<line x1='"+pL+"' y1='"+y+"' x2='"+(pL+cw)+"' y2='"+y+"' stroke='#1e293b'/><text x='"+(pL-5)+"' y='"+(y+4)+"' fill='#94a3b8' font-size='10' text-anchor='end'>"+(int)(mxY*i/4)+"</text>"); }
        for(int i=0;i<pts.size();i++){ RecPoint r=pts.get(i); double x=pL+(r.sec/mxS)*cw, y=pT+ch-(Math.min(mxY,r.fps)/mxY)*ch; String pt=String.format(Locale.US,"%.1f,%.1f",x,y);
            if(i==0){p.append("M"+pt);a.append("M"+String.format(Locale.US,"%.1f,%d",x,pT+ch)+" L"+pt);}else{p.append(" L"+pt);a.append(" L"+pt);}
            if(i==pts.size()-1)a.append(" L"+String.format(Locale.US,"%.1f,%d",x,pT+ch)+" Z"); }
        return s.append("<path d='"+a+"' fill='#16a34a' fill-opacity='.2'/><path d='"+p+"' fill='none' stroke='#4ade80' stroke-width='2'/></svg>").toString();
    }
    private static String buildSvgDual(java.util.List<RecPoint> pts, int W, int H) {
        int pL=36,pR=36,pT=14,pB=22,cw=W-pL-pR,ch=H-pT-pB; double mxS=Math.max(1.0, pts.get(pts.size()-1).sec), mxW=8.0;
        for(RecPoint r:pts) if(r.watt*1.15>mxW) mxW=r.watt*1.15;
        StringBuilder s=new StringBuilder("<svg viewBox='0 0 "+W+" "+H+"'>"), pc=new StringBuilder(), pg=new StringBuilder(), pw=new StringBuilder();
        for(int i=0;i<=4;i++){ int y=pT+ch-(int)Math.round((i/4.0)*ch); s.append("<line x1='"+pL+"' y1='"+y+"' x2='"+(pL+cw)+"' y2='"+y+"' stroke='#1e293b'/><text x='"+(pL-4)+"' y='"+(y+4)+"' fill='#94a3b8' font-size='9' text-anchor='end'>"+(i*25)+"%</text><text x='"+(pL+cw+4)+"' y='"+(y+4)+"' fill='#fb923c' font-size='9'>"+String.format(Locale.US,"%.1fW",mxW*i/4)+"</text>"); }
        for(int i=0;i<pts.size();i++){ RecPoint r=pts.get(i); double x=pL+(r.sec/mxS)*cw; String c=(i==0)?"M":" L";
            pc.append(c+String.format(Locale.US,"%.1f,%.1f",x,pT+ch-(Math.min(100,r.cpu)/100.0)*ch));
            pg.append(c+String.format(Locale.US,"%.1f,%.1f",x,pT+ch-(Math.min(100,r.gpu)/100.0)*ch));
            pw.append(c+String.format(Locale.US,"%.1f,%.1f",x,pT+ch-(Math.min(mxW,r.watt)/mxW)*ch)); }
        return s.append("<path d='"+pc+"' fill='none' stroke='#38bdf8' stroke-width='1.7'/><path d='"+pg+"' fill='none' stroke='#c084fc' stroke-width='1.7'/><path d='"+pw+"' fill='none' stroke='#fb923c' stroke-width='1.9'/></svg>").toString();
    }

    private void syncTouchStateAsync() {
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    String node = cachedTouchNode;
                    if (node == null || node.isEmpty()) node = discoverTouchNode();
                    if (node == null || node.isEmpty() || node.startsWith("__ERR__")) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (destroyed) return;
                                cachedTouchNode = "";
                                touch500Enabled = false;
                                lastTouchStatus = "touch:NO-NODE";
                                updateControlsUi();
                                notifyTouchState(false, lastTouchStatus);
                            }
                        });
                        return;
                    }
                    final String foundNode = node.replace("'", "");
                    String value = shell.exec("cat '" + foundNode + "' 2>/dev/null", 1200L);
                    if (value == null || value.startsWith("__ERR__")) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (destroyed) return;
                                lastTouchStatus = "touch:READ-FAIL";
                                updateControlsUi();
                                notifyTouchState(touch500Enabled, lastTouchStatus);
                            }
                        });
                        return;
                    }
                    final String rawValue = value.trim();
                    final boolean enabled = isTouchBoostEnabled(rawValue);
                    final int hz = parseTouchRateHz(rawValue);
                    final String status = enabled
                            ? ("touch:" + (hz >= 480 ? hz + "Hz" : "BOOST ON"))
                            : (hz > 0 ? ("touch:" + hz + "Hz") : "touch:OFF");
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (destroyed) return;
                            cachedTouchNode = foundNode;
                            touch500Enabled = enabled;
                            lastTouchStatus = status;
                            updateControlsUi();
                            notifyTouchState(enabled, status);
                        }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }
}
