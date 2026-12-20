package com.bh.monitor;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;

/** Optional Shizuku/Sui integration. ADB identity is never represented as root. */
public final class ShizukuIntegration {
    public static final int REQUEST_CODE = 0xB356;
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

    public static synchronized void register(Activity activity, Runnable onChanged) {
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
        JSONObject out = new JSONObject();
        try {
            boolean alive = Shizuku.pingBinder();
            boolean granted = alive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            int uid = granted ? Shizuku.getUid() : -1;
            out.put("available", alive);
            out.put("granted", granted);
            out.put("uid", uid);
            out.put("identity", uid == 0 ? "ROOT melalui Sui/Shizuku" : (uid == 2000 ? "ADB shell" : (uid >= 0 ? "UID " + uid : "Tidak aktif")));
            out.put("message", !alive ? "Shizuku/Sui belum aktif. Jalankan servicenya terlebih dahulu."
                    : (granted ? "Binder aktif dan izin diberikan." : "Binder aktif; izin Battery Monitor Pro belum diberikan."));
        } catch (Throwable error) {
            try {
                out.put("available", false);
                out.put("granted", false);
                out.put("uid", -1);
                out.put("identity", "Tidak tersedia");
                out.put("message", "Shizuku API tidak dapat diinisialisasi: " + error.getClass().getSimpleName());
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static String requestPermission() {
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

    public static String runDiagnostics() {
        JSONObject result = new JSONObject();
        try {
            if (!Shizuku.pingBinder()) {
                result.put("ok", false);
                result.put("error", "Shizuku/Sui belum aktif.");
                return result.toString();
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                result.put("ok", false);
                result.put("error", "Izin Shizuku belum diberikan.");
                return result.toString();
            }
            int uid = Shizuku.getUid();
            Process process = Shizuku.newProcess(
                    new String[]{"sh", "-c", "id; getprop ro.build.version.release; getprop ro.build.version.sdk; ls -ld /sys/class/power_supply 2>&1"},
                    null, null);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            InputStream input = process.getInputStream();
            byte[] buffer = new byte[1024];
            int read;
            int total = 0;
            while ((read = input.read(buffer)) != -1 && total < 12000) {
                int allowed = Math.min(read, 12000 - total);
                output.write(buffer, 0, allowed);
                total += allowed;
            }
            boolean finished = process.waitFor(4, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                process.destroy();
                result.put("ok", false);
                result.put("error", "Perintah Shizuku melewati batas waktu.");
                return result.toString();
            }
            result.put("ok", process.exitValue() == 0);
            result.put("uid", uid);
            result.put("identity", uid == 0 ? "ROOT" : (uid == 2000 ? "ADB shell" : "UID " + uid));
            result.put("output", new String(output.toByteArray(), java.nio.charset.StandardCharsets.UTF_8).trim());
            result.put("scope", "Diagnostik read-only; tidak mengubah governor, charging, thermal, atau partisi.");
        } catch (Throwable error) {
            try {
                result.put("ok", false);
                result.put("error", error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
            } catch (Exception ignored) {}
        }
        return result.toString();
    }
}
