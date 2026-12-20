package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Optional kernel performance controls. Each path is defined here and checked on the device. */
final class KernelControls {
    private enum Location { VM, QUEUE, SCHEDULER }

    private static final class Spec {
        final String id, label, group, file;
        final Location location;
        final long min, max;

        Spec(String id, String label, String group, Location location, String file, long min, long max) {
            this.id = id;
            this.label = label;
            this.group = group;
            this.location = location;
            this.file = file;
            this.min = min;
            this.max = max;
        }
    }

    private static Spec vm(String id, String label, String file, long min, long max) {
        return new Spec(id, label, "Memori kernel", Location.VM, file, min, max);
    }

    private static Spec queue(String id, String label, String file, long min, long max) {
        return new Spec(id, label, "Antrean I/O", Location.QUEUE, file, min, max);
    }

    private static Spec scheduler(String id, String label, String group, String file, long min, long max) {
        return new Spec(id, label, group, Location.SCHEDULER, file, min, max);
    }

    private static final Spec[] SPECS = {
        vm("dirty_expire", "Usia data kotor (1/100 dtk)", "dirty_expire_centisecs", 100, 6000),
        vm("writeback", "Interval writeback (1/100 dtk)", "dirty_writeback_centisecs", 100, 3000),
        vm("dirtytime", "Usia metadata kotor (dtk)", "dirtytime_expire_seconds", 60, 86400),
        vm("stat_interval", "Interval statistik VM (dtk)", "stat_interval", 1, 30),
        vm("extfrag", "Ambang fragmentasi", "extfrag_threshold", 100, 900),
        queue("nomerges", "Penggabungan permintaan I/O", "nomerges", 0, 2),
        queue("wbt", "Target latensi writeback (µs)", "wbt_lat_usec", 500, 100000),
        scheduler("deadline_read", "Tenggat baca (ms)", "Deadline", "read_expire", 1, 5000),
        scheduler("deadline_write", "Tenggat tulis (ms)", "Deadline", "write_expire", 1, 10000),
        scheduler("deadline_starved", "Prioritas dispatch baca", "Deadline", "writes_starved", 1, 10),
        scheduler("deadline_batch", "Ukuran batch FIFO", "Deadline", "fifo_batch", 1, 64),
        scheduler("deadline_merge", "Pencarian front merge", "Deadline", "front_merges", 0, 1),
        scheduler("bfq_idle", "Waktu idle antrean (ms)", "BFQ", "slice_idle", 0, 20),
        scheduler("bfq_timeout", "Batas slice sinkron (ms)", "BFQ", "timeout_sync", 10, 1000),
        scheduler("bfq_latency", "Heuristik latensi rendah", "BFQ", "low_latency", 0, 1),
        scheduler("bfq_strict", "Jaminan antrean ketat", "BFQ", "strict_guarantees", 0, 1),
        scheduler("bfq_seek", "Jarak backward seek (KiB)", "BFQ", "back_seek_max", 0, 16384),
        scheduler("bfq_penalty", "Penalti backward seek", "BFQ", "back_seek_penalty", 1, 10),
        scheduler("kyber_read", "Target latensi baca (ns)", "Kyber", "read_lat_nsec", 100000, 100000000),
        scheduler("kyber_write", "Target latensi tulis sinkron (ns)", "Kyber", "write_lat_nsec", 100000, 100000000)
    };

    private final RootShell shell;
    private final SharedPreferences preferences;

    KernelControls(Context context, RootShell shell) {
        this.shell = shell;
        preferences = context.getApplicationContext()
                .getSharedPreferences("kernel_control_backups", Context.MODE_PRIVATE);
    }

    private static Spec find(String id) {
        if (id == null || !id.startsWith("kernel_")) return null;
        String[] parts = id.substring(7).split("@", -1);
        if (parts.length > 2) return null;
        for (Spec spec : SPECS) {
            if (!spec.id.equals(parts[0])) continue;
            if (spec.location == Location.VM) return parts.length == 1 ? spec : null;
            return parts.length == 2 && PerformancePolicy.device(parts[1]) ? spec : null;
        }
        return null;
    }

    private static String path(Spec spec, String id) {
        if (spec.location == Location.VM) return "/proc/sys/vm/" + spec.file;
        String device = id.substring(id.indexOf('@') + 1);
        return "/sys/block/" + device + "/queue/"
                + (spec.location == Location.SCHEDULER ? "iosched/" : "") + spec.file;
    }


    private JSONObject backups() {
        try {
            return new JSONObject(preferences.getString("values", "{}"));
        } catch (JSONException error) {
            return new JSONObject();
        }
    }

    private boolean save(JSONObject data) {
        return preferences.edit().putString("values", data.toString()).commit();
    }

    int backupCount() {
        return backups().length();
    }

    private String read(String path) {
        String raw = shell.exec("cat '" + path + "' 2>/dev/null", 2500L);
        return raw == null ? "" : raw.trim();
    }

    private boolean write(String path, String value) {
        if (!KernelValuePolicy.integer(value)) return false;
        shell.exec("printf '%s' '" + value + "' > '" + path + "' 2>/dev/null", 3000L);
        return value.equals(read(path));
    }

    private static void appendRead(StringBuilder command, String id, String pathExpression) {
        command.append("printf 'K|").append(id).append("|%s|%s\\n' ")
                .append("\"$(cat \"").append(pathExpression).append("\" 2>/dev/null)\" ")
                .append("\"$(test -w \"").append(pathExpression).append("\" && echo 1 || echo 0)\"; ");
    }

