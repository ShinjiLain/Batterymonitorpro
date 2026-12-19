package com.bh.monitor;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class LogManager {

    public static final String LOG_DIR = "/storage/emulated/0/pengetesan baterai";
    private static final long ROOT_TIMEOUT_MS = 2500L;
    private static final int CSV_FLUSH_THRESHOLD = 25;

    private final Context context;
    private final RootShell shell;

    private boolean recording = false;
    private long recStartMs = 0L;
    private int recRows = 0;
    private String recFileName = "";
    private String recHeader = "";
    private final StringBuilder pendingCsvBuffer = new StringBuilder();
    private int pendingCsvCount = 0;

    public LogManager(Context context, RootShell shell) {
        this.context = context.getApplicationContext();
        this.shell = shell;
    }

    public boolean isRecording() {
        return recording;
    }

    public int getRecRows() {
        return recRows;
    }

    public String getRecFileName() {
        return recFileName;
    }

    public long getRecElapsedSec() {
        if (!recording || recStartMs <= 0L) {
            return 0L;
        }
        return Math.max(0L, (System.currentTimeMillis() - recStartMs) / 1000L);
    }

    public JSONObject saveSnapshot(JSONObject snap) {
        try {
            ensureTargetDir();
            String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            String base = "bh_" + ts + "_snap";
            JSONObject safeSnap = (snap != null) ? snap : new JSONObject();
            String jsonStr = safeSnap.toString(2);

            List<String> existingFiles = queryLogNamesSafe();
            String txtContent = buildTxtReport(base, ts, safeSnap, jsonStr, existingFiles);
            String htmlContent = buildHtmlReport(base, ts, safeSnap, jsonStr, existingFiles);

            publishFile(base + ".txt", txtContent);
            publishFile(base + ".html", htmlContent);

            JSONObject out = okJson("Saved snapshot (txt + html)", LOG_DIR + "/" + base + ".txt");
            out.put("txt_path", LOG_DIR + "/" + base + ".txt");
            out.put("html_path", LOG_DIR + "/" + base + ".html");
            return out;
        } catch (Exception e) {
            return errJson(formatError(e));
        }
    }

    public JSONObject startCsvRecording() {
        try {
            ensureTargetDir();
            pendingCsvBuffer.setLength(0);
            pendingCsvCount = 0;

            String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            recFileName = "bh_" + ts + "_rec.csv";
            recRows = 0;
            recStartMs = System.currentTimeMillis();
            recHeader = "Timestamp,status,soc_sys,pct_full,pct_design,soh_pct,deg_pct,voltage_v,ocv_v,current_ma_signed,power_w,temp_c,r_mohm,joule_w,usb_in_w,c_rate,energy_wh,ram_used_gb,gpu_mhz,score,grade";
            recording = true;

            File cacheFile = new File(context.getCacheDir(), "hdr_" + recFileName);
            writeUtf8(cacheFile, recHeader + "\n");
            File target = new File(LOG_DIR, recFileName);

            String cmd = "mv -f " + shQuote(cacheFile.getAbsolutePath()) + " " + shQuote(target.getAbsolutePath())
                    + " && chown media_rw:media_rw " + shQuote(target.getAbsolutePath())
                    + " && chmod 0664 " + shQuote(target.getAbsolutePath());
            ShellResult res = runRoot(cmd);
            if (!res.ok) {
                safeDelete(cacheFile);
                recording = false;
                recStartMs = 0L;
                return errJson("RootShell: " + summarizeOutput(res.output));
            }
            return okJson("Recording started", target.getAbsolutePath());
        } catch (Exception e) {
            recording = false;
            recStartMs = 0L;
            return errJson(formatError(e));
        }
    }

    public JSONObject stopCsvRecording() {
        String lastFile = recFileName;
        int total = recRows;
        String flushErr = null;

        if (!lastFile.isEmpty() && pendingCsvCount > 0) {
            flushErr = flushPendingCsvLocked(lastFile);
        }

        recording = false;
        recStartMs = 0L;
        recFileName = "";
        recRows = 0;
        pendingCsvBuffer.setLength(0);
        pendingCsvCount = 0;

        if (flushErr != null) {
            return errJson("Flush gagal: " + flushErr);
        }

        JSONObject res = okJson("Recording stopped", LOG_DIR + "/" + lastFile);
        try {
            res.put("rows", total);
        } catch (Exception ignored) {
        }
        return res;
    }

    public JSONObject appendCsvRow(JSONObject sample) {
        if (!recording || recFileName.isEmpty()) {
            return errJson("Not recording");
        }
        String rowLine = formatCsvRow(sample);
        pendingCsvBuffer.append(rowLine).append('\n');
        pendingCsvCount++;
        recRows++;

        if (pendingCsvCount >= CSV_FLUSH_THRESHOLD) {
            String err = flushPendingCsvLocked(recFileName);
            if (err != null) {
                return errJson("RootShell: " + err);
            }
        }
        return okJson("Row buffered", LOG_DIR + "/" + recFileName);
    }

    public JSONObject listLogs() {
        try {
            List<String> files = queryLogNamesSafe();
            JSONArray arr = new JSONArray();
            for (String f : files) {
                arr.put(f);
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("dir", LOG_DIR);
            out.put("files", arr);
            return out;
        } catch (Exception e) {
            return errJson(formatError(e));
        }
    }

    public JSONObject readLog(String name) {
        try {
            String safeName = new File(name != null ? name : "").getName();
            if (safeName.isEmpty()) {
                return errJson("Nama file kosong");
            }
            String target = LOG_DIR + "/" + safeName;
            ShellResult res = runRoot("cat " + shQuote(target) + " 2>&1");
            if (!res.ok) {
                return errJson("cat gagal: " + summarizeOutput(res.output));
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("name", safeName);
            out.put("content", res.output != null ? res.output : "");
            return out;
        } catch (Exception e) {
            return errJson(formatError(e));
        }
    }

    public JSONObject deleteLog(String name) {
        try {
            String safeName = new File(name != null ? name : "").getName();
            if (safeName.isEmpty()) {
                return errJson("Nama file kosong");
            }
            String target = LOG_DIR + "/" + safeName;
            ShellResult res = runRoot("rm -f " + shQuote(target) + " 2>&1");
            if (!res.ok) {
                return errJson("rm gagal: " + summarizeOutput(res.output));
            }
            return okJson("Deleted", target);
        } catch (Exception e) {
            return errJson(formatError(e));
        }
    }

    private String flushPendingCsvLocked(String targetFileName) {
        if (pendingCsvCount == 0 || pendingCsvBuffer.length() == 0) {
            return null;
        }
        File cacheFile = new File(context.getCacheDir(), "batch_" + targetFileName);
        File target = new File(LOG_DIR, targetFileName);
        try {
            writeUtf8(cacheFile, pendingCsvBuffer.toString());
            String cmd = "cat " + shQuote(cacheFile.getAbsolutePath())
                    + " >> " + shQuote(target.getAbsolutePath())
                    + " && chown media_rw:media_rw " + shQuote(target.getAbsolutePath())
                    + " && chmod 0664 " + shQuote(target.getAbsolutePath());
            ShellResult res = runRoot(cmd);
            safeDelete(cacheFile);
            if (!res.ok) {
                return summarizeOutput(res.output);
            }
            pendingCsvBuffer.setLength(0);
            pendingCsvCount = 0;
            return null;
        } catch (Exception e) {
            safeDelete(cacheFile);
            return formatError(e);
        }
    }

    private List<String> queryLogNamesSafe() {
        List<String> files = new ArrayList<>();
        try {
            ShellResult res = runRoot("ls -1t " + shQuote(LOG_DIR) + " 2>/dev/null");
            if (res.ok && res.output != null && !res.output.trim().isEmpty()) {
                for (String line : res.output.split("\\r?\\n")) {
                    String t = line.trim();
                    if (!t.isEmpty() && !t.startsWith("ls:") && !".probe".equals(t)) {
                        files.add(t);
                    }
                }
                return files;
            }
        } catch (Exception ignored) {
        }

        File dir = new File(LOG_DIR);
        File[] list = dir.listFiles();
        if (list != null) {
            Arrays.sort(list, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (File f : list) {
                String name = f.getName();
                if (!".probe".equals(name)) {
                    files.add(name);
                }
            }
        }
        return files;
    }

    private String formatCsvRow(JSONObject s) {
        if (s == null) {
            return String.valueOf(System.currentTimeMillis());
        }
        String[] keys = {
            "timestamp", "status", "soc_sys", "pct_full", "pct_design",
            "soh_pct", "deg_pct", "voltage_v", "ocv_v", "current_ma_signed",
            "power_w", "temp_c", "r_mohm", "joule_w", "usb_in_w",
            "c_rate", "energy_wh", "ram_used_gb", "gpu_mhz", "score", "grade"
        };
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            Object v = s.opt(keys[i]);
            if (i == 0 && (v == null || JSONObject.NULL.equals(v))) {
                sb.append(System.currentTimeMillis());
            } else {
                String text = (v == null || JSONObject.NULL.equals(v)) ? "" : String.valueOf(v);
                if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
                    text = "\"" + text.replace("\"", "\"\"") + "\"";
                }
                sb.append(text);
            }
        }
        return sb.toString();
    }

    private void publishFile(String fileName, String content) throws IOException {
        File cacheFile = new File(context.getCacheDir(), "stage_" + fileName);
        File targetFile = new File(LOG_DIR, fileName);
        writeUtf8(cacheFile, content);

        String cmd = "mv -f " + shQuote(cacheFile.getAbsolutePath()) + " " + shQuote(targetFile.getAbsolutePath())
                + " && chown media_rw:media_rw " + shQuote(targetFile.getAbsolutePath())
                + " && chmod 0664 " + shQuote(targetFile.getAbsolutePath());

        ShellResult res = runRoot(cmd);
        if (!res.ok) {
            safeDelete(cacheFile);
            throw new IOException("mv gagal: " + summarizeOutput(res.output));
        }
    }

    private void ensureTargetDir() throws IOException {
        String cmd = "mkdir -p " + shQuote(LOG_DIR)
                + " && chown media_rw:media_rw " + shQuote(LOG_DIR)
                + " && chmod 2770 " + shQuote(LOG_DIR);
        ShellResult res = runRoot(cmd);
        if (!res.ok) {
            throw new IOException("mkdir gagal: " + summarizeOutput(res.output));
        }
    }

    private static void writeUtf8(File file, String content) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Gagal membuat cache dir");
        }
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static void safeDelete(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static String buildTxtReport(String base, String ts, JSONObject snap, String jsonStr, List<String> files) {
        JSONObject cap = snap.optJSONObject("capacity");
        JSONObject health = snap.optJSONObject("healthDetail");
        JSONObject elec = snap.optJSONObject("electrical");
        JSONObject speed = snap.optJSONObject("speed");
        JSONObject loss = snap.optJSONObject("loss");
        JSONObject identity = snap.optJSONObject("identity");
        JSONObject energy = snap.optJSONObject("energy");
        JSONObject limits = snap.optJSONObject("limits");
        JSONObject thermal = snap.optJSONObject("thermal");
        JSONObject hardware = snap.optJSONObject("hardware");
        JSONObject network = snap.optJSONObject("network");
        JSONObject drain = snap.optJSONObject("drain");
        JSONObject score = snap.optJSONObject("score");

        StringBuilder sb = new StringBuilder();
        sb.append("========================================\n");
        sb.append("BATTERY MONITOR PRO REPORT (").append(base).append(")\n");
        sb.append("Waktu     : ").append(ts).append('\n');
        sb.append("Perangkat : ").append(snap.optString("model", "-"))
          .append(" (").append(snap.optString("device", "-")).append(")\n");
        sb.append("========================================\n\n");

        sb.append("[1] STATUS & ROOT\n");
        sb.append("  Root UID  : ").append(snap.optString("uid", "-"))
          .append(" (").append(snap.optString("user", "-")).append(")\n");
        sb.append("  SELinux   : ").append(snap.optString("selinux", "-")).append('\n');
        sb.append("  Sysfs OK  : ").append(snap.optString("sysfsOk", "-")).append('\n');
        sb.append("  Status    : ").append(snap.optString("status", "-")).append('\n');
        sb.append("  Health    : ").append(snap.optString("health", "-")).append("\n\n");

        sb.append("[2] KAPASITAS\n");
        if (cap != null) {
            sb.append("  SOC Sys   : ").append(cap.opt("socSys")).append(" %\n");
            sb.append("  SOC Dec   : ").append(cap.opt("socDec")).append(" %\n");
            sb.append("  vs Full   : ").append(cap.opt("pctFull")).append(" % (")
              .append(cap.opt("nowMah")).append(" / ").append(cap.opt("fullMah")).append(" mAh)\n");
            sb.append("  vs Design : ").append(cap.opt("pctDesign")).append(" % (")
              .append(cap.opt("usedDesignMah")).append(" / ").append(cap.opt("designMah")).append(" mAh)\n\n");
        }

        sb.append("[3] KESEHATAN (SOH) & DEGRADASI\n");
        if (health != null) {
            sb.append("  SOH       : ").append(health.opt("soh")).append(" %\n");
            sb.append("  Degradasi : ").append(health.opt("degradation")).append(" % (")
              .append(health.opt("lostMah")).append(" mAh)\n");
            sb.append("  Cycle     : ").append(health.opt("cycle")).append("\n\n");
        }

        sb.append("[4] VOLTASE, ARUS & DAYA\n");
        if (elec != null) {
            sb.append("  Voltase   : ").append(elec.opt("voltage_v")).append(" V (OCV: ")
              .append(elec.opt("vOcv")).append(" V)\n");
            sb.append("  Delta V   : ").append(elec.opt("dV")).append(" V\n");
            sb.append("  Arus      : ").append(elec.opt("iMaSigned")).append(" mA\n");
            sb.append("  Daya Bat  : ").append(elec.opt("power_w")).append(" W\n\n");
        }

        sb.append("[5] KECEPATAN & ETA\n");
        if (speed != null) {
            sb.append("  Laju      : ").append(speed.opt("mahPerHr")).append(" mAh/j | ")
              .append(speed.opt("pctPerHr")).append(" %/j | ").append(speed.opt("cRate")).append(" C\n");
            sb.append("  ETA       : ").append(speed.opt("etaStr")).append("\n\n");
        }

        sb.append("[6] SUHU, RESISTANSI & RUGI PANAS\n");
        if (loss != null) {
            sb.append("  Suhu      : ").append(loss.opt("tempC")).append(" C (")
              .append(loss.opt("tempLabel")).append(")\n");
            sb.append("  R Int     : ").append(loss.opt("rOhmSys")).append(" Ohm\n");
            sb.append("  Rugi I2R  : ").append(loss.opt("jouleW")).append(" W\n");
            sb.append("  USB In    : ").append(loss.opt("usbInW")).append(" W\n\n");
        }

        sb.append("[7] IDENTITAS BATERAI\n");
        if (identity != null) {
            sb.append("  Teknologi : ").append(identity.opt("tech")).append('\n');
            sb.append("  Model     : ").append(identity.opt("modelName")).append('\n');
            sb.append("  Authentic : ").append(identity.opt("authentic")).append("\n\n");
        }

        sb.append("[8] ENERGI (Wh / J / C)\n");
        if (energy != null) {
            sb.append("  E Sisa    : ").append(energy.opt("eNowWh")).append(" Wh\n");
            sb.append("  E Full    : ").append(energy.opt("eFullWh")).append(" Wh\n");
            sb.append("  E Desain  : ").append(energy.opt("eDesignWh")).append(" Wh\n\n");
        }

        sb.append("[9..15] RINGKASAN TAMBAHAN\n");
        if (limits != null) {
            sb.append("  Limits    : maxChgI=").append(limits.opt("maxChgI")).append(" | maxChgV=")
              .append(limits.opt("maxChgV")).append('\n');
        }
        if (thermal != null) {
            sb.append("  Thermal   : hotspot=").append(thermal.opt("hotspot")).append(" C\n");
        }
        if (hardware != null) {
            sb.append("  Hardware  : cpu=").append(hardware.opt("cpuOnline")).append(" | display=")
              .append(hardware.opt("displaySize")).append('\n');
        }
        if (network != null) {
            sb.append("  Network   : ").append(network.opt("wifi")).append('\n');
        }
        if (drain != null) {
            sb.append("  Drain     : ").append(drain.opt("onBatt")).append('\n');
        }

        if (score != null) {
            sb.append("\n[16] SKOR KESEHATAN\n");
            sb.append("  SkorTot   : ").append(score.opt("total")).append(" / 100 (Grade ")
              .append(score.optString("grade", "-")).append(")\n");
        }

        String rawDump = snap.optString("rawDump", "");
        if (!rawDump.isEmpty()) {
            sb.append("\n[RAW]\n").append(rawDump).append('\n');
        } else {
            sb.append("\n[RAW]\n").append(jsonStr).append('\n');
        }
        sb.append("Files     : ").append(files.size()).append(" di ").append(LOG_DIR).append('\n');
        return sb.toString();
    }

    private static String buildHtmlReport(String base, String ts, JSONObject snap, String jsonStr, List<String> files) {
        JSONObject score = snap.optJSONObject("score");
        String grade = (score != null) ? score.optString("grade", "-") : "-";
        String total = (score != null) ? String.valueOf(score.opt("total")) : "-";
        String model = snap.optString("model", "-");
        String device = snap.optString("device", "-");
        String reportText = buildTxtReport(base, ts, snap, jsonStr, files);

        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>" + escapeHtml(base) + "</title>"
                + "<style>"
                + "body{margin:0;padding:16px;background:#070c12;color:#dce7f3;font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}"
                + ".card{border:1px solid #1b3146;background:#0c1622;border-radius:12px;padding:14px 16px;margin-bottom:14px}"
                + ".title{font-size:18px;font-weight:700;color:#48b5ff;margin:0 0 6px}"
                + ".meta{font-size:12px;color:#8fa6bd;margin-bottom:10px}"
                + ".badge{display:inline-block;padding:6px 12px;border-radius:8px;border:1px solid #22c55e;background:#0d251a;color:#6ee7a8;font-weight:700;font-size:13px}"
                + "pre{margin:0;padding:14px;border-radius:12px;border:1px solid #1b3146;background:#0a121b;color:#dce7f3;font-size:12px;line-height:1.45;overflow-x:auto;white-space:pre}"
                + "</style></head><body>"
                + "<div class='card'>"
                + "<div class='title'>Battery Monitor Pro - " + escapeHtml(base) + "</div>"
                + "<div class='meta'>" + escapeHtml(ts) + " &bull; " + escapeHtml(model) + " (" + escapeHtml(device) + ")</div>"
                + "<span class='badge'>Skor: " + escapeHtml(total) + " / 100 [Grade " + escapeHtml(grade) + "]</span>"
                + "</div>"
                + "<pre>" + escapeHtml(reportText) + "</pre>"
                + "</body></html>";
    }

    private static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static JSONObject okJson(String msg, String path) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("message", msg);
            o.put("path", path);
        } catch (Exception ignored) {
        }
        return o;
    }

    private static JSONObject errJson(String err) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("error", err);
        } catch (Exception ignored) {
        }
        return o;
    }

    private static String shQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String formatError(Throwable t) {
        String name = t.getClass().getSimpleName();
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return name + " (no message)";
        }
        return name + ": " + msg.trim();
    }

    private static String summarizeOutput(String out) {
        if (out == null || out.trim().isEmpty()) {
            return "exit non-zero";
        }
        String compact = out.trim().replaceAll("\\s+", " ");
        return compact.length() > 160 ? compact.substring(0, 160) + "..." : compact;
    }

    private ShellResult runRoot(String command) {
        try {
            if (shell == null) {
                return new ShellResult(false, "RootShell is null");
            }
            String out = shell.exec(command, ROOT_TIMEOUT_MS);
            if (out != null && (out.startsWith("__ERR__") || out.contains("Permission denied"))) {
                return new ShellResult(false, out);
            }
            return new ShellResult(true, out);
        } catch (Throwable t) {
            return new ShellResult(false, formatError(t));
        }
    }

    private static final class ShellResult {
        final boolean ok;
        final String output;

        ShellResult(boolean ok, String output) {
            this.ok = ok;
            this.output = output;
        }
    }
}
