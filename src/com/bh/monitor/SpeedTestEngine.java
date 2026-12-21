package com.bh.monitor;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Native HTTPS network speed test engine inspired by Fast.com & Google Speed Test.
 * Runs outside the locked-down WebView so WebView origin/file hardening remains intact.
 */
public final class SpeedTestEngine {
    public interface Listener {
        void onUpdate(String jsonPayload);
    }

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int IO_BUFFER_BYTES = 32 * 1024;
    private static final long UI_TICK_MS = 160L;

    private final Context appContext;
    private final Listener listener;
    private final String userAgent;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final List<HttpURLConnection> activeConnections =
            new CopyOnWriteArrayList<HttpURLConnection>();
    private volatile Thread runnerThread;

    public SpeedTestEngine(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        this.userAgent = buildUserAgent(this.appContext);
    }

    public boolean isRunning() {
        return running.get();
    }

    public void start(final String profileId, final String customBaseUrl) {
        if (!running.compareAndSet(false, true)) {
            emitError("Pengujian kecepatan sedang berjalan.", "");
            return;
        }
        cancelled.set(false);
        activeConnections.clear();

        final SpeedTestPolicy.Profile profile = SpeedTestPolicy.resolveProfile(profileId);
        final String baseUrl = SpeedTestPolicy.normalizeBaseUrl(customBaseUrl);
        if (!SpeedTestPolicy.isValidHttpsEndpoint(baseUrl)) {
            running.set(false);
            emitError("Endpoint kustom harus berupa URL HTTPS publik yang valid (tanpa query/localhost/IP privat).", baseUrl);
            return;
        }

        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    runSequence(profile, baseUrl);
                } catch (Exception err) {
                    if (!cancelled.get()) {
                        String detail = err.getMessage() == null ? err.getClass().getSimpleName() : err.getMessage();
                        emitError("Speed test gagal: " + detail, baseUrl);
                    } else {
                        emitCancelled(baseUrl);
                    }
                } finally {
                    closeAllConnections();
                    running.set(false);
                    runnerThread = null;
                }
            }
        }, "bmp-speedtest");
        t.setDaemon(true);
        runnerThread = t;
        t.start();
    }

    public void cancel() {
        cancelled.set(true);
        closeAllConnections();
        Thread t = runnerThread;
        if (t != null) t.interrupt();
    }

    private void runSequence(SpeedTestPolicy.Profile profile, String baseUrl) throws Exception {
        NetMeta meta = inspectNetwork();
        String host = new URL(baseUrl).getHost();
        final AtomicReference<String> serverPop = new AtomicReference<String>("");
        final List<Double> pingSamples = Collections.synchronizedList(new ArrayList<Double>());
        final List<Double> dlLoadedSamples = Collections.synchronizedList(new ArrayList<Double>());
        final List<Double> ulLoadedSamples = Collections.synchronizedList(new ArrayList<Double>());

        if (!meta.connected) {
            emitError("Tidak ada koneksi internet aktif.", baseUrl);
            return;
        }

        // Phase 1: Ping & Jitter (unloaded TTFB)
        emitProgress("ping", 0.03, 0.0, 0.0, 0.0, -1.0, -1.0, -1.0, 0.0,
                0L, host, serverPop.get(), meta, profile, "Mengukur latensi & jitter...");

        for (int i = 0; i < SpeedTestPolicy.PING_WARMUP_COUNT; i++) {
            if (cancelled.get()) { emitCancelled(baseUrl); return; }
            probePingMs(baseUrl, serverPop);
        }
        int pingOk = 0;
        for (int i = 0; i < SpeedTestPolicy.PING_SAMPLE_COUNT; i++) {
            if (cancelled.get()) { emitCancelled(baseUrl); return; }
            double rtt = probePingMs(baseUrl, serverPop);
            if (rtt >= 0.0) {
                pingSamples.add(rtt);
                pingOk++;
            }
            double[] arr = toDoubleArray(pingSamples);
            double frac = 0.03 + 0.14 * ((i + 1) / (double) SpeedTestPolicy.PING_SAMPLE_COUNT);
            emitProgress("ping", frac, 0.0, 0.0, 0.0,
                    SpeedTestPolicy.medianMs(arr), -1.0, -1.0, SpeedTestPolicy.jitterMs(arr),
                    0L, host, serverPop.get(), meta, profile,
                    "Mengukur latensi (" + (i + 1) + "/" + SpeedTestPolicy.PING_SAMPLE_COUNT + ")...");
        }
        if (pingOk == 0) {
            emitError("Server speed test tidak dapat dijangkau (" + host + ").", baseUrl);
            return;
        }

        double[] pingArr = toDoubleArray(pingSamples);
        double unloadedPing = SpeedTestPolicy.medianMs(pingArr);
        double minPing = SpeedTestPolicy.minMs(pingArr);
        double jitter = SpeedTestPolicy.jitterMs(pingArr);

        // Phase 2: Parallel Download + Loaded Latency probe
        final AtomicLong dlBytes = new AtomicLong(0L);
        final AtomicLong dlWarmupBytes = new AtomicLong(0L);
        final AtomicBoolean dlActive = new AtomicBoolean(true);
        final long dlStartNs = System.nanoTime();
        final AtomicLong dlMeasureStartNs = new AtomicLong(0L);
        final long dlDeadlineNs = dlStartNs + profile.downDurationMs * 1_000_000L;

        List<Thread> dlWorkers = new ArrayList<Thread>();
        for (int i = 0; i < profile.downStreams; i++) {
            Thread w = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] buf = new byte[IO_BUFFER_BYTES];
                    while (!cancelled.get() && dlActive.get() && System.nanoTime() < dlDeadlineNs) {
                        HttpURLConnection conn = null;
                        InputStream in = null;
                        try {
                            conn = openConnection(SpeedTestPolicy.buildDownloadUrl(baseUrl, profile.downChunkBytes));
                            conn.setRequestMethod("GET");
                            int code = conn.getResponseCode();
                            if (code < 200 || code >= 300) {
                                Thread.sleep(150L);
                                continue;
                            }
                            captureServerPop(conn, serverPop);
                            in = conn.getInputStream();
                            int n;
                            while (!cancelled.get() && dlActive.get() && System.nanoTime() < dlDeadlineNs
                                    && (n = in.read(buf)) != -1) {
                                if (n > 0) {
                                    dlBytes.addAndGet(n);
                                    if (dlMeasureStartNs.get() > 0L) {
                                        dlWarmupBytes.addAndGet(n);
                                    }
                                }
                            }
                        } catch (Exception ignored) {
                            if (cancelled.get()) break;
                        } finally {
                            quietClose(in);
                            unregisterAndDisconnect(conn);
                        }
                    }
                }
            }, "bmp-st-dl-" + i);
            w.setDaemon(true);
            dlWorkers.add(w);
            w.start();
        }

        Thread dlProbe = spawnLoadedProbe(baseUrl, dlActive, dlLoadedSamples, serverPop, 750L);

        double liveDlMbps = 0.0;
        double lastDlMbps = 0.0;
        long prevDlBytes = 0L;
        long prevDlNs = dlStartNs;
        while (!cancelled.get() && System.nanoTime() < dlDeadlineNs) {
            Thread.sleep(UI_TICK_MS);
            long nowNs = System.nanoTime();
            long elapsedNs = nowNs - dlStartNs;
            if (dlMeasureStartNs.get() == 0L && elapsedNs >= SpeedTestPolicy.WARMUP_NANOS) {
                dlMeasureStartNs.set(nowNs);
            }
            long curBytes = dlBytes.get();
            double instMbps = SpeedTestPolicy.computeMbps(curBytes - prevDlBytes, nowNs - prevDlNs);
            liveDlMbps = lastDlMbps <= 0.0 ? instMbps : (lastDlMbps * 0.55 + instMbps * 0.45);
            lastDlMbps = liveDlMbps;
            prevDlBytes = curBytes;
            prevDlNs = nowNs;

            double dlLoaded = SpeedTestPolicy.medianMs(toDoubleArray(dlLoadedSamples));
            double frac = 0.17 + 0.41 * Math.min(1.0, elapsedNs / (profile.downDurationMs * 1_000_000.0));
            emitProgress("download", frac, liveDlMbps, liveDlMbps, 0.0,
                    unloadedPing, dlLoaded, -1.0, jitter,
                    curBytes, host, serverPop.get(), meta, profile, "Menguji kecepatan unduh...");
        }

        dlActive.set(false);
        closeAllConnections();
        joinQuietly(dlWorkers, 1200L);
        joinQuietly(Collections.singletonList(dlProbe), 600L);
        if (cancelled.get()) { emitCancelled(baseUrl); return; }

        long dlMeasureStart = dlMeasureStartNs.get();
        double finalDlMbps = dlMeasureStart > 0L
                ? SpeedTestPolicy.computeMbps(dlWarmupBytes.get(), System.nanoTime() - dlMeasureStart)
                : SpeedTestPolicy.computeMbps(dlBytes.get(), System.nanoTime() - dlStartNs);
        double dlLoadedPing = SpeedTestPolicy.medianMs(toDoubleArray(dlLoadedSamples));

        // Phase 3: Parallel Upload + Loaded Latency probe
        final byte[] uploadPayload = new byte[profile.upChunkBytes];
        SpeedTestPolicy.fillTestPayload(uploadPayload);

        final AtomicLong ulBytes = new AtomicLong(0L);
        final AtomicLong ulWarmupBytes = new AtomicLong(0L);
        final AtomicBoolean ulActive = new AtomicBoolean(true);
        final long ulStartNs = System.nanoTime();
        final AtomicLong ulMeasureStartNs = new AtomicLong(0L);
        final long ulDeadlineNs = ulStartNs + profile.upDurationMs * 1_000_000L;

        List<Thread> ulWorkers = new ArrayList<Thread>();
        for (int i = 0; i < profile.upStreams; i++) {
            Thread w = new Thread(new Runnable() {
                @Override public void run() {
                    while (!cancelled.get() && ulActive.get() && System.nanoTime() < ulDeadlineNs) {
                        HttpURLConnection conn = null;
                        OutputStream out = null;
                        InputStream in = null;
                        try {
                            conn = openConnection(SpeedTestPolicy.buildUploadUrl(baseUrl));
                            conn.setRequestMethod("POST");
                            conn.setDoOutput(true);
                            conn.setRequestProperty("Content-Type", "application/octet-stream");
                            conn.setFixedLengthStreamingMode(uploadPayload.length);
                            out = conn.getOutputStream();
                            int offset = 0;
                            while (offset < uploadPayload.length && !cancelled.get() && ulActive.get()
                                    && System.nanoTime() < ulDeadlineNs) {
                                int len = Math.min(IO_BUFFER_BYTES, uploadPayload.length - offset);
                                out.write(uploadPayload, offset, len);
                                offset += len;
                                ulBytes.addAndGet(len);
                                if (ulMeasureStartNs.get() > 0L) {
                                    ulWarmupBytes.addAndGet(len);
                                }
                            }
                            out.flush();
                            if (offset == uploadPayload.length && !cancelled.get() && ulActive.get()) {
                                int code = conn.getResponseCode();
                                if (code >= 200 && code < 300) {
                                    captureServerPop(conn, serverPop);
                                }
                                in = conn.getInputStream();
                                byte[] drain = new byte[512];
                                while (in.read(drain) != -1) {
                                    // drain response body for connection reuse
                                }
                            }
                        } catch (Exception ignored) {
                            if (cancelled.get()) break;
                        } finally {
                            quietClose(out);
                            quietClose(in);
                            unregisterAndDisconnect(conn);
                        }
                    }
                }
            }, "bmp-st-ul-" + i);
            w.setDaemon(true);
            ulWorkers.add(w);
            w.start();
        }

        Thread ulProbe = spawnLoadedProbe(baseUrl, ulActive, ulLoadedSamples, serverPop, 850L);

        double liveUlMbps = 0.0;
        double lastUlMbps = 0.0;
        long prevUlBytes = 0L;
        long prevUlNs = ulStartNs;
        while (!cancelled.get() && System.nanoTime() < ulDeadlineNs) {
            Thread.sleep(UI_TICK_MS);
            long nowNs = System.nanoTime();
            long elapsedNs = nowNs - ulStartNs;
            if (ulMeasureStartNs.get() == 0L && elapsedNs >= SpeedTestPolicy.WARMUP_NANOS) {
                ulMeasureStartNs.set(nowNs);
            }
            long curBytes = ulBytes.get();
            double instMbps = SpeedTestPolicy.computeMbps(curBytes - prevUlBytes, nowNs - prevUlNs);
            liveUlMbps = lastUlMbps <= 0.0 ? instMbps : (lastUlMbps * 0.55 + instMbps * 0.45);
            lastUlMbps = liveUlMbps;
            prevUlBytes = curBytes;
            prevUlNs = nowNs;

            double ulLoaded = SpeedTestPolicy.medianMs(toDoubleArray(ulLoadedSamples));
            double frac = 0.58 + 0.40 * Math.min(1.0, elapsedNs / (profile.upDurationMs * 1_000_000.0));
            emitProgress("upload", frac, liveUlMbps, finalDlMbps, liveUlMbps,
                    unloadedPing, dlLoadedPing, ulLoaded, jitter,
                    dlBytes.get() + curBytes, host, serverPop.get(), meta, profile,
                    "Menguji kecepatan unggah...");
        }

        ulActive.set(false);
        closeAllConnections();
        joinQuietly(ulWorkers, 1200L);
        joinQuietly(Collections.singletonList(ulProbe), 600L);
        if (cancelled.get()) { emitCancelled(baseUrl); return; }

        long ulMeasureStart = ulMeasureStartNs.get();
        double finalUlMbps = ulMeasureStart > 0L
                ? SpeedTestPolicy.computeMbps(ulWarmupBytes.get(), System.nanoTime() - ulMeasureStart)
                : SpeedTestPolicy.computeMbps(ulBytes.get(), System.nanoTime() - ulStartNs);
        double ulLoadedPing = SpeedTestPolicy.medianMs(toDoubleArray(ulLoadedSamples));
        long totalBytes = dlBytes.get() + ulBytes.get();

        // Final summary event
        try {
            JSONObject out = buildBasePayload("done", 1.0, finalDlMbps, finalDlMbps, finalUlMbps,
                    unloadedPing, dlLoadedPing, ulLoadedPing, jitter, totalBytes, host,
                    serverPop.get(), meta, profile, "Selesai");
            out.put("minPingMs", round2(minPing));
            out.put("dlBytes", dlBytes.get());
            out.put("ulBytes", ulBytes.get());
            out.put("ts", System.currentTimeMillis());
            JSONArray pings = new JSONArray();
            for (double v : pingArr) pings.put(round2(v));
            out.put("pingSamples", pings);
            emit(out.toString());
        } catch (Exception ignored) {}
    }

    private Thread spawnLoadedProbe(final String baseUrl, final AtomicBoolean active,
                                    final List<Double> samples,
                                    final AtomicReference<String> serverPop,
                                    final long intervalMs) {
        Thread probe = new Thread(new Runnable() {
            @Override public void run() {
                while (!cancelled.get() && active.get()) {
                    double rtt = probePingMs(baseUrl, serverPop);
                    if (rtt >= 0.0) samples.add(rtt);
                    try {
                        Thread.sleep(intervalMs);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
        }, "bmp-st-probe");
        probe.setDaemon(true);
        probe.start();
        return probe;
    }

    private double probePingMs(String baseUrl, AtomicReference<String> serverPop) {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = openConnection(SpeedTestPolicy.buildDownloadUrl(baseUrl, 0));
            conn.setRequestMethod("GET");
            long t0 = System.nanoTime();
            int code = conn.getResponseCode();
            long elapsedNs = System.nanoTime() - t0;
            captureServerPop(conn, serverPop);
            in = conn.getInputStream();
            while (in.read() != -1) {
                // drain empty body
            }
            if (code >= 200 && code < 300) {
                return elapsedNs / 1_000_000.0;
            }
        } catch (Exception ignored) {
            return -1.0;
        } finally {
            quietClose(in);
            unregisterAndDisconnect(conn);
        }
        return -1.0;
    }

    private HttpURLConnection openConnection(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setUseCaches(false);
        conn.setRequestProperty("Cache-Control", "no-store");
        conn.setRequestProperty("User-Agent", userAgent);
        activeConnections.add(conn);
        return conn;
    }

    private void captureServerPop(HttpURLConnection conn, AtomicReference<String> serverPop) {
        if (conn == null || !serverPop.get().isEmpty()) return;
        String pop = SpeedTestPolicy.parseCfPop(conn.getHeaderField("cf-ray"));
        if (!pop.isEmpty()) serverPop.compareAndSet("", pop);
    }

    private void unregisterAndDisconnect(HttpURLConnection conn) {
        if (conn == null) return;
        activeConnections.remove(conn);
        try { conn.disconnect(); } catch (Exception ignored) {}
    }

    private void closeAllConnections() {
        for (HttpURLConnection conn : activeConnections) {
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
        activeConnections.clear();
    }

    private void emitProgress(String phase, double progress, double currentMbps,
                              double dlMbps, double ulMbps, double pingMs,
                              double dlLoadedMs, double ulLoadedMs, double jitterMs,
                              long totalBytes, String host, String pop, NetMeta meta,
                              SpeedTestPolicy.Profile profile, String message) {
        try {
            JSONObject obj = buildBasePayload(phase, progress, currentMbps, dlMbps, ulMbps,
                    pingMs, dlLoadedMs, ulLoadedMs, jitterMs, totalBytes, host, pop, meta, profile, message);
            emit(obj.toString());
        } catch (Exception ignored) {}
    }

    private JSONObject buildBasePayload(String phase, double progress, double currentMbps,
                                        double dlMbps, double ulMbps, double pingMs,
                                        double dlLoadedMs, double ulLoadedMs, double jitterMs,
                                        long totalBytes, String host, String pop, NetMeta meta,
                                        SpeedTestPolicy.Profile profile, String message) throws Exception {
        JSONObject out = new JSONObject();
        out.put("phase", phase);
        out.put("progress", Math.max(0.0, Math.min(1.0, progress)));
        out.put("currentMbps", round2(currentMbps));
        out.put("dlMbps", round2(dlMbps));
        out.put("ulMbps", round2(ulMbps));
        out.put("pingMs", pingMs >= 0.0 ? round2(pingMs) : JSONObject.NULL);
        out.put("dlLoadedMs", dlLoadedMs >= 0.0 ? round2(dlLoadedMs) : JSONObject.NULL);
        out.put("ulLoadedMs", ulLoadedMs >= 0.0 ? round2(ulLoadedMs) : JSONObject.NULL);
        out.put("jitterMs", round2(jitterMs));
        out.put("totalBytes", totalBytes);
        out.put("serverHost", host);
        out.put("serverPop", pop == null ? "" : pop);
        out.put("networkType", meta.type);
        out.put("metered", meta.metered);
        out.put("linkDownMbps", meta.linkDownMbps > 0 ? round2(meta.linkDownMbps) : JSONObject.NULL);
        out.put("profile", profile.id);
        out.put("profileLabel", profile.label);
        out.put("message", message);
        return out;
    }

    private void emitError(String message, String baseUrl) {
        try {
            JSONObject out = new JSONObject();
            out.put("phase", "error");
            out.put("message", message);
            out.put("serverHost", baseUrl == null ? "" : baseUrl);
            emit(out.toString());
        } catch (Exception ignored) {}
    }

    private void emitCancelled(String baseUrl) {
        try {
            JSONObject out = new JSONObject();
            out.put("phase", "cancelled");
            out.put("message", "Pengujian dibatalkan.");
            out.put("serverHost", baseUrl == null ? "" : baseUrl);
            emit(out.toString());
        } catch (Exception ignored) {}
    }

    private void emit(String json) {
        if (listener != null) listener.onUpdate(json);
    }

    private NetMeta inspectNetwork() {
        NetMeta meta = new NetMeta();
        try {
            ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return meta;
            if (Build.VERSION.SDK_INT >= 23) {
                Network active = cm.getActiveNetwork();
                if (active == null) return meta;
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps == null) return meta;
                meta.connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                meta.metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) meta.type = "Wi-Fi";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) meta.type = "Seluler";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) meta.type = "Ethernet";
                else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) meta.type = "VPN";
                else meta.type = "Online";
                int downKbps = caps.getLinkDownstreamBandwidthKbps();
                if (downKbps > 0) meta.linkDownMbps = downKbps / 1000.0;
            }
        } catch (Exception ignored) {}
        return meta;
    }

    private static final class NetMeta {
        boolean connected = false;
        boolean metered = false;
        String type = "Offline";
        double linkDownMbps = -1.0;
    }

    private static double[] toDoubleArray(List<Double> list) {
        synchronized (list) {
            double[] arr = new double[list.size()];
            for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
            return arr;
        }
    }

    private static double round2(double value) {
        if (!Double.isFinite(value)) return 0.0;
        return Math.round(value * 100.0) / 100.0;
    }

    private static void joinQuietly(List<Thread> threads, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        for (Thread t : threads) {
            if (t == null) continue;
            long wait = Math.max(10L, deadline - System.currentTimeMillis());
            try { t.join(wait); } catch (InterruptedException ignored) { break; }
        }
    }

    private static void quietClose(java.io.Closeable closeable) {
        if (closeable == null) return;
        try { closeable.close(); } catch (Exception ignored) {}
    }

    private static String buildUserAgent(Context context) {
        String ver = "3.7.7";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null && info.versionName != null) ver = info.versionName;
        } catch (Exception ignored) {}
        return "BatteryMonitorPro/" + ver + " (Android SpeedTest)";
    }
}
