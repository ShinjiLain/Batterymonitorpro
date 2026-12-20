package com.bh.monitor;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.widget.RemoteViews;

/** Compact launcher widget using public BatteryManager sticky battery data. */
public final class BatteryWidgetProvider extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateOne(context, manager, id);
    }

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && (Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())
                || Intent.ACTION_POWER_DISCONNECTED.equals(intent.getAction()))) {
            updateAll(context);
        }
    }

    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, BatteryWidgetProvider.class));
        for (int id : ids) updateOne(context, manager, id);
    }

    private static void updateOne(Context context, AppWidgetManager manager, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.battery_widget);
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        int temp = -1;
        int status = -1;
        int voltage = -1;
        if (battery != null) {
            int rawLevel = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (rawLevel >= 0 && scale > 0 && rawLevel <= scale) level = Math.round(rawLevel * 100f / scale);
            temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            voltage = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        }
        String statusText = status == BatteryManager.BATTERY_STATUS_CHARGING ? "Mengisi daya"
                : (status == BatteryManager.BATTERY_STATUS_FULL ? "Penuh"
                : (status == BatteryManager.BATTERY_STATUS_DISCHARGING ? "Menggunakan baterai"
                : (status == BatteryManager.BATTERY_STATUS_NOT_CHARGING ? "Standby" : "Tidak diketahui")));
        views.setTextViewText(R.id.widget_soc, level >= 0 ? level + "%" : "--%");
        views.setTextViewText(R.id.widget_status, statusText);
        views.setTextViewText(R.id.widget_temp, temp >= 0 ? String.format(java.util.Locale.US, "%.1f °C", temp / 10.0) : "Suhu --");
        views.setTextViewText(R.id.widget_voltage, voltage > 0 ? String.format(java.util.Locale.US, "%.2f V", voltage / 1000.0) : "Volt --");
        views.setProgressBar(R.id.widget_progress, 100, Math.max(0, level), false);
        Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        views.setOnClickPendingIntent(R.id.widget_root, tap);
        manager.updateAppWidget(id, views);
    }
}
