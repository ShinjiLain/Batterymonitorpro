package com.bh.monitor;

public final class RefreshRatePolicyTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(RefreshRatePolicy.isTarget(60));
        check(RefreshRatePolicy.isTarget(90));
        check(RefreshRatePolicy.isTarget(120));
        check(!RefreshRatePolicy.isTarget(144));
        check(RefreshRatePolicy.matches(59.94, 60));
        check(RefreshRatePolicy.matches(119.88, 120));
        check(!RefreshRatePolicy.matches(60, 90));
        check(!RefreshRatePolicy.matches(Double.NaN, 60));
        check(RefreshRatePolicy.vendorRateValue("0"));
        check(RefreshRatePolicy.vendorRateValue("120"));
        check(!RefreshRatePolicy.vendorRateValue("null"));
        check(!RefreshRatePolicy.vendorRateValue("1"));
        check("1".equals(RefreshRatePolicy.vendorUserValue("0", 120)));
        check("1".equals(RefreshRatePolicy.vendorUserValue("1", 90)));
        check("60".equals(RefreshRatePolicy.vendorUserValue("120", 60)));
        check("null".equals(RefreshRatePolicy.vendorUserValue("null", 90)));
        check("2".equals(RefreshRatePolicy.vendorUserValue("2", 90)));
        check(RefreshRatePolicy.sameValue("120.0", "120"));
        check(RefreshRatePolicy.mayRestore("90", "90.0"));
        check(!RefreshRatePolicy.mayRestore("60", "120"));
        check(!RefreshRatePolicy.mayRestore("null", "120"));
        System.out.println("Refresh rate policy tests passed.");
    }
}
