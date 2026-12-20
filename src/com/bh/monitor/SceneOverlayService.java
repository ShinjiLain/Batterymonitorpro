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
    private SceneStyleOverlay styleOverlay;
    private int hudStyle = 0;
    private TextView btnStyleRef;
    private final SceneStyleOverlay.Host styleHost = new SceneStyleOverlay.Host() {
        @Override public void onNext() { setHudStyle(hudStyle % 3 + 1); }
        @Override public void onClassic() { setHudStyle(0); }
    };
    private android.widget.TextView btnGraphRef, btnAlphaRef;
    private android.widget.SeekBar alphaSliderRef;
    private android.widget.TextView btnResizeRef, btnLockRef, btnRebootRef, btnShutdownRef;
    private TextView btnSilentRef, btnDndRef;
    private boolean silentEnabled = false, dndEnabled = false;
    private volatile int chargeLimit = 0;
    private volatile boolean limitHeld = false;
    private String limitNode = "", limitStop = "", limitAllow = "";
    private TextView btnLimitRef, btnStatsRef;
    private long statsConfirmAt = 0L;
    private boolean graphVisible = true;
    private float hudScale = 1.0f, hudAlpha = 0.90f;
    private long rebootConfirmAt = 0L, shutdownConfirmAt = 0L;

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
                                        applyCardPolish();
                                        recordHist(sample.cpuPct, sample.gpuPct, sample.powerWMag);
                                        pushRecSample(sample, sample.tempC, sample.socPct, lastPkg);
                                        if (tvHud != null) tvHud.setText(cleanTheme ? buildCleanHudText(sample) : sample.hudText);
                                        if (tvTitle != null) {
                                            tvTitle.setText(cleanTheme ? "CLEAN METER" : (
                                                hudMode == MODE_STRIP ? "FPS" :
                                                (hudMode == MODE_MINI ? "MINI" : "SCENE v1.5")
                                            ));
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
                                        refreshAudioControls();
                                        if (btnRecRef == null && btnModeRef != null && btnModeRef.getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup bar = (android.view.ViewGroup) btnModeRef.getParent();
            int pos = bar.indexOfChild(btnModeRef);
            btnRecRef = new android.widget.TextView(SceneOverlayService.this);
            btnRecRef.setText("● REC");
            btnRecRef.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
            btnRecRef.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            btnRecRef.setTextColor(0xFF4ADE80);
            btnRecRef.setPadding(dpPx(6), dpPx(2), dpPx(6), dpPx(2));
            btnRecRef.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { toggleSessionRecord(); }
            });
            bar.addView(btnRecRef, Math.max(0, pos));
        }
        syncModeButtonLabel();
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
        cleanTheme = hudLayoutPrefs.getBoolean("clean_theme", false);
        resolveMaterialYouColors();
        createChannel();
        startForeground(4043, buildNotification("Scene HUD v1.4.0 aktif"));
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
        }
        if (!Settings.canDrawOverlays(this)) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
        if (!overlayAttached) {
            attachOverlay();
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

    private void attachOverlay() {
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
            int savedHeight = hudLayoutPrefs.getInt("height", WindowManager.LayoutParams.WRAP_CONTENT);
            if (savedWidth > 0) params.width = savedWidth;
            if (savedHeight > 0) params.height = savedHeight;
        }

        attachDragListener(root.findViewById(R.id.tv_hud_title));
        attachPinchResizeListener(root.findViewById(R.id.tv_hud_body));
        wm.addView(hudView, params);
        hudView.post(new Runnable() {
            @Override public void run() {
                clampHudPosition();
                try { if (wm != null && hudView != null && params != null) wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
            }
        });
        if (hudStyle != 0) setHudStyle(hudStyle);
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
        if (btnMini instanceof android.widget.TextView) {
            btnModeRef = (android.widget.TextView) btnMini;
        }
        if (btnMini != null) {
            btnMini.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cycleHudMode(); }
            });
        }
        View btnClose = root.findViewById(R.id.btn_hud_close);
        if (btnClose != null) {
            btnClose.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { stopSelf(); }
            });
        }
        syncModeButtonLabel();
        btnThemeRef = root.findViewById(R.id.btn_hud_theme);
        if (btnThemeRef != null) btnThemeRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cleanTheme = !cleanTheme; if (hudLayoutPrefs != null) hudLayoutPrefs.edit().putBoolean("clean_theme", cleanTheme).apply(); applyHudTheme(); }
        });
        btnGraphRef = root.findViewById(R.id.btn_hud_graph);
        btnAlphaRef = root.findViewById(R.id.btn_hud_alpha);
        alphaSliderRef = root.findViewById(R.id.seek_hud_alpha);
        btnResizeRef = root.findViewById(R.id.btn_hud_resize);
        btnLockRef = root.findViewById(R.id.btn_hud_lock);
        btnRebootRef = root.findViewById(R.id.btn_hud_reboot);
        btnShutdownRef = root.findViewById(R.id.btn_hud_shutdown);
        btnSilentRef = root.findViewById(R.id.btn_hud_silent);
        btnDndRef = root.findViewById(R.id.btn_hud_dnd);
        View leftEdge = root.findViewById(R.id.hud_resize_left);
        View rightEdge = root.findViewById(R.id.hud_resize_right);
        View topEdge = root.findViewById(R.id.hud_resize_top);
        View bottomEdge = root.findViewById(R.id.hud_resize_bottom);
        if (leftEdge != null) leftEdge.setVisibility(View.GONE);
        if (rightEdge != null) rightEdge.setVisibility(View.GONE);
        if (topEdge != null) topEdge.setVisibility(View.GONE);
        if (bottomEdge != null) bottomEdge.setVisibility(View.GONE);
        refreshAudioControls();
        if (btnGraphRef != null) btnGraphRef.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { graphVisible = !graphVisible; updateGraphVisibility(); }
        });
        if (btnAlphaRef != null) btnAlphaRef.setVisibility(View.GONE);
        if (alphaSliderRef != null) { alphaSliderRef.setMax(9); alphaSliderRef.setProgress(8); alphaSliderRef.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() { public void onStartTrackingTouch(android.widget.SeekBar b) {} public void onStopTrackingTouch(android.widget.SeekBar b) {} public void onProgressChanged(android.widget.SeekBar b,int p,boolean user) { hudAlpha=(p+1)/10.0f; applyCardPolish(); } }); }
        if (btnResizeRef != null) {
            btnResizeRef.setVisibility(View.VISIBLE);
            btnResizeRef.setText("RESIZE");
            btnResizeRef.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean show = leftEdge != null && leftEdge.getVisibility() != View.VISIBLE;
                    if (leftEdge != null) leftEdge.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (rightEdge != null) rightEdge.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (topEdge != null) topEdge.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (bottomEdge != null) bottomEdge.setVisibility(show ? View.VISIBLE : View.GONE);
                    btnResizeRef.setText(show ? "DONE" : "RESIZE");
                }
            });
        }
        if (leftEdge != null) attachEdgeResizeListener(leftEdge, true);
        if (rightEdge != null) attachEdgeResizeListener(rightEdge, false);
        if (topEdge != null) attachVerticalResizeListener(topEdge, true);
        if (bottomEdge != null) attachVerticalResizeListener(bottomEdge, false);
        if (btnSilentRef != null) btnSilentRef.setOnClickListener(new View.OnClickListener(){ @Override public void onClick(View v){ toggleSilentMode(); }});
        if (btnDndRef != null) btnDndRef.setOnClickListener(new View.OnClickListener(){ @Override public void onClick(View v){ toggleDndMode(); }});
        if (btnLockRef != null) btnLockRef.setOnClickListener(new View.OnClickListener(){ @Override public void onClick(View v){ if(shell!=null) shell.exec("input keyevent 26",2000L); }});
        if (btnRebootRef != null) btnRebootRef.setOnClickListener(new View.OnClickListener(){ @Override public void onClick(View v){ long now=System.currentTimeMillis(); if(now-rebootConfirmAt<5000L){ rebootConfirmAt=0L; if(shell!=null) shell.exec("reboot",3000L); } else { rebootConfirmAt=now; android.widget.Toast.makeText(SceneOverlayService.this,"Ketuk REBOOT sekali lagi dalam 5 detik untuk konfirmasi",android.widget.Toast.LENGTH_LONG).show(); } }});
        if (btnShutdownRef != null) btnShutdownRef.setOnClickListener(new View.OnClickListener(){ @Override public void onClick(View v){ long now=System.currentTimeMillis(); if(now-shutdownConfirmAt<5000L){ shutdownConfirmAt=0L; if(shell!=null) shell.exec("reboot -p",3000L); } else { shutdownConfirmAt=now; android.widget.Toast.makeText(SceneOverlayService.this,"Ketuk POWER OFF sekali lagi dalam 5 detik untuk konfirmasi",android.widget.Toast.LENGTH_LONG).show(); } }});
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
        int width = params.width > 0 ? params.width : (hudView != null ? hudView.getWidth() : 0);
        int height = params.height > 0 ? params.height : (hudView != null ? hudView.getHeight() : 0);
        hudLayoutPrefs.edit().putInt("x", params.x).putInt("y", params.y)
                .putInt("width", width).putInt("height", height).apply();
    }

    private void attachPinchResizeListener(View target) {
        if (target == null) return;
        final android.view.ScaleGestureDetector detector = new android.view.ScaleGestureDetector(this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                        if (params == null || wm == null || hudView == null) return false;
                        int sw = getResources().getDisplayMetrics().widthPixels;
                        int sh = getResources().getDisplayMetrics().heightPixels;
                        int baseW = params.width > 0 ? params.width : hudView.getWidth();
                        int baseH = params.height > 0 ? params.height : hudView.getHeight();
                        int minW = dpPx(190), maxW = Math.max(minW, sw - dpPx(24));
                        int minH = dpPx(64), maxH = Math.max(minH, (int)(sh * 0.65f));
                        params.width = Math.max(minW, Math.min(maxW, Math.round(baseW * d.getScaleFactor())));
                        params.height = Math.max(minH, Math.min(maxH, Math.round(baseH * d.getScaleFactor())));
                        clampHudPosition();
                        try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                        return true;
                    }
                });
        target.setOnTouchListener(new View.OnTouchListener() {
            private float lastX, lastY;
            @Override public boolean onTouch(View v, MotionEvent event) {
                detector.onTouchEvent(event);
                if (params == null || wm == null || hudView == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = event.getRawX(); lastY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (event.getPointerCount() == 1 && !detector.isInProgress()) {
                            float x = event.getRawX(), y = event.getRawY();
                            float dx = x - lastX, dy = y - lastY;
                            params.x += Math.round(dx);
                            params.y += Math.round(dy);
                            clampHudPosition();
                            lastX = x; lastY = y;
                            try { wm.updateViewLayout(hudView, params); } catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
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
        if (tvTitle != null) tvTitle.setText(cleanTheme ? "CLEAN METER" : "SCENE v1.5");
        if (btnThemeRef != null) btnThemeRef.setText(cleanTheme ? "CLASSIC" : "CLEAN");
        int visibility = cleanTheme ? View.GONE : View.VISIBLE;
        if (btn60 != null) btn60.setVisibility(visibility);
        if (btn90 != null) btn90.setVisibility(visibility);
        if (btn120 != null) btn120.setVisibility(visibility);
        if (btn500 != null) btn500.setVisibility(visibility);
        if (btnLockRef != null) btnLockRef.setVisibility(visibility);
        if (btnRebootRef != null) btnRebootRef.setVisibility(visibility);
        if (btnShutdownRef != null) btnShutdownRef.setVisibility(visibility);
        if (btnSilentRef != null) btnSilentRef.setVisibility(visibility);
        if (btnDndRef != null) btnDndRef.setVisibility(visibility);
        if (alphaSliderRef != null) alphaSliderRef.setVisibility(visibility);
        if (btnGraphRef != null) btnGraphRef.setText(cleanTheme ? "GRAPH" : (graphVisible ? "GRAPH ON" : "GRAPH OFF"));
        if (tvHud != null) tvHud.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, cleanTheme ? 12f : 10f);
        applyCardPolish();
    }

    private void attachResizeListener(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener(){ int startW,startH; float sx,sy; public boolean onTouch(View v,MotionEvent e){ if(params==null||wm==null||hudView==null)return false; if(e.getActionMasked()==MotionEvent.ACTION_DOWN){startW=hudView.getWidth();startH=hudView.getHeight();sx=e.getRawX();sy=e.getRawY();return true;} if(e.getActionMasked()==MotionEvent.ACTION_MOVE){int w=Math.max(dpPx(180),startW+Math.round(e.getRawX()-sx));int h=Math.max(dpPx(54),startH+Math.round(e.getRawY()-sy));params.width=w;params.height=h;try{wm.updateViewLayout(hudView,params);}catch(Exception ignored){}return true;}return true;} });
    }


    private void attachEdgeResizeListener(View handle, final boolean fromLeft) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX; private int startWidth, startX;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (params == null || wm == null || hudView == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX=e.getRawX(); startWidth=Math.max(dpPx(180),hudView.getWidth()); startX=params.x; return true; }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx=Math.round(e.getRawX()-downX); int maxW=Math.max(dpPx(180),getResources().getDisplayMetrics().widthPixels-24);
                    int width=fromLeft?startWidth-dx:startWidth+dx; width=Math.max(dpPx(180),Math.min(maxW,width)); params.width=width;
                    if(fromLeft) params.x=startX+startWidth-width;
                    clampHudPosition();
                    try { wm.updateViewLayout(hudView,params); } catch(Exception ignored) {} return true;
                }
                if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){saveHudLayout();return true;}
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
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downY; private int startHeight, startY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (params == null || wm == null || hudView == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downY=e.getRawY(); startHeight=Math.max(dpPx(64),hudView.getHeight()); startY=params.y; return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dy=Math.round(e.getRawY()-downY);
                    int maxH=Math.max(dpPx(64),(int)(getResources().getDisplayMetrics().heightPixels*0.65f));
                    int height=fromTop?startHeight-dy:startHeight+dy;
                    height=Math.max(dpPx(64),Math.min(maxH,height));
                    params.height=height;
                    if(fromTop) params.y=startY+startHeight-height;
                    clampHudPosition();
                    try { wm.updateViewLayout(hudView,params); } catch(Exception ignored) {}
                    return true;
                }
                if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){saveHudLayout();return true;}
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
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(dpPx(6), dpPx(2), dpPx(6), dpPx(2));
        applyMaterialButton(t);
        return t;
    }

    private void ensureRootButtons() {
        if (btnResizeRef == null) return;
        if (btnLimitRef == null && btnResizeRef.getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup row = (android.view.ViewGroup) btnResizeRef.getParent();
            int pos = row.indexOfChild(btnResizeRef);
            btnLimitRef = rootBtn("LIMIT OFF", 0xFF287B48);
            btnLimitRef.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                chargeLimit = chargeLimit == 0 ? 90 : (chargeLimit == 90 ? 80 : 0);
            }});
            btnStatsRef = rootBtn("RESET STATS", 0xFF8A641B);
            btnStatsRef.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - statsConfirmAt < 5000L) { statsConfirmAt = 0L; resetBatteryStats(); }
                else { statsConfirmAt = now; uiToast("Ketuk RESET STATS sekali lagi dalam 5 detik untuk konfirmasi"); }
            }});
            row.addView(btnLimitRef, Math.min(row.getChildCount(), pos + 1));
            row.addView(btnStatsRef, Math.min(row.getChildCount(), pos + 2));
        }
        if (btnLimitRef != null && btnLockRef != null) {
            btnLimitRef.setText(chargeLimit > 0 ? "LIMIT " + chargeLimit + (limitHeld ? " JEDA" : "") : "LIMIT OFF");
            int visibility = btnLockRef.getVisibility();
            btnLimitRef.setVisibility(visibility);
            btnStatsRef.setVisibility(visibility);
            applyMaterialButton(btnLimitRef);
            applyMaterialButton(btnStatsRef);
        }
    }

    private void refreshAudioControls() {
        AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE);
        if(am!=null) {
            silentEnabled=am.getRingerMode()==AudioManager.RINGER_MODE_SILENT;
            if(btnSilentRef!=null) btnSilentRef.setText(hasNotificationPolicyAccess()?(silentEnabled?"SILENT ON":"SILENT OFF"):"SILENT SETUP");
        }
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(nm!=null && Build.VERSION.SDK_INT>=23 && nm.isNotificationPolicyAccessGranted()) {
            dndEnabled=nm.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL;
            if(btnDndRef!=null) btnDndRef.setText(dndEnabled?"DND ON":"DND OFF");
        } else if(btnDndRef!=null) btnDndRef.setText("DND SETUP");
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
        if (graphContainer != null) graphContainer.setVisibility(graphVisible && (hudMode == MODE_FULL || hudMode == MODE_MINI) ? View.VISIBLE : View.GONE);
        if (btnGraphRef != null) btnGraphRef.setText(graphVisible ? "GRAPH ON" : "GRAPH OFF");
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
                btn500.setText("480Hz ON");
                applyMaterialButton(btn500);
            } else {
                btn500.setText("480Hz OFF");
                applyMaterialButton(btn500);
            }
        }
    }

    private void styleHz(TextView tv, boolean active) {
        if (tv == null) return;
        applyMaterialButton(tv);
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
                        int sw = getResources().getDisplayMetrics().widthPixels;
                        int sh = getResources().getDisplayMetrics().heightPixels;
                        params.x = startX + dx;
                        params.y = startY + dy;
                        clampHudPosition();
                        try { wm.updateViewLayout(hudView, params); } catch (IllegalArgumentException | IllegalStateException ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        saveHudLayout();
                        return true;
                    default: return false;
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
        String touchLabel = touch500Enabled ? "480Hz" : lastTouchStatus.replace("touch:", "");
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

    private void applyRefreshRate(final int hz) {
        final int target = (hz == 60 || hz == 90 || hz == 120) ? hz : 120;
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    String out = shell.exec(
                            "settings put system peak_refresh_rate " + target + ".0; "
                                    + "settings put system min_refresh_rate " + target + ".0; "
                                    + "sleep 0.15; "
                                    + "printf 'BH_RR=%s|%s\\n' \"$(settings get system peak_refresh_rate 2>/dev/null)\" "
                                    + "\"$(settings get system min_refresh_rate 2>/dev/null)\"",
                            2500L);
                    String values = extractAfterPrefix(out, "BH_RR=");
                    String[] pair = values.split("\\|", -1);
                    final boolean verified = pair.length == 2
                            && Math.abs(parseDouble(pair[0]) - target) < 0.5d
                            && Math.abs(parseDouble(pair[1]) - target) < 0.5d;
                    final String status = verified
                            ? "Refresh setting tersimpan " + target + " Hz (mode panel aktual tetap dikelola Android)."
                            : "Refresh rate tidak terverifikasi; periksa dukungan ROM/display.";
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (destroyed) return;
                            if (verified) currentRefreshHz = target;
                            updateControlsUi();
                            android.widget.Toast.makeText(SceneOverlayService.this, status,
                                    android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    private void applyTouchSampling500(final boolean enable) {
        final boolean target = enable;
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    String node = cachedTouchNode;
                    if (node == null || node.isEmpty()) {
                        node = shell.exec("find /sys/devices/platform /sys/class/input -type f -name switch_report_rate 2>/dev/null | head -n 1", 2500L);
                        node = node == null ? "" : node.trim();
                    }
                    if (node.isEmpty() || node.startsWith("__ERR__")) {
                        postTouchState(false, "touch:NO-NODE", null, null);
                        return;
                    }
                    final String safeNode = node.replace("'", "");
                    String old = shell.exec("cat '" + safeNode + "' 2>/dev/null", 1000L);
                    if (old == null || old.startsWith("__ERR__") || old.trim().isEmpty()) {
                        postTouchState(false, "touch:READ-FAIL", null, null);
                        return;
                    }
                    String original = savedTouchOrigVal.isEmpty() ? old.trim() : savedTouchOrigVal;
                    String desired = target ? "1" : original;
                    String cmd = "printf '%s' '" + desired + "' > '" + safeNode + "' 2>/dev/null; RC=$?; "
                            + "printf 'BH_TR=%d|%s|%s\\n' \"$RC\" \"$(cat '" + safeNode + "' 2>/dev/null | head -n 1 | tr -d '\\r\\n')\" '" + original + "'";
                    String line = extractAfterPrefix(shell.exec(cmd, 1800L), "BH_TR=");
                    String[] fields = line.split("\\|", -1);
                    boolean ok = fields.length >= 3 && "0".equals(fields[0].trim())
                            && fields[1].trim().equals(desired);
                    boolean enabled = ok && (parseTouchRateHz(fields[1]) >= 480 || "1".equals(fields[1].trim()));
                    String status = !ok ? "touch:WRITE-FAIL"
                            : (enabled ? "touch:" + Math.max(480, parseTouchRateHz(fields[1])) + "Hz" : "touch:OFF");
                    postTouchState(enabled, status, safeNode, original);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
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
                if (status.contains("FAIL") || status.contains("NO-NODE"))
                    android.widget.Toast.makeText(SceneOverlayService.this,
                            "Touch boost tidak diterapkan: " + status,
                            android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private static double parseDouble(String value) {
        try { return Double.parseDouble(value == null ? "" : value.trim()); }
        catch (Exception ignored) { return -1.0d; }
    }

    private static int parseTouchRateHz(String val) {
        if (val == null || val.isEmpty()) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)([0-9]+)\\s*hz").matcher(val);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    private void syncTouchStateAsync() {
        final String node = "/sys/devices/platform/goodix_ts.0/switch_report_rate";
        try {
            hudExecutor.execute(new Runnable() {
                @Override public void run() {
                    if (destroyed || shell == null) return;
                    String cmd = "if [ -e " + node + " ]; then "
                            + "printf 'BH_TR=%s\n' \"$(cat " + node + " 2>/dev/null | head -n 1 | tr -d '\\r\n')\"; "
                            + "else echo 'BH_TR=MISSING'; fi";
                    String v = extractAfterPrefix(shell.exec(cmd, 1500L), "BH_TR=");
                    if (v.isEmpty() || "MISSING".equals(v)) return;
                    int hz = parseTouchRateHz(v);
                    final boolean en = (hz >= 480) || "1".equals(v);
                    final String st = en ? ("touch:" + (hz > 0 ? hz : 480) + "Hz")
                            : (hz > 0 ? ("touch:" + hz + "Hz") : "touch:OFF");
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (destroyed) return;
                            touch500Enabled = en;
                            lastTouchStatus = st;
                            updateControlsUi();
                        }
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }
}
