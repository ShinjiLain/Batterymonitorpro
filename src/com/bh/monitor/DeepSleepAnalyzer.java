package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/** Wakeup-source delta recorder. Source times are not per-app energy measurements. */
public final class DeepSleepAnalyzer {
    private static final String PREFS = "bmp_deep_sleep_v1";
    private static final String BASELINE = "baseline";
    private static final String COMMAND =
            "echo __WS__; for f in /sys/kernel/debug/wakeup_sources /d/wakeup_sources /sys/kernel/tracing/wakeup_sources; do " +
            "if [ -r \"$f\" ]; then cat \"$f\"; break; fi; done; " +
            "echo __IDLE__; dumpsys deviceidle 2>/dev/null | head -35; " +
            "echo __BS__; dumpsys batterystats --charged 2>/dev/null | grep -iE 'partial wakelock|partial wake lock|wake lock' | head -30";

    private DeepSleepAnalyzer() {}

    private static JSONObject readSnapshot(RootShell shell) {
        JSONObject result = new JSONObject();
        try {
            if (shell == null || !shell.connect()) {
                result.put("error", "Root diperlukan untuk membaca wakeup_sources/debugfs.");
                return result;
            }
            String raw = shell.exec(COMMAND, 7000L);
            if (raw == null || raw.startsWith("__ERR__")) {
                result.put("error", raw == null ? "Pembacaan gagal." : raw);
                return result;
            }
            String[] parts = raw.split("__IDLE__|__BS__", -1);
            String wakeText = parts.length > 0 ? parts[0].replace("__WS__", "") : "";
            String idleText = parts.length > 1 ? parts[1].trim() : "";
            String batteryText = parts.length > 2 ? parts[2].trim() : "";
            JSONObject sources = parseSources(wakeText);
            JSONArray partial = new JSONArray();
            String[] lines = batteryText.split("\\r?\\n");
            for (String line : lines) {
                String lower = line.toLowerCase(java.util.Locale.US);
                if (lower.contains("wake lock") || lower.contains("wakelock")) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && partial.length() < 30) partial.put(trimmed);
                }
            }
            result.put("ok", true);
            result.put("timestamp", System.currentTimeMillis());
            result.put("sources", sources);
            result.put("sourceCount", sources.length());
            result.put("deviceIdle", idleText.length() > 2500 ? idleText.substring(0, 2500) : idleText);
            result.put("partialWakeLocks", partial);
            result.put("scope", "Wakeup source kernel adalah suspend blocker/sumber wake-up. Angkanya bukan mAh dan tidak selalu dapat dipetakan ke satu aplikasi.");
        } catch (Exception error) {
            try { result.put("ok", false); result.put("error", error.getClass().getSimpleName() + ": " + error.getMessage()); } catch (Exception ignored) {}
        }
        return result;
    }

    private static JSONObject parseSources(String text) {
        JSONObject values = new JSONObject();
        String[] lines = text.split("\\r?\\n");
        int header = -1;
        int totalIndex = 6;
        for (int i = 0; i < lines.length; i++) {
            String lower = lines[i].toLowerCase(java.util.Locale.US);
            if (lower.contains("name") && lower.contains("total_time")) {
                header = i;
                String[] columns = lines[i].trim().split("\\s+");
                for (int c = 0; c < columns.length; c++) if (columns[c].toLowerCase(java.util.Locale.US).contains("total_time")) totalIndex = c;
                break;
            }
        }
        if (header < 0) return values;
        for (int i = header + 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("__")) continue;
            String[] columns = line.split("\\s+");
            if (columns.length <= totalIndex) continue;
            try {
                String name = columns[0];
                long total = Long.parseLong(columns[totalIndex]);
                if (total >= 0) values.put(name, total);
            } catch (Exception ignored) {}
        }
        return values;
    }

    public static String captureBaseline(Context context, RootShell shell) {
        JSONObject snapshot = readSnapshot(shell);
        JSONObject out = new JSONObject();
        try {
            if (!snapshot.optBoolean("ok", false)) {
                out.put("ok", false);
                out.put("error", snapshot.optString("error", "Snapshot gagal."));
                return out.toString();
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(BASELINE, snapshot.toString()).apply();
            out.put("ok", true);
            out.put("sourceCount", snapshot.optInt("sourceCount", 0));
            out.put("timestamp", snapshot.optLong("timestamp"));
            out.put("message", "Baseline tersimpan. Matikan layar dan gunakan perangkat seperti biasa, lalu analisis kembali.");
        } catch (Exception error) {
            try { out.put("ok", false); out.put("error", error.getMessage()); } catch (Exception ignored) {}
        }
        return out.toString();
    }

    public static String analyze(Context context, RootShell shell) {
        JSONObject current = readSnapshot(shell);
        JSONObject out = new JSONObject();
        try {
            if (!current.optBoolean("ok", false)) {
                out.put("ok", false);
                out.put("error", current.optString("error", "Snapshot gagal."));
                return out.toString();
            }
            String saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(BASELINE, "");
            if (saved.isEmpty()) {
                out.put("ok", false);
                out.put("error", "Baseline belum dibuat. Ketuk Simpan Baseline terlebih dahulu.");
                return out.toString();
            }
            JSONObject baseline = new JSONObject(saved);
            JSONObject oldSources = baseline.optJSONObject("sources");
            JSONObject nowSources = current.optJSONObject("sources");
            JSONArray deltas = new JSONArray();
            List<JSONObject> sorted = new ArrayList<>();
            long totalDelta = 0L;
            if (oldSources != null && nowSources != null) {
                Iterator<String> keys = nowSources.keys();
                while (keys.hasNext()) {
                    String name = keys.next();
                    long now = nowSources.optLong(name, 0L);
                    long before = oldSources.optLong(name, 0L);
                    long delta = Math.max(0L, now - before);
                    if (delta <= 0) continue;
                    JSONObject item = new JSONObject();
                    item.put("name", name);
                    item.put("deltaMs", delta);
                    sorted.add(item);
                    totalDelta += delta;
                }
            }
            Collections.sort(sorted, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return Long.compare(b.optLong("deltaMs"), a.optLong("deltaMs"));
                }
            });
            for (int i = 0; i < Math.min(12, sorted.size()); i++) deltas.put(sorted.get(i));
            long elapsed = Math.max(0L, current.optLong("timestamp") - baseline.optLong("timestamp"));
            out.put("ok", true);
            out.put("elapsedMs", elapsed);
            out.put("sourceCount", current.optInt("sourceCount", 0));
            out.put("totalSourceTimeDeltaMs", totalDelta);
            out.put("sources", deltas);
            out.put("deviceIdle", current.optString("deviceIdle", ""));
            out.put("partialWakeLocks", current.optJSONArray("partialWakeLocks") == null ? new JSONArray() : current.optJSONArray("partialWakeLocks"));
            out.put("scope", current.optString("scope"));
            out.put("message", "Delta dihitung sejak baseline. Counter dapat reset saat reboot; ambil baseline dan hasil dalam boot yang sama.");
        } catch (Exception error) {
            try { out.put("ok", false); out.put("error", error.getMessage()); } catch (Exception ignored) {}
        }
        return out.toString();
    }
}
