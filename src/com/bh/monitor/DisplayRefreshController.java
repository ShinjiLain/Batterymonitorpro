package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import java.util.Locale;

/** Coordinates display settings changed by the HUD and Quick Settings tiles. */
public final class DisplayRefreshController {
    private static final String PREFS = "scene_refresh_restore_v1";
    private static final String[] KEYS = {"peak_refresh_rate", "min_refresh_rate",
            "miui_refresh_rate", "user_refresh_rate"};
    private static final String[] NAMES = {"peak", "min", "miui_refresh_rate", "user_refresh_rate"};
    private DisplayRefreshController() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int activeHz(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
        return d == null || d.getMode() == null ? -1 : Math.round(d.getMode().getRefreshRate());
    }

    public static boolean supported(Context c, int hz) {
        if (hz != 60 && hz != 90 && hz != 120) return false;
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return false;
        for (Display.Mode mode : d.getSupportedModes()) {
            if (Math.round(mode.getRefreshRate()) == hz) return true;
        }
        // Some Xiaomi ROMs expose selectable rates through their display policy.
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.US);
        return maker.contains("xiaomi");
    }

    public static int selectedHz(Context c) {
        return prefs(c).getInt("qs_target", 0);
    }

    private static boolean valid(String v) {
        return v != null && ("null".equals(v) || v.matches("[0-9]+(?:\\.[0-9]+)?"));
    }

    private static String space(int i) { return i < 2 ? "system" : "secure"; }

    private static String[] read(RootShell shell) {
        StringBuilder cmd = new StringBuilder();
        for (int i = 0; i < KEYS.length; i++) {
            cmd.append("printf 'BMP_R").append(i).append("=%s\\n' \"$(settings get ")
                    .append(space(i)).append(' ').append(KEYS[i]).append(" 2>/dev/null)\"; ");
        }
        String out = shell.exec(cmd.toString(), 3000L);
        if (out == null || out.startsWith("__ERR__")) return null;
        String[] values = new String[KEYS.length];
        for (String line : out.split("\\r?\\n")) {
            for (int i = 0; i < KEYS.length; i++) {
                String prefix = "BMP_R" + i + "=";
                if (line.startsWith(prefix)) values[i] = line.substring(prefix.length()).trim();
            }
        }
        for (String value : values) if (!valid(value)) return null;
        return values;
    }

    private static String command(int i, String value) {
        if (!valid(value)) return "";
        return "settings " + ("null".equals(value) ? "delete " : "put ")
                + space(i) + " " + KEYS[i] + ("null".equals(value) ? "" : " " + value)
                + " 2>/dev/null";
    }

    private static boolean same(String[] a, String[] b) {
        if (a == null || b == null) return false;
        for (int i = 0; i < a.length; i++) if (!a[i].equals(b[i])) return false;
        return true;
    }

    private static boolean writeSnapshot(RootShell shell, String[] values) {
        if (values == null) return false;
        String[] current = read(shell);
        if (current == null) return false;
        StringBuilder cmd = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current[i])) continue;
            String part = command(i, values[i]);
            if (part.isEmpty()) return false;
            cmd.append(part).append("; ");
        }
        if (cmd.length() > 0) shell.exec(cmd.toString(), 3000L);
        return same(values, read(shell));
    }

    private static boolean saveBackup(SharedPreferences p, String[] current) {
        if (p.getBoolean("pending", false)) {
            if (p.getBoolean("secure_backup", false)) return true;
            // Upgrade a pre-3.6.5 backup without replacing the saved AOSP values.
            return p.edit().putString(NAMES[2], current[2]).putString(NAMES[3], current[3])
                    .putBoolean("secure_backup", true).commit();
        }
        SharedPreferences.Editor e = p.edit().putBoolean("pending", true).putBoolean("secure_backup", true);
        for (int i = 0; i < current.length; i++) e.putString(NAMES[i], current[i]);
        return e.commit();
    }

    /** Run on a worker thread. A persistent selection remains until Auto is selected. */
    public static synchronized boolean apply(Context c, RootShell shell, int hz, boolean persistent) {
        if (!supported(c, hz) || shell == null || !shell.connect() || !"0".equals(shell.getUid())) return false;
        SharedPreferences p = prefs(c);
        String[] before = read(shell);
        boolean hadBackup = p.getBoolean("pending", false);
        if (before == null || !saveBackup(p, before)) return false;
        boolean xiaomi = Build.MANUFACTURER != null
                && Build.MANUFACTURER.toLowerCase(Locale.US).contains("xiaomi");
        String[] wanted = before.clone();
        wanted[0] = hz + ".0";
        wanted[1] = hz + ".0";
        if (xiaomi) {
            wanted[2] = String.valueOf(hz);
            wanted[3] = "1";
        }
        // Leave unrelated vendor settings untouched on other manufacturers.
        StringBuilder cmd = new StringBuilder();
        if (xiaomi) cmd.append(command(3, wanted[3])).append("; ").append(command(2, wanted[2])).append("; ");
        cmd.append(command(0, wanted[0])).append("; ").append(command(1, wanted[1]));
        shell.exec(cmd.toString(), 3000L);
        if (!same(wanted, read(shell))) {
            if (writeSnapshot(shell, before) && !hadBackup) {
                p.edit().clear().commit();
            }
            return false;
        }
        if (persistent || p.getInt("qs_target", 0) != 0) {
            return p.edit().putInt("qs_target", hz).commit();
        }
        return true;
    }

    /** Restore the original values after the HUD ends, unless a tile owns them. */
    public static synchronized boolean restoreTemporary(Context c, RootShell shell) {
        if (selectedHz(c) != 0) return true;
        return restore(c, shell);
    }

    public static synchronized boolean restoreAuto(Context c, RootShell shell) {
        if (selectedHz(c) == 0) return true;
        return restore(c, shell);
    }

    private static boolean restore(Context c, RootShell shell) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("pending", false)) return true;
        if (shell == null || !shell.connect() || !"0".equals(shell.getUid())) return false;
        String[] current = read(shell);
        if (current == null) return false;
        String[] original = new String[KEYS.length];
        for (int i = 0; i < original.length; i++) {
            original[i] = p.getString(NAMES[i], i >= 2 && !p.getBoolean("secure_backup", false) ? current[i] : "null");
            if (!valid(original[i])) return false;
        }
        if (!same(original, current) && !writeSnapshot(shell, original)) return false;
        return p.edit().clear().commit();
    }
}
