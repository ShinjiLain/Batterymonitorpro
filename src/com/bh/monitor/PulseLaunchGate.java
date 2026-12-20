package com.bh.monitor;

/** Determines what the visible launcher should do after gaining window focus. */
final class PulseLaunchGate {
    enum Action { WAIT, REQUEST_PERMISSION, ALREADY_RUNNING, SHOW_ERROR, START }

    private PulseLaunchGate() {}

    static Action decide(boolean resumed, boolean focused, boolean allowed,
            boolean running, boolean starting, boolean failed) {
        if (!resumed || !focused || starting) return Action.WAIT;
        if (!allowed) return Action.REQUEST_PERMISSION;
        if (running) return Action.ALREADY_RUNNING;
        if (failed) return Action.SHOW_ERROR;
        return Action.START;
    }
}
