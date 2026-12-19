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

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView webView;
    private RootShell shell;
    private TelemetryCollector collector;
    private LogManager logManager;
    private ExecutorService worker;
    private Thread pollThread;

    private volatile boolean alive = false;
    private volatile boolean paused = false;
    private volatile boolean screenOn = true;
    private volatile boolean forceSlow = false;
    private volatile int intervalMs = 250;
    private volatile boolean pageLoaded = false;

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
        collector = new TelemetryCollector(shell);
        logManager = new LogManager(this, shell);
        worker = Executors.newSingleThreadExecutor();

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
                        if (HudService.isRunning()) {
                            updateHud(snap);
                        }
                        try {
                            JSONObject meta = new JSONObject();
                            meta.put("hud", HudService.isRunning());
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

    private void updateHud(JSONObject snap) {
        JSONObject el = snap.optJSONObject("electrical");
        JSONObject ls = snap.optJSONObject("loss");
        JSONObject cap = snap.optJSONObject("capacity");
        String st = snap.optString("status", "");
        double v = el != null ? el.optDouble("v") : 0.0;
        double iMa = el != null ? el.optDouble("iMa") : 0.0;
        double pW = el != null ? el.optDouble("pW") : 0.0;
        double tC = ls != null ? ls.optDouble("tempC") : 0.0;
        double rMohm = ls != null ? ls.optDouble("rMohmEff") : 0.0;
        double soc = cap != null ? cap.optDouble("sys") : 0.0;
        String sign = "Charging".equals(st) ? "+" : ("Discharging".equals(st) ? "-" : "");
        String l1 = String.format(Locale.US, "BAT  %.2fV  %s%.0fmA  %.1fW", v, sign, iMa, pW);
        String l2 = String.format(Locale.US, "%.1f°C  R:%.0fmΩ  %.0f%%", tC, rMohm, soc);
        int color = "Charging".equals(st) ? 0xFF4ADE80 : (tC >= 40.0 ? 0xFFEF4444 : 0xFF22D3EE);
        HudService.updateTelemetry(l1, l2, color);
    }

    private void pushStatus() {
        JSONObject j = new JSONObject();
        try {
            j.put("rootOk", shell.isConnected());
            j.put("rootError", shell.getLastError());
            j.put("uid", shell.getUid());
            j.put("intervalMs", intervalMs);
            j.put("paused", paused);
            j.put("hud", HudService.isRunning());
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
        if (HudService.isRunning()) {
            stopService(new Intent(this, HudService.class));
        }
        if (logManager != null && logManager.isRecording()) {
            logManager.stopCsvRecording();
        }
        if (worker != null) {
            worker.shutdownNow();
        }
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
                    if (HudService.isRunning()) {
                        stopService(new Intent(MainActivity.this, HudService.class));
                        showToast("Mini-HUD dimatikan");
                        pushStatus();
                        return;
                    }
                    if (!Settings.canDrawOverlays(MainActivity.this)) {
                        showToast("Aktifkan izin 'Tampil di atas aplikasi lain' untuk Mini-HUD");
                        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                        return;
                    }
                    Intent svc = new Intent(MainActivity.this, HudService.class);
                    startForegroundService(svc);
                    showToast("Mini-HUD aktif");
                    pushStatus();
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
}
