package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Optional memory and storage performance controls. Changes last until the kernel resets them. */
public final class PerformanceControls {
    private static final String VM="/proc/sys/vm/";
    private static final class Spec {
        final String id,label,screen,group,key;
        final int min,max;
        Spec(String i,String l,String s,String g,String k,int a,int b) {
            id=i;label=l;screen=s;group=g;key=k;min=a;max=b;
        }
    }
    private static Spec vm(String id,String label,String key,int min,int max) {
        return new Spec(id,label,"home","Memori",key,min,max);
    }
    private static Spec disk(String id,String label,String key,int min,int max) {
        return new Spec(id,label,"live","Penyimpanan",key,min,max);
    }
    private static final Spec[] SPECS={
        vm("swappiness","Kecenderungan swap","swappiness",0,100),
        vm("cache_pressure","Tekanan cache inode/dentry","vfs_cache_pressure",50,200),
        vm("page_cluster","Baca awal swap (page-cluster)","page-cluster",0,3),
        vm("dirty_background","Ambang tulis latar (%)","dirty_background_ratio",1,10),
        vm("dirty_limit","Ambang tulis kotor (%)","dirty_ratio",5,30),
        vm("compaction","Kompaksi memori proaktif","compaction_proactiveness",0,20),
        disk("read_ahead","Baca awal disk (KiB)","read_ahead_kb",64,2048),
        disk("requests","Kedalaman antrean I/O","nr_requests",16,512),
        disk("scheduler","Penjadwal I/O","scheduler",0,0),
        disk("affinity","Afinitas penyelesaian I/O","rq_affinity",0,2)
    };
    private static final class Node {
        final Spec spec;
        final String id,path;
        String current="";
        boolean available;
        ArrayList<String> choices=new ArrayList<String>();
        Node(Spec s,String i,String p) { spec=s;id=i;path=p; }
    }
    private final RootShell shell;
    private final SharedPreferences prefs;
    public PerformanceControls(Context c,RootShell shell) {
        this.shell=shell;
        prefs=c.getApplicationContext().getSharedPreferences("performance_controls_backup_v1",Context.MODE_PRIVATE);
    }

