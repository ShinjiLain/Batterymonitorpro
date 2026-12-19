package com.bh.monitor;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

public class RootShell {

    private static final ExecutorService EXEC_POOL = Executors.newCachedThreadPool(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "bh-rootshell");
            t.setDaemon(true);
            return t;
        }
    });

    private final Object lock = new Object();
    private Process shellProcess = null;
    private BufferedWriter shellIn = null;
    private BufferedReader shellOut = null;
    private volatile boolean rootAvailable = false;
    private volatile String lastError = "";
    private volatile String cachedUid = null;
    private volatile String cachedUserName = null;
    private volatile String cachedSelinux = null;

    public boolean connect() {
        synchronized (lock) {
            return ensureSessionLocked(3000L);
        }
    }

    public boolean isConnected() {
        return rootAvailable && shellProcess != null && shellProcess.isAlive();
    }

    public void disconnect() {
        resetSession();
    }

    public boolean isRootAvailable() {
        return rootAvailable;
    }

    public String getLastError() {
        return lastError;
    }

    public String getUid() {
        if (!isConnected()) {
            return "";
        }
        if (cachedUid == null || cachedUid.isEmpty()) {
            String out = exec("id -u 2>/dev/null", 1500L);
            if (out != null && !out.startsWith("__ERR__")) {
                cachedUid = out.trim();
            }
        }
        return cachedUid != null ? cachedUid : "0";
    }

    public String getUserName() {
        if (!isConnected()) {
            return "";
        }
        if (cachedUserName == null || cachedUserName.isEmpty()) {
            String out = exec("id -un 2>/dev/null", 1500L);
            if (out != null && !out.startsWith("__ERR__")) {
                cachedUserName = out.trim();
            }
        }
        return cachedUserName != null ? cachedUserName : "root";
    }

    public String getSelinux() {
        if (cachedSelinux == null || cachedSelinux.isEmpty()) {
            String out = exec("getenforce 2>/dev/null", 1500L);
            if (out != null && !out.startsWith("__ERR__")) {
                cachedSelinux = out.trim();
            }
        }
        return cachedSelinux != null ? cachedSelinux : "Unknown";
    }

    public boolean checkRoot(boolean forceRefresh) {
        boolean ok = RootFastDetector.isRootAvailableFast(forceRefresh);
        rootAvailable = ok;
        if (!ok) {
            lastError = "Cannot run su or permission denied";
            closeSessionLocked();
        } else {
            lastError = "";
        }
        return ok;
    }

    public void resetSession() {
        synchronized (lock) {
            RootFastDetector.invalidateCache();
            closeSessionLocked();
            rootAvailable = false;
        }
    }

    public String exec(final String command, long timeoutMs) {
        if (command == null || command.trim().isEmpty()) {
            return "";
        }
        long effectiveTimeout = timeoutMs > 0L ? timeoutMs : 4000L;

        synchronized (lock) {
            if (!ensureSessionLocked(effectiveTimeout)) {
                return "__ERR__:" + (lastError.isEmpty() ? "su unavailable" : lastError);
            }

            final String marker = "__BH_END_" + UUID.randomUUID().toString().replace("-", "") + "__";
            Future<String> future = EXEC_POOL.submit(new Callable<String>() {
                @Override
                public String call() throws Exception {
                    shellIn.write(command);
                    shellIn.newLine();
                    shellIn.write("echo " + marker + ":$?");
                    shellIn.newLine();
                    shellIn.flush();

                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = shellOut.readLine()) != null) {
                        int idx = line.indexOf(marker + ":");
                        if (idx >= 0) {
                            String prefix = line.substring(0, idx);
                            if (!prefix.isEmpty()) {
                                sb.append(prefix).append('\n');
                            }
                            String codeStr = line.substring(idx + marker.length() + 1).trim();
                            int exitCode = parseExitCode(codeStr);
                            if (exitCode != 0 && sb.length() == 0) {
                                return "__ERR__:exit=" + exitCode;
                            }
                            return sb.toString().trim();
                        }
                        sb.append(line).append('\n');
                    }
                    return "__ERR__:EOF";
                }
            });

            try {
                String result = future.get(effectiveTimeout, TimeUnit.MILLISECONDS);
                if (result != null && result.startsWith("__ERR__:EOF")) {
                    closeSessionLocked();
                    return execOnceFallback(command, effectiveTimeout);
                }
                return result != null ? result : "";
            } catch (Exception e) {
                future.cancel(true);
                closeSessionLocked();
                lastError = e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "perintah root melewati batas waktu" : e.getMessage());
                return "__ERR__:" + lastError;
            }
        }
    }

    public String readPowerSupplyBatch() {
        return exec(RootFastDetector.buildBatchSysfsCommand(), 2500L);
    }

    private boolean ensureSessionLocked(long timeoutMs) {
        if (shellProcess != null && shellProcess.isAlive() && shellIn != null && shellOut != null) {
            rootAvailable = true;
            return true;
        }
        closeSessionLocked();

        if (!RootFastDetector.isRootAvailableFast(false) && !RootFastDetector.isRootAvailableFast(true)) {
            rootAvailable = false;
            lastError = "Cannot run program \"su\": Permission denied";
            return false;
        }

        final String suBin = RootFastDetector.findSuBinary();
        Future<Boolean> startFuture = EXEC_POOL.submit(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                ProcessBuilder pb = new ProcessBuilder(suBin);
                pb.redirectErrorStream(true);
                Process p = pb.start();
                BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));

                String probeMarker = "__BH_READY__";
                bw.write("id -u; echo " + probeMarker);
                bw.newLine();
                bw.flush();

                String uid = null;
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (probeMarker.equals(trimmed)) {
                        break;
                    }
                    if (!trimmed.isEmpty()) {
                        uid = trimmed;
                    }
                }
                if (!"0".equals(uid)) {
                    p.destroyForcibly();
                    return Boolean.FALSE;
                }
                shellProcess = p;
                shellIn = bw;
                shellOut = br;
                return Boolean.TRUE;
            }
        });

        try {
            Boolean ok = startFuture.get(Math.min(Math.max(timeoutMs, 1500L), 5000L), TimeUnit.MILLISECONDS);
            boolean granted = Boolean.TRUE.equals(ok);
            rootAvailable = granted;
            if (!granted) {
                lastError = "su session did not return UID 0";
            } else {
                lastError = "";
            }
            return granted;
        } catch (Exception e) {
            startFuture.cancel(true);
            closeSessionLocked();
            rootAvailable = false;
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return false;
        }
    }

    private String execOnceFallback(String command, long timeoutMs) {
        String suBin = RootFastDetector.findSuBinary();
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(suBin, "-c", command);
            pb.redirectErrorStream(true);
            p = pb.start();
            boolean ok = p.waitFor(Math.min(Math.max(timeoutMs, 1500L), 5000L), TimeUnit.MILLISECONDS);
            if (!ok) {
                p.destroyForcibly();
                return "__ERR__:timeout";
            }
            String out = new String(readAllCompat(p.getInputStream()), StandardCharsets.UTF_8).trim();
            if (p.exitValue() != 0 && out.isEmpty()) {
                return "__ERR__:exit=" + p.exitValue();
            }
            return out;
        } catch (Exception e) {
            return "__ERR__:" + e.getClass().getSimpleName();
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    private void closeSessionLocked() {
        cachedUid = null;
        cachedUserName = null;
        cachedSelinux = null;
        try {
            if (shellIn != null) {
                shellIn.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (shellOut != null) {
                shellOut.close();
            }
        } catch (Exception ignored) {
        }
        if (shellProcess != null) {
            shellProcess.destroyForcibly();
        }
        shellIn = null;
        shellOut = null;
        shellProcess = null;
    }

    private static int parseExitCode(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (Exception e) {
            return 1;
        }
    }

    private static byte[] readAllCompat(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