    JSONArray items() {
        StringBuilder command = new StringBuilder();
        for (Spec spec : SPECS) {
            if (spec.location == Location.VM) {
                appendRead(command, spec.id, "/proc/sys/vm/" + spec.file);
            }
        }
        command.append("for d in /sys/block/sd* /sys/block/mmcblk* /sys/block/nvme*; do ")
                .append("[ -d \"$d/queue\" ] || continue; n=$(basename \"$d\"); ");
        for (Spec spec : SPECS) {
            if (spec.location == Location.VM) continue;
            command.append("printf 'K|").append(spec.id).append("@%s|%s|%s\\n' \"$n\" ")
                    .append("\"$(cat \"$d/queue/")
                    .append(spec.location == Location.SCHEDULER ? "iosched/" : "")
                    .append(spec.file).append("\" 2>/dev/null)\" ")
                    .append("\"$(test -w \"$d/queue/")
                    .append(spec.location == Location.SCHEDULER ? "iosched/" : "")
                    .append(spec.file).append("\" && echo 1 || echo 0)\"; ");
        }
        command.append("done");
        String output = shell.exec(command.toString(), 15000L);
        Map<String, JSONObject> entries = new LinkedHashMap<String, JSONObject>();
        JSONObject backup = backups();
        if (output != null) for (String line : output.split("\\r?\\n")) {
            String[] fields = line.split("\\|", -1);
            if (fields.length != 4 || !"K".equals(fields[0])) continue;
            String id = "kernel_" + fields[1];
            Spec spec = find(id);
            if (spec == null || (!KernelValuePolicy.integer(fields[2].trim()) && !backup.has(id))) continue;
            entries.put(id, item(spec, id, fields[2].trim(), "1".equals(fields[3]), backup.has(id)));
        }
        java.util.Iterator<String> saved = backup.keys();
        while (saved.hasNext()) {
            String id = saved.next();
            Spec spec = find(id);
            if (spec != null && !entries.containsKey(id)) entries.put(id, item(spec, id, "", false, true));
        }
        for (Spec spec : SPECS) {
            boolean found = false;
            for (String id : entries.keySet()) if (find(id) == spec) { found = true; break; }
            if (!found) {
                String id = "kernel_" + spec.id;
                entries.put(id, item(spec, id, "", false, false));
            }
        }
        JSONArray result = new JSONArray();
        for (JSONObject entry : entries.values()) result.put(entry);
        return result;
    }

    private JSONObject item(Spec spec, String id, String current, boolean writable, boolean saved) {
        JSONObject result = new JSONObject();
        try {
            result.put("id", id);
            result.put("label", spec.label);
            result.put("screen", spec.location == Location.VM ? "home" : "live");
            result.put("group", spec.group);
            result.put("current", current);
            result.put("available", writable && KernelValuePolicy.integer(current) && find(id) != null);
            result.put("saved", saved);
            result.put("options", new JSONArray());
            result.put("min", spec.min);
            result.put("max", spec.max);
            result.put("step", 1);
        } catch (JSONException ignored) {}
        return result;
    }

    private static JSONObject result(boolean ok, String message) {
        JSONObject result = new JSONObject();
        try {
            result.put("ok", ok);
            result.put("message", message);
        } catch (JSONException ignored) {}
        return result;
    }

    synchronized JSONObject apply(String id, String value) {
        Spec spec = find(id);
        if (spec == null || !KernelValuePolicy.allowed(value, spec.min, spec.max)) return result(false, "Nilai tidak didukung.");
        String path = path(spec, id), before = read(path);
        if (!KernelValuePolicy.integer(before)) return result(false, "Kontrol tidak tersedia.");
        if (before.equals(value)) return result(true, "Nilai sudah sesuai.");
        JSONObject backup = backups(), entry = backup.optJSONObject(id);
        try {
            if (entry != null && !before.equals(entry.optString("last"))) {
                return result(false, "Nilai berubah di luar panel. Periksa dahulu.");
            }
            if (entry == null) {
                entry = new JSONObject();
                entry.put("original", before);
            }
            entry.put("last", value);
            backup.put(id, entry);
            if (!save(backup)) return result(false, "Cadangan gagal disimpan.");
            if (write(path, value)) return result(true, "Perubahan terverifikasi.");
            String actual = read(path);
            if (before.equals(actual)) {
                entry.put("last", before);
                if (before.equals(entry.optString("original"))) backup.remove(id);
            } else if (KernelValuePolicy.integer(actual)) {
                entry.put("last", actual);
            }
            save(backup);
            return result(false, "Perubahan belum terverifikasi. Periksa cadangan.");
        } catch (JSONException error) {
            return result(false, "Cadangan gagal disimpan.");
        }
    }

    synchronized JSONObject restore(String requested) {
        JSONObject backup = backups();
        ArrayList<String> ids = new ArrayList<String>();
        java.util.Iterator<String> keys = backup.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            if (requested == null || requested.isEmpty() || requested.equals(id)) ids.add(id);
        }
        int restored = 0;
        for (String id : ids) {
            Spec spec = find(id);
            JSONObject entry = backup.optJSONObject(id);
            if (spec == null || entry == null) continue;
            String original = entry.optString("original"), last = entry.optString("last");
            if (!KernelValuePolicy.integer(original)) continue;
            String path = path(spec, id), current = read(path);
            if (original.equals(current) || (last.equals(current) && write(path, original))) {
                backup.remove(id);
                save(backup);
                restored++;
            }
        }
        int remaining = 0;
        for (String id : ids) if (backup.has(id)) remaining++;
        return result(remaining == 0, "Pulih " + restored + " · tersisa " + remaining + ".");
    }
}
