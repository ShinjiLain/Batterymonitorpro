package com.bh.monitor;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.graphics.Insets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String DASHBOARD_URL =
            "https://appassets.androidplatform.net/assets/www/index.html";
    private static final String DASHBOARD_HOST = "appassets.androidplatform.net";

    private WebView webView;
    private FrameLayout dashboardRoot;
    private RootShell shell;
    private RootTuningController tuning;
    private RootControlCenter rootCenter;
    private ControlStudio controlStudio;
    private AppPowerController appPowerController;
    private SpeedTestEngine speedTestEngine;
    private ExecutorService studioWorker;
    private ZramController zramController;
    private TelemetryCollector collector;
    private LogManager logManager;
    private ExecutorService worker;
    private ExecutorService benchmarkWorker;
    private Thread pollThread;

    private volatile boolean alive = false;
    private volatile boolean paused = false;
    private volatile boolean screenOn = true;
    private volatile boolean forceSlow = false;
    private volatile boolean sceneHudRunning = false;
    private volatile int intervalMs = 250;
    private long lastBasicAt;
    private volatile boolean basicModeRequested;
    private volatile boolean rootConnecting, catalogVisible;
    private JSONObject cachedPlatform;
    private long platformAt, displayAt;
    private int cachedDisplayHz = -1;
    private final java.util.concurrent.atomic.AtomicReference<String> pendingTelemetry = new java.util.concurrent.atomic.AtomicReference<String>();
    private final java.util.concurrent.atomic.AtomicBoolean telemetryInFlight = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean pageLoaded = false;
    private volatile boolean activityVisible = false;
    private int rendererRecoveryAttempts = 0;
    private boolean refreshChecking;
    private int refreshPendingTarget;
    private int localRefreshTarget = -1;
    private int windowOnlyTarget;
    private final android.hardware.display.DisplayManager.DisplayListener refreshDisplayListener =
            new android.hardware.display.DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int id) {}
                @Override public void onDisplayRemoved(int id) {}
                @Override public void onDisplayChanged(int id) {
                    if (id == android.view.Display.DEFAULT_DISPLAY) {
                        pushRefreshState(refreshChecking ? DisplayRefreshController.CHECKING : null,
                                refreshPendingTarget);
                    }
                }
            };

    private final BroadcastReceiver hudStateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            if (RefreshRateTiles.ACTION_TILE_APPLIED.equals(intent.getAction())) {
                String status = intent.getStringExtra(DisplayRefreshController.EXTRA_STATUS);
                int target = intent.getIntExtra(DisplayRefreshController.EXTRA_TARGET, 0);
                refreshChecking = DisplayRefreshController.CHECKING.equals(status) && target != 0;
                refreshPendingTarget = refreshChecking ? target : 0;
                if (!DisplayRefreshController.CHECKING.equals(status)) {
                    windowOnlyTarget = DisplayRefreshController.FAILED.equals(status)
                            && localRefreshTarget == target && target != 0 ? target : 0;
                    localRefreshTarget = -1;
                }
                if (refreshChecking || !DisplayRefreshController.CHECKING.equals(status)) {
                    DisplayRefreshController.requestWindowRefreshRate(MainActivity.this, refreshChecking ? target
                            : windowOnlyTarget != 0 ? windowOnlyTarget
                            : DisplayRefreshController.selectedHz(MainActivity.this));
                }
                pushRefreshState(status, target);
                return;
            }
            if (SceneOverlayService.ACTION_TOUCH_STATE.equals(intent.getAction())) {
                final boolean enabled = intent.getBooleanExtra(SceneOverlayService.EXTRA_TOUCH_ENABLED, false);
                final String status = intent.getStringExtra(SceneOverlayService.EXTRA_TOUCH_STATUS);
                final String quotedStatus = org.json.JSONObject.quote(status == null ? "touch:UNKNOWN" : status);
                if (webView != null) webView.post(new Runnable() {
                    @Override public void run() {
                        if (webView != null) webView.evaluateJavascript(
                                "if (window.onTouchBoostState) window.onTouchBoostState(" + enabled + "," + quotedStatus + ");",
                                null);
                    }
                });
                return;
            }
            if (!SceneOverlayService.ACTION_HUD_STATE.equals(intent.getAction())) return;
            final boolean running = intent.getBooleanExtra(SceneOverlayService.EXTRA_RUNNING, false);
            sceneHudRunning = running;
            if (webView != null) webView.post(new Runnable() {
                @Override public void run() {
                    if (webView != null)
                        webView.evaluateJavascript("if (window.onHudState) window.onHudState(" + running + ");", null);
                }
            });
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                screenOn = false;
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                screenOn = true;
            }
        }
    };

    /**
     * Hosts the WebView inside a native content frame that applies system-bar
     * insets outside the WebView viewport. Fixed-position dashboard controls
     * are then laid out above Android navigation in 3-button and gesture modes,
     * including Android 15+ enforced edge-to-edge.
     */
    private FrameLayout createDashboardRoot() {
        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF070B12);
        root.setClipToPadding(true);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets safe = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                    return WindowInsets.CONSUMED;
                }
                v.setPadding(insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom());
                return insets.consumeSystemWindowInsets();
            }
        });
        return root;
    }

    private void attachDashboardWebView(WebView view) {
        if (dashboardRoot == null) {
            dashboardRoot = createDashboardRoot();
        }
        dashboardRoot.removeAllViews();
        dashboardRoot.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(dashboardRoot);
    }
    private WebView createDashboardWebView() {
        final WebView view = new WebView(this);
        view.setBackgroundColor(0xFF05070B);

        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setDatabaseEnabled(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setTextZoom(100);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);

        // This project uses a single bundled HTML document. No CDN or remote
        // resources are needed, so a synthetic HTTPS origin is sufficient.
        WebView.setWebContentsDebuggingEnabled(false);
        view.setWebChromeClient(new WebChromeClient());


        view.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView webView,
                                                               WebResourceRequest request) {
                return interceptDashboardAsset(request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView webView,
                                                    WebResourceRequest request) {
                return !isTrustedDashboardUrl(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView webView, String url) {
                try {
                    return !isTrustedDashboardUrl(Uri.parse(url));
                } catch (Exception ignored) {
                    return true;
                }
            }

            @Override
            public void onPageFinished(WebView webView, String url) {
                if (isTrustedDashboardUrl(Uri.parse(url))) {
                    pageLoaded = true;
                    catalogVisible = false;
                    pendingTelemetry.set(null);
                    telemetryInFlight.set(false);
                    pushStatus();
                    pushRefreshState(refreshChecking ? DisplayRefreshController.CHECKING : null,
                            refreshPendingTarget);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView crashedView,
                                               RenderProcessGoneDetail detail) {
                pageLoaded = false;
                if (crashedView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) crashedView.getParent()).removeView(crashedView);
                }
                crashedView.removeJavascriptInterface("AndroidBridge");
                crashedView.destroy();
                if (webView == crashedView) MainActivity.this.webView = null;

                if (!isFinishing() && rendererRecoveryAttempts < 2) {
                    rendererRecoveryAttempts++;
                    WebView replacement = createDashboardWebView();
                    MainActivity.this.webView = replacement;
                    attachDashboardWebView(replacement);
                    replacement.loadUrl(DASHBOARD_URL);
                } else {
                    Toast.makeText(MainActivity.this,
                            "Dashboard WebView berhenti. Buka ulang aplikasi untuk memulihkan tampilan.",
                            Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });

        view.addJavascriptInterface(new Bridge(), "AndroidBridge");
        return view;
    }

    private boolean isTrustedDashboardUrl(Uri uri) {
        return uri != null
                && "https".equalsIgnoreCase(uri.getScheme())
                && DASHBOARD_HOST.equalsIgnoreCase(uri.getHost())
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getPath() != null
                && uri.getPath().startsWith("/assets/www/")
                && !uri.getPath().contains("..")
                && !uri.getPath().contains("\\");
    }

    private WebResourceResponse interceptDashboardAsset(WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (!isTrustedDashboardUrl(uri)) {
            String scheme = uri == null ? "" : uri.getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                return blockedWebResponse(403, "Forbidden");
            }
            return null;
        }

        String path = uri.getPath();
        String assetPath = path.substring("/assets/".length());
        try {
            InputStream stream = getAssets().open(assetPath);
            return new WebResourceResponse(dashboardMimeType(assetPath), "UTF-8",
                    200, "OK", Collections.<String, String>emptyMap(), stream);
        } catch (IOException missingAsset) {
            return blockedWebResponse(404, "Not Found");
        }
    }

    private WebResourceResponse blockedWebResponse(int code, String reason) {
        byte[] body = ("Dashboard resource " + reason).getBytes(StandardCharsets.UTF_8);
        return new WebResourceResponse("text/plain", "UTF-8", code, reason,
                Collections.<String, String>emptyMap(), new ByteArrayInputStream(body));
    }

    private String dashboardMimeType(String path) {
        String lower = path.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        return "application/octet-stream";
    }

    private void destroyDashboardWebView() {
        WebView current = webView;
        webView = null;
        pageLoaded = false;
        if (current == null) return;
        try {
            current.stopLoading();
            current.removeJavascriptInterface("AndroidBridge");
            if (current.getParent() instanceof ViewGroup) {
                ((ViewGroup) current.getParent()).removeView(current);
            }
            current.destroy();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        shell = new RootShell();
        tuning = new RootTuningController(shell);
        rootCenter = new RootControlCenter(this, shell);
        controlStudio = new ControlStudio(this);
        appPowerController = new AppPowerController(shell);
        speedTestEngine = new SpeedTestEngine(this, new SpeedTestEngine.Listener() {
            @Override public void onUpdate(String jsonPayload) {
                if (alive && pageLoaded) sendToJs("onSpeedTestUpdate", jsonPayload);
            }
        });
        studioWorker = Executors.newSingleThreadExecutor();
        zramController = new ZramController(shell);
        collector = new TelemetryCollector(shell);
        logManager = new LogManager(this, shell);
        worker = Executors.newSingleThreadExecutor();
        benchmarkWorker = Executors.newSingleThreadExecutor();
        if (ShizukuIntegration.isEnabled(this)) {
            ShizukuIntegration.register(this, new Runnable() {
                @Override public void run() {
                    sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
                }
            });
        }
        BatteryAlarmReceiver.ensureScheduled(this);

        // Android 15+ enforces edge-to-edge for targetSdk 35+. Keep one
        // consistent inset path on older releases as well, then consume the
        // insets in dashboardRoot before they reach WebView.
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        webView = createDashboardWebView();
        attachDashboardWebView(webView);
        webView.loadUrl(DASHBOARD_URL);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenReceiver, filter);
        }

        alive = true;
        startPollLoop();
        basicModeRequested = !getSharedPreferences("display_mode", MODE_PRIVATE).getBoolean("root_requested", false);
        if (!basicModeRequested) connectRootAsync();
    }

    private void connectRootAsync() {
        if (rootConnecting) return;
        rootConnecting = true;
        worker.execute(new Runnable() {
            @Override public void run() {
                try {
                    boolean ok = shell.connect();
                    getSharedPreferences("display_mode", MODE_PRIVATE).edit().putBoolean("root_requested", ok).apply();
                    if (ok) {
                        basicModeRequested = false;
                        JSONObject snap = collector.pollInitial();
                        try { snap.put("platform", platformSample()); } catch (JSONException ignored) {}
                        sendToJs("onTelemetry", snap.toString());
                    } else {
                        publishBasicTelemetry();
                    }
                    pushStatus();
                } catch (RuntimeException error) {
                    android.util.Log.w("BatteryMonitorPro", "Initial telemetry failed", error);
                    publishBasicTelemetry();
                } finally {
                    rootConnecting = false;
                }
            }
        });
    }

    private void requestDashboardRefresh(int hz) {
        localRefreshTarget = hz;
        windowOnlyTarget = 0;
        DisplayRefreshController.requestWindowRefreshRate(MainActivity.this, hz);
        SceneOverlayController.setRefreshRate(MainActivity.this, hz);
    }

    private void pushRefreshState(String status, int target) {
        try {
            int selected = DisplayRefreshController.selectedHz(this);
            int mode = DisplayRefreshController.activeHz(this);
            JSONObject state = new JSONObject();
            state.put("selected", selected);
            state.put("windowOnly", windowOnlyTarget);
            state.put("mode", mode);
            state.put("reported", DisplayRefreshController.reportedHz(this));
            state.put("target", status == null && windowOnlyTarget != 0 ? windowOnlyTarget : target);
            state.put("status", status != null ? status : windowOnlyTarget != 0 ? DisplayRefreshController.FAILED
                    : selected == 0 ? DisplayRefreshController.AUTO
                    : mode == selected ? DisplayRefreshController.ACTIVE : DisplayRefreshController.DIFFERENT);
            sendToJs("onRefreshRateState", state.toString());
        } catch (JSONException ignored) {}
    }

    private synchronized int activeDisplayHz() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (displayAt == 0L || now - displayAt >= 1000L) {
            cachedDisplayHz = DisplayRefreshController.activeHz(this);
            displayAt = now;
        }
        return cachedDisplayHz;
    }

    private synchronized JSONObject platformSample() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (cachedPlatform == null || now - platformAt >= 30000L) {
            cachedPlatform = BasicTelemetry.collect(getApplicationContext());
            platformAt = now;
        }
        return cachedPlatform;
    }

    private void publishBasicTelemetry() {
        sendToJs("onTelemetry", BasicTelemetry.collect(getApplicationContext()).toString());
    }

    private void startPollLoop() {
        pollThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (alive) {
                    long t0 = System.currentTimeMillis();
                    boolean recording = logManager != null && logManager.isRecording();
                    try {
                        if (!paused && !rootConnecting && !basicModeRequested && shell.isConnected() && (activityVisible || recording)) {
                            boolean slow = forceSlow;
                            forceSlow = false;
                            JSONObject snap = collector.poll(slow);
                            if (logManager.isRecording()) {
                                logManager.appendCsvRow(snap);
                            }
                            try {
                                JSONObject meta = new JSONObject();
                                meta.put("hud", sceneHudRunning);
                                meta.put("rec", logManager.isRecording());
                                meta.put("recRows", logManager.getRecRows());
                                meta.put("recSec", logManager.getRecElapsedSec());
                                meta.put("recFile", logManager.getRecFileName());
                                meta.put("intervalMs", intervalMs);
                                meta.put("activeHz", activeDisplayHz());
                                snap.put("platform", platformSample());
                                snap.put("meta", meta);
                            } catch (JSONException ignored) {
                            }
                            if (!basicModeRequested && activityVisible && screenOn) {
                                sendToJs("onTelemetry", snap.toString());
                            }
                        }
                        else if (!paused && (basicModeRequested || !shell.isConnected()) && activityVisible && screenOn) {
                            long now = android.os.SystemClock.elapsedRealtime();
                            if (lastBasicAt == 0 || now - lastBasicAt >= Math.max(2000, intervalMs)) {
                                publishBasicTelemetry();
                                lastBasicAt = now;
                            }
                        }
                    } catch (RuntimeException error) {
                        android.util.Log.w("BatteryMonitorPro", "Telemetry sample failed", error);
                    }
                    boolean recordingNow = logManager != null && logManager.isRecording();
                    long target = activityVisible && screenOn
                            ? (long) intervalMs : (recordingNow ? 2000L : 4000L);
                    if (catalogVisible && !recordingNow) target = Math.max(2000L, target);
                    if (paused) target = 1000L;
                    long elapsed = System.currentTimeMillis() - t0;
                    long sleepMs = Math.max(15L, target - elapsed);
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
        }, "bh-poll-loop");
        pollThread.setDaemon(true);
        pollThread.start();
    }

    private void startSceneHud() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            showToast("Aktifkan izin 'Tampil di atas aplikasi lain' untuk Scene HUD");
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );
            startActivityForResult(intent, SceneOverlayController.REQ_OVERLAY_PERMISSION);
            return;
        }
        SceneOverlayController.startHud(this);
        sceneHudRunning = SceneOverlayService.isHudRunning;
        showToast(sceneHudRunning ? "Scene HUD aktif" : "Scene HUD sedang dimulai...");
        pushStatus();
    }

    private void stopSceneHud() {
        SceneOverlayController.stopHud(this);
        showToast("Permintaan mematikan Scene HUD dikirim");
        pushStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SceneOverlayController.REQ_OVERLAY_PERMISSION) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                startSceneHud();
            } else {
                sceneHudRunning = false;
                showToast("Izin overlay belum aktif");
                pushStatus();
            }
        }
    }

    private void pushStatus() {
        JSONObject j = new JSONObject();
        try {
            j.put("rootOk", shell.isConnected());
            j.put("rootError", shell.getLastError());
            j.put("uid", shell.getUid());
            j.put("intervalMs", intervalMs);
            j.put("paused", paused);
            j.put("hud", sceneHudRunning);
            j.put("rec", logManager.isRecording());
            j.put("recRows", logManager.getRecRows());
            j.put("recFile", logManager.getRecFileName());
            j.put("logDir", LogManager.LOG_DIR);
        } catch (JSONException ignored) {
        }
        sendToJs("onStatus", j.toString());
    }

    private static String safeJsPayload(String payload) {
        return payload.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private void deliverTelemetry() {
        if (!telemetryInFlight.compareAndSet(false, true)) return;
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String payload = pendingTelemetry.getAndSet(null);
                WebView target = webView;
                if (payload == null || target == null || !pageLoaded || !alive) {
                    telemetryInFlight.set(false);
                    return;
                }
                try {
                    target.evaluateJavascript("window.onTelemetry && window.onTelemetry(" + safeJsPayload(payload) + ");",
                            new ValueCallback<String>() {
                                @Override public void onReceiveValue(String ignored) {
                                    telemetryInFlight.set(false);
                                    if (pendingTelemetry.get() != null) deliverTelemetry();
                                }
                            });
                } catch (RuntimeException error) {
                    telemetryInFlight.set(false);
                    if (pendingTelemetry.get() != null) deliverTelemetry();
                }
            }
        });
    }

    private void sendToJs(final String fnName, final String jsonPayload) {
        if (!pageLoaded || webView == null) return;
        if ("onTelemetry".equals(fnName)) {
            // Keep only the newest pending UI sample. Native CSV recording is unaffected.
            pendingTelemetry.set(jsonPayload);
            deliverTelemetry();
            return;
        }
        final String safePayload = safeJsPayload(jsonPayload);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (webView != null && alive) {
                    webView.evaluateJavascript("window." + fnName + " && window." + fnName + "(" + safePayload + ");", null);
                }
            }
        });
    }

    private void showToast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript("window.handleBack ? window.handleBack() : false;", new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    if (!"true".equals(value)) {
                        moveTaskToBack(true);
                    }
                }
            });
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        alive = false;
        ShizukuIntegration.unregister(this);
        try {
            unregisterReceiver(screenReceiver);
        } catch (Exception ignored) {
        }
        if (pollThread != null) {
            pollThread.interrupt();
        }
        if (logManager != null && logManager.isRecording()) {
            logManager.stopCsvRecording();
        }
        if (worker != null) {
            worker.shutdownNow();
        }
        if (benchmarkWorker != null) benchmarkWorker.shutdownNow();
        if (studioWorker != null) studioWorker.shutdownNow();
        if (speedTestEngine != null) speedTestEngine.cancel();
        if (shell != null) {
            shell.disconnect();
        }
        destroyDashboardWebView();
        super.onDestroy();
    }


    private void runStudio(final String action, final String id, final String value) {
        if (studioWorker == null || studioWorker.isShutdown()) return;
        studioWorker.execute(new Runnable() {
            @Override public void run() {
                JSONObject result;
                try {
                    if ("scan".equals(action)) result = rootCenter.scan();
                    else if ("apply".equals(action)) result = rootCenter.apply(id, value);
                    else if ("restore".equals(action)) result = rootCenter.restore(id);
                    else {
                        int hz = Integer.parseInt(value);
                        boolean supported = hz == 0 || DisplayRefreshController.supported(MainActivity.this, hz);
                        if (supported) {
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    requestDashboardRefresh(hz);
                                }
                            });
                        }
                        result = new JSONObject();
                        result.put("ok", supported);
                        result.put("message", !supported
                                ? "Mode refresh rate tidak didukung layar."
                                : hz == 0 ? "Perintah pemulihan refresh otomatis dikirim."
                                : "Perintah " + hz + " Hz dikirim melalui jalur refresh yang sama dengan Dashboard dan Mini HUD.");
                    }
                } catch (Exception error) {
                    result = new JSONObject();
                    try { result.put("ok", false); result.put("message", "Operasi root gagal."); }
                    catch (JSONException ignored) {}
                }
                sendToJs("onStudioResult", result.toString());
            }
        });
    }

    private void runControlStudio(final boolean root, final String action, final String id, final String value) {
        if (studioWorker == null || studioWorker.isShutdown()) return;
        studioWorker.execute(new Runnable() {
            @Override public void run() {
                JSONObject result;
                try {
                    if (root) {
                        if ("scan".equals(action)) result = rootCenter.scan();
                        else if ("apply".equals(action)) result = rootCenter.apply(id, value);
                        else result = rootCenter.restore(id);
                    } else {
                        if ("scan".equals(action)) result = controlStudio.scan();
                        else if ("apply".equals(action)) result = controlStudio.apply(id, value);
                        else result = controlStudio.restore(id);
                    }
                } catch (Exception error) {
                    result = new JSONObject();
                    try { result.put("ok", false); result.put("message", "Operasi kontrol gagal."); }
                    catch (JSONException ignored) {}
                }
                sendToJs("onControlStudioResult", result.toString());
            }
        });
    }

    private void runAppPowerTask(final String eventName, final Runnable task) {
        if (studioWorker == null || studioWorker.isShutdown()) return;
        studioWorker.execute(new Runnable() {
            @Override public void run() {
                try {
                    task.run();
                } catch (RuntimeException error) {
                    JSONObject fail = new JSONObject();
                    try { fail.put("ok", false); fail.put("error", "Operasi App Power gagal."); }
                    catch (JSONException ignored) {}
                    sendToJs(eventName, fail.toString());
                }
            }
        });
    }

    public class Bridge {
        @JavascriptInterface public void startSpeedTest(final String profile, final String customBaseUrl) {
            if (speedTestEngine != null) speedTestEngine.start(profile, customBaseUrl);
        }

        @JavascriptInterface public void cancelSpeedTest() {
            if (speedTestEngine != null) speedTestEngine.cancel();
        }

        @JavascriptInterface public void scanAppPower(final String filter) {
            runAppPowerTask("onAppPowerScan", new Runnable() {
                @Override public void run() {
                    sendToJs("onAppPowerScan", appPowerController.scan(filter));
                }
            });
        }

        @JavascriptInterface public void setAppStandbyBucket(final String pkg, final String bucket) {
            runAppPowerTask("onAppPowerAction", new Runnable() {
                @Override public void run() {
                    sendToJs("onAppPowerAction", appPowerController.setStandbyBucket(pkg, bucket));
                }
            });
        }

        @JavascriptInterface public void setAppRunInBackground(final String pkg, final boolean allow) {
            runAppPowerTask("onAppPowerAction", new Runnable() {
                @Override public void run() {
                    sendToJs("onAppPowerAction", appPowerController.setRunInBackground(pkg, allow));
                }
            });
        }

        @JavascriptInterface public void forceStopApp(final String pkg) {
            runAppPowerTask("onAppPowerAction", new Runnable() {
                @Override public void run() {
                    sendToJs("onAppPowerAction", appPowerController.forceStop(pkg));
                }
            });
        }

        @JavascriptInterface public void restoreAppPower() {
            runAppPowerTask("onAppPowerAction", new Runnable() {
                @Override public void run() {
                    sendToJs("onAppPowerAction", appPowerController.restoreAll());
                }
            });
        }

        @JavascriptInterface public void controlStudio(boolean root, String action, String id, String value) {
            if ("scan".equals(action) || "apply".equals(action) || "restore".equals(action)) {
                runControlStudio(root, action, id, value);
            }
        }

        @JavascriptInterface public void openControlWriteSettings() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException error) {
                        showToast("Pengaturan akses tidak tersedia pada perangkat ini.");
                    }
                }
            });
        }

        @JavascriptInterface public void openPulseHud() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    startActivity(new Intent(MainActivity.this, PulseHudPermissionActivity.class));
                }
            });
        }

        @JavascriptInterface public void studioScan() { runStudio("scan", "", ""); }
        @JavascriptInterface public void studioApply(String id, String value) { runStudio("apply", id, value); }
        @JavascriptInterface public void studioRestore(String id) { runStudio("restore", id, ""); }
        @JavascriptInterface public void studioRefresh(int hz) {
            if (hz == 0 || hz == 60 || hz == 90 || hz == 120) runStudio("refresh", "", Integer.toString(hz));
        }

        @JavascriptInterface
        public void getShizukuStatus() {
            sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
        }

        @JavascriptInterface
        public void setShizukuEnabled(final boolean enabled) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    boolean saved = ShizukuIntegration.setEnabled(MainActivity.this, enabled);
                    if (!saved) {
                        showToast("Gagal menyimpan preferensi Shizuku.");
                        sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
                        return;
                    }
                    if (enabled) {
                        ShizukuIntegration.register(MainActivity.this, new Runnable() {
                            @Override public void run() {
                                sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
                            }
                        });
                        showToast("Integrasi Shizuku diaktifkan. Minta izin jika server sudah berjalan.");
                    } else {
                        ShizukuIntegration.unregister(MainActivity.this);
                        showToast("Integrasi Shizuku dinonaktifkan. Root Magisk/KernelSU tetap berjalan seperti biasa.");
                    }
                    sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
                }
            });
        }

        @JavascriptInterface
        public void requestShizukuPermission() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    String result = ShizukuIntegration.requestPermission(MainActivity.this);
                    showToast("Shizuku: " + result);
                    sendToJs("onShizukuStatus", ShizukuIntegration.status(MainActivity.this).toString());
                }
            });
        }

        @JavascriptInterface
        public void runShizukuDiagnostics() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    sendToJs("onShizukuDiagnostics", ShizukuIntegration.runDiagnostics(MainActivity.this));
                }
            });
        }

        @JavascriptInterface
        public void openShizukuDownload() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"));
                        startActivity(intent);
                    } catch (Exception error) {
                        showToast("Browser tidak tersedia untuk membuka halaman Shizuku.");
                    }
                }
            });
        }

        @JavascriptInterface
        public void scanDualCells() {
            worker.execute(new Runnable() {
                @Override public void run() {
                    sendToJs("onDualCellScan", DualCellCalibrator.inspect(MainActivity.this, shell));
                }
            });
        }

        @JavascriptInterface
        public void saveDualCellCalibration(final double cell1Mv, final double cell2Mv) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    sendToJs("onDualCellCalibration", DualCellCalibrator.calibrate(
                            MainActivity.this, shell, cell1Mv, cell2Mv));
                }
            });
        }

        @JavascriptInterface
        public void getBatteryAlarmStatus() {
            sendToJs("onBatteryAlarmStatus", BatteryAlarmReceiver.status(MainActivity.this).toString());
        }

        @JavascriptInterface
        public void setBatterySocSnooze(final boolean snooze) {
            sendToJs("onBatteryAlarmStatus", BatteryAlarmReceiver.setSocSnooze(MainActivity.this, snooze).toString());
        }

        @JavascriptInterface
        public void configureBatteryAlarms(final boolean enabled, final int low, final int high, final int temp) {
            JSONObject status = BatteryAlarmReceiver.configure(MainActivity.this, enabled, low, high, temp);
            sendToJs("onBatteryAlarmStatus", status.toString());
            if (enabled && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        requestPermissions(
                                new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 5307);
                    }
                });
            }
        }

        @JavascriptInterface
        public void captureDeepSleepBaseline() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    sendToJs("onDeepSleepCapture", DeepSleepAnalyzer.captureBaseline(MainActivity.this, shell));
                }
            });
        }

        @JavascriptInterface
        public void analyzeDeepSleep() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    sendToJs("onDeepSleepAnalysis", DeepSleepAnalyzer.analyze(MainActivity.this, shell));
                }
            });
        }

        @JavascriptInterface
        public void requestRoot() {
            connectRootAsync();
        }

        @JavascriptInterface
        public void setCatalogVisible(boolean visible) {
            catalogVisible = visible;
        }

        @JavascriptInterface
        public void useBasicMode() {
            if (logManager.isRecording()) {
                showToast("Hentikan perekaman CSV sebelum beralih mode.");
                return;
            }
            basicModeRequested = true;
            getSharedPreferences("display_mode", MODE_PRIVATE).edit().putBoolean("root_requested", false).apply();
            worker.execute(new Runnable() {
                @Override public void run() {
                    shell.disconnect();
                    publishBasicTelemetry();
                    pushStatus();
                }
            });
        }

        @JavascriptInterface
        public void runMemoryTest() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    String result = MemoryTestLab.run();
                    sendToJs("onMemoryTestResult", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void runDeviceHealthScan() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    String result = DeviceHealthCenter.scan(MainActivity.this, shell.isConnected(), shell.getUid());
                    sendToJs("onDeviceHealthResult", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void shareDeviceHealthReport() {
            benchmarkWorker.execute(new Runnable() {
                @Override public void run() {
                    final String report = DeviceHealthCenter.report(MainActivity.this, shell.isConnected(), shell.getUid());
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("text/plain");
                            send.putExtra(Intent.EXTRA_SUBJECT, "Battery Monitor Pro - Device Health Report");
                            send.putExtra(Intent.EXTRA_TEXT, report);
                            startActivity(Intent.createChooser(send, "Bagikan laporan diagnostik"));
                        }
                    });
                }
            });
        }

        @JavascriptInterface
        public void inspectZram() {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = shell.connect() ? zramController.inspect() : "{}";
                    sendToJs("onZramInspection", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void setZramAlgorithm(final String algorithm) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = shell.connect() ? zramController.setAlgorithm(algorithm) : "ROOT_PERMISSION_UNAVAILABLE";
                    sendToJs("onZramWriteResult", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void runStorageBenchmark(final int sizeMiB) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = StorageBenchmark.run(MainActivity.this, sizeMiB);
                    sendToJs("onStorageBenchmarkResult", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void runRootDiagnostics() {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = RootDiagnostics.run(MainActivity.this, shell);
                    sendToJs("onRootDiagnostics", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void scanTuning() {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = shell.connect() ? tuning.scan() : "__ERR__:root permission unavailable";
                    sendToJs("onTuningScan", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void applyPerformanceProfile(final String profile) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = shell.connect()
                            ? tuning.applyProfile(profile)
                            : "ERROR: root permission unavailable";
                    sendToJs("onProfileResult", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void setCpuGovernor(final String policy, final String governor) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    boolean ok = shell.connect() && tuning.setCpuGovernor(policy, governor);
                    sendToJs("onTuningResult", "{\"ok\":" + ok + ",\"action\":\"governor\"}");
                }
            });
        }

        @JavascriptInterface
        public void setCpuMinFrequency(final String policy, final long khz) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    boolean ok = shell.connect() && tuning.setCpuMinFrequency(policy, khz);
                    sendToJs("onTuningResult", "{\"ok\":" + ok + ",\"action\":\"cpu_min\"}");
                }
            });
        }

        @JavascriptInterface
        public void setCpuMaxFrequency(final String policy, final long khz) {
            worker.execute(new Runnable() {
                @Override public void run() {
                    boolean ok = shell.connect() && tuning.setCpuMaxFrequency(policy, khz);
                    sendToJs("onTuningResult", "{\"ok\":" + ok + ",\"action\":\"cpu_max\"}");
                }
            });
        }

        @JavascriptInterface
        public void restoreTuning() {
            worker.execute(new Runnable() {
                @Override public void run() {
                    String result = tuning.restore();
                    sendToJs("onTuningRestore", JSONObject.quote(result));
                }
            });
        }

        @JavascriptInterface
        public void setIntervalMs(int ms) {
            if (ms < 100) ms = 100;
            if (ms > 5000) ms = 5000;
            intervalMs = ms;
            paused = false;
            pushStatus();
        }

        @JavascriptInterface
        public void setPaused(boolean p) {
            paused = p;
            pushStatus();
        }

        @JavascriptInterface
        public void refreshSlowNow() {
            forceSlow = true;
            showToast("Memperbarui statistik batterystats & sensor...");
        }

        @JavascriptInterface
        public void saveSnapshot() {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject snap = collector.getLastSnapshot();
                    if (!snap.optBoolean("rootOk", false)) {
                        snap = collector.poll(true);
                    }
                    JSONObject res = logManager.saveSnapshot(snap);
                    sendToJs("onSnapshotResult", res.toString());
                }
            });
        }

        @JavascriptInterface
        public void toggleCsvRec() {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject res = logManager.isRecording() ? logManager.stopCsvRecording() : logManager.startCsvRecording();
                    sendToJs("onRecResult", res.toString());
                    pushStatus();
                }
            });
        }

        @JavascriptInterface
        public void toggleHud() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (sceneHudRunning) {
                        stopSceneHud();
                    } else {
                        startSceneHud();
                    }
                }
            });
        }

        @JavascriptInterface
        public void setRefreshRate(final int hz) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    requestDashboardRefresh(hz);
                }
            });
        }

        @JavascriptInterface
        public void setTouch500Hz(final boolean enable) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    SceneOverlayController.setTouch500Hz(MainActivity.this, enable);
                    showToast("Touch Write berjalan; menunggu verifikasi node touchscreen.");
                }
            });
        }

        @JavascriptInterface
        public void listLogs() {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject res = logManager.listLogs();
                    sendToJs("onLogsList", res.toString());
                }
            });
        }

        @JavascriptInterface
        public void readLog(final String name) {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject res = logManager.readLog(name);
                    sendToJs("onLogContent", res.toString());
                }
            });
        }

        @JavascriptInterface
        public void deleteLog(final String name) {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    JSONObject res = logManager.deleteLog(name);
                    sendToJs("onLogDeleted", res.toString());
                }
            });
        }

        @JavascriptInterface
        public void toast(String msg) {
            showToast(msg);
        }

        @JavascriptInterface
        public void copyText(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("BatteryMonitorPro", text));
                        Toast.makeText(MainActivity.this, "Disalin ke clipboard", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 5307) {
            sendToJs("onBatteryAlarmStatus", BatteryAlarmReceiver.status(this).toString());
            showToast(grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                    ? "Izin notifikasi Battery Guard aktif."
                    : "Izin notifikasi belum diberikan; alarm terjadwal tidak dapat menampilkan peringatan.");
        }
    }

    @Override protected void onStart() {
        super.onStart();
        activityVisible = true;
        android.content.IntentFilter hf = new android.content.IntentFilter(SceneOverlayService.ACTION_HUD_STATE);
        hf.addAction(SceneOverlayService.ACTION_TOUCH_STATE);
        hf.addAction(RefreshRateTiles.ACTION_TILE_APPLIED);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(hudStateReceiver, hf, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(hudStateReceiver, hf);
        android.hardware.display.DisplayManager displays = (android.hardware.display.DisplayManager)
                getSystemService(Context.DISPLAY_SERVICE);
        if (displays != null) displays.registerDisplayListener(refreshDisplayListener,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        sceneHudRunning = SceneOverlayService.isHudRunning;
        if (webView != null) webView.post(new Runnable() {
            @Override public void run() {
                if (webView != null)
                    webView.evaluateJavascript("if (window.onHudState) window.onHudState(" + sceneHudRunning + ");", null);
            }
        });
    }

    @Override protected void onStop() {
        activityVisible = false;
        try { unregisterReceiver(hudStateReceiver); } catch (Exception ignored) {}
        android.hardware.display.DisplayManager displays = (android.hardware.display.DisplayManager)
                getSystemService(Context.DISPLAY_SERVICE);
        if (displays != null) displays.unregisterDisplayListener(refreshDisplayListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        // Re-sync the Activity window vote after returning from Quick Settings.
        DisplayRefreshController.requestWindowRefreshRate(this, refreshChecking ? refreshPendingTarget
                : windowOnlyTarget != 0 ? windowOnlyTarget : DisplayRefreshController.selectedHz(this));
        pushRefreshState(refreshChecking ? DisplayRefreshController.CHECKING : null, refreshPendingTarget);
        if (pageLoaded) sendToJs("onControlStudioResume", "{}");
    }

    @Override
    protected void onPause() {
        if (windowOnlyTarget != 0) {
            windowOnlyTarget = 0;
            DisplayRefreshController.requestWindowRefreshRate(this, DisplayRefreshController.selectedHz(this));
        }
        if (webView != null) webView.onPause();
        super.onPause();
    }
}
