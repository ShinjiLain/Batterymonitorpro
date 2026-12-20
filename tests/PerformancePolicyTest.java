package com.bh.monitor;

import java.util.ArrayList;

public final class PerformancePolicyTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    public static void main(String[] args) {
        check(PerformancePolicy.device("sda"));
        check(PerformancePolicy.device("mmcblk0"));
        check(PerformancePolicy.device("nvme0n1"));
        check(!PerformancePolicy.device("loop0"));
        check(PerformancePolicy.numberAllowed("60",0,100,false));
        check(!PerformancePolicy.numberAllowed("101",0,100,false));
        check(!PerformancePolicy.numberAllowed("-1",0,100,false));
        check(PerformancePolicy.numberAllowed("4096",64,2048,true));
        check(PerformancePolicy.ordered("dirty_limit",20,10));
        check(!PerformancePolicy.ordered("dirty_background",20,10));
        ArrayList<String> choices=new ArrayList<String>();
        check("mq-deadline".equals(PerformancePolicy.selectedScheduler("none [mq-deadline] kyber",choices)));
        check(choices.size()==3);
        check(PerformancePolicy.selectedScheduler("none kyber",new ArrayList<String>()).isEmpty());
        System.out.println("Performance policy tests passed.");
    }
}
