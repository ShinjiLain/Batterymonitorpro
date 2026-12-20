package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Non-root controls for Android preferences, audio streams, and Pulse appearance. */
final class ControlStudio {
    private enum Kind { SYSTEM, AUDIO, HUD }

    private static final class Spec {
        final String id, label, group, key, choices, initial;
        final Kind kind;
        final int min, max, step, stream;

        Spec(String id, String label, String group, Kind kind, String key, String choices,
                String initial, int min, int max, int step, int stream) {
            this.id = id;
            this.label = label;
            this.group = group;
            this.kind = kind;
            this.key = key;
            this.choices = choices;
            this.initial = initial;
            this.min = min;
            this.max = max;
            this.step = step;
            this.stream = stream;
        }
    }

    private static Spec system(String id, String label, String key, String choices, int min, int max) {
        return new Spec(id, label, "Layar & sistem", Kind.SYSTEM, key, choices, "", min, max, 1, -1);
    }

    private static Spec audio(String id, String label, int stream) {
        return new Spec(id, label, "Audio", Kind.AUDIO, "", "", "", 0, 0, 1, stream);
    }

    private static Spec hud(String key, String label, String choices, String initial, int min, int max, int step) {
        return new Spec("hud_" + key, label, "Pulse Mini HUD", Kind.HUD, key, choices, initial, min, max, step, -1);
    }

    private static final Spec[] SPECS = {
        system("brightness", "Kecerahan layar", Settings.System.SCREEN_BRIGHTNESS, "", 1, 255),
        system("brightness_mode", "Kecerahan otomatis", Settings.System.SCREEN_BRIGHTNESS_MODE, "0 1", 0, 1),
        system("timeout", "Waktu layar mati (ms)", Settings.System.SCREEN_OFF_TIMEOUT,
                "15000 30000 60000 120000 300000 600000 1800000", 0, 0),
        system("rotate", "Rotasi otomatis", Settings.System.ACCELEROMETER_ROTATION, "0 1", 0, 1),
        system("rotation", "Orientasi tetap", Settings.System.USER_ROTATION, "0 1 2 3", 0, 3),
        system("haptic", "Umpan balik haptik", Settings.System.HAPTIC_FEEDBACK_ENABLED, "0 1", 0, 1),
        system("sound", "Suara sentuhan", Settings.System.SOUND_EFFECTS_ENABLED, "0 1", 0, 1),
        system("time", "Format jam", Settings.System.TIME_12_24, "auto 12 24", 0, 0),
        audio("media", "Volume media", AudioManager.STREAM_MUSIC),
        audio("alarm", "Volume alarm", AudioManager.STREAM_ALARM),
        audio("call", "Volume panggilan", AudioManager.STREAM_VOICE_CALL),
        audio("system_audio", "Volume suara sistem", AudioManager.STREAM_SYSTEM),
        audio("dtmf", "Volume nada tombol telepon", AudioManager.STREAM_DTMF),
        hud("opacity", "Opasitas latar", "", "95", 50, 100, 5),
        hud("text_scale", "Skala teks", "", "100", 85, 125, 5),
        hud("accent", "Warna aksen", "auto cyan amber violet blue", "auto", 0, 0, 1),
        hud("corners", "Sudut panel", "rounded square pill", "rounded", 0, 0, 1),
        hud("border", "Garis tepi", "soft strong none", "soft", 0, 0, 1),
        hud("elevation", "Bayangan", "", "6", 0, 12, 2),
        hud("chart_samples", "Jumlah sampel grafik", "8 16 32", "32", 0, 0, 1),
        hud("chart_source", "Sumber grafik", "auto fps cpu", "auto", 0, 0, 1),
        hud("chart_grid", "Kisi grafik", "on off", "on", 0, 0, 1),
        hud("show_hz", "Tampilkan Hz", "on off", "on", 0, 0, 1),
        hud("show_cpu", "Tampilkan CPU", "on off", "on", 0, 0, 1),
        hud("show_gpu", "Tampilkan GPU", "on off", "on", 0, 0, 1),
        hud("show_watts", "Tampilkan daya", "on off", "on", 0, 0, 1),
        hud("show_temp", "Tampilkan suhu", "on off", "on", 0, 0, 1),
        hud("show_battery", "Tampilkan baterai", "on off", "on", 0, 0, 1),
        hud("navigation", "Cara pindah mode", "picker cycle", "picker", 0, 0, 1),
        hud("chart_line", "Ketebalan grafik", "", "2", 1, 4, 1),
        hud("mode", "Mode Pulse", "0 1 2 3 4 5 6 7 8 9", "3", 0, 0, 1)
    };

