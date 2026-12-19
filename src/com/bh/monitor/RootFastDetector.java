package com.bh.monitor;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public final class RootFastDetector {

    private static final String[] SU_CANDIDATES = {
        "/data/adb/ksu/bin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "su"
    };

    private static volatile String cachedSuBinary = null;
    private static volatile boolean lastRootOk = false;
    private static volatile long lastCheckMs = 0L;
    private static final long CACHE_TTL_MS = 1800L;

    private RootFastDetector() {
    }

    public static String findSuBinary() {
        String cached = cachedSuBinary;
        if (cached != null && new File(cached).canExecute()) {
            return cached;
        }
        for (String candidate : SU_CANDIDATES) {
            if ("su".equals(candidate)) {
                return candidate;
            }
            File f = new File(candidate);
            if (f.exists() && f.canExecute()) {
                cachedSuBinary = candidate;
                return candidate;
            }
        }
        return "su";
    }

    public static void invalidateCache() {
        cachedSuBinary = null;
        lastRootOk = false;
        lastCheckMs = 0L;
    }

    public static boolean isRootAvailableFast(boolean forceRefresh) {
        long now = System.currentTimeMillis();
        if (!forceRefresh && (now - lastCheckMs) < CACHE_TTL_MS) {
            return lastRootOk;
        }

        String suBin = findSuBinary();
        Process proc = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(suBin, "-c", "id -u");
            pb.redirectErrorStream(true);
            proc = pb.start();

            boolean finished = proc.waitFor(1200L, TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
                lastRootOk = false;
                lastCheckMs = now;
                return false;
            }

            String out = readAllUtf8(proc.getInputStream()).trim();
            boolean ok = (proc.exitValue() == 0) && "0".equals(out);
            lastRootOk = ok;
            lastCheckMs = now;
            if (!ok) {
                cachedSuBinary = null;
            }
            return ok;
        } catch (Exception e) {
            cachedSuBinary = null;
            lastRootOk = false;
            lastCheckMs = now;
            return false;
        } finally {
            if (proc != null) {
                proc.destroy();
            }
        }
    }

    public static String buildBatchSysfsCommand() {
        return "for p in /sys/class/power_supply/*; do "
                + "[ -d \"$p\" ] || continue; "
                + "echo \"=== ${p##*/} ===\"; "
                + "for f in status health capacity capacity_level charge_type voltage_now voltage_ocv current_now temp charge_control_limit input_current_limit; do "
                + "[ -r \"$p/$f\" ] && printf '%s=%s\\n' \"$f\" \"$(cat \"$p/$f\" 2>/dev/null)\"; "
                + "done; "
                + "done";
    }

    private static String readAllUtf8(InputStream in) {
        if (in == null) {
            return "";
        }
        try {
            return new String(readAllCompat(in), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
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
