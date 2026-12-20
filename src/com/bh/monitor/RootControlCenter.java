package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit device controls with persistent backups and read-back verification. */
public final class RootControlCenter {
    private static final String CPU="/sys/devices/system/cpu/cpufreq/";
    private static final String GPU="/sys/class/kgsl/kgsl-3d0/devfreq/";
    private final RootShell shell;
    private final PerformanceControls performance;
    private final KernelControls kernel;
    private final SharedPreferences prefs;

    private static final class Spec {
        final String id,label,screen,space,key,choices;
        final double min,max,step;
        Spec(String i,String l,String sc,String ns,String k,String c,double a,double b,double d) {
            id=i;label=l;screen=sc;space=ns;key=k;choices=c;min=a;max=b;step=d;
        }
    }
    private static Spec hw(String id,String label) { return new Spec(id,label,"home","hardware","","",0,0,0); }
    private static Spec choice(String id,String label,String screen,String space,String key,String values) {
        return new Spec(id,label,screen,space,key,values,0,0,0);
    }
    private static Spec range(String id,String label,String screen,String space,String key,double a,double b,double step) {
        return new Spec(id,label,screen,space,key,"",a,b,step);
    }
    private static final Spec[] SPECS={
        hw("cpu_min","Frekuensi minimum CPU"),hw("cpu_max","Frekuensi maksimum CPU"),hw("cpu_gov","Governor CPU"),
        hw("gpu_min","Frekuensi minimum GPU"),hw("gpu_max","Frekuensi maksimum GPU"),hw("gpu_gov","Governor GPU"),
        range("brightness","Kecerahan layar","live","system","screen_brightness",1,255,1),
        choice("brightness_mode","Mode kecerahan","live","system","screen_brightness_mode","0 1"),
        range("brightness_adj","Penyesuaian kecerahan otomatis","live","system","screen_auto_brightness_adj",-1,1,0.1),
        choice("timeout","Waktu layar mati (ms)","live","system","screen_off_timeout","15000 30000 60000 120000 300000 600000 1800000"),
        choice("auto_rotate","Rotasi otomatis","live","system","accelerometer_rotation","0 1"),
        choice("rotation","Orientasi layar","live","system","user_rotation","0 1 2 3"),
        choice("font","Skala font","live","system","font_scale","0.85 1 1.15 1.3 1.5 1.8 2"),
        choice("window_anim","Animasi jendela","live","global","window_animation_scale","0 0.5 1 1.5 2 5 10"),
        choice("transition_anim","Animasi transisi","live","global","transition_animation_scale","0 0.5 1 1.5 2 5 10"),
        choice("duration_anim","Durasi animator","live","global","animator_duration_scale","0 0.5 1 1.5 2 5 10"),
        choice("haptic","Umpan balik haptik","live","system","haptic_feedback_enabled","0 1"),
        choice("sound","Suara sentuhan","live","system","sound_effects_enabled","0 1"),
        choice("stay","Layar aktif saat tersambung (bitmask)","power","global","stay_on_while_plugged_in","0 1 2 3 4 5 6 7"),
        choice("saver","Penghemat daya","power","power","low_power","0 1")
    };
    private static final class Node {
        Spec spec;
        String id,path="",current="";
        ArrayList<String> options=new ArrayList<String>();
        boolean available;
        Node(Spec s,String i) {spec=s;id=i;}
    }
    public RootControlCenter(Context c,RootShell root) {
        shell=root; performance=new PerformanceControls(c,root); kernel=new KernelControls(c,root); prefs=c.getApplicationContext().getSharedPreferences("root_control_center_backup_v1",Context.MODE_PRIVATE);
    }
    private boolean connected() { return shell!=null && shell.connect() && "0".equals(shell.getUid()); }
    private static Spec spec(String id) {
        if (id==null || !id.matches("[a-z_]+(?:@policy[0-9]+)?")) return null;
        String base=id.split("@",-1)[0];
        for (Spec s:SPECS) if (s.id.equals(base)) {
            if (id.indexOf('@')>=0 && !base.startsWith("cpu_")) return null;
            return s;
        }
        return null;
    }
    private static String path(String id) {
        if (id.matches("cpu_(min|max|gov)@policy[0-9]+")) {
            String[] p=id.split("@");
            return CPU+p[1]+"/"+(p[0].endsWith("_min")?"scaling_min_freq":
                p[0].endsWith("_max")?"scaling_max_freq":"scaling_governor");
        }
        if (id.equals("gpu_min")) return GPU+"min_freq";
        if (id.equals("gpu_max")) return GPU+"max_freq";
        if (id.equals("gpu_gov")) return GPU+"governor";
        return "";
    }
    private String read(Node n) {
        String cmd;
        if (!n.path.isEmpty()) cmd="cat '"+n.path+"' 2>/dev/null";
        else if ("power".equals(n.spec.space)) cmd="settings get global low_power 2>/dev/null";
        else cmd="settings get "+n.spec.space+" "+n.spec.key+" 2>/dev/null";
        String v=shell.exec(cmd,2500L);
        return v==null || v.startsWith("__ERR__") ? "" : v.trim();
    }
    private static boolean numeric(String v) { return v!=null && v.matches("-?[0-9]+(?:\\.[0-9]+)?"); }
    private static boolean equal(String a,String b) {
        if (a==null || b==null) return false;
        if (numeric(a)&&numeric(b)) {
            try { return Math.abs(Double.parseDouble(a)-Double.parseDouble(b))<0.00001; }
            catch (NumberFormatException ignored) {}
        }
        return a.equals(b);
    }
    private static void options(Node n,String raw,boolean governor) {
        if (raw==null) return;
        for (String v:raw.trim().split("\\s+")) {
            if (n.options.size()>=200) break;
            if ((governor ? v.matches("[A-Za-z0-9_-]{1,40}") : v.matches("[0-9]{1,12}")) && !n.options.contains(v))
                n.options.add(v);
        }
    }
    private static Node setting(Spec s,String current) {
        Node n=new Node(s,s.id);n.current=current==null?"":current.trim();
        if (!s.choices.isEmpty()) for (String v:s.choices.split(" ")) n.options.add(v);
        n.available=n.current.length()>0 && numeric(n.current);
        return n;
    }
    private static void hardware(Map<String,Node> map,String id,String current,String choices,String low,String high) {
        Spec s=spec(id);if (s==null) return;
        Node n=new Node(s,id);n.path=path(id);n.current=current==null?"":current.trim();
        boolean gov=id.startsWith("cpu_gov") || id.equals("gpu_gov");
        options(n,choices,gov);
        if (!gov && n.options.isEmpty()) {
            if (numeric(low) && !low.equals("0")) n.options.add(low);
            if (numeric(high) && !high.equals("0") && !n.options.contains(high)) n.options.add(high);
        }
        n.available=!n.path.isEmpty() && !n.options.isEmpty() && !n.current.isEmpty()
            && (gov ? n.current.matches("[A-Za-z0-9_-]{1,40}") : numeric(n.current));
        map.put(id,n);
    }
    private Map<String,Node> scanNodes() {
        StringBuilder cmd=new StringBuilder();
        for (Spec s:SPECS) {
            if ("hardware".equals(s.space)) continue;
            String ns="power".equals(s.space)?"global":s.space;
            cmd.append("printf 'S|").append(s.id).append("|%s\\n' \"$(settings get ")
                .append(ns).append(" ").append(s.key).append(" 2>/dev/null)\"; ");
        }
        cmd.append("for d in ").append(CPU).append("policy[0-9]*; do ")
            .append("[ -d \"$d\" ] || continue; ")
            .append("printf 'C|%s|%s|%s|%s|%s|%s|%s|%s\\n' \"$(basename \"$d\")\" ")
            .append("\"$(cat \"$d/scaling_min_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/scaling_max_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/scaling_governor\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/cpuinfo_min_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/cpuinfo_max_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/scaling_available_frequencies\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/scaling_available_governors\" 2>/dev/null)\"; done; ");
        cmd.append("d=").append(GPU).append("; if [ -d \"$d\" ]; then ")
            .append("printf 'G|%s|%s|%s|%s|%s\\n' ")
            .append("\"$(cat \"$d/min_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/max_freq\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/governor\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/available_frequencies\" 2>/dev/null)\" ")
            .append("\"$(cat \"$d/available_governors\" 2>/dev/null)\"; fi");
        String out=shell.exec(cmd.toString(),15000L);
        Map<String,Node> map=new LinkedHashMap<String,Node>();
        if (out==null || out.trim().isEmpty() || out.startsWith("__ERR__")) return map;
        for (String line:out.split("\\r?\\n")) {
            String[] p=line.split("\\|",-1);
            if (p.length==3 && "S".equals(p[0])) {
                Spec s=spec(p[1]);
                if (s!=null && !"hardware".equals(s.space)) map.put(s.id,setting(s,p[2]));
            } else if (p.length==9 && "C".equals(p[0]) && p[1].matches("policy[0-9]+")) {
                hardware(map,"cpu_min@"+p[1],p[2],p[7],p[5],p[6]);
                hardware(map,"cpu_max@"+p[1],p[3],p[7],p[5],p[6]);
                hardware(map,"cpu_gov@"+p[1],p[4],p[8],"","");
            } else if (p.length==6 && "G".equals(p[0])) {
                hardware(map,"gpu_min",p[1],p[4],"","");
                hardware(map,"gpu_max",p[2],p[4],"","");
                hardware(map,"gpu_gov",p[3],p[5],"","");
            }
        }
        for (Spec s:SPECS) {
            boolean found=false;
            for (Node n:map.values()) if (n.spec==s) {found=true;break;}
            if (!found) map.put(s.id,new Node(s,s.id));
        }
        return map;
    }
    private JSONObject backups() {
        try { return new JSONObject(prefs.getString("values","{}")); }
        catch (JSONException ignored) { return new JSONObject(); }
    }
    private boolean save(JSONObject b) { return prefs.edit().putString("values",b.toString()).commit(); }
    private JSONObject result(boolean ok,String msg) {
        JSONObject o=new JSONObject();
        try { o.put("ok",ok);o.put("message",msg); } catch (JSONException ignored) {}
        return o;
    }
    public synchronized JSONObject scan() {
        if (!connected()) return result(false,"Izin root belum tersedia.");
        Map<String,Node> nodes=scanNodes();
        if (nodes.isEmpty()) return result(false,"Pembacaan perangkat gagal.");
        JSONObject out=result(true,"Data root diperbarui"),backup=backups();
        java.util.Iterator<String> saved=backup.keys();
        while (saved.hasNext()) {
            String id=saved.next();Spec spec=spec(id);
            if (spec!=null && !nodes.containsKey(id)) nodes.put(id,new Node(spec,id));
        }
        JSONArray list=new JSONArray();
        try {
            for (Node n:nodes.values()) {
                JSONObject item=new JSONObject();
                item.put("id",n.id);item.put("label",n.spec.label);item.put("screen",n.spec.screen);
                item.put("current",n.current);item.put("available",n.available);item.put("saved",backup.has(n.id));
                JSONArray opts=new JSONArray();for (String v:n.options) opts.put(v);
                item.put("options",opts);item.put("min",n.spec.min);item.put("max",n.spec.max);item.put("step",n.spec.step);
                list.put(item);
            }
            JSONArray extra=performance.items();
            for (int i=0;i<extra.length();i++) list.put(extra.optJSONObject(i));
            JSONArray kernelItems=kernel.items();
            for (int i=0;i<kernelItems.length();i++) list.put(kernelItems.optJSONObject(i));
            out.put("items",list);out.put("backupCount",backup.length()+performance.backupCount()+kernel.backupCount());
        } catch (JSONException ignored) {}
        return out;
    }
    private static boolean accepts(Node n,String value) {
        if (n==null || !n.available || value==null || value.length()>40) return false;
        if (!n.options.isEmpty()) {
            for (String opt:n.options) if (equal(opt,value)) return true;
            return false;
        }
        if (n.spec.step<=0 || !numeric(value)) return false;
        try {
            double v=Double.parseDouble(value),steps=(v-n.spec.min)/n.spec.step;
            return v>=n.spec.min && v<=n.spec.max && Math.abs(steps-Math.rint(steps))<0.00001;
        } catch (NumberFormatException ignored) { return false; }
    }
    private boolean ordered(Node n,String value) {
        String peer=null;
        if (n.id.startsWith("cpu_min@")) peer=n.id.replace("cpu_min@","cpu_max@");
        if (n.id.startsWith("cpu_max@")) peer=n.id.replace("cpu_max@","cpu_min@");
        if (n.id.equals("gpu_min")) peer="gpu_max";
        if (n.id.equals("gpu_max")) peer="gpu_min";
        if (peer==null) return true;
        Node p=new Node(spec(peer),peer);p.path=path(peer);
        String other=read(p);
        if (!numeric(other) || !numeric(value)) return false;
        double a=Double.parseDouble(value),b=Double.parseDouble(other);
        return n.id.contains("_min") ? a<=b : a>=b;
    }
    private boolean write(Node n,String value) {
        String cmd;
        if (!n.path.isEmpty()) cmd="printf '%s' '"+value+"' > '"+n.path+"' 2>/dev/null";
        else if ("power".equals(n.spec.space)) cmd="cmd power set-mode "+value;
        else cmd="settings put "+n.spec.space+" "+n.spec.key+" "+value;
        shell.exec(cmd,3000L);
        return equal(read(n),value);
    }
    public synchronized JSONObject apply(String id,String value) {
        if (!connected()) return result(false,"Izin root belum tersedia.");
        if (id!=null && id.startsWith("perf_")) return performance.apply(id,value);
        if (id!=null && id.startsWith("kernel_")) return kernel.apply(id,value);
        Node n=scanNodes().get(id);
        if (!accepts(n,value) || !ordered(n,value)) return result(false,"Nilai tidak didukung perangkat.");
        if (equal(n.current,value)) return result(true,"Nilai sudah sesuai.");
        String before=read(n);
        if (before.isEmpty() || !equal(before,n.current)) return result(false,"Nilai berubah. Baca ulang dahulu.");
        JSONObject b=backups(),entry=b.optJSONObject(id);
        try {
            if (entry!=null && !equal(entry.optString("last"),before))
                return result(false,"Nilai diubah pihak lain. Periksa dahulu.");
            if (entry==null) {entry=new JSONObject();entry.put("original",before);}
            entry.put("last",value);b.put(id,entry);
            if (!save(b)) return result(false,"Gagal menyimpan cadangan.");
            if (write(n,value)) return result(true,"Perubahan terverifikasi lewat baca ulang.");
            String actual=read(n);
            if (!equal(actual,before)) {
                if (ordered(n,before) && write(n,before)) actual=before;
                else {entry.put("last",actual);save(b);}
            }
            if (equal(actual,before)) {
                entry.put("last",before);
                if (equal(entry.optString("original"),before)) b.remove(id);
                save(b);
            }
            return result(false,"Perubahan tidak terverifikasi. Periksa cadangan.");
        } catch (JSONException ignored) { return result(false,"Gagal menyimpan perubahan."); }
    }
    public synchronized JSONObject restore(String id) {
        if (!connected()) return result(false,"Izin root belum tersedia.");
        if (id!=null && id.startsWith("perf_")) return performance.restore(id);
        if (id!=null && id.startsWith("kernel_")) return kernel.restore(id);
        JSONObject b=backups();Map<String,Node> nodes=scanNodes();
        ArrayList<String> keys=new ArrayList<String>();
        java.util.Iterator<String> it=b.keys();
        while (it.hasNext()) {String k=it.next();if (id==null || id.isEmpty() || id.equals(k)) keys.add(k);}
        int restored=0;
        for (int pass=0;pass<3;pass++) for (String key:keys) {
            JSONObject entry=b.optJSONObject(key);Node n=nodes.get(key);
            if (entry==null || n==null || !n.available) continue;
            String original=entry.optString("original"),last=entry.optString("last"),current=read(n);
            if (equal(current,original)) {b.remove(key);save(b);restored++;continue;}
            if (!equal(current,last) || !accepts(n,original) || !ordered(n,original)) continue;
            if (write(n,original)) {b.remove(key);save(b);restored++;}
        }
        int remaining=0;for (String key:keys) if (b.has(key)) remaining++;
        String message="Pulih "+restored+" · tersisa "+remaining+
            (remaining>0?" (tidak didukung atau berubah di luar panel).":".");
        if (id==null || id.isEmpty()) {
            JSONObject extra=performance.restore("");
            JSONObject kernelResult=kernel.restore("");
            return result(remaining==0 && extra.optBoolean("ok") && kernelResult.optBoolean("ok"),
                    message+" "+extra.optString("message")+" "+kernelResult.optString("message"));
        }
        return result(remaining==0,message);
    }
}