    private final Context context;
    private final AudioManager audio;
    private final SharedPreferences options, backups;

    ControlStudio(Context context) {
        this.context = context.getApplicationContext();
        audio = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        options = this.context.getSharedPreferences(PulseHudOptions.PREFS, Context.MODE_PRIVATE);
        backups = this.context.getSharedPreferences("control_studio_backups", Context.MODE_PRIVATE);
    }

    private static Spec find(String id) {
        for (Spec spec : SPECS) if (spec.id.equals(id)) return spec;
        return null;
    }

    private int audioMin(Spec spec) {
        return Build.VERSION.SDK_INT >= 28 ? audio.getStreamMinVolume(spec.stream) : 0;
    }

    private String read(Spec spec) {
        try {
            if (spec.kind == Kind.SYSTEM) {
                String value = Settings.System.getString(context.getContentResolver(), spec.key);
                return value == null && "time".equals(spec.id) ? "auto" : value;
            }
            if (spec.kind == Kind.AUDIO) {
                return audio == null ? null : Integer.toString(audio.getStreamVolume(spec.stream));
            }
            if ("mode".equals(spec.key) && !options.contains("mode")) {
                SharedPreferences layout = context.getSharedPreferences("pulse_hud_layout", Context.MODE_PRIVATE);
                PulseHudMode mode = PulseHudMode.restore(layout.contains("mode"),
                        layout.getInt("mode", PulseHudMode.GRAPH.ordinal()),
                        layout.contains("expanded"), layout.getBoolean("expanded", true));
                return Integer.toString(mode.ordinal());
            }
            return options.getString(spec.key, spec.initial);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private boolean accepts(Spec spec, String value) {
        if (value == null || value.length() > 16) return false;
        if (!spec.choices.isEmpty()) {
            for (String choice : spec.choices.split(" ")) if (choice.equals(value)) return true;
            return false;
        }
        if (!value.matches("[0-9]{1,9}")) return false;
        try {
            int number = Integer.parseInt(value);
            int min = spec.min, max = spec.max;
            if (spec.kind == Kind.AUDIO) {
                if (audio == null || audio.isVolumeFixed()) return false;
                min = audioMin(spec);
                max = audio.getStreamMaxVolume(spec.stream);
            }
            return number >= min && number <= max && (number - min) % spec.step == 0;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean write(Spec spec, String value) {
        try {
            if (spec.kind == Kind.SYSTEM) {
                if (!Settings.System.canWrite(context)) return false;
                String stored = "time".equals(spec.id) && "auto".equals(value) ? null : value;
                if (!Settings.System.putString(context.getContentResolver(), spec.key, stored)) return false;
            } else if (spec.kind == Kind.AUDIO) {
                if (audio == null || audio.isVolumeFixed()) return false;
                audio.setStreamVolume(spec.stream, Integer.parseInt(value), 0);
            } else {
                if (!options.edit().putString(spec.key, value).commit()) return false;
            }
            return value.equals(read(spec));
        } catch (RuntimeException error) {
            return false;
        }
    }

    private JSONObject backup() {
        try {
            return new JSONObject(backups.getString("values", "{}"));
        } catch (JSONException error) {
            return new JSONObject();
        }
    }

    private boolean save(JSONObject data) {
        return backups.edit().putString("values", data.toString()).commit();
    }

    private static JSONObject result(boolean ok, String message) {
        JSONObject result = new JSONObject();
        try {
            result.put("ok", ok);
            result.put("message", message);
        } catch (JSONException ignored) {}
        return result;
    }

    synchronized JSONObject scan() {
        JSONObject result = result(true, "Kontrol diperbarui"), saved = backup();
        JSONArray items = new JSONArray();
        boolean canWrite = Settings.System.canWrite(context);
        try {
            for (Spec spec : SPECS) {
                String current = read(spec);
                boolean available = current != null;
                int min = spec.min, max = spec.max;
                if (spec.kind == Kind.AUDIO) {
                    try {
                        available = available && audio != null && !audio.isVolumeFixed();
                        if (available) {
                            min = audioMin(spec);
                            max = audio.getStreamMaxVolume(spec.stream);
                        }
                    } catch (RuntimeException error) {
                        available = false;
                    }
                }
                JSONObject item = new JSONObject();
                item.put("id", spec.id);
                item.put("label", spec.label);
                item.put("group", spec.group);
                item.put("current", current == null ? "" : current);
                item.put("available", available);
                item.put("needsPermission", spec.kind == Kind.SYSTEM && !canWrite);
                item.put("saved", saved.has(spec.id));
                item.put("min", min);
                item.put("max", max);
                item.put("step", spec.step);
                JSONArray choices = new JSONArray();
                if (!spec.choices.isEmpty()) {
                    for (String choice : spec.choices.split(" ")) choices.put(choice);
                }
                item.put("options", choices);
                items.put(item);
            }
            result.put("items", items);
            result.put("backupCount", saved.length());
        } catch (JSONException ignored) {}
        return result;
    }

    synchronized JSONObject apply(String id, String value) {
        Spec spec = find(id);
        if (spec == null || !accepts(spec, value)) return result(false, "Nilai tidak didukung.");
        if (spec.kind == Kind.SYSTEM && !Settings.System.canWrite(context)) {
            return result(false, "Izinkan perubahan pengaturan sistem terlebih dahulu.");
        }
        String before = read(spec);
        if (before == null) return result(false, "Kontrol tidak tersedia.");
        if (before.equals(value)) return result(true, "Nilai sudah sesuai.");
        JSONObject saved = backup(), entry = saved.optJSONObject(id);
        try {
            if (entry != null && !before.equals(entry.optString("last"))) {
                return result(false, "Nilai berubah di luar panel. Periksa dahulu.");
            }
            if (entry == null) {
                entry = new JSONObject();
                entry.put("original", before);
            }
            entry.put("last", value);
            saved.put(id, entry);
            if (!save(saved)) return result(false, "Cadangan gagal disimpan.");
            if (write(spec, value)) return result(true, "Perubahan terverifikasi.");
            String actual = read(spec);
            if (before.equals(actual)) {
                entry.put("last", before);
                if (before.equals(entry.optString("original"))) saved.remove(id);
            } else if (actual != null) {
                entry.put("last", actual);
            }
            save(saved);
            return result(false, "Perubahan belum terverifikasi. Periksa cadangan.");
        } catch (JSONException error) {
            return result(false, "Cadangan gagal disimpan.");
        }
    }

    synchronized JSONObject restore(String requested) {
        JSONObject saved = backup();
        ArrayList<String> ids = new ArrayList<String>();
        java.util.Iterator<String> keys = saved.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            if (requested == null || requested.isEmpty() || requested.equals(id)) ids.add(id);
        }
        int restored = 0;
        for (String id : ids) {
            Spec spec = find(id);
            JSONObject entry = saved.optJSONObject(id);
            if (spec == null || entry == null) continue;
            String original = entry.optString("original"), last = entry.optString("last"), current = read(spec);
            if (original.equals(current) || (last.equals(current) && write(spec, original))) {
                saved.remove(id);
                save(saved);
                restored++;
            }
        }
        return result(restored == ids.size(), "Pulih " + restored + " · tersisa " + (ids.size() - restored) + ".");
    }
}
