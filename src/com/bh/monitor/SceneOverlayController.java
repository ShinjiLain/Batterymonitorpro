package com.bh.monitor;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

public final class SceneOverlayController {

    public static final int REQ_OVERLAY_PERMISSION = 4049;

    private SceneOverlayController() {
    }

    public static boolean ensureOverlayPermission(Activity activity) {
        if (activity == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(activity)) {
            return true;
        }
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + activity.getPackageName())
        );
        activity.startActivityForResult(intent, REQ_OVERLAY_PERMISSION);
        return false;
    }

    public static void startHud(Activity activity) {
        if (activity == null || !ensureOverlayPermission(activity)) {
            return;
        }
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_START);
        startServiceCompat(activity, intent);
    }

    public static void stopHud(Activity activity) {
        if (activity == null) {
            return;
        }
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_STOP);
        activity.startService(intent);
    }

    public static void setRefreshRate(Activity activity, int hz) {
        setRefreshRate((Context) activity, hz);
    }

    /** One refresh-rate command path shared by Dashboard, HUD, Control Studio and QS tiles. */
    public static void setRefreshRate(Context context, int hz) {
        if (context == null || (hz != 0 && hz != 60 && hz != 90 && hz != 120)) return;
        Intent intent = new Intent(context, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_SET_FPS);
        intent.putExtra(SceneOverlayService.EXTRA_FPS, hz);
        try {
            startServiceCompat(context, intent);
        } catch (RuntimeException error) {
            android.util.Log.w("SceneOverlayController", "Refresh service could not start", error);
            DisplayRefreshController.publish(context, hz, DisplayRefreshController.FAILED);
            android.widget.Toast.makeText(context, "Layanan perubahan refresh tidak dapat dimulai.",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    public static void setTouch500Hz(Activity activity, boolean enable) {
        if (activity == null) {
            return;
        }
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_SET_TOUCH_500);
        intent.putExtra(SceneOverlayService.EXTRA_ENABLE, enable);
        startServiceCompat(activity, intent);
    }

    public static void setStyle(Activity activity, int style) {
        if (activity == null) return;
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_SET_STYLE);
        intent.putExtra(SceneOverlayService.EXTRA_STYLE, style);
        startServiceCompat(activity, intent);
    }

    private static void startServiceCompat(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }
}
