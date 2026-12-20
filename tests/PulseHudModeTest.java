package com.bh.monitor;

import java.util.HashSet;
import java.util.Set;

public final class PulseHudModeTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        PulseHudMode[] modes = PulseHudMode.values();
        check(modes.length == 10, "Ten HUD modes");
        Set<Integer> widths = new HashSet<Integer>();
        for (PulseHudMode mode : modes) {
            check(mode.widthDp > 0 && widths.add(mode.widthDp), "Distinct positive widths");
            check(PulseHudMode.fromIndex(mode.ordinal()) == mode, "Saved index");
            check(mode.next(false).next(true) == mode, "Forward and reverse navigation");
        }
        check(modes[0].next(true) == modes[9], "Reverse wraps");
        check(modes[9].next(false) == modes[0], "Forward wraps");
        check(PulseHudMode.fromIndex(-1) == PulseHudMode.GRAPH, "Invalid low index");
        check(PulseHudMode.fromIndex(10) == PulseHudMode.GRAPH, "Invalid high index");
        check(PulseHudMode.restore(false, 0, false, false) == PulseHudMode.GRAPH, "New install");
        check(PulseHudMode.restore(false, 0, true, true) == PulseHudMode.STUDIO, "Expanded migration");
        check(PulseHudMode.restore(false, 0, true, false) == PulseHudMode.NANO, "Compact migration");
        check(PulseHudMode.restore(true, 2, true, true) == PulseHudMode.CARD, "New setting takes priority");
        System.out.println("Pulse HUD mode tests passed");
    }
}
