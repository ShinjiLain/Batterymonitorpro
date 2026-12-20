package com.bh.monitor;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;

/** Optional Shizuku/Sui integration. ADB identity is never represented as root. */
public final class ShizukuIntegration {
    public static final int REQUEST_CODE = 0xB356;
    private static final String PREFS = "bmp_optional_integrations";
    private static final String KEY_SHIZUKU_ENABLED = "shizuku_enabled";
    private static WeakReference<Activity> activityRef = new WeakReference<>(null);
    private static Runnable callback;
    private static boolean listenerRegistered;

    private static final Shizuku.OnRequestPermissionResultListener PERMISSION_LISTENER =
            new Shizuku.OnRequestPermissionResultListener() {
        @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
            if (requestCode != REQUEST_CODE) return;
            Activity activity = activityRef.get();
            final Runnable listener = callback;
            if (activity != null && listener != null) {
                activity.runOnUiThread(listener);
            }
        }
    };

    private ShizukuIntegration() {}

    /** Shizuku is strictly opt-in. Default is disabled and no binder is queried. */
    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_SHIZUKU_ENABLED, false);
    }

    public static boolean setEnabled(Context context, boolean enabled) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_SHIZUKU_ENABLED, enabled).commit();
    }

    private static JSONObject disabledStatus() {
        JSONObject out = new JSONObject();
        try {
            out.put("enabled", false);
            out.put("available", false);
            out.put("granted", false);
            out.put("uid", -1);
            out.put("identity", "Nonaktif");
            out.put("message", "Integrasi Shizuku opsional sedang nonaktif. Root Magisk/KernelSU tetap menjadi jalur utama aplikasi.");
        } catch (Exception ignored) {}
        return out;
    }

    public static synchronized void register(Activity activity, Runnable onChanged) {
        if (!isEnabled(activity)) return;
        activityRef = new WeakReference<>(activity);
        callback = onChanged;
        if (!listenerRegistered) {
            try {
                Shizuku.addRequestPermissionResultListener(PERMISSION_LISTENER);
                listenerRegistered = true;
            } catch (Throwable ignored) {
                listenerRegistered = false;
            }
        }
    }

    public static synchronized void unregister(Activity activity) {
        Activity current = activityRef.get();
        if (current != activity) return;
        activityRef.clear();
        callback = null;
        if (listenerRegistered) {
            try {
                Shizuku.removeRequestPermissionResultListener(PERMISSION_LISTENER);
            } catch (Throwable ignored) {}
            listenerRegistered = false;
        }
    }

    public static JSONObject status(Context context) {
        if (!isEnabled(context)) return disabledStatus();
        JSONObject out = new JSONObject();
        try {
            boolean alive = Shizuku.pingBinder();
            boolean granted = alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            int uid = granted ? Shizuku.getUid() : -1;
            out.put("enabled", true);
            out.put("available", alive);
            out.put("granted", granted);
            out.put("uid", uid);
            out.put("identity", uid == 0 ? "ROOT melalui Sui/Shizuku" : (uid == 2000 ? "ADB shell" : (uid >= 0 ? "UID " + uid : "Tidak aktif")));
            out.put("message", !alive ? "Shizuku/Sui belum aktif. Jalankan servicenya terlebih dahulu."
                    : (granted ? "Binder aktif dan izin diberikan." : "Binder aktif; izin Battery Monitor Pro belum diberikan."));
        } catch (Throwable error) {
            try {
                out.put("enabled", true);
                out.put("available", false);
                out.put("granted", false);
                out.put("uid", -1);
                out.put("identity", "Tidak tersedia");
                out.put("message", "Shizuku API tidak dapat diinisialisasi: " + error.getClass().getSimpleName());
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static String requestPermission(Context context) {
        if (!isEnabled(context)) return "SHIZUKU_INTEGRATION_DISABLED";
        try {
            if (!Shizuku.pingBinder()) return "SHIZUKU_NOT_RUNNING";
            if (Shizuku.isPreV11()) return "SERVER_VERSION_UNSUPPORTED";
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return "ALREADY_GRANTED";
            Shizuku.requestPermission(REQUEST_CODE);
            return "PERMISSION_REQUESTED";
        } catch (Throwable error) {
            return "REQUEST_FAILED:" + error.getClass().getSimpleName();
        }
    }

    public static String runDiagnostics(Context context) {
        if (!isEnabled(context)) return disabledStatus().toString();
        JSONObject result = new JSONObject();
        try {
            boolean alive = Shizuku.pingBinder();
            boolean granted = alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            int uid = granted ? Shizuku.getUid() : -1;
            result.put("ok", alive && granted);
            result.put("enabled", true);
            result.put("available", alive);
            result.put("permissionGranted", granted);
            result.put("uid", uid);
            result.put("identity", uid == 0 ? "ROOT" : (uid == 2000 ? "ADB shell" : (uid >= 0 ? "UID " + uid : "Tidak aktif")));
            result.put("androidRelease", android.os.Build.VERSION.RELEASE);
            result.put("sdk", android.os.Build.VERSION.SDK_INT);
            result.put("package", context.getPackageName());
            result.put("scope", "Diagnostik status read-only. Tidak mengeksekusi shell command atau mengubah sistem.");
            if (!alive) result.put("error", "Binder Shizuku belum aktif.");
            else if (!granted) result.put("error", "Izin Shizuku belum diberikan.");
        } catch (Throwable error) {
            try {
                result.put("ok", false);
                result.put("error", error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
            } catch (Exception ignored) {}
        }
        return result.toString();
    }
}
