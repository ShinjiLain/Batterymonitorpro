package com.bh.monitor;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.view.Display;
import org.json.JSONException;
import org.json.JSONObject;

/** Public Android measurements available without a root session. */
public final class BasicTelemetry {
    private BasicTelemetry() {}

    private static void put(JSONObject out, String key, Object value) {
        try { out.put(key, value == null ? JSONObject.NULL : value); }
        catch (JSONException ignored) {}
    }

    public static JSONObject collect(Context context) {
        JSONObject out = new JSONObject();
        put(out, "mode", "BASIC");
        put(out, "rootOk", false);
        put(out, "timestamp", System.currentTimeMillis());
        put(out, "model", Build.MODEL);
        put(out, "uptimeMs", SystemClock.elapsedRealtime());

        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        Integer voltageMv = null;
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            put(out, "soc", level >= 0 && scale > 0 && level <= scale ? level * 100.0 / scale : null);
            int temperature = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            put(out, "temperatureC", temperature == Integer.MIN_VALUE ? null : temperature / 10.0);
            int voltage = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            if (voltage > 0) voltageMv = voltage;
            put(out, "voltageV", voltageMv == null ? null : voltageMv / 1000.0);
            put(out, "status", status(battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0)));
            put(out, "health", health(battery.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)));
            put(out, "plugged", battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        }
        BatteryManager bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            int microamps = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            Integer current = microamps == Integer.MIN_VALUE ? null : microamps;
            put(out, "currentMa", current == null ? null : current / 1000.0);
            put(out, "powerW", current == null || voltageMv == null ? null : current * (double) voltageMv / 1_000_000_000.0);
            long energy = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER);
            put(out, "energyWh", energy == Long.MIN_VALUE || energy < 0 ? null : energy / 1_000_000_000.0);
            int charge = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            put(out, "chargeMah", charge == Integer.MIN_VALUE || charge < 0 ? null : charge / 1000.0);
        }

        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            put(out, "memoryTotalBytes", info.totalMem);
            put(out, "memoryAvailableBytes", info.availMem);
            put(out, "lowMemory", info.lowMemory);
        }
        try {
            StatFs fs = new StatFs(context.getFilesDir().getAbsolutePath());
            put(out, "storageTotalBytes", fs.getTotalBytes());
            put(out, "storageAvailableBytes", fs.getAvailableBytes());
        } catch (RuntimeException ignored) {}
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            put(out, "powerSaver", pm.isPowerSaveMode());
            if (Build.VERSION.SDK_INT >= 29) put(out, "thermalStatus", pm.getCurrentThermalStatus());
        }
        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (display != null && display.getMode() != null) {
            put(out, "refreshHz", display.getMode().getRefreshRate());
        }
        return out;
    }

    private static String status(int value) {
        switch (value) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "Mengisi daya";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "Menggunakan baterai";
            case BatteryManager.BATTERY_STATUS_FULL: return "Penuh";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "Tidak mengisi";
            default: return "Tidak diketahui";
        }
    }

    private static String health(int value) {
        switch (value) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "Baik";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "Terlalu panas";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "Habis";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "Tegangan berlebih";
            case BatteryManager.BATTERY_HEALTH_COLD: return "Terlalu dingin";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "Kegagalan dilaporkan";
            default: return "Tidak diketahui";
        }
    }
}
