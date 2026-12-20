package com.bh.monitor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Standalone checks for counter deltas and reset handling. */
public final class CpuResidencyTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        CpuResidency reader = new CpuResidency();
        check(reader.update(Arrays.asList("policy0|1000000|100", "policy0|2000000|100"), 1000).isEmpty(), "baseline");
        List<CpuResidency.Policy> result = reader.update(
                Arrays.asList("policy0|1000000|125", "policy0|2000000|175"), 3000);
        check(result.size() == 1 && result.get(0).intervalMs == 2000, "interval");
        check(result.get(0).bins.get(0).khz == 2000000, "dominant frequency");
        check(Math.abs(result.get(0).bins.get(0).percent - 75) < 0.001, "share");
        check(reader.update(Arrays.asList("policy0|1000000|1", "policy0|2000000|2"), 5000).isEmpty(), "counter reset");
        check(reader.update(Arrays.asList("policy0|1000000|2", "policy0|3000000|4"), 7000).isEmpty(), "frequency table changed");
        check(reader.update(Collections.<String>emptyList(), 9000).isEmpty(), "missing counters");
        check(reader.update(Arrays.asList("bad", "policy0|no|1", "policy0|100|4"), 11000).isEmpty(), "new baseline");
        check(reader.update(Arrays.asList("policy0|100|4"), 13000).isEmpty(), "no elapsed ticks");
        System.out.println("CpuResidency tests passed");
    }
}