    private Map<String,Node> nodes() {
        StringBuilder cmd=new StringBuilder();
        for (Spec s:SPECS) if ("Memori".equals(s.group)) {
            cmd.append("printf 'V|").append(s.id).append("|%s|%s\\n' \"$(cat ")
                .append(VM).append(s.key).append(" 2>/dev/null)\" \"$(test -w ")
                .append(VM).append(s.key).append(" && echo 1 || echo 0)\"; ");
        }
        cmd.append("printf 'D|%s|%s\\n' \"$(cat /proc/sys/vm/dirty_bytes 2>/dev/null)\" ")
            .append("\"$(cat /proc/sys/vm/dirty_background_bytes 2>/dev/null)\"; ")
            .append("for d in /sys/block/sd* /sys/block/mmcblk* /sys/block/nvme*; do [ -d \"$d/queue\" ] || continue; ")
            .append("printf 'B|%s|%s|%s|%s|%s\\n' \"$(basename \"$d\")\" ")
            .append("\"$(cat \"$d/queue/read_ahead_kb\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/queue/nr_requests\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/queue/scheduler\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/queue/rq_affinity\" 2>/dev/null)\"; done");
        String raw=shell.exec(cmd.toString(),10000L);
        Map<String,Node> out=new LinkedHashMap<String,Node>();
        if (raw==null || raw.trim().isEmpty() || raw.startsWith("__ERR__")) {
            for (Spec spec:SPECS) out.put("perf_"+spec.id,new Node(spec,"perf_"+spec.id,""));
            return out;
        }
        String dirtyBytes="",backgroundBytes="";
        for (String line:raw.split("\\r?\\n")) {
            String[] p=line.split("\\|",-1);
            if (p.length==3 && "D".equals(p[0])) {dirtyBytes=p[1];backgroundBytes=p[2];}
        }
        for (String line:raw.split("\\r?\\n")) {
            String[] p=line.split("\\|",-1);
            if (p.length==4 && "V".equals(p[0])) {
                Spec s=spec(p[1]);
                if (s==null || !"Memori".equals(s.group)) continue;
                Node n=new Node(s,"perf_"+s.id,VM+s.key);
                n.current=p[2];n.available=PerformancePolicy.integer(n.current) && "1".equals(p[3]);
                // Ratio writes clear the corresponding byte setting. Do not change byte-based configurations.
                if (("dirty_limit".equals(s.id) || "dirty_background".equals(s.id))
                        && (!"0".equals(dirtyBytes) || !"0".equals(backgroundBytes))) n.available=false;
                out.put(n.id,n);
            } else if (p.length==6 && "B".equals(p[0]) && PerformancePolicy.device(p[1])) {
                for (Spec s:SPECS) if ("Penyimpanan".equals(s.group)) {
                    String id="perf_"+s.id+"@"+p[1],path="/sys/block/"+p[1]+"/queue/"+s.key;
                    Node n=new Node(s,id,path);
                    if ("scheduler".equals(s.id)) {
                        n.current=PerformancePolicy.selectedScheduler(p[4],n.choices);
                        n.available=!n.current.isEmpty() && !n.choices.isEmpty();
                    } else {
                        n.current="read_ahead".equals(s.id)?p[2]:"requests".equals(s.id)?p[3]:p[5];
                        n.available=PerformancePolicy.integer(n.current);
                    }
                    out.put(id,n);
                }
            }
        }
        // Check writability in a single call for all discovered block nodes.
        StringBuilder checks=new StringBuilder();
        for (Node n:out.values()) if ("Penyimpanan".equals(n.spec.group) && n.available)
            checks.append("printf 'W|").append(n.id).append("|%s\\n' \"$(test -w '")
                .append(n.path).append("' && echo 1 || echo 0)\"; ");
        if (checks.length()>0) {
            String writable=shell.exec(checks.toString(),4000L);
            java.util.HashSet<String> allowed=new java.util.HashSet<String>();
            if (writable!=null) for (String line:writable.split("\\r?\\n")) {
                String[] p=line.split("\\|",-1);
                if (p.length==3 && "W".equals(p[0]) && "1".equals(p[2])) allowed.add(p[1]);
            }
            for (Node n:out.values()) if ("Penyimpanan".equals(n.spec.group) && !allowed.contains(n.id)) n.available=false;
        }
        for (Spec s:SPECS) {
            boolean found=false;
            for (Node n:out.values()) if (n.spec==s) {found=true;break;}
            if (!found) out.put("perf_"+s.id,new Node(s,"perf_"+s.id,""));
        }
        return out;
    }
    private static Spec spec(String id) {
        for (Spec s:SPECS) if (s.id.equals(id)) return s;
        return null;
    }
    private JSONObject backup() {
        try { return new JSONObject(prefs.getString("values","{}")); }
        catch (JSONException ignored) { return new JSONObject(); }
    }
    private boolean save(JSONObject o) { return prefs.edit().putString("values",o.toString()).commit(); }
    private static JSONObject result(boolean ok,String message) {
        JSONObject o=new JSONObject();
        try {o.put("ok",ok);o.put("message",message);} catch (JSONException ignored) {}
        return o;
    }
    public synchronized JSONArray items() {
        JSONArray a=new JSONArray();JSONObject b=backup();
        Map<String,Node> found=nodes();
        java.util.Iterator<String> saved=b.keys();
        while (saved.hasNext()) {
            String id=saved.next();
            if (found.containsKey(id) || !id.startsWith("perf_")) continue;
            String[] parts=id.substring(5).split("@",-1);
            Spec spec=spec(parts[0]);
            if (spec!=null && (parts.length==1 || (parts.length==2 && PerformancePolicy.device(parts[1]))))
                found.put(id,new Node(spec,id,""));
        }
        for (Node n:found.values()) try {
            JSONObject o=new JSONObject();o.put("id",n.id);o.put("label",n.spec.label);
            o.put("screen",n.spec.screen);o.put("group",n.spec.group);o.put("section","performance");
            o.put("current",n.current);o.put("available",n.available);o.put("saved",b.has(n.id));
            o.put("min",n.spec.min);o.put("max",n.spec.max);o.put("step",1);
            JSONArray choices=new JSONArray();for (String v:n.choices) choices.put(v);
            o.put("options",choices);a.put(o);
        } catch (JSONException ignored) {}
        return a;
    }
    public synchronized int backupCount() { return backup().length(); }
    private String read(Node n) {
        if (n.path.isEmpty()) return "";
        String v=shell.exec("cat '"+n.path+"' 2>/dev/null",2000L);
        if (v==null || v.startsWith("__ERR__")) return "";
        if ("scheduler".equals(n.spec.id)) return PerformancePolicy.selectedScheduler(v,new ArrayList<String>());
        return v.trim();
    }
    private static boolean accepts(Node n,String v,boolean restore) {
        if (n==null || !n.available || v==null) return false;
        if ("scheduler".equals(n.spec.id)) return n.choices.contains(v);
        return PerformancePolicy.numberAllowed(v,n.spec.min,n.spec.max,restore);
    }
    private boolean ordered(Node n,String v,Map<String,Node> all) {
        String peer=null;
        if ("dirty_limit".equals(n.spec.id)) peer="perf_dirty_background";
        if ("dirty_background".equals(n.spec.id)) peer="perf_dirty_limit";
        if (peer==null) return true;
        Node p=all.get(peer);String other=p==null?"":read(p);
        if (!PerformancePolicy.integer(other)) return false;
        return PerformancePolicy.ordered(n.spec.id,Long.parseLong(v),Long.parseLong(other));
    }
    private boolean write(Node n,String v) {
        shell.exec("printf '%s' '"+v+"' > '"+n.path+"' 2>/dev/null",2500L);
        return v.equals(read(n));
    }
    public synchronized JSONObject apply(String id,String value) {
        Map<String,Node> all=nodes();Node n=all.get(id);
        if (!accepts(n,value,false) || !ordered(n,value,all))
            return result(false,"Nilai tidak didukung atau melanggar urutan ambang.");
        String before=read(n);
        if (!before.equals(n.current) || before.isEmpty()) return result(false,"Nilai berubah. Baca ulang dahulu.");
        if (before.equals(value)) return result(true,"Nilai sudah sesuai.");
        JSONObject b=backup(),e=b.optJSONObject(id);
        try {
            if (e!=null && !before.equals(e.optString("last")))
                return result(false,"Nilai berubah di luar panel. Periksa cadangan.");
            if (e==null) {e=new JSONObject();e.put("original",before);}
            e.put("last",value);b.put(id,e);
            if (!save(b)) return result(false,"Gagal menyimpan cadangan.");
            if (write(n,value)) return result(true,"Perubahan terverifikasi lewat baca ulang.");
            String actual=read(n);
            if (!before.equals(actual) && accepts(n,before,true) && ordered(n,before,all) && write(n,before)) actual=before;
            if (before.equals(actual)) {
                e.put("last",before);
                if (before.equals(e.optString("original"))) b.remove(id);
            } else e.put("last",actual);
            save(b);
        } catch (JSONException ignored) {}
        return result(false,"Penulisan tidak terverifikasi. Periksa cadangan.");
    }
    public synchronized JSONObject restore(String id) {
        JSONObject b=backup();Map<String,Node> all=nodes();
        ArrayList<String> keys=new ArrayList<String>();java.util.Iterator<String> it=b.keys();
        while (it.hasNext()) {String k=it.next();if (id==null || id.isEmpty() || id.equals(k)) keys.add(k);}
        int count=0;
        for (int pass=0;pass<3;pass++) for (String k:keys) {
            JSONObject e=b.optJSONObject(k);Node n=all.get(k);
            if (e==null || n==null || !n.available) continue;
            String original=e.optString("original"),last=e.optString("last"),current=read(n);
            if (current.equals(original) || (current.equals(last) && accepts(n,original,true)
                    && ordered(n,original,all) && write(n,original))) {b.remove(k);save(b);count++;}
        }
        int left=0;for (String k:keys) if (b.has(k)) left++;
        return result(left==0,"Pulih "+count+" · tersisa "+left+(left>0?" (nilai berubah atau tidak didukung).":"."));
    }
}
