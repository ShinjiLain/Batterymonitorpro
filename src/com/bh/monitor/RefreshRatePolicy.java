package com.bh.monitor;

/** Display-rate values and vendor setting formats used by the refresh selector. */
public final class RefreshRatePolicy {
    private RefreshRatePolicy() {}

    public static boolean isTarget(int hz) {
        return hz == 60 || hz == 90 || hz == 120;
    }

    public static boolean matches(double rate, int hz) {
        return isTarget(hz) && !Double.isNaN(rate) && Math.abs(rate - hz) < 0.6;
    }

    /** Xiaomi may store zero for an automatic vendor rate. */
    public static boolean vendorRateValue(String value) {
        if (value == null) return false;
        try {
            double rate = Double.parseDouble(value);
            return rate == 0 || (rate >= 30 && rate <= 1000);
        } catch (NumberFormatException ignored) { return false; }
    }

    /** Preserve the format already used by this firmware for the user-rate setting. */
    public static String vendorUserValue(String current, int hz) {
        if (!isTarget(hz) || current == null || "null".equals(current)) return current;
        try {
            double value = Double.parseDouble(current);
            if (value == 0 || value == 1) return "1";
            if (value >= 30 && value <= 1000) return Integer.toString(hz);
        } catch (NumberFormatException ignored) {}
        return current;
    }

    /** Settings providers may retain equivalent integer and decimal representations. */
    public static boolean sameValue(String first, String second) {
        if (first == null || second == null) return false;
        if (first.equals(second)) return true;
        try {
            return Double.parseDouble(first) == Double.parseDouble(second);
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public static boolean mayRestore(String current, String lastWritten) {
        return sameValue(current, lastWritten);
    }
}
