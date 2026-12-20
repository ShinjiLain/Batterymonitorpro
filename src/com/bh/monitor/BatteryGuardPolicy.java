package com.bh.monitor;

/** Time calculations for local Battery Guard alerts. */
public final class BatteryGuardPolicy {
    public static final long SNOOZE_MS = 60L * 60L * 1000L;
    private BatteryGuardPolicy() {}

    public static boolean rearmLow(boolean charging, int percent, int low) {
        return charging || percent >= low + 2;
    }

    public static boolean rearmHigh(boolean notCharging, int percent, int high) {
        return notCharging || percent <= high - 2;
    }

    public static boolean rearmTemperature(double temperature, int limit) {
        return temperature >= 0 && temperature <= limit - 2;
    }

    public static boolean isSnoozed(long now, long until) {
        // A clock adjustment must not leave alerts paused indefinitely.
        return until > now && until - now > 0 && until - now <= SNOOZE_MS;
    }

    public static boolean isCoolingDown(long now, long last, long duration) {
        return last > 0 && last <= now && duration > 0 && now - last < duration;
    }
}
