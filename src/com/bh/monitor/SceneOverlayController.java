package com.bh.monitor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.ContextCompat;

public final class SceneOverlayController {

    public static final int REQ_OVERLAY_PERMISSION = 4049;

    private SceneOverlayController() {
    }

    public static boolean ensureOverlayPermission(Activity activity) {
        if (activity == null) {
            return false;
        }
        if (Settings.canDrawOverlays(activity)) {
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
        ContextCompat.startForegroundService(activity, intent);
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
        if (activity == null) {
            return;
        }
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_SET_FPS);
        intent.putExtra(SceneOverlayService.EXTRA_FPS, hz);
        ContextCompat.startForegroundService(activity, intent);
    }

    public static void setTouch500Hz(Activity activity, boolean enable) {
        if (activity == null) {
            return;
        }
        Intent intent = new Intent(activity, SceneOverlayService.class);
        intent.setAction(SceneOverlayService.ACTION_SET_TOUCH_500);
        intent.putExtra(SceneOverlayService.EXTRA_ENABLE, enable);
        ContextCompat.startForegroundService(activity, intent);
    }
}
