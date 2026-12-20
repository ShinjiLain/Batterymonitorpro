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
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView webView;
    private RootShell shell;
    private RootTuningController tuning;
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
    private volatile boolean pageLoaded = false;

    private final BroadcastReceiver hudStateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        shell = new RootShell();
        tuning = new RootTuningController(shell);
        zramController = new ZramController(shell);
        collector = new TelemetryCollector(shell);
        logManager = new LogManager(this, shell);
        worker = Executors.newSingleThreadExecutor();
        benchmarkWorker = Executors.newSingleThreadExecutor();

        webView = new WebView(this);
        webView.setBackgroundColor(0xFF05070B);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setDatabaseEnabled(false);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setTextZoom(100);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                pushStatus();
            }
        });
        webView.addJavascriptInterface(new Bridge(), "AndroidBridge");
        setContentView(webView);
        webView.loadUrl("file:///android_asset/www/index.html");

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
        connectRootAsync();
    }

    private void connectRootAsync() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = shell.connect();
                if (ok) {
                    collector.forceSlowRefresh();
                    JSONObject snap = collector.poll(true);
                    sendToJs("onTelemetry", snap.toString());
                } else {
                    JSONObject j = new JSONObject();
                    try {
                        j.put("mode", "NOROOT");
                        j.put("rootOk", false);
                        j.put("rootError", shell.getLastError());
                    } catch (JSONException ignored) {
                    }
                    sendToJs("onTelemetry", j.toString());
                }
                pushStatus();
            }
        });
    }

    private void startPollLoop() {
        pollThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (alive) {
                    long t0 = System.currentTimeMillis();
                    if (!paused && shell.isConnected()) {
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
                            snap.put("meta", meta);
                        } catch (JSONException ignored) {
                        }
                        if (screenOn) {
                            sendToJs("onTelemetry", snap.toString());
                        }
                    }
                    long target = screenOn ? (long) intervalMs : 2000L;
                    if (paused) target = 400L;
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

    private void sendToJs(final String fnName, final String jsonPayload) {
        if (!pageLoaded || webView == null) {
            return;
        }
        final String safePayload = jsonPayload.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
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
        if (shell != null) {
            shell.disconnect();
        }
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    public class Bridge {
        @JavascriptInterface
        public void requestRoot() {
            connectRootAsync();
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
                    SceneOverlayController.setRefreshRate(MainActivity.this, hz);
                    showToast("Refresh rate target: " + hz + " Hz");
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

    @Override protected void onStart() {
        super.onStart();
        android.content.IntentFilter hf = new android.content.IntentFilter(SceneOverlayService.ACTION_HUD_STATE);
        hf.addAction(SceneOverlayService.ACTION_TOUCH_STATE);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(hudStateReceiver, hf, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(hudStateReceiver, hf);
        sceneHudRunning = SceneOverlayService.isHudRunning;
        if (webView != null) webView.post(new Runnable() {
            @Override public void run() {
                if (webView != null)
                    webView.evaluateJavascript("if (window.onHudState) window.onHudState(" + sceneHudRunning + ");", null);
            }
        });
    }

    @Override protected void onStop() {
        try { unregisterReceiver(hudStateReceiver); } catch (Exception ignored) {}
        super.onStop();
    }
}
