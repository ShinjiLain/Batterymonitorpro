package com.bh.monitor;

/** Standalone tests for Battery Guard timing and rearm boundaries. */
public final class BatteryGuardPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        long now = 10_000_000L;
        long hour = BatteryGuardPolicy.SNOOZE_MS;
        check(BatteryGuardPolicy.isSnoozed(now, now + hour), "new snooze");
        check(!BatteryGuardPolicy.isSnoozed(now, now), "expired snooze");
        check(!BatteryGuardPolicy.isSnoozed(now, now + hour + 1), "clock rollback");
        check(!BatteryGuardPolicy.isSnoozed(now, 0), "no snooze");
        check(BatteryGuardPolicy.isCoolingDown(now, now - 99, 100), "cooldown active");
        check(!BatteryGuardPolicy.isCoolingDown(now, now - 100, 100), "cooldown expired");
        check(!BatteryGuardPolicy.isCoolingDown(now, now + 1, 100), "future timestamp");
        check(!BatteryGuardPolicy.rearmLow(false, 16, 15), "low hysteresis");
        check(BatteryGuardPolicy.rearmLow(false, 17, 15), "low recovered");
        check(BatteryGuardPolicy.rearmLow(true, 10, 15), "charging re-arms low");
        check(!BatteryGuardPolicy.rearmHigh(false, 89, 90), "high hysteresis");
        check(BatteryGuardPolicy.rearmHigh(false, 88, 90), "high recovered");
        check(BatteryGuardPolicy.rearmHigh(true, 95, 90), "discharging re-arms high");
        check(!BatteryGuardPolicy.rearmTemperature(44, 45), "temperature hysteresis");
        check(BatteryGuardPolicy.rearmTemperature(43, 45), "temperature recovered");
        check(!BatteryGuardPolicy.rearmTemperature(-1, 45), "missing temperature");
        System.out.println("BatteryGuardPolicy tests passed");
    }
}
