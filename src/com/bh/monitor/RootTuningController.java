package com.bh.monitor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Conservative root tuning backend.
 *
 * Only CPU cpufreq policy nodes are writable in this first iteration.
 * GPU and thermal nodes are discovered for telemetry only; thermal protection
 * is deliberately never modified. Values are validated against kernel-provided
 * available_* lists and original settings can be restored for this session.
 */
public final class RootTuningController {
    private final RootShell shell;
    private final Map<String, String> originalValues = new LinkedHashMap<String, String>();
    private final List<String> policies = new ArrayList<String>();

    public RootTuningController(RootShell rootShell) {
        if (rootShell == null) throw new IllegalArgumentException("RootShell required");
        shell = rootShell;
    }

    public synchronized String scan() {
        policies.clear();
        String out = shell.exec(
            "for d in /sys/devices/system/cpu/cpufreq/policy[0-9]*; do " +
            "[ -d \"$d\" ] || continue; " +
            "echo \"POLICY:$d|$(cat $d/scaling_governor 2>/dev/null)|$(cat $d/scaling_cur_freq 2>/dev/null)|$(cat $d/scaling_min_freq 2>/dev/null)|$(cat $d/scaling_max_freq 2>/dev/null)|$(cat $d/cpuinfo_min_freq 2>/dev/null)|$(cat $d/cpuinfo_max_freq 2>/dev/null)\"; " +
            "echo \"GOVS:$(cat $d/scaling_available_governors 2>/dev/null)\"; " +
            "echo \"FREQS:$(cat $d/scaling_available_frequencies 2>/dev/null)\"; " +
            "done; " +
            "for d in /sys/class/kgsl/kgsl-3d0 /sys/class/devfreq/*; do " +
            "[ -d \"$d\" ] || continue; " +
            "echo \"DEVICE:$d|$(cat $d/cur_freq 2>/dev/null)|$(cat $d/min_freq 2>/dev/null)|$(cat $d/max_freq 2>/dev/null)|$(cat $d/governor 2>/dev/null)\"; " +
            "done; " +
            "echo THERMAL_READ_ONLY; " +
            "for z in /sys/class/thermal/thermal_zone*; do [ -r \"$z/temp\" ] && echo \"THERM:$(basename $z)|$(cat $z/type 2>/dev/null)|$(cat $z/temp 2>/dev/null)\"; done",
            15000L);
        if (out == null || out.startsWith("__ERR__")) return out == null ? "__ERR__:no output" : out;
        for (String line : out.split("\\r?\\n")) {
            if (line.startsWith("POLICY:")) {
                int bar = line.indexOf('|');
                if (bar > 7) policies.add(line.substring(7, bar));
            }
        }
        return out;
    }

    public synchronized boolean setCpuGovernor(String policy, String governor) {
        if (!isKnownPolicy(policy) || governor == null || !governor.matches("[A-Za-z0-9_-]{1,40}")) return false;
        String available = shell.exec("cat '" + policy + "/scaling_available_governors' 2>/dev/null", 1500L);
        if (available == null || available.startsWith("__ERR__") || !containsToken(available, governor)) return false;
        return writeWithBackup(policy + "/scaling_governor", governor);
    }

    public synchronized boolean setCpuMinFrequency(String policy, long khz) {
        return setFrequency(policy, "scaling_min_freq", khz);
    }

    public synchronized boolean setCpuMaxFrequency(String policy, long khz) {
        return setFrequency(policy, "scaling_max_freq", khz);
    }

    private boolean setFrequency(String policy, String node, long khz) {
        if (!isKnownPolicy(policy) || khz < 100000L || khz > 10000000L) return false;
        String values = shell.exec("cat '" + policy + "/scaling_available_frequencies' 2>/dev/null", 1500L);
        if (values == null || values.startsWith("__ERR__") || !containsToken(values, Long.toString(khz))) return false;
        String min = shell.exec("cat '" + policy + "/cpuinfo_min_freq' 2>/dev/null", 1500L);
        String max = shell.exec("cat '" + policy + "/cpuinfo_max_freq' 2>/dev/null", 1500L);
        long lo = parseLong(min), hi = parseLong(max);
        if (lo > 0 && khz < lo || hi > 0 && khz > hi) return false;
        String currentMin = shell.exec("cat '" + policy + "/scaling_min_freq' 2>/dev/null", 1500L);
        String currentMax = shell.exec("cat '" + policy + "/scaling_max_freq' 2>/dev/null", 1500L);
        long activeMin = parseLong(currentMin), activeMax = parseLong(currentMax);
        if ("scaling_min_freq".equals(node) && activeMax > 0 && khz > activeMax) return false;
        if ("scaling_max_freq".equals(node) && activeMin > 0 && khz < activeMin) return false;
        return writeWithBackup(policy + "/" + node, Long.toString(khz));
    }

    private boolean writeWithBackup(String path, String value) {
        if (!path.matches("/sys/devices/system/cpu/cpufreq/policy[0-9]+/[A-Za-z0-9_]+")) return false;
        String old = shell.exec("cat '" + path + "' 2>/dev/null", 1500L);
        if (old == null || old.startsWith("__ERR__") || old.trim().isEmpty()) return false;
        if (!originalValues.containsKey(path)) originalValues.put(path, old.trim());
        String result = shell.exec("printf '%s' '" + value + "' > '" + path + "' 2>/dev/null && cat '" + path + "' 2>/dev/null", 2000L);
        return result != null && !result.startsWith("__ERR__") && result.trim().equals(value);
    }

    public synchronized String restore() {
        StringBuilder report = new StringBuilder();
        for (Map.Entry<String, String> entry : originalValues.entrySet()) {
            String path = entry.getKey();
            String value = entry.getValue();
            String out = shell.exec("printf '%s' '" + value + "' > '" + path + "' 2>/dev/null && cat '" + path + "' 2>/dev/null", 2000L);
            report.append(path).append('=').append(out == null ? "null" : out.trim()).append('\n');
        }
        originalValues.clear();
        return report.toString();
    }

    private boolean isKnownPolicy(String path) {
        return path != null && policies.contains(path) &&
            path.matches("/sys/devices/system/cpu/cpufreq/policy[0-9]+");
    }

    private static boolean containsToken(String list, String token) {
        for (String item : list.trim().split("\\s+")) if (token.equals(item)) return true;
        return false;
    }

    private static long parseLong(String value) {
        try { return Long.parseLong(value.trim()); } catch (Exception ignored) { return -1L; }
    }
}
