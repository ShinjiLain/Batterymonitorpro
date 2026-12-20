package com.bh.monitor;

/** Numeric input validation shared by kernel controls and their tests. */
final class KernelValuePolicy {
    private KernelValuePolicy() {}

    static boolean integer(String value) {
        return value != null && value.matches("-?[0-9]{1,12}");
    }

    static boolean allowed(String value, long min, long max) {
        if (!integer(value)) return false;
        long number = Long.parseLong(value);
        return number >= min && number <= max;
    }
}
