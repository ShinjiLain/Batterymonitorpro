package com.bh.monitor;

import java.util.ArrayList;
import java.util.List;

public final class PulseMetricsTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        check(PulseMetrics.first("120.0",1000)==120);
        check(Double.isNaN(PulseMetrics.first("unavailable",1000)));
        check(Double.isNaN(PulseMetrics.first("1201",1000)));
        check(PulseMetrics.busy("42 %","")==42);
        check(PulseMetrics.busy("","25 100")==25);
        check(Double.isNaN(PulseMetrics.busy("","10 0")));
        List<String> cores=PulseMetrics.cores("cpu 1 2 3 4\ncpu0 1 2 3 4\nintr 5\ncpu1 4 3 2 1");
        check(cores.size()==2);
        CpuTickDelta delta=new CpuTickDelta();
        check(Double.isNaN(PulseMetrics.cpuAverage(delta.update(cores))));
        List<String> next=new ArrayList<String>();
        next.add("cpu0 2 2 3 5");next.add("cpu1 5 3 2 2");
        check(PulseMetrics.cpuAverage(delta.update(next))==50);
        System.out.println("Pulse metrics tests passed.");
    }
}
