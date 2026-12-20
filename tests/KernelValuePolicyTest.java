package com.bh.monitor;

public final class KernelValuePolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(KernelValuePolicy.allowed("100", 100, 6000), "Minimum");
        check(KernelValuePolicy.allowed("6000", 100, 6000), "Maximum");
        check(!KernelValuePolicy.allowed("99", 100, 6000), "Below range");
        check(!KernelValuePolicy.allowed("6001", 100, 6000), "Above range");
        check(KernelValuePolicy.integer("-1"), "Kernel default can be restored");
        check(!KernelValuePolicy.allowed("-1", 0, 10), "Negative edit rejected");
        check(!KernelValuePolicy.integer("1; echo 2"), "Reject nonnumeric input");
        check(!KernelValuePolicy.integer("9999999999999"), "Reject oversized value");
        check(!KernelValuePolicy.integer(null), "Reject null");
        System.out.println("Kernel value policy tests passed");
    }
}
