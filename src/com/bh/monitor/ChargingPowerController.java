package com.bh.monitor;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Charging-current controller. Discovers only standard power_supply nodes.
 * It never writes voltage, enable/suspend, thermal, or charge-state controls.
 * Unknown hardware maxima are treated as the current value (lower-only).
 */
public final class ChargingPowerController {
    private final RootShell shell;
    private final Map<String, String> originals = new LinkedHashMap<String, String>();
    private static final String[] CANDIDATES = {
        "input_current_limit", "constant_charge_current", "current_max"
    };

    public ChargingPowerController(RootShell rootShell) {
        if (rootShell == null) throw new IllegalArgumentException("RootShell required");
        shell = rootShell;
    }

    public synchronized String scan() {
        StringBuilder cmd = new StringBuilder();
        cmd.append("for d in /sys/class/power_supply/*; do [ -d \"$d\" ] || continue; ");
        cmd.append("nm=$(basename \"$d\"); typ=$(cat \"$d/type\" 2>/dev/null); ");
        cmd.append("v=$(cat \"$d/voltage_now\" 2>/dev/null); i=$(cat \"$d/current_now\" 2>/dev/null); ");
        cmd.append("p=$(cat \"$d/power_now\" 2>/dev/null); echo \"PS|$nm|$typ|$v|$i|$p\"; ");
        cmd.append("for n in input_current_limit constant_charge_current current_max; do ");
        cmd.append("[ -f \"$d/$n\" ] || continue; val=$(cat \"$d/$n\" 2>/dev/null); ");
        cmd.append("mx=; [ -r \"$d/${n}_max\" ] && mx=$(cat \"$d/${n}_max\" 2>/dev/null); ");
        cmd.append("if [ -z \"$mx\" ] && [ \"$n\" = constant_charge_current ]; then mx=$(cat \"$d/constant_charge_current_max\" 2>/dev/null); fi; ");
        cmd.append("wr=0; [ -w \"$d/$n\" ] && wr=1; echo \"NODE|$d/$n|$nm|$n|$val|$mx|$wr\"; ");
        cmd.append("done; done");
        String raw = shell.exec(cmd.toString(), 12000L);
        if (raw == null || raw.startsWith("__ERR__")) return "{\\"error\\":\\" + JSONObject.quote(raw == null ? "no output" : raw) + "}";
        try {
            JSONObject out = new JSONObject();
            JSONArray supplies = new JSONArray();
            JSONArray nodes = new JSONArray();
            for (String line : raw.split("\\r?\\n")) {
                String[] p = line.split("\\|", -1);
                if (p.length >= 6 && "PS".equals(p[0])) {
                    JSONObject s = new JSONObject();
                    s.put("name", p[1]); s.put("type", p[2]);
                    long uv = number(p[3]), ua = number(p[4]), uw = number(p[5]);
                    s.put("voltageV", uv > 0 ? uv / 1000000.0 : 0);
                    s.put("currentA", ua != 0 ? Math.abs(ua) / 1000000.0 : 0);
                    s.put("powerW", uw > 0 ? uw / 1000000.0 : 0);
                    supplies.put(s);
                } else if (p.length >= 7 && "NODE".equals(p[0])) {
                    long value = number(p[4]), advertised = number(p[5]);
                    if (value <= 0) continue;
                    long max = advertised > 0 ? Math.min(advertised, 10000000L) : value;
                    JSONObject n = new JSONObject();
                    n.put("path", p[1]); n.put("supply", p[2]); n.put("node", p[3]);
                    n.put("currentmA", value / 1000L); n.put("maxmA", max / 1000L);
                    n.put("writable", "1".equals(p[6]));
                    n.put("increaseSupported", advertised > value);
                    nodes.put(n);
                }
            }
            out.put("supplies", supplies); out.put("nodes", nodes);
            out.put("note", "Current values are kernel telemetry. A node without an advertised maximum is limited to its current value (lower-only).");
            return out.toString();
        } catch (Exception e) {
            return "{\\"error\\":\\"PARSE_FAILED\\"}";
        }
    }

    public synchronized String apply(String path, int milliAmps) {
        if (!validPath(path) || milliAmps < 100 || milliAmps > 10000)
            return result(false, "INVALID_ARGUMENT", 0, 0);
        String base = shell.exec("cat '" + path + "' 2>/dev/null", 1500L);
        if (base == null || base.startsWith("__ERR__")) return result(false, "NODE_UNREADABLE", 0, 0);
        long old = number(base);
        if (old <= 0) return result(false, "INVALID_NODE_VALUE", 0, 0);
        String dir = path.substring(0, path.lastIndexOf('/'));
        String node = path.substring(path.lastIndexOf('/') + 1);
        String maxRaw = shell.exec("cat '" + dir + "/" + node + "_max' 2>/dev/null", 1200L);
        long max = number(maxRaw);
        if (max <= 0 && "constant_charge_current".equals(node))
            max = number(shell.exec("cat '" + dir + "/constant_charge_current_max' 2>/dev/null", 1200L));
        if (max <= 0) max = old; // no kernel-advertised maximum: allow reductions only
        max = Math.min(max, 10000000L);
        long requested = ((long) milliAmps) * 1000L;
        if (requested > max) return result(false, "ABOVE_KERNEL_ADVERTISED_MAX_" + (max / 1000L) + "mA", old, max);
        String writable = shell.exec("[ -w '" + path + "' ] && echo yes || echo no", 1200L);
        if (writable == null || !"yes".equals(writable.trim()))
            return result(false, "NODE_NOT_WRITABLE", old, max);
        if (!originals.containsKey(path)) originals.put(path, Long.toString(old));
        String verify = shell.exec("printf '%s' '" + requested + "' > '" + path + "' 2>/dev/null && cat '" + path + "' 2>/dev/null", 2500L);
        long actual = number(verify);
        boolean ok = actual == requested;
        if (!ok && !originals.containsKey(path)) originals.remove(path);
        return result(ok, ok ? "APPLIED_AND_VERIFIED" : "WRITE_OR_VERIFY_FAILED", actual, max);
    }

    public synchronized String restore() {
        StringBuilder report = new StringBuilder();
        for (Map.Entry<String, String> e : originals.entrySet()) {
            if (!validPath(e.getKey())) continue;
            String out = shell.exec("printf '%s' '" + e.getValue() + "' > '" + e.getKey() + "' 2>/dev/null && cat '" + e.getKey() + "' 2>/dev/null", 2000L);
            report.append(e.getKey()).append(" -> ").append(out == null ? "null" : out.trim()).append("\\n");
        }
        originals.clear();
        return report.length() == 0 ? "Tidak ada perubahan untuk dipulihkan." : report.toString();
    }

    private static boolean validPath(String path) {
        return path != null && path.matches("/sys/class/power_supply/[A-Za-z0-9_.:-]+/(input_current_limit|constant_charge_current|current_max)");
    }
    private static long number(String value) {
        try { return Long.parseLong(value == null ? "" : value.trim()); } catch (Exception e) { return -1L; }
    }
    private static String result(boolean ok, String error, long actualUa, long maxUa) {
        try {
            JSONObject j = new JSONObject();
            j.put("ok", ok); j.put("message", error);
            j.put("actualmA", actualUa > 0 ? actualUa / 1000L : 0);
            j.put("maxmA", maxUa > 0 ? maxUa / 1000L : 0);
            return j.toString();
        } catch (Exception e) { return "{\\"ok\\":false}"; }
    }
}
