package com.bh.monitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Calculates per-policy frequency residency from successive kernel counters. */
public final class CpuResidency {
    public static final class Bin {
        public final long khz;
        public final double percent;
        Bin(long khz, double percent) { this.khz = khz; this.percent = percent; }
    }
    public static final class Policy {
        public final String name;
        public final long intervalMs;
        public final List<Bin> bins;
        Policy(String name, long intervalMs, List<Bin> bins) {
            this.name = name;
            this.intervalMs = intervalMs;
            this.bins = Collections.unmodifiableList(bins);
        }
    }
    private Map<String, Map<Long, Long>> previous = Collections.emptyMap();
    private long previousMs;

    /** Input rows contain policy name, frequency in kHz and time-in-state ticks. */
    public List<Policy> update(List<String> rows, long nowMs) {
        Map<String, Map<Long, Long>> current = new LinkedHashMap<String, Map<Long, Long>>();
        for (String row : rows) {
            if (row == null) continue;
            String[] parts = row.split("\\|", -1);
            if (parts.length != 3 || !parts[0].matches("policy[0-9]+")) continue;
            try {
                long khz = Long.parseLong(parts[1].trim());
                long ticks = Long.parseLong(parts[2].trim());
                if (khz <= 0 || ticks < 0) continue;
                Map<Long, Long> policy = current.get(parts[0]);
                if (policy == null) {
                    policy = new TreeMap<Long, Long>();
                    current.put(parts[0], policy);
                }
                policy.put(khz, ticks);
            } catch (NumberFormatException ignored) {}
        }
        List<Policy> results = new ArrayList<Policy>();
        long interval = nowMs - previousMs;
        if (previousMs > 0 && interval > 0) {
            for (Map.Entry<String, Map<Long, Long>> entry : current.entrySet()) {
                Map<Long, Long> old = previous.get(entry.getKey());
                Map<Long, Long> next = entry.getValue();
                if (old == null || !old.keySet().equals(next.keySet())) continue;
                double total = 0;
                boolean reset = false;
                for (Long freq : next.keySet()) {
                    long delta = next.get(freq) - old.get(freq);
                    if (delta < 0) { reset = true; break; }
                    total += delta;
                }
                if (reset || total <= 0) continue;
                List<Bin> bins = new ArrayList<Bin>();
                for (Long freq : next.keySet()) {
                    double share = (next.get(freq) - old.get(freq)) * 100.0 / total;
                    if (share > 0) bins.add(new Bin(freq, share));
                }
                Collections.sort(bins, new java.util.Comparator<Bin>() {
                    @Override public int compare(Bin a, Bin b) {
                        return Double.compare(b.percent, a.percent);
                    }
                });
                results.add(new Policy(entry.getKey(), interval, bins));
            }
        }
        previous = current;
        previousMs = nowMs;
        return results;
    }
}
