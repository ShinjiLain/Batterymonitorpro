package com.bh.monitor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsers for display counters exposed by the device. Missing values stay unavailable. */
final class PulseMetrics {
    private static final Pattern NUMBER=Pattern.compile("[-+]?[0-9]+(?:\\.[0-9]+)?");
    private PulseMetrics() {}
    static double first(String raw,double max) {
        if (raw==null) return Double.NaN;
        Matcher m=NUMBER.matcher(raw.trim());
        if (!m.find()) return Double.NaN;
        try {
            double n=Double.parseDouble(m.group());
            return n>=0 && n<=max ? n : Double.NaN;
        } catch (NumberFormatException ignored) { return Double.NaN; }
    }
    static double busy(String percent,String counters) {
        double pct=first(percent,100);
        if (!Double.isNaN(pct)) return pct;
        if (counters==null) return Double.NaN;
        String[] p=counters.trim().split("\\s+");
        if (p.length<2) return Double.NaN;
        try {
            double busy=Double.parseDouble(p[0]), total=Double.parseDouble(p[1]);
            return total>0 && busy>=0 && busy<=total ? 100*busy/total : Double.NaN;
        } catch (NumberFormatException ignored) { return Double.NaN; }
    }
    static List<String> cores(String raw) {
        List<String> out=new ArrayList<String>();
        if (raw!=null) for (String line:raw.split("\\r?\\n"))
            if (line.trim().matches("cpu[0-9]+\\s+.*")) out.add(line.trim());
        return out;
    }
    static double cpuAverage(List<CpuTickDelta.Core> cores) {
        double sum=0;int count=0;
        for (CpuTickDelta.Core core:cores) if (core.usage>=0 && core.usage<=100) {sum+=core.usage;count++;}
        return count>0 ? sum/count : Double.NaN;
    }
}
