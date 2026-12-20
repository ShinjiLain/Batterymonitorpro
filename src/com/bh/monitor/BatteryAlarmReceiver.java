package com.bh.monitor;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import org.json.JSONObject;

/** Inexact battery guard checks. This never starts a persistent service or changes charging. */
public final class BatteryAlarmReceiver extends BroadcastReceiver {
    public static final String ACTION_CHECK = "com.bh.monitor.action.BATTERY_GUARD_CHECK";
    private static final String PREFS = "bmp_battery_guard";
    private static final String CHANNEL = "bmp_battery_guard";
    private static final int REQUEST_CODE = 5306;
    private static final long CHECK_INTERVAL_MS = 15L * 60L * 1000L;
    private static final long NOTICE_COOLDOWN_MS = 2L * 60L * 60L * 1000L;

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (ACTION_CHECK.equals(action)
                || Intent.ACTION_POWER_CONNECTED.equals(action)
                || Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
            evaluate(context);
            scheduleNext(context, CHECK_INTERVAL_MS);
            BatteryWidgetProvider.updateAll(context);
        }
    }

    public static JSONObject configure(Context context, boolean enabled, int lowPercent, int highPercent, int tempC) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int low = Math.max(1, Math.min(50, lowPercent));
        int high = Math.max(70, Math.min(100, highPercent));
        if (high <= low) high = Math.min(100, low + 20);
        int temp = Math.max(35, Math.min(60, tempC));
        prefs.edit().putBoolean("enabled", enabled)
                .putInt("low", low).putInt("high", high).putInt("temp", temp).apply();
        if (enabled) {
            evaluate(context);
            scheduleNext(context, CHECK_INTERVAL_MS);
        } else {
            cancel(context);
        }
        return status(context);
    }

    public static JSONObject status(Context context) {
        JSONObject out = new JSONObject();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            boolean enabled = prefs.getBoolean("enabled", false);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            boolean notifications = nm != null && nm.areNotificationsEnabled();
            if (Build.VERSION.SDK_INT >= 33) {
                notifications = notifications && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
            }
            out.put("enabled", enabled);
            out.put("low", prefs.getInt("low", 15));
            out.put("high", prefs.getInt("high", 90));
            out.put("temp", prefs.getInt("temp", 45));
            out.put("notificationsAllowed", notifications);
            out.put("schedule", enabled ? "Pengecekan inexact sekitar tiap 15 menit; Doze/OEM dapat menundanya." : "Nonaktif");
            out.put("note", "Alarm hanya mengirim notifikasi. Tidak ada pemutusan charger atau perubahan kernel.");
        } catch (Exception ignored) {}
        return out;
    }

    public static void ensureScheduled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean("enabled", false)) scheduleNext(context, CHECK_INTERVAL_MS);
    }

    private static PendingIntent pendingIntent(Context context, int flags) {
        Intent intent = new Intent(context, BatteryAlarmReceiver.class).setAction(ACTION_CHECK);
        int pendingFlags = flags;
        if (Build.VERSION.SDK_INT >= 23) pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, pendingFlags);
    }

    private static void scheduleNext(Context context, long delay) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean("enabled", false)) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        long when = System.currentTimeMillis() + Math.max(60_000L, delay);
        PendingIntent operation = pendingIntent(context, PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, operation);
        } catch (RuntimeException denied) {
            // Fall back to an inexact alarm that may be deferred more aggressively.
            manager.set(AlarmManager.RTC_WAKEUP, when, operation);
        }
    }

    private static void cancel(Context context) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        PendingIntent operation = pendingIntent(context, PendingIntent.FLAG_NO_CREATE);
        if (operation != null) manager.cancel(operation);
    }

    private static void evaluate(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean("enabled", false)) return;
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int tempRaw = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0 || scale <= 0) return;
        int percent = Math.round(level * 100f / scale);
        double temperature = tempRaw < 0 ? -1 : tempRaw / 10.0;
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        if (!notificationsAllowed(context)) return;

        if (!charging && percent <= prefs.getInt("low", 15)) {
            notifyOnce(context, prefs, "low", 5301, "Baterai hampir habis", "Level baterai " + percent + "%.");
        } else if (charging && percent >= prefs.getInt("high", 90)) {
            notifyOnce(context, prefs, "high", 5302, "Target pengisian tercapai", "Baterai mencapai " + percent + "% saat mengisi.");
        }
        if (temperature >= prefs.getInt("temp", 45)) {
            notifyOnce(context, prefs, "temp", 5303, "Suhu baterai tinggi",
                    "Sensor baterai melaporkan " + String.format(java.util.Locale.US, "%.1f", temperature) + " °C.");
        }
    }

    private static boolean notificationsAllowed(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean allowed = manager != null && manager.areNotificationsEnabled();
        if (Build.VERSION.SDK_INT >= 33) {
            allowed = allowed && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return allowed;
    }

    private static void notifyOnce(Context context, SharedPreferences prefs, String key, int id,
                                   String title, String body) {
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last_" + key, 0L) < NOTICE_COOLDOWN_MS) return;
        createChannel(context);
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL)
                : new Notification.Builder(context);
        Notification notification = builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .build();
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(id, notification);
            prefs.edit().putLong("last_" + key, now).apply();
        }
    }

    private static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, "Battery Guard", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Peringatan SOC, target pengisian, dan suhu baterai.");
            manager.createNotificationChannel(channel);
        }
    }
}
