package com.bh.monitor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CpuTickDeltaTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        CpuTickDelta delta = new CpuTickDelta();
        check(delta.update(Arrays.asList("cpu0 100 0 0 100 0 0 0 0 50 0")).get(0).usage < 0, "baseline");
        List<CpuTickDelta.Core> cores = delta.update(Arrays.asList("cpu0 120 0 0 180 0 0 0 0 70 0"));
        check(Math.abs(cores.get(0).usage - 20) < .001, "guest ticks not double counted");
        check(delta.update(Arrays.asList("cpu0 1 0 0 1 0 0 0 0")).get(0).usage < 0, "reset");
        delta.update(Collections.<String>emptyList());
        check(delta.update(Arrays.asList("cpu0 20 0 0 30 0 0 0 0")).get(0).usage < 0, "hotplug baseline");
        check(delta.update(Arrays.asList("cpu0 invalid", "cpu", "cpu1 1 2 3")).isEmpty(), "invalid rows");
        System.out.println("CpuTickDelta tests passed");
    }
}
