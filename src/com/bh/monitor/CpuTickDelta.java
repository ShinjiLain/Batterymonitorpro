package com.bh.monitor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Linux /proc/stat deltas. Guest ticks are already included in user/nice. */
public final class CpuTickDelta {
    public static final class Core {
        public final String name;
        public final double usage;
        Core(String name, double usage) { this.name = name; this.usage = usage; }
    }
    private Map<String, long[]> previous = new HashMap<String, long[]>();

    public List<Core> update(List<String> lines) {
        Map<String, long[]> current = new HashMap<String, long[]>();
        List<Core> result = new ArrayList<Core>();
        for (String line : lines) {
            if (line == null) continue;
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 5 || !fields[0].matches("cpu[0-9]+")) continue;
            long total = 0, idle = 0;
            boolean valid = true;
            // The first eight fields exclude guest and guest_nice.
            for (int i = 1; i < Math.min(fields.length, 9); i++) {
                try {
                    long value = Long.parseLong(fields[i]);
                    if (value < 0) { valid = false; break; }
                    total += value;
                    if (i == 4 || i == 5) idle += value;
                } catch (NumberFormatException error) { valid = false; break; }
            }
            if (!valid) continue;
            long[] old = previous.get(fields[0]);
            double usage = -1;
            if (old != null) {
                long dt = total - old[0], di = idle - old[1];
                if (dt > 0 && di >= 0 && di <= dt) usage = 100.0 * (dt - di) / dt;
            }
            current.put(fields[0], new long[]{total, idle});
            result.add(new Core(fields[0], usage));
        }
        // Offline cores must establish a fresh baseline when they return.
        previous = current;
        return result;
    }
}
