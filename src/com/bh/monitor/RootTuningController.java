package com.bh.monitor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Root tuning backend for CPU and the Qualcomm KGSL GPU devfreq interface.
 *
 * Every write is restricted to an explicitly allow-listed sysfs node, validated
 * against kernel-reported OPP/governor values, read back, and backed up for
 * session restore. Thermal framework and thermal limits are never modified.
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
            "g=/sys/class/kgsl/kgsl-3d0/devfreq; " +
            "if [ -d \"$g\" ]; then echo \"KGSL:$g|$(cat $g/min_freq 2>/dev/null)|$(cat $g/max_freq 2>/dev/null)|$(cat $g/available_frequencies 2>/dev/null)|$(cat $g/governor 2>/dev/null)\"; fi; " +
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
        String min = shell.exec("cat '" + policy + "/cpuinfo_min_freq' 2>/dev/null", 1500L);
        String max = shell.exec("cat '" + policy + "/cpuinfo_max_freq' 2>/dev/null", 1500L);
        long lo = parseLong(min), hi = parseLong(max);
        if (lo > 0 && khz < lo || hi > 0 && khz > hi) return false;
        // Some Qualcomm WALT kernels omit scaling_available_frequencies. In that
        // case accept only the exact hardware boundaries, never guessed OPPs.
        boolean hasList = values != null && !values.startsWith("__ERR__") && !values.trim().isEmpty();
        if (hasList ? !containsToken(values, Long.toString(khz)) : (khz != lo && khz != hi)) return false;
        String currentMin = shell.exec("cat '" + policy + "/scaling_min_freq' 2>/dev/null", 1500L);
        String currentMax = shell.exec("cat '" + policy + "/scaling_max_freq' 2>/dev/null", 1500L);
        long activeMin = parseLong(currentMin), activeMax = parseLong(currentMax);
        if ("scaling_min_freq".equals(node) && activeMax > 0 && khz > activeMax) return false;
        if ("scaling_max_freq".equals(node) && activeMin > 0 && khz < activeMin) return false;
        return writeWithBackup(policy + "/" + node, Long.toString(khz));
    }

    private boolean writeWithBackup(String path, String value) {
        if (!(path.matches("/sys/devices/system/cpu/cpufreq/policy[0-9]+/[A-Za-z0-9_]+")
                || path.matches("/sys/class/kgsl/kgsl-3d0/devfreq/(min_freq|max_freq|governor)"))) return false;
        String old = shell.exec("cat '" + path + "' 2>/dev/null", 1500L);
        if (old == null || old.startsWith("__ERR__") || old.trim().isEmpty()) return false;
        if (!originalValues.containsKey(path)) originalValues.put(path, old.trim());
        String result = shell.exec("printf '%s' '" + value + "' > '" + path + "' 2>/dev/null && cat '" + path + "' 2>/dev/null", 2000L);
        return result != null && !result.startsWith("__ERR__") && result.trim().equals(value);
    }


    /**
     * Apply a verified profile. Scene/Game tune CPU policy and Qualcomm KGSL
     * GPU minimum OPP when the kernel exposes a supported writable interface.
     */
    public synchronized String applyProfile(String profile) {
        String mode = profile == null ? "" : profile.trim().toLowerCase(java.util.Locale.US);
        if (!("eco".equals(mode) || "balanced".equals(mode) || "scene".equals(mode) || "game".equals(mode))) {
            return "ERROR: unknown profile";
        }
        String raw = scan();
        if (raw == null || raw.startsWith("__ERR__")) return "ERROR: " + (raw == null ? "no scan result" : raw);

        double maxRatio = "eco".equals(mode) ? 0.55d :
                ("balanced".equals(mode) ? 0.78d : ("scene".equals(mode) ? 0.92d : 1.0d));
        double minRatio = "scene".equals(mode) ? 0.30d : ("game".equals(mode) ? 0.55d : 0.0d);
        String path = null, currentGov = "", currentMin = "", currentMax = "";
        String hwMin = "", hwMax = "", govs = "", freqs = "";
        StringBuilder report = new StringBuilder();
        int policyCount = 0, changedCount = 0, supportedCount = 0;
        for (String line : raw.split("\\r?\\n")) {
            if (line.startsWith("POLICY:")) {
                if (path != null) {
                    int[] a = applyProfilePolicy(path, currentGov, currentMin, currentMax,
                            hwMin, hwMax, govs, freqs, mode, minRatio, maxRatio, report);
                    supportedCount += a[0]; changedCount += a[1];
                }
                String[] p = line.substring(7).split("\\|", -1);
                path = p.length > 0 ? p[0] : null;
                currentGov = p.length > 1 ? p[1] : "";
                currentMin = p.length > 3 ? p[3] : "";
                currentMax = p.length > 4 ? p[4] : "";
                hwMin = p.length > 5 ? p[5] : "";
                hwMax = p.length > 6 ? p[6] : "";
                govs = ""; freqs = ""; policyCount++;
            } else if (line.startsWith("GOVS:")) govs = line.substring(5).trim();
            else if (line.startsWith("FREQS:")) freqs = line.substring(6).trim();
            else if (line.startsWith("KGSL:")) {
                int[] g = applyGpuProfile(line.substring(5), mode, minRatio, report);
                supportedCount += g[0]; changedCount += g[1];
            }
        }
        if (path != null) {
            int[] a = applyProfilePolicy(path, currentGov, currentMin, currentMax,
                    hwMin, hwMax, govs, freqs, mode, minRatio, maxRatio, report);
            supportedCount += a[0]; changedCount += a[1];
        }
        if (supportedCount == 0) return "ERROR: no supported CPU/GPU tuning interface found\n" + report;
        if (changedCount == 0) return "ERROR: no settings changed; kernel values may already match this profile or writes were rejected\n" + report;
        return "PROFILE:" + mode + "|CHANGED:" + changedCount + "|POLICIES:" + policyCount
                + "\\n" + report.toString();
    }

    private int[] applyProfilePolicy(String path, String currentGov, String currentMin,
                                     String currentMax, String hwMinText, String hwMaxText,
                                     String availableGovernors, String availableFrequencies,
                                     String profile, double minRatio, double maxRatio,
                                     StringBuilder report) {
        if (!isKnownPolicy(path)) return new int[]{0, 0};
        String preferredGovernor = chooseGovernor(availableGovernors, profile);
        long hwMin = parseLong(hwMinText), hwMax = parseLong(hwMaxText);
        if (hwMin <= 0L || hwMax < hwMin) {
            report.append("SKIP|").append(path).append("|invalid hardware frequency range\n");
            return new int[]{0, 0};
        }
        long targetMin = minRatio > 0.0d
                ? chooseFrequency(availableFrequencies, hwMin, hwMax, hwMin, minRatio) : hwMin;
        long targetMax = chooseFrequency(availableFrequencies, hwMin, hwMax, targetMin, maxRatio);
        if (preferredGovernor == null && targetMin <= 0L && targetMax <= 0L) {
            report.append("SKIP|").append(path).append("|no writable CPU tuning target\\n");
            return new int[]{0, 0};
        }
        int changed = 0;
        // Lower min before max for Eco/Balanced; raise max before min for Scene/Game.
        if (maxRatio < 0.9d) {
            if (targetMin > 0L && targetMin != parseLong(currentMin) && setCpuMinFrequency(path, targetMin)) changed++;
            if (targetMax > 0L && targetMax != parseLong(currentMax) && setCpuMaxFrequency(path, targetMax)) changed++;
        } else {
            if (targetMax > 0L && targetMax != parseLong(currentMax) && setCpuMaxFrequency(path, targetMax)) changed++;
            if (targetMin > 0L && targetMin != parseLong(currentMin) && setCpuMinFrequency(path, targetMin)) changed++;
        }
        if (preferredGovernor != null && !preferredGovernor.equals(currentGov)
                && setCpuGovernor(path, preferredGovernor)) changed++;
        String verifyGov = shell.exec("cat '" + path + "/scaling_governor' 2>/dev/null", 1000L);
        String verifyMin = shell.exec("cat '" + path + "/scaling_min_freq' 2>/dev/null", 1000L);
        String verifyMax = shell.exec("cat '" + path + "/scaling_max_freq' 2>/dev/null", 1000L);
        boolean verified = (preferredGovernor == null || preferredGovernor.equals(verifyGov == null ? "" : verifyGov.trim()))
                && (targetMin <= 0L || targetMin == parseLong(verifyMin))
                && (targetMax <= 0L || targetMax == parseLong(verifyMax));
        report.append(verified ? "OK|" : "PARTIAL|").append(path)
                .append("|gov=").append(verifyGov == null ? "?" : verifyGov.trim())
                .append("|min=").append(verifyMin == null ? "?" : verifyMin.trim())
                .append("|max=").append(verifyMax == null ? "?" : verifyMax.trim())
                .append("|writes=").append(changed).append('\n');
        return new int[]{1, changed};
    }

    private int[] applyGpuProfile(String fields, String profile, double minRatio, StringBuilder report) {
        String[] p = fields.split("\\|", -1);
        if (p.length < 4 || !"/sys/class/kgsl/kgsl-3d0/devfreq".equals(p[0])) return new int[]{0, 0};
        String base = p[0];
        long currentMin = parseLong(p[1]), currentMax = parseLong(p[2]);
        String available = p[3].trim();
        long hwMin = -1L, hwMax = -1L;
        for (String token : available.split("\\s+")) {
            long v = parseLong(token);
            if (v > 0L && (hwMin < 0L || v < hwMin)) hwMin = v;
            if (v > hwMax) hwMax = v;
        }
        if (hwMin <= 0L || hwMax < hwMin || currentMin <= 0L || currentMax <= 0L) {
            report.append("SKIP|KGSL|available OPP list or min/max unavailable\n");
            return new int[]{0, 0};
        }
        long targetMin = chooseFrequency(available, hwMin, hwMax, hwMin, minRatio);
        if (targetMin <= 0L) {
            report.append("SKIP|KGSL|no supported GPU OPP\n");
            return new int[]{0, 0};
        }
        int changed = 0;
        if (targetMin != currentMin && writeWithBackup(base + "/min_freq", Long.toString(targetMin))) changed++;
        String verify = shell.exec("cat '" + base + "/min_freq' 2>/dev/null", 1000L);
        boolean ok = parseLong(verify) == targetMin;
        report.append(ok ? "OK|KGSL|" : "PARTIAL|KGSL|")
                .append("min_freq=").append(verify == null ? "?" : verify.trim())
                .append("|target=").append(targetMin).append("|writes=").append(changed).append('\n');
        return new int[]{1, changed};
    }

    private static String chooseGovernor(String available, String profile) {
        if (available == null || available.trim().isEmpty()) return null;
        String[] eco = {"powersave", "schedutil", "walt", "interactive", "ondemand", "conservative"};
        String[] game = {"performance", "walt", "schedutil", "interactive", "ondemand", "conservative"};
        String[] normal = {"schedutil", "walt", "interactive", "ondemand", "conservative"};
        String[] order = "eco".equals(profile) ? eco : ("game".equals(profile) ? game : normal);
        for (String governor : order) if (containsToken(available, governor)) return governor;
        return null;
    }

    private static long chooseFrequency(String available, long hwMin, long hwMax,
                                        long activeMin, double ratio) {
        if (hwMin <= 0L || hwMax < hwMin) return -1L;
        long floor = Math.max(hwMin, activeMin > 0L ? activeMin : hwMin);
        long target = hwMin + Math.round((hwMax - hwMin) * ratio);
        long best = -1L, firstAllowed = -1L;
        if (available != null && !available.trim().isEmpty()) {
            for (String token : available.trim().split("\\s+")) {
                long value = parseLong(token);
                if (value < floor || value > hwMax) continue;
                if (firstAllowed < 0L || value < firstAllowed) firstAllowed = value;
                if (value <= target && (best < 0L || value > best)) best = value;
            }
            return best > 0L ? best : firstAllowed;
        }
        // Without an OPP list only hardware endpoints are safe to request.
        if (ratio >= 0.99d) return hwMax;
        if (ratio <= 0.01d) return hwMin;
        return -1L;
    }

    public synchronized String restore() {
        List<String> paths = new ArrayList<String>(originalValues.keySet());
        java.util.Collections.sort(paths, new java.util.Comparator<String>() {
            @Override public int compare(String left, String right) {
                return Integer.compare(restorePriority(left), restorePriority(right));
            }
        });
        StringBuilder report = new StringBuilder();
        for (String path : paths) {
            String value = originalValues.get(path);
            String out = shell.exec("printf '%s' '" + value + "' > '" + path
                    + "' 2>/dev/null && cat '" + path + "' 2>/dev/null", 2000L);
            boolean ok = out != null && !out.startsWith("__ERR__") && out.trim().equals(value);
            report.append(ok ? "RESTORED|" : "RESTORE_FAILED|")
                    .append(path).append('=').append(out == null ? "null" : out.trim()).append('\n');
            if (ok) originalValues.remove(path);
        }
        return report.toString();
    }

    private static int restorePriority(String path) {
        if (path.endsWith("/scaling_min_freq") || path.endsWith("/min_freq")) return 0;
        if (path.endsWith("/scaling_max_freq") || path.endsWith("/max_freq")) return 2;
        return 1;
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
