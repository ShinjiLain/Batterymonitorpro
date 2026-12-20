package com.bh.monitor;

import static com.bh.monitor.PulseLaunchGate.Action.*;

public final class PulseLaunchGateTest {
    private static void expect(PulseLaunchGate.Action expected, boolean resumed, boolean focused,
            boolean allowed, boolean running, boolean starting, boolean failed) {
        PulseLaunchGate.Action actual = PulseLaunchGate.decide(
                resumed, focused, allowed, running, starting, failed);
        if (actual != expected) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        expect(WAIT, false, true, true, false, false, false);
        expect(WAIT, true, false, true, false, false, false);
        expect(WAIT, true, true, true, false, true, false);
        expect(REQUEST_PERMISSION, true, true, false, false, false, false);
        expect(ALREADY_RUNNING, true, true, true, true, false, false);
        expect(SHOW_ERROR, true, true, true, false, false, true);
        expect(START, true, true, true, false, false, false);
        System.out.println("Pulse launch gate tests passed");
    }
}
