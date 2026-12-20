package com.bh.monitor;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.view.Display;
import java.io.BufferedReader;
import java.io.FileReader;
import java.util.List;

/** Lightweight, read-only telemetry for the independent Pulse overlay. */
final class PulseTelemetry {
    static final class Sample {
        double fps=Double.NaN,cpu=Double.NaN,gpu=Double.NaN,watts=Double.NaN,temp=Double.NaN,soc=Double.NaN;
        int hz=-1;
    }
    private final Context context;
    private final CpuTickDelta cpu=new CpuTickDelta();
    private final RootShell shell=new RootShell();
    private long lastRootAttempt;
    private boolean rootReady;

    PulseTelemetry(Context c) { context=c.getApplicationContext(); }
    private static String read(String path) {
        StringBuilder out=new StringBuilder();
        try (BufferedReader r=new BufferedReader(new FileReader(path))) {
            String line;
            while (out.length()<20000 && (line=r.readLine())!=null) out.append(line).append('\n');
        } catch (Exception ignored) {}
        return out.toString().trim();
    }
    private String rootBatch() {
        boolean requested=context.getSharedPreferences("display_mode",Context.MODE_PRIVATE)
                .getBoolean("root_requested",false);
        if (!requested) return "";
        long now=android.os.SystemClock.elapsedRealtime();
        if (!rootReady && (lastRootAttempt==0 || now-lastRootAttempt>60000L)) {
            lastRootAttempt=now;
            rootReady=shell.connect();
        }
        if (!rootReady) return "";
        String out=shell.exec(
            "echo __CPU__; grep '^cpu[0-9]' /proc/stat 2>/dev/null; " +
            "echo __GPU__; cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null; " +
            "echo __BUSY__; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; " +
            "echo __FPS__; cat /sys/class/drm/sde-crtc-0/measured_fps 2>/dev/null; echo __END__",
            2500L);
        if (out==null || out.startsWith("__ERR__")) {rootReady=false;return "";}
        return out;
    }
    private static String section(String raw,String start,String end) {
        int a=raw.indexOf(start);
        if (a<0) return "";
        a+=start.length();int b=raw.indexOf(end,a);
        return b<0 ? "" : raw.substring(a,b).trim();
    }
    Sample sample() {
        Sample s=new Sample();
        try {
            String raw=rootBatch(),cpuText,gpuText,busyText,fpsText;
            if (!raw.isEmpty()) {
                cpuText=section(raw,"__CPU__","__GPU__");
                gpuText=section(raw,"__GPU__","__BUSY__");
                busyText=section(raw,"__BUSY__","__FPS__");
                fpsText=section(raw,"__FPS__","__END__");
            } else {
                cpuText=read("/proc/stat");
                gpuText=read("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
                busyText=read("/sys/class/kgsl/kgsl-3d0/gpubusy");
                fpsText=read("/sys/class/drm/sde-crtc-0/measured_fps");
            }
            List<String> cores=PulseMetrics.cores(cpuText);
            s.cpu=PulseMetrics.cpuAverage(cpu.update(cores));
            s.gpu=PulseMetrics.busy(gpuText,busyText);
            s.fps=PulseMetrics.first(fpsText,1000);
        } catch (RuntimeException ignored) {}
        try {
            Intent battery=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery!=null) {
                int level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
                int scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
                if (level>=0 && scale>0 && level<=scale) s.soc=100.0*level/scale;
                int temp=battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
                if (temp!=Integer.MIN_VALUE && temp>=-400 && temp<=1000) s.temp=temp/10.0;
                int mv=battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);
                BatteryManager bm=(BatteryManager)context.getSystemService(Context.BATTERY_SERVICE);
                int ua=bm==null?Integer.MIN_VALUE:bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (mv>0 && ua!=Integer.MIN_VALUE) s.watts=Math.abs(ua*(double)mv/1000000000.0);
            }
            DisplayManager dm=(DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
            Display display=dm==null?null:dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (display!=null && display.getMode()!=null) s.hz=Math.round(display.getMode().getRefreshRate());
        } catch (RuntimeException ignored) {}
        return s;
    }
    void close() { shell.disconnect(); }
}
