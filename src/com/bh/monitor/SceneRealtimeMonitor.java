package com.bh.monitor;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class SceneRealtimeMonitor {

    public static final class Sample {
        public final long elapsedMs;
        public final float voltageV;
        public final float currentMa;
        public final float powerW;
        public final float tempC;
        public final int capacityPct;
        public final String status;
        public final boolean deltaSpike;

        public Sample(
                long elapsedMs,
                float voltageV,
                float currentMa,
                float powerW,
                float tempC,
                int capacityPct,
                String status,
                boolean deltaSpike) {
            this.elapsedMs = elapsedMs;
            this.voltageV = voltageV;
            this.currentMa = currentMa;
            this.powerW = powerW;
            this.tempC = tempC;
            this.capacityPct = capacityPct;
            this.status = status;
            this.deltaSpike = deltaSpike;
        }

        public String formatSceneLine() {
            return String.format(
                    Locale.US,
                    "%s | %.3fV | %+.0fmA | %+.2fW | %.1f°C | %d%%%s",
                    status,
                    voltageV,
                    currentMa,
                    powerW,
                    tempC,
                    capacityPct,
                    deltaSpike ? " [SPIKE]" : ""
            );
        }
    }

    private static final int RING_CAPACITY = 240;
    private static final String FAST_SYSFS_CMD =
            "p=/sys/class/power_supply/battery; "
                    + "printf '%s|%s|%s|%s|%s\\n' "
                    + "\"$(cat $p/status 2>/dev/null)\" "
                    + "\"$(cat $p/voltage_now 2>/dev/null)\" "
                    + "\"$(cat $p/current_now 2>/dev/null)\" "
                    + "\"$(cat $p/temp 2>/dev/null)\" "
                    + "\"$(cat $p/capacity 2>/dev/null)\"";

    private final RootShell shell;
    private final AtomicBoolean busy = new AtomicBoolean(false);

    private final float[] powerRing = new float[RING_CAPACITY];
    private int ringCount = 0;
    private int ringHead = 0;

    private boolean hasPrev = false;
    private float prevV = 0f;
    private float prevMa = 0f;
    private float prevTempC = 0f;
    private String prevStatus = "";
    private long lastSampleMs = 0L;

    public SceneRealtimeMonitor(RootShell shell) {
        this.shell = shell;
    }

    public boolean isBusy() {
        return busy.get();
    }

    public Sample pollFast(long timeoutMs) {
        if (shell == null || !shell.isConnected()) {
            return null;
        }
        if (!busy.compareAndSet(false, true)) {
            return null;
        }
        try {
            long effectiveTimeout = Math.max(400L, Math.min(timeoutMs, 1500L));
            String raw = shell.exec(FAST_SYSFS_CMD, effectiveTimeout);
            if (raw == null || raw.isEmpty() || raw.startsWith("__ERR__")) {
                return null;
            }
            String line = raw.trim();
            int nl = line.indexOf('\n');
            if (nl >= 0) {
                line = line.substring(0, nl).trim();
            }
            String[] parts = line.split("\\|", -1);
            if (parts.length < 5) {
                return null;
            }

            String status = parts[0].trim();
            float voltageV = parseMicroToUnit(parts[1], 1_000_000f);
            float currentMa = parseMicroToUnit(parts[2], 1_000f);
            float tempC = parseDeciToUnit(parts[3]);
            int capPct = parseIntSafe(parts[4]);
            float powerW = (voltageV * currentMa) / 1000f;

            boolean spike = false;
            if (hasPrev) {
                if (!status.equals(prevStatus)
                        || Math.abs(currentMa - prevMa) >= 150f
                        || Math.abs(voltageV - prevV) >= 0.03f
                        || Math.abs(tempC - prevTempC) >= 0.3f) {
                    spike = true;
                }
            }

            long now = System.currentTimeMillis();
            long elapsed = (lastSampleMs > 0L) ? Math.max(0L, now - lastSampleMs) : 0L;
            lastSampleMs = now;

            prevStatus = status;
            prevV = voltageV;
            prevMa = currentMa;
            prevTempC = tempC;
            hasPrev = true;

            pushPower(powerW);
            return new Sample(elapsed, voltageV, currentMa, powerW, tempC, capPct, status, spike);
        } finally {
            busy.set(false);
        }
    }

    public float getMinPowerW() {
        if (ringCount == 0) {
            return 0f;
        }
        float min = Float.MAX_VALUE;
        for (int i = 0; i < ringCount; i++) {
            if (powerRing[i] < min) {
                min = powerRing[i];
            }
        }
        return min;
    }

    public float getMaxPowerW() {
        if (ringCount == 0) {
            return 0f;
        }
        float max = -Float.MAX_VALUE;
        for (int i = 0; i < ringCount; i++) {
            if (powerRing[i] > max) {
                max = powerRing[i];
            }
        }
        return max;
    }

    public float getAvgPowerW() {
        if (ringCount == 0) {
            return 0f;
        }
        float sum = 0f;
        for (int i = 0; i < ringCount; i++) {
            sum += powerRing[i];
        }
        return sum / ringCount;
    }

    public void resetStats() {
        ringCount = 0;
        ringHead = 0;
        hasPrev = false;
        lastSampleMs = 0L;
    }

    private void pushPower(float watts) {
        powerRing[ringHead] = watts;
        ringHead = (ringHead + 1) % RING_CAPACITY;
        if (ringCount < RING_CAPACITY) {
            ringCount++;
        }
    }

    private static float parseMicroToUnit(String s, float divisor) {
        try {
            return Float.parseFloat(s.trim()) / divisor;
        } catch (Exception e) {
            return 0f;
        }
    }

    private static float parseDeciToUnit(String s) {
        try {
            float v = Float.parseFloat(s.trim());
            return Math.abs(v) > 200f ? v / 10f : v;
        } catch (Exception e) {
            return 0f;
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }
}
