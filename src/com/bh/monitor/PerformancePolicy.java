package com.bh.monitor;

import java.util.ArrayList;

/** Values supported by the performance controls. */
final class PerformancePolicy {
    private PerformancePolicy() {}
    static boolean device(String name) {
        return name!=null && name.matches("(?:sd[a-z]+|mmcblk[0-9]+|nvme[0-9]+n[0-9]+)");
    }
    static boolean integer(String v) { return v!=null && v.matches("[0-9]{1,9}"); }
    static boolean numberAllowed(String v,int min,int max,boolean restore) {
        if (!integer(v)) return false;
        long x=Long.parseLong(v);
        return restore ? x<=1000000 : x>=min && x<=max;
    }
    static String selectedScheduler(String raw,ArrayList<String> choices) {
        String current="";
        if (raw==null) return current;
        for (String part:raw.trim().split("\\s+")) {
            boolean active=part.startsWith("[") && part.endsWith("]");
            String token=active?part.substring(1,part.length()-1):part;
            if (!token.matches("[A-Za-z0-9_-]{1,40}")) continue;
            if (!choices.contains(token)) choices.add(token);
            if (active) current=token;
        }
        return current;
    }
    static boolean ordered(String id,long value,long peer) {
        return "dirty_limit".equals(id) ? value>peer : value<peer;
    }
}
