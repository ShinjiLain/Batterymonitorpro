package com.bh.monitor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Guarded Root App Standby & Background Optimizer.
 *
 * Inspects third-party packages and lets the user adjust Android standby
 * buckets, RUN_IN_BACKGROUND appop restrictions, or force-stop misbehaving
 * apps. Every mutating action validates inputs via AppPowerPolicy, verifies
 * read-back, and records original values in session memory for restore.
 */
public final class AppPowerController {
    private static final int MAX_SCAN_APPS = 40;

    private final RootShell shell;
    private final Map<String, String> bucketBackups = new LinkedHashMap<String, String>();
    private final Map<String, String> bgOpBackups = new LinkedHashMap<String, String>();

    public AppPowerController(RootShell rootShell) {
        if (rootShell == null) {
            throw new IllegalArgumentException("RootShell required");
        }
        this.shell = rootShell;
    }

    public synchronized String scan(String rawFilter) {
        JSONObject out = new JSONObject();
        try {
            if (!shell.connect()) {
                out.put("ok", false);
                out.put("error", "Akses root diperlukan untuk membaca & mengatur App Standby / Background ops.");
                return out.toString();
            }

            String safeFilter = AppPowerPolicy.sanitizeFilter(rawFilter);
            String listRaw = shell.exec("pm list packages -3 2>/dev/null | sed 's/^package://' | sort", 6000L);
            if (listRaw == null || listRaw.startsWith("__ERR__")) {
                out.put("ok", false);
                out.put("error", "Gagal membaca daftar paket aplikasi.");
                return out.toString();
            }

            String[] allLines = listRaw.split("\\r?\\n");
            int totalMatched = 0;
            StringBuilder batchCmd = new StringBuilder();
            int queued = 0;

            for (String line : allLines) {
                String pkg = line.trim();
                if (!AppPowerPolicy.isValidPackage(pkg) || AppPowerPolicy.isProtectedPackage(pkg)) {
                    continue;
                }
                if (!safeFilter.isEmpty() && !pkg.toLowerCase(Locale.US).contains(safeFilter)) {
                    continue;
                }
                totalMatched++;
                if (queued >= MAX_SCAN_APPS) {
                    continue;
                }
                String qPkg = AppPowerPolicy.shQuote(pkg);
                batchCmd.append("b=$(am get-standby-bucket ").append(qPkg).append(" 2>/dev/null | sed '/^$/d' | head -n 1); ");
                batchCmd.append("op=$(appops get ").append(qPkg).append(" RUN_IN_BACKGROUND 2>/dev/null | sed '/^$/d' | head -n 1); ");
                batchCmd.append("printf 'APP|%s|%s|%s\\n' ").append(qPkg).append(" \"$b\" \"$op\"; ");
                queued++;
            }

            JSONArray apps = new JSONArray();
            if (queued > 0) {
                String inspectRaw = shell.exec(batchCmd.toString(), 15000L);
                if (inspectRaw != null && !inspectRaw.startsWith("__ERR__")) {
                    for (String line : inspectRaw.split("\\r?\\n")) {
                        if (!line.startsWith("APP|")) continue;
                        String[] parts = line.split("\\|", -1);
                        if (parts.length < 4) continue;
                        JSONObject item = new JSONObject();
                        item.put("pkg", parts[1].trim());
                        item.put("bucket", AppPowerPolicy.normalizeBucket(parts[2]));
                        item.put("runBg", AppPowerPolicy.normalizeAppOpMode(parts[3]));
                        apps.put(item);
                    }
                }
            }

            out.put("ok", true);
            out.put("apps", apps);
            out.put("shown", apps.length());
            out.put("totalMatched", totalMatched);
            out.put("capped", totalMatched > MAX_SCAN_APPS);
            out.put("backupCount", bucketBackups.size() + bgOpBackups.size());
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("error", e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    public synchronized String setStandbyBucket(String pkg, String bucket) {
        if (!AppPowerPolicy.isValidPackage(pkg) || AppPowerPolicy.isProtectedPackage(pkg)) {
            return errorJson("Paket tidak valid atau dilindungi.");
        }
        String target = bucket == null ? "" : bucket.trim().toLowerCase(Locale.US);
        if (!AppPowerPolicy.isAllowedBucket(target)) {
            return errorJson("Bucket standby tidak valid: " + bucket);
        }
        if (!shell.connect()) {
            return errorJson("Akses root tidak tersedia.");
        }

        String qPkg = AppPowerPolicy.shQuote(pkg);
        String oldRaw = shell.exec("am get-standby-bucket " + qPkg + " 2>/dev/null | sed '/^$/d' | head -n 1", 2500L);
        String oldBucket = AppPowerPolicy.normalizeBucket(oldRaw);
        if (!bucketBackups.containsKey(pkg) && AppPowerPolicy.isAllowedBucket(oldBucket)) {
            bucketBackups.put(pkg, oldBucket);
        }

        String writeOut = shell.exec(
                "am set-standby-bucket " + qPkg + " " + AppPowerPolicy.shQuote(target)
                        + " 2>&1 && printf '\\nRB=%s\\n' \"$(am get-standby-bucket " + qPkg + " 2>/dev/null | sed '/^$/d' | head -n 1)\"",
                4000L);
        String readBack = AppPowerPolicy.normalizeBucket(AppPowerPolicy.extractReadBack(writeOut));
        boolean ok = target.equals(readBack);
        JSONObject out = new JSONObject();
        try {
            out.put("ok", ok);
            out.put("action", "standby_bucket");
            out.put("pkg", pkg);
            out.put("expected", target);
            out.put("readBack", readBack);
            out.put("message", ok
                    ? (pkg + " → bucket " + target)
                    : ("Gagal mengubah bucket " + pkg + " (read-back: " + readBack + ")"));
        } catch (Exception ignored) {}
        return out.toString();
    }

    public synchronized String setRunInBackground(String pkg, boolean allow) {
        if (!AppPowerPolicy.isValidPackage(pkg) || AppPowerPolicy.isProtectedPackage(pkg)) {
            return errorJson("Paket tidak valid atau dilindungi.");
        }
        if (!shell.connect()) {
            return errorJson("Akses root tidak tersedia.");
        }

        String qPkg = AppPowerPolicy.shQuote(pkg);
        String target = allow ? "allow" : "ignore";
        String oldRaw = shell.exec("appops get " + qPkg + " RUN_IN_BACKGROUND 2>/dev/null | sed '/^$/d' | head -n 1", 2500L);
        String oldMode = AppPowerPolicy.normalizeAppOpMode(oldRaw);
        if (!bgOpBackups.containsKey(pkg)
                && ("allow".equals(oldMode) || "ignore".equals(oldMode) || "deny".equals(oldMode))) {
            bgOpBackups.put(pkg, oldMode);
        }

        String writeOut = shell.exec(
                "appops set " + qPkg + " RUN_IN_BACKGROUND " + target
                        + " 2>&1 && printf '\\nRB=%s\\n' \"$(appops get " + qPkg + " RUN_IN_BACKGROUND 2>/dev/null | sed '/^$/d' | head -n 1)\"",
                4000L);
        String readBack = AppPowerPolicy.normalizeAppOpMode(AppPowerPolicy.extractReadBack(writeOut));
        boolean ok = target.equals(readBack);
        JSONObject out = new JSONObject();
        try {
            out.put("ok", ok);
            out.put("action", "run_in_background");
            out.put("pkg", pkg);
            out.put("expected", target);
            out.put("readBack", readBack);
            out.put("message", ok
                    ? (pkg + " → RUN_IN_BACKGROUND=" + target)
                    : ("Gagal mengubah appop " + pkg + " (read-back: " + readBack + ")"));
        } catch (Exception ignored) {}
        return out.toString();
    }

    public synchronized String forceStop(String pkg) {
        if (!AppPowerPolicy.isValidPackage(pkg) || AppPowerPolicy.isProtectedPackage(pkg)) {
            return errorJson("Paket tidak valid atau dilindungi.");
        }
        if (!shell.connect()) {
            return errorJson("Akses root tidak tersedia.");
        }
        String res = shell.exec("am force-stop " + AppPowerPolicy.shQuote(pkg) + " 2>&1", 4000L);
        boolean ok = res != null && !res.startsWith("__ERR__");
        JSONObject out = new JSONObject();
        try {
            out.put("ok", ok);
            out.put("action", "force_stop");
            out.put("pkg", pkg);
            out.put("message", ok ? ("Aplikasi dihentikan: " + pkg) : "Force-stop gagal.");
        } catch (Exception ignored) {}
        return out.toString();
    }

    public synchronized String restoreAll() {
        if (!shell.connect()) {
            return errorJson("Akses root tidak tersedia.");
        }
        int restored = 0;
        StringBuilder report = new StringBuilder();

        Map<String, String> bSnap = new LinkedHashMap<String, String>(bucketBackups);
        for (Map.Entry<String, String> entry : bSnap.entrySet()) {
            String pkg = entry.getKey();
            String oldBucket = entry.getValue();
            String qPkg = AppPowerPolicy.shQuote(pkg);
            String res = shell.exec(
                    "am set-standby-bucket " + qPkg + " " + AppPowerPolicy.shQuote(oldBucket)
                            + " 2>/dev/null && printf '\\nRB=%s\\n' \"$(am get-standby-bucket " + qPkg + " 2>/dev/null | sed '/^$/d' | head -n 1)\"",
                    3500L);
            if (oldBucket.equals(AppPowerPolicy.normalizeBucket(AppPowerPolicy.extractReadBack(res)))) {
                bucketBackups.remove(pkg);
                restored++;
                report.append("BUCKET_OK|").append(pkg).append('=').append(oldBucket).append('\n');
            } else {
                report.append("BUCKET_FAIL|").append(pkg).append('=').append(oldBucket).append('\n');
            }
        }

        Map<String, String> opSnap = new LinkedHashMap<String, String>(bgOpBackups);
        for (Map.Entry<String, String> entry : opSnap.entrySet()) {
            String pkg = entry.getKey();
            String oldMode = entry.getValue();
            String qPkg = AppPowerPolicy.shQuote(pkg);
            String res = shell.exec(
                    "appops set " + qPkg + " RUN_IN_BACKGROUND " + AppPowerPolicy.shQuote(oldMode)
                            + " 2>/dev/null && printf '\\nRB=%s\\n' \"$(appops get " + qPkg + " RUN_IN_BACKGROUND 2>/dev/null | sed '/^$/d' | head -n 1)\"",
                    3500L);
            if (oldMode.equals(AppPowerPolicy.normalizeAppOpMode(AppPowerPolicy.extractReadBack(res)))) {
                bgOpBackups.remove(pkg);
                restored++;
                report.append("BGOP_OK|").append(pkg).append('=').append(oldMode).append('\n');
            } else {
                report.append("BGOP_FAIL|").append(pkg).append('=').append(oldMode).append('\n');
            }
        }

        JSONObject out = new JSONObject();
        try {
            out.put("ok", true);
            out.put("restored", restored);
            out.put("report", report.length() == 0
                    ? "Tidak ada perubahan App Standby/BG yang perlu dipulihkan."
                    : report.toString().trim());
            out.put("message", restored > 0
                    ? (restored + " pengaturan aplikasi berhasil dipulihkan.")
                    : "Tidak ada perubahan sesi yang perlu dipulihkan.");
        } catch (Exception ignored) {}
        return out.toString();
    }

    private static String errorJson(String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("error", message);
        } catch (Exception ignored) {}
        return out.toString();
    }
}
