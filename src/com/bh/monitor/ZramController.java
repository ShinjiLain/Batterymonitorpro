package com.bh.monitor;

import org.json.JSONObject;

/**
 * Conservative zRAM algorithm selector. Writes are allowed only when the
 * zram device is inactive and disksize is zero; it never swapoffs or resets zRAM.
 */
public final class ZramController {
    private final RootShell shell;
    public ZramController(RootShell root){if(root==null)throw new IllegalArgumentException("RootShell required");shell=root;}
    private static void put(JSONObject o,String k,Object v){try{o.put(k,v);}catch(Exception ignored){}}
    public synchronized String inspect(){
        JSONObject out=new JSONObject();
        String cmd="D=/sys/block/zram0; " +
          "if [ ! -d \"$D\" ]; then echo MISSING; exit 0; fi; " +
          "echo ALG=$(cat $D/comp_algorithm 2>/dev/null); " +
          "echo DISKSIZE=$(cat $D/disksize 2>/dev/null); " +
          "echo ACTIVE=$(awk 'NR>1 && $1 ~ /zram/ {print $1}' /proc/swaps 2>/dev/null); " +
          "echo MMSTAT=$(cat $D/mm_stat 2>/dev/null);";
        String result=shell.exec(cmd,3000L);
        put(out,"raw",result==null?"":result);
        put(out,"available",result!=null&&!result.startsWith("__ERR__")&&!result.contains("MISSING"));
        return out.toString();
    }
    public synchronized String setAlgorithm(String algorithm){
        if(algorithm==null||!algorithm.matches("[A-Za-z0-9_-]{1,32}"))return "INVALID_ALGORITHM";
        String state=shell.exec("D=/sys/block/zram0; [ -d $D ] || exit 2; echo ALG=$(cat $D/comp_algorithm); echo SIZE=$(cat $D/disksize); echo ACTIVE=$(awk 'NR>1 && $1 ~ /zram/ {print $1}' /proc/swaps)",3000L);
        if(state==null||state.startsWith("__ERR__"))return "ROOT_OR_DEVICE_UNAVAILABLE";
        if(state.contains("ACTIVE=/dev/")||!state.contains("SIZE=0"))return "REFUSED_ZRAM_ACTIVE_OR_INITIALIZED";
        String available=shell.exec("cat /sys/block/zram0/comp_algorithm 2>/dev/null",2000L);
        boolean found=false;
        if(available!=null)for(String token:available.replace("[","").replace("]","").trim().split("\\s+"))if(token.equals(algorithm))found=true;
        if(!found)return "ALGORITHM_NOT_SUPPORTED";
        String write=shell.exec("printf '%s' '"+algorithm+"' > /sys/block/zram0/comp_algorithm 2>/dev/null && cat /sys/block/zram0/comp_algorithm",2000L);
        return write!=null&&!write.startsWith("__ERR__")&&write.contains("["+algorithm+"]")?"APPLIED":"WRITE_OR_VERIFY_FAILED";
    }
}
