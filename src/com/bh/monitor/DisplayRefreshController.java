package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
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

    /**
     * Submit the selected refresh preference from the visible Activity window.
     * Settings writes alone do not provide an app-window refresh vote on ROMs
     * whose display policy prioritizes WindowManager window preferences.
     *
     * Call on the UI thread. hz=0 releases the app's explicit preference.
     */
    public static boolean requestWindowRefreshRate(android.app.Activity activity, int hz) {
        if (activity == null || Build.VERSION.SDK_INT < 23
                || (hz != 0 && hz != 60 && hz != 90 && hz != 120)) return false;
        try {
            android.view.Window window = activity.getWindow();
            if (window == null) return false;
            android.view.WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.preferredDisplayModeId = 0;
            attributes.preferredRefreshRate = hz == 0 ? 0f : (float) hz;
            window.setAttributes(attributes);
            return true;
        } catch (RuntimeException error) {
            android.util.Log.w("DisplayRefreshController",
                    "Activity refresh preference request failed", error);
            return false;
        }
    }

    public static boolean usesVendorPolicy(Context c) {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String brand = Build.BRAND == null ? "" : Build.BRAND;
        String identity = (maker + " " + brand).toLowerCase(Locale.US);
        return identity.contains("xiaomi") || identity.contains("redmi") || identity.contains("poco");
    }

    public static boolean supported(Context c, int hz) {
        if (hz != 60 && hz != 90 && hz != 120) return false;
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return false;
        Display.Mode[] modes = d.getSupportedModes();
        if (modes != null) {
            for (Display.Mode mode : modes) {
                if (Math.round(mode.getRefreshRate()) == hz) return true;
            }
        }
        // HyperOS can expose vendor VRR choices without a separate Display.Mode.
        return usesVendorPolicy(c);
    }

    public static int selectedHz(Context c) {
        return prefs(c).getInt("qs_target", 0);
    }

    /** Selected policy first; physical display timing is only a fallback. */
    public static int selectionHz(Context c) {
        int selected = selectedHz(c);
        if (selected == 60 || selected == 90 || selected == 120) return selected;
        String raw = usesVendorPolicy(c)
                ? Settings.Secure.getString(c.getContentResolver(), "miui_refresh_rate")
                : Settings.System.getString(c.getContentResolver(), "peak_refresh_rate");
        try {
            int configured = Math.round(Float.parseFloat(raw));
            if (configured == 60 || configured == 90 || configured == 120) return configured;
        } catch (Exception ignored) {}
        return activeHz(c);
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

    /**
     * Undo the vendor-only writes introduced by 3.6.5/3.7.x when a valid
     * pre-change snapshot exists. The 3.6.4 path only changed AOSP peak/min.
     */
    private static boolean restoreVendorSnapshot(SharedPreferences p, RootShell shell) {
        if (p == null || shell == null || !p.getBoolean("pending", false)
                || !p.getBoolean("secure_backup", false)) return false;
        String miui = p.getString(NAMES[2], "null");
        String user = p.getString(NAMES[3], "null");
        if (!valid(miui) || !valid(user)) return false;
        String[] current = read(shell);
        if (current == null) return false;
        StringBuilder cmd = new StringBuilder();
        if (!current[2].equals(miui)) cmd.append(command(2, miui)).append("; ");
        if (!current[3].equals(user)) cmd.append(command(3, user)).append("; ");
        if (cmd.length() > 0) shell.exec(cmd.toString(), 3000L);
        String[] after = read(shell);
        return after != null && miui.equals(after[2]) && user.equals(after[3]);
    }

    /**
     * Run on a worker thread. One selected policy is shared by the dashboard,
     * Scene/Mini HUD and Quick Settings tiles until the user chooses Auto.
     */
    public static synchronized boolean apply(Context c, RootShell shell, int hz) {
        if (!supported(c, hz) || shell == null || !shell.connect() || !"0".equals(shell.getUid())) return false;
        SharedPreferences p = prefs(c);

        // Clean up a leftover temporary override from older builds before
        // taking the new baseline. Never overwrite an existing manual baseline.
        if (p.getBoolean("pending", false) && selectedHz(c) == 0) {
            if (!restore(c, shell)) return false;
        }

        boolean hadBackup = p.getBoolean("pending", false);
        // 3.7.2 changed Xiaomi Secure keys as well as the AOSP range.
        // Restore those Secure entries from the saved pre-override snapshot once.
        if (usesVendorPolicy(c) && hadBackup
                && p.getBoolean("secure_backup", false)
                && !p.getBoolean("vendor_votes_migrated", false)) {
            if (!restoreVendorSnapshot(p, shell)) return false;
            if (!p.edit().putBoolean("vendor_votes_migrated", true).commit()) return false;
        }

        String[] before = read(shell);
        hadBackup = p.getBoolean("pending", false);
        if (before == null || !saveBackup(p, before)) return false;
        if (usesVendorPolicy(c) && !p.getBoolean("vendor_votes_migrated", false)) {
            if (!p.edit().putBoolean("vendor_votes_migrated", true).commit()) return false;
        }

        // Match the known 3.6.4 behavior: change only the Android peak/min
        // refresh range. Do not inject MIUI Secure flags into normal switching.
        String[] wanted = before.clone();
        wanted[0] = hz + ".0";
        wanted[1] = hz + ".0";
        String cmd = command(0, wanted[0]) + "; " + command(1, wanted[1])
                + "; sleep 0.15";
        shell.exec(cmd, 3000L);

        if (!same(wanted, read(shell))) {
            if (writeSnapshot(shell, before) && !hadBackup) p.edit().clear().commit();
            return false;
        }

        return p.edit().putInt("qs_target", hz).commit();
    }

    /** Restore the original values after the HUD ends, unless a tile owns them. */
    public static synchronized boolean restoreTemporary(Context c, RootShell shell) {
        if (selectedHz(c) != 0) return true;
        return restore(c, shell);
    }

    public static synchronized boolean restoreAuto(Context c, RootShell shell) {
        // Auto must also clean up abandoned pre-upgrade snapshots when no
        // current selection marker exists.
        return restore(c, shell);
    }

    private static boolean restore(Context c, RootShell shell) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("pending", false)) {
            return p.edit().remove("qs_target").commit();
        }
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
