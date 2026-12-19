package com.bh.monitor;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Safe, bounded diagnostics. Storage writes are confined to the app cache. */
public final class RootDiagnostics {
    private static final int TEST_BYTES = 4 * 1024 * 1024;
    private static final int BLOCK_BYTES = 64 * 1024;

    private RootDiagnostics() {}

    public static String run(Context context, RootShell shell) {
        JSONObject out = new JSONObject();
        try {
            String root = shell != null && shell.connect() ? shell.exec("id -u", 2000L) : "__ERR__:root unavailable";
            out.put("root", root == null ? "" : root.trim());
            String selinux = shell != null && shell.isConnected() ? shell.getSelinux() : "Unavailable";
            out.put("selinux", selinux);
            String probe = shell != null && shell.isConnected()
                ? shell.exec("for d in /sys/devices/system/cpu/cpufreq/policy[0-9]*; do [ -d \"$d\" ] || continue; echo \"$(basename $d)|$(test -r $d/scaling_governor && echo R || echo -)|$(test -w $d/scaling_governor && echo W || echo -)\"; done; test -r /proc/meminfo && echo PROC_MEMINFO_READ_OK; test -r /sys/class/thermal/thermal_zone0/temp && echo THERMAL_READ_OK", 5000L)
                : "__ERR__:root unavailable";
            out.put("sysfsProbe", probe == null ? "" : probe);
            out.put("rootOk", "0".equals(root == null ? "" : root.trim()));

            File test = new File(context.getCacheDir(), "bmp_io_probe.tmp");
            byte[] block = new byte[BLOCK_BYTES];
            for (int i = 0; i < block.length; i++) block[i] = (byte)(i * 31 + 7);
            long writeStart = System.nanoTime();
            try (FileOutputStream fos = new FileOutputStream(test, false)) {
                int remaining = TEST_BYTES;
                while (remaining > 0) {
                    int n = Math.min(remaining, block.length);
                    fos.write(block, 0, n);
                    remaining -= n;
                }
                fos.getFD().sync();
            }
            long writeNs = Math.max(1L, System.nanoTime() - writeStart);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long readStart = System.nanoTime();
            try (FileInputStream fis = new FileInputStream(test)) {
                byte[] buf = new byte[BLOCK_BYTES];
                int n;
                while ((n = fis.read(buf)) != -1) digest.update(buf, 0, n);
            }
            long readNs = Math.max(1L, System.nanoTime() - readStart);
            out.put("bytes", TEST_BYTES);
            out.put("writeMBps", (TEST_BYTES * 1000000000.0 / writeNs) / (1024.0 * 1024.0));
            out.put("readMBps", (TEST_BYTES * 1000000000.0 / readNs) / (1024.0 * 1024.0));
            out.put("sha256", hex(digest.digest()));
            out.put("storageScope", "App-private cache; temporary 4 MiB file; deleted after test");
            //noinspection ResultOfMethodCallIgnored
            test.delete();
            out.put("storageCleanup", !test.exists());
        } catch (Exception e) {
            try { out.put("error", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage())); }
            catch (Exception ignored) {}
        }
        return out.toString();
    }

    private static String hex(byte[] data) {
        StringBuilder b = new StringBuilder(data.length * 2);
        for (byte value : data) b.append(String.format(java.util.Locale.US, "%02x", value & 0xff));
        return b.toString();
    }
}
