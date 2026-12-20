package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read-only dual-cell probe with optional local display offsets; never writes kernel nodes. */
public final class DualCellCalibrator {
    private static final String PREFS = "bmp_dual_cell_calibration_v1";
    private static final Pattern CELL_INDEX = Pattern.compile("(?:^|[_-])cell(?:[_-]?voltage)?[_-]?([0-9]+)(?:[_-]|$)");
    private static final String PROBE =
            "for d in /sys/class/power_supply/* /sys/devices/platform/*/power_supply/*; do " +
            "[ -d \"$d\" ] || continue; " +
            "for f in \"$d\"/cell0_voltage_now \"$d\"/cell1_voltage_now \"$d\"/cell0_voltage \"$d\"/cell1_voltage " +
            "\"$d\"/cell_voltage_0 \"$d\"/cell_voltage_1 \"$d\"/voltage_cell0 \"$d\"/voltage_cell1 " +
            "\"$d\"/voltage_cell_0 \"$d\"/voltage_cell_1 \"$d\"/cell0/voltage_now \"$d\"/cell1/voltage_now; do " +
            "[ -r \"$f\" ] || continue; v=$(cat \"$f\" 2>/dev/null); case \"$v\" in ''|*[!0-9]*) continue;; esac; printf '%s=%s\\n' \"$f\" \"$v\"; done; done; " +
            "if [ -r /sys/class/power_supply/battery/voltage_now ]; then printf 'PACK=%s\\n' \"$(cat /sys/class/power_supply/battery/voltage_now 2>/dev/null)\"; fi";

    private static final class Cell {
        String path;
        int index;
        double rawMv;
        double offsetMv;
        Cell(String p, int i, double raw) { path = p; index = i; rawMv = raw; }
    }

    private DualCellCalibrator() {}

    private static double normalizeMv(double raw) {
        double value = Math.abs(raw) >= 100000.0 ? raw / 1000.0 : (Math.abs(raw) < 10.0 ? raw * 1000.0 : raw);
        return value;
    }

    private static List<Cell> readCells(Context context, RootShell shell, JSONObject result) {
        java.util.TreeMap<Integer, Cell> indexed = new java.util.TreeMap<>();
        List<Cell> cells = new ArrayList<>();
        if (shell == null || !shell.connect()) {
            try { result.put("error", "Root diperlukan untuk memeriksa node tegangan per-cell."); } catch (Exception ignored) {}
            return cells;
        }
        String output = shell.exec(PROBE, 5000L);
        if (output == null || output.startsWith("__ERR__")) {
            try { result.put("error", output == null ? "Probe gagal." : output); } catch (Exception ignored) {}
            return cells;
        }
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String[] lines = output.split("\\r?\\n");
        for (String line : lines) {
            int split = line.lastIndexOf('=');
            if (split <= 0) continue;
            String path = line.substring(0, split).trim();
            if (!path.startsWith("/sys/")) continue;
            Matcher matcher = CELL_INDEX.matcher(path.replace('/', '_'));
            if (!matcher.find()) continue;
            try {
                int index = Integer.parseInt(matcher.group(1));
                double raw = Double.parseDouble(line.substring(split + 1).trim());
                double mv = normalizeMv(raw);
                if (mv < 2500.0 || mv > 5000.0 || index < 0 || index > 2) continue;
                if (indexed.containsKey(index)) continue;
                Cell cell = new Cell(path, index, mv);
                cell.offsetMv = preferences.getFloat("offset:" + path, 0f);
                indexed.put(index, cell);
            } catch (Exception ignored) {}
        }

        // Support either zero-based cell0/cell1 or one-based cell1/cell2 naming.
        int first = indexed.containsKey(0) && indexed.containsKey(1) ? 0
                : (indexed.containsKey(1) && indexed.containsKey(2) ? 1 : -1);
        if (first >= 0) {
            cells.add(indexed.get(first));
            cells.add(indexed.get(first + 1));
            cells.get(0).index = 1;
            cells.get(1).index = 2;
        } else {
            for (Cell cell : indexed.values()) cells.add(cell);
        }
        return cells;
    }

    private static JSONObject toJson(Context context, RootShell shell) {
        JSONObject out = new JSONObject();
        try {
            List<Cell> cells = readCells(context, shell, out);
            JSONArray array = new JSONArray();
            for (Cell cell : cells) {
                JSONObject item = new JSONObject();
                item.put("cell", cell.index);
                item.put("path", cell.path);
                item.put("rawMv", Math.round(cell.rawMv * 10.0) / 10.0);
                item.put("offsetMv", Math.round(cell.offsetMv * 10.0) / 10.0);
                item.put("calibratedMv", Math.round((cell.rawMv + cell.offsetMv) * 10.0) / 10.0);
                array.put(item);
            }
            out.put("cells", array);
            out.put("pairAvailable", cells.size() >= 2 && Math.abs(cells.get(0).index - cells.get(1).index) == 1);
            if (cells.size() >= 2) {
                double a = cells.get(0).rawMv + cells.get(0).offsetMv;
                double b = cells.get(1).rawMv + cells.get(1).offsetMv;
                out.put("differenceMv", Math.round(Math.abs(a - b) * 10.0) / 10.0);
                out.put("balance", Math.abs(a - b) <= 80.0 ? "BALANCED" : "IMBALANCE_REVIEW");
            } else {
                out.put("differenceMv", JSONObject.NULL);
                out.put("balance", "INDIVIDUAL_CELL_SENSORS_NOT_EXPOSED");
            }
            out.put("note", "Kalibrasi hanya mengoreksi tampilan lokal. Tidak mengubah fuel gauge, charging, BMS, atau node kernel.");
        } catch (Exception error) {
            try { out.put("error", error.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    public static String inspect(Context context, RootShell shell) {
        return toJson(context, shell).toString();
    }

    public static String calibrate(Context context, RootShell shell, double measuredCell1Mv, double measuredCell2Mv) {
        JSONObject result = new JSONObject();
        try {
            if (measuredCell1Mv < 2500 || measuredCell1Mv > 5000
                    || measuredCell2Mv < 2500 || measuredCell2Mv > 5000) {
                result.put("ok", false);
                result.put("error", "Nilai referensi harus berada pada 2500–5000 mV per cell.");
                return result.toString();
            }
            JSONObject probe = new JSONObject();
            List<Cell> cells = readCells(context, shell, probe);
            if (cells.size() < 2 || Math.abs(cells.get(0).index - cells.get(1).index) != 1) {
                result.put("ok", false);
                result.put("error", probe.optString("error", "Dua sensor cell independen yang berpasangan tidak ditemukan."));
                return result.toString();
            }
            double[] references = {measuredCell1Mv, measuredCell2Mv};
            SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            for (int i = 0; i < 2; i++) {
                double offset = references[i] - cells.get(i).rawMv;
                if (Math.abs(offset) > 250.0) {
                    result.put("ok", false);
                    result.put("error", "Offset melebihi ±250 mV. Pastikan multimeter dan sensor benar.");
                    return result.toString();
                }
                editor.putFloat("offset:" + cells.get(i).path, (float) offset);
            }
            editor.apply();
            result.put("ok", true);
            result.put("message", "Offset kedua cell tersimpan secara lokal.");
            result.put("calibration", new JSONObject(toJson(context, shell).toString()));
        } catch (Exception error) {
            try { result.put("ok", false); result.put("error", error.getMessage()); } catch (Exception ignored) {}
        }
        return result.toString();
    }
}
