package com.bh.monitor;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Shared display policy for the dashboard, both HUDs and Quick Settings. */
public final class DisplayRefreshController {
    private static final String PREFS = "scene_refresh_restore_v1";
    private static final String[] KEYS = {"peak_refresh_rate", "min_refresh_rate",
            "miui_refresh_rate", "user_refresh_rate"};
    private static final String[] NAMES = {"peak", "min", "miui_refresh_rate", "user_refresh_rate"};
    public static final String EXTRA_TARGET = "refresh_target";
    public static final String EXTRA_STATUS = "refresh_status";
    public static final String CHECKING = "checking";
    public static final String ACTIVE = "active";
    public static final String DIFFERENT = "different";
    public static final String FAILED = "failed";
    public static final String AUTO = "auto";

    private DisplayRefreshController() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Display display(Context c) {
        DisplayManager manager = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        return manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
    }

    /** The framework's active display mode, which may differ from an app's render rate. */
    public static int activeHz(Context c) {
        Display d = display(c);
        Display.Mode mode = d == null ? null : d.getMode();
        return mode == null ? -1 : Math.round(mode.getRefreshRate());
    }

    /** The refresh rate reported to this app by Display. */
    public static int reportedHz(Context c) {
        Display d = display(c);
        return d == null ? -1 : Math.round(d.getRefreshRate());
    }

    public static boolean requestWindowRefreshRate(Activity activity, int hz) {
        if (activity == null || (hz != 0 && !RefreshRatePolicy.isTarget(hz))) return false;
        Window window = activity.getWindow();
        if (window == null) return false;
        try {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.preferredDisplayModeId = 0;
            attributes.preferredRefreshRate = hz == 0 ? 0f : (float) hz;
            window.setAttributes(attributes);
            return true;
        } catch (RuntimeException error) {
            android.util.Log.w("DisplayRefreshController", "Window refresh request failed", error);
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
        if (!RefreshRatePolicy.isTarget(hz)) return false;
        Display d = display(c);
        if (d == null) return false;
        Display.Mode current = d.getMode();
        Display.Mode[] modes = d.getSupportedModes();
        if (modes != null) {
            for (Display.Mode mode : modes) {
                if (current != null && (mode.getPhysicalWidth() != current.getPhysicalWidth()
                        || mode.getPhysicalHeight() != current.getPhysicalHeight())) continue;
                if (RefreshRatePolicy.matches(mode.getRefreshRate(), hz)) return true;
            }
        }
        // Some HyperOS builds expose selectable VRR rates only through vendor policy.
        // A request on those devices still requires verification of the active mode.
        return usesVendorPolicy(c);
    }

    public static int selectedHz(Context c) {
        int hz = prefs(c).getInt("qs_target", 0);
        return RefreshRatePolicy.isTarget(hz) ? hz : 0;
    }

    private static boolean valid(String value) {
        return value != null && ("null".equals(value) || value.matches("[0-9]+(?:\\.[0-9]+)?"));
    }

    private static String space(int i) { return i < 2 ? "system" : "secure"; }

    private static String[] read(RootShell shell) {
        StringBuilder command = new StringBuilder();
        for (int i = 0; i < KEYS.length; i++) {
            command.append("printf 'BMP_R").append(i).append("=%s\\n' \"$(settings get ")
                    .append(space(i)).append(' ').append(KEYS[i]).append(" 2>/dev/null)\"; ");
        }
        String output = shell.exec(command.toString(), 3500L);
        if (output == null || output.startsWith("__ERR__")) return null;
        String[] values = new String[KEYS.length];
        for (String line : output.split("\\r?\\n")) {
            for (int i = 0; i < KEYS.length; i++) {
                String prefix = "BMP_R" + i + "=";
                if (line.startsWith(prefix)) values[i] = line.substring(prefix.length()).trim();
            }
        }
        for (String value : values) if (!valid(value)) return null;
        return values;
    }

    private static String command(int i, String value) {
        if (!valid(value)) throw new IllegalArgumentException("Invalid display setting");
        return "settings " + ("null".equals(value) ? "delete " : "put ")
                + space(i) + " " + KEYS[i] + ("null".equals(value) ? "" : " " + value)
                + " 2>/dev/null";
    }

    private static boolean rootReady(RootShell shell) {
        return shell != null && shell.connect() && "0".equals(shell.getUid());
    }

    private static boolean rateValue(String value) {
        if (value == null) return false;
        try {
            double rate = Double.parseDouble(value);
            return rate >= 30 && rate <= 1000;
        } catch (NumberFormatException ignored) { return false; }
    }

    private static String[] desired(String[] before, int hz, boolean vendor) {
        String[] wanted = before.clone();
        wanted[0] = hz + ".0";
        wanted[1] = hz + ".0";
        if (vendor) {
            if (RefreshRatePolicy.vendorRateValue(before[2])) wanted[2] = Integer.toString(hz);
            if (RefreshRatePolicy.vendorRateValue(before[2]) || rateValue(before[3])) {
                wanted[3] = RefreshRatePolicy.vendorUserValue(before[3], hz);
            }
        }
        return wanted;
    }

    private static int legacyMask(SharedPreferences p, String[] current) {
        if (!p.getBoolean("pending", false)) return 0;
        int selected = p.getInt("qs_target", 0);
        int mask = 0;
        for (int i = 0; i < KEYS.length; i++) {
            String original = p.getString(NAMES[i], current[i]);
            if (RefreshRatePolicy.sameValue(original, current[i])) continue;
            boolean expected = selected != 0 && (i < 2
                    ? RefreshRatePolicy.sameValue(current[i], Integer.toString(selected))
                    : !p.getBoolean("vendor_votes_migrated", false)
                    && p.getBoolean("secure_backup", false)
                    && (i == 2 ? RefreshRatePolicy.sameValue(current[i], Integer.toString(selected))
                    : RefreshRatePolicy.sameValue(current[i], "1")));
            if (expected) mask |= 1 << i;
        }
        return mask;
    }

    private static int ownedMask(SharedPreferences p, String[] current) {
        return p.contains("owned_mask") ? p.getInt("owned_mask", 0) : legacyMask(p, current);
    }

    private static String lastValue(SharedPreferences p, int i, String[] current) {
        return p.getString("last_" + i, current[i]);
    }

    /** Only write values that still equal the expected value. Vendor flags go first. */
    private static boolean replace(RootShell shell, String[] expected, String[] wanted, int mask) {
        String[] current = read(shell);
        if (current == null) return false;
        StringBuilder cmd = new StringBuilder();
        int[] order = {3, 2, 0, 1};
        for (int i : order) {
            if ((mask & (1 << i)) == 0 || RefreshRatePolicy.sameValue(current[i], wanted[i])) continue;
            if (!RefreshRatePolicy.sameValue(current[i], expected[i])) return false;
            cmd.append(command(i, wanted[i])).append("; ");
        }
        if (cmd.length() > 0) shell.exec(cmd.append("sleep 0.15").toString(), 3500L);
        String[] after = read(shell);
        if (after == null) return false;
        for (int i = 0; i < KEYS.length; i++) {
            if ((mask & (1 << i)) != 0 && !RefreshRatePolicy.sameValue(after[i], wanted[i])) return false;
        }
        return true;
    }

    private static boolean restorePreferences(SharedPreferences p, Map<String, ?> values) {
        SharedPreferences.Editor editor = p.edit().clear();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
        }
        return editor.commit();
    }

    /** Run on a worker. A true result confirms settings readback only. */
    public static synchronized boolean apply(Context c, RootShell shell, int hz) {
        if (!supported(c, hz) || !rootReady(shell)) return false;
        SharedPreferences p = prefs(c);
        if (p.getBoolean("pending", false) && selectedHz(c) == 0 && !restore(c, shell)) return false;
        String[] before = read(shell);
        if (before == null) return false;
        Map<String, ?> previous = new HashMap<>(p.getAll());
        boolean pending = p.getBoolean("pending", false);
        int oldMask = ownedMask(p, before);
        int newMask = 0;
        int changed = 0;
        String[] wanted = desired(before, hz, usesVendorPolicy(c));
        SharedPreferences.Editor editor = p.edit().putBoolean("pending", true)
                .putBoolean("secure_backup", true);
        for (int i = 0; i < KEYS.length; i++) {
            int bit = 1 << i;
            String last = lastValue(p, i, before);
            boolean owned = (oldMask & bit) != 0 && RefreshRatePolicy.mayRestore(before[i], last);
            String original = pending ? p.getString(NAMES[i], before[i]) : before[i];
            // Preserve an external change as the new baseline if this request changes it.
            if (!owned) original = before[i];
            editor.putString(NAMES[i], original);
            if (!RefreshRatePolicy.sameValue(before[i], wanted[i])) {
                changed |= bit;
                owned = true;
            }
            if (owned) {
                newMask |= bit;
                editor.putString("last_" + i, wanted[i]);
            } else {
                editor.remove("last_" + i);
            }
        }
        if (!editor.putInt("owned_mask", newMask).commit()) return false;
        if (!replace(shell, before, wanted, changed)) {
            // Roll back only values that still match what this request wrote.
            String[] now = read(shell);
            int rollback = 0;
            if (now != null) for (int i = 0; i < KEYS.length; i++) {
                if ((changed & (1 << i)) != 0 && RefreshRatePolicy.sameValue(now[i], wanted[i])) {
                    rollback |= 1 << i;
                }
            }
            if (now != null && replace(shell, now, before, rollback)) restorePreferences(p, previous);
            return false;
        }
        return p.edit().putInt("qs_target", hz).commit();
    }

    public static synchronized boolean restoreTemporary(Context c, RootShell shell) {
        return selectedHz(c) != 0 || restore(c, shell);
    }

    public static synchronized boolean restoreAuto(Context c, RootShell shell) {
        return restore(c, shell);
    }

    private static boolean restore(Context c, RootShell shell) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("pending", false)) return p.edit().remove("qs_target").commit();
        if (!rootReady(shell)) return false;
        String[] current = read(shell);
        if (current == null) return false;
        int owned = ownedMask(p, current);
        int restoreMask = 0;
        String[] original = current.clone();
        for (int i = 0; i < KEYS.length; i++) {
            if ((owned & (1 << i)) == 0 || !RefreshRatePolicy.mayRestore(current[i], lastValue(p, i, current))) continue;
            String value = p.getString(NAMES[i], current[i]);
            if (!valid(value)) return false;
            original[i] = value;
            restoreMask |= 1 << i;
        }
        if (!replace(shell, current, original, restoreMask)) return false;
        return p.edit().clear().commit();
    }

    public static void publish(Context c, int target, String status) {
        Intent event = new Intent(RefreshRateTiles.ACTION_TILE_APPLIED);
        event.setPackage(c.getPackageName());
        event.putExtra(EXTRA_TARGET, target);
        event.putExtra(EXTRA_STATUS, status);
        c.sendBroadcast(event);
        RefreshRateTiles.requestSync(c);
    }
}
