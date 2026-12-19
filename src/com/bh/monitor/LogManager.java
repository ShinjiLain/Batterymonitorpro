package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LogManager {
    public static final String LOG_DIR = "/storage/emulated/0/pengetesan baterai";
    private static final String PREFS = "bh_log_prefs";
    private static final Pattern SAFE_NAME = Pattern.compile("^bh_[A-Za-z0-9_.-]+\\.(txt|html|csv)$");
    private static final Pattern TES_NUM = Pattern.compile("_tes([0-9]+)");

    private final Context context;
    private final RootShell shell;
    private volatile boolean recording = false;
    private volatile String recPath = "";
    private volatile String recFileName = "";
    private volatile int recRows = 0;
    private volatile long recStartMs = 0L;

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
        return (System.currentTimeMillis() - recStartMs) / 1000L;
    }

    private String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private String nowTime() {
        return new SimpleDateFormat("HH-mm-ss", Locale.US).format(new Date());
    }

    private void ensureDir() {
        shell.exec("mkdir -p " + RootShell.sq(LOG_DIR) + " 2>/dev/null; chmod 775 " + RootShell.sq(LOG_DIR) + " 2>/dev/null", 4000L);
    }

    private void fixPerms(String path) {
        String q = RootShell.sq(path);
        shell.exec("chown 1023:1023 " + q + " 2>/dev/null; chmod 664 " + q + " 2>/dev/null", 3000L);
    }

    private int nextDailyTestNumber(String day) {
        ensureDir();
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String savedDay = sp.getString("last_day", "");
        int savedNo = day.equals(savedDay) ? sp.getInt("last_no", 0) : 0;

        int maxInFolder = 0;
        String out = shell.exec("ls -1 " + RootShell.sq(LOG_DIR) + "/bh_" + day + "_*_tes*.txt 2>/dev/null", 4000L);
        if (out.length() > 0) {
            String[] lines = out.split("\\n");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = TES_NUM.matcher(lines[i]);
                if (m.find()) {
                    try {
                        int n = Integer.parseInt(m.group(1));
                        if (n > maxInFolder) maxInFolder = n;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        int next = Math.max(savedNo, maxInFolder) + 1;
        sp.edit().putString("last_day", day).putInt("last_no", next).apply();
        return next;
    }

    public synchronized JSONObject saveSnapshot(JSONObject j) {
        JSONObject res = new JSONObject();
        try {
            if (!shell.isConnected()) {
                res.put("ok", false);
                res.put("error", "Root belum terhubung");
                return res;
            }
            String day = today();
            String tm = nowTime();
            int tesNo = nextDailyTestNumber(day);
            String baseName = "bh_" + day + "_" + tm + "_tes" + tesNo;
            String txtPath = LOG_DIR + "/" + baseName + ".txt";
            String htmlPath = LOG_DIR + "/" + baseName + ".html";
            String csvPath = LOG_DIR + "/" + baseName + ".csv";

            String txt = buildTxtReport(j, tesNo, day + " " + tm.replace('-', ':'));
            String html = buildHtmlReport(j, tesNo, day + " " + tm.replace('-', ':'));
            String csv = TelemetryCollector.getCsvHeader() + "\n" + TelemetryCollector.toCsvRow(j) + "\n";

            boolean ok1 = shell.writeBytes(txtPath, txt.getBytes("UTF-8"), false);
            boolean ok2 = shell.writeBytes(htmlPath, html.getBytes("UTF-8"), false);
            boolean ok3 = shell.writeBytes(csvPath, csv.getBytes("UTF-8"), false);
            fixPerms(txtPath);
            fixPerms(htmlPath);
            fixPerms(csvPath);

            res.put("ok", ok1 && ok2 && ok3);
            res.put("tesNo", tesNo);
            res.put("baseName", baseName);
            res.put("dir", LOG_DIR);
            res.put("txt", baseName + ".txt");
            res.put("html", baseName + ".html");
            res.put("csv", baseName + ".csv");
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", e.getMessage());
            } catch (JSONException ignored) {
            }
        }
        return res;
    }

    public synchronized JSONObject startCsvRecording() {
        JSONObject res = new JSONObject();
        try {
            if (!shell.isConnected()) {
                res.put("ok", false);
                res.put("error", "Root belum terhubung");
                return res;
            }
            String day = today();
            String tm = nowTime();
            int tesNo = nextDailyTestNumber(day);
            recFileName = "bh_" + day + "_" + tm + "_tes" + tesNo + "_live.csv";
            recPath = LOG_DIR + "/" + recFileName;
            String hdr = TelemetryCollector.getCsvHeader() + "\n";
            boolean ok = shell.writeBytes(recPath, hdr.getBytes("UTF-8"), false);
            fixPerms(recPath);
            if (ok) {
                recording = true;
                recRows = 0;
                recStartMs = System.currentTimeMillis();
            }
            res.put("ok", ok);
            res.put("file", recFileName);
            res.put("dir", LOG_DIR);
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", e.getMessage());
            } catch (JSONException ignored) {
            }
        }
        return res;
    }

    public synchronized void appendCsvRow(JSONObject j) {
        if (!recording || !shell.isConnected() || recPath.length() == 0) {
            return;
        }
        try {
            String row = TelemetryCollector.toCsvRow(j) + "\n";
            if (shell.writeBytes(recPath, row.getBytes("UTF-8"), true)) {
                recRows++;
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized JSONObject stopCsvRecording() {
        JSONObject res = new JSONObject();
        try {
            recording = false;
            if (recPath.length() > 0 && shell.isConnected()) {
                fixPerms(recPath);
            }
            res.put("ok", true);
            res.put("file", recFileName);
            res.put("rows", recRows);
            res.put("dir", LOG_DIR);
        } catch (JSONException ignored) {
        }
        return res;
    }

    public synchronized JSONObject listLogs() {
        JSONObject res = new JSONObject();
        JSONArray arr = new JSONArray();
        try {
            if (!shell.isConnected()) {
                res.put("ok", false);
                res.put("files", arr);
                return res;
            }
            ensureDir();
            String cmd = "cd " + RootShell.sq(LOG_DIR) + " 2>/dev/null && ls -1t bh_*.txt bh_*.html bh_*.csv 2>/dev/null | head -n 120 | while IFS= read -r f; do sz=$(stat -c %s \"$f\" 2>/dev/null || echo 0); echo \"$f|$sz\"; done";
            String out = shell.exec(cmd, 5000L);
            if (out.length() > 0) {
                String[] lines = out.split("\\n");
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i].trim();
                    if (!line.contains("|")) continue;
                    int idx = line.indexOf('|');
                    String name = line.substring(0, idx).trim();
                    String szStr = line.substring(idx + 1).trim();
                    if (!SAFE_NAME.matcher(name).matches()) continue;
                    long sz = 0L;
                    try { sz = Long.parseLong(szStr); } catch (NumberFormatException ignored) {}
                    JSONObject o = new JSONObject();
                    o.put("name", name);
                    o.put("size", sz);
                    arr.put(o);
                }
            }
            res.put("ok", true);
            res.put("dir", LOG_DIR);
            res.put("files", arr);
        } catch (JSONException ignored) {
        }
        return res;
    }

    public synchronized JSONObject readLog(String name) {
        JSONObject res = new JSONObject();
        try {
            if (name == null || !SAFE_NAME.matcher(name).matches()) {
                res.put("ok", false);
                res.put("error", "Nama file tidak valid");
                return res;
            }
            if (!shell.isConnected()) {
                res.put("ok", false);
                res.put("error", "Root belum terhubung");
                return res;
            }
            String full = LOG_DIR + "/" + name;
            String content = shell.exec("head -c 65536 " + RootShell.sq(full) + " 2>/dev/null", 5000L);
            res.put("ok", true);
            res.put("name", name);
            res.put("content", content);
            res.put("metrics", extractMetrics(content));
        } catch (JSONException ignored) {
        }
        return res;
    }

    public synchronized JSONObject deleteLog(String name) {
        JSONObject res = new JSONObject();
        try {
            if (name == null || !SAFE_NAME.matcher(name).matches()) {
                res.put("ok", false);
                res.put("error", "Nama file tidak valid");
                return res;
            }
            if (!shell.isConnected()) {
                res.put("ok", false);
                res.put("error", "Root belum terhubung");
                return res;
            }
            shell.exec("rm -f " + RootShell.sq(LOG_DIR + "/" + name), 4000L);
            res.put("ok", true);
            res.put("name", name);
        } catch (JSONException ignored) {
        }
        return res;
    }

    private JSONObject extractMetrics(String txt) throws JSONException {
        JSONObject m = new JSONObject();
        m.put("soh", findNumber(txt, "(?i)(?:SOH|SOH vs D|Kesehatan)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*%"));
        m.put("deg", findNumber(txt, "(?i)Degradasi[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*%"));
        m.put("volt", findNumber(txt, "(?i)(?:Voltase|Voltage)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*V"));
        m.put("temp", findNumber(txt, "(?i)(?:Suhu|Temp)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*(?:°|deg)?\\s*C"));
        m.put("rint", findNumber(txt, "(?i)(?:R\\s*int|R_int)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*m?(?:ohm|Ω)"));
        m.put("soc", findNumber(txt, "(?i)(?:SOC Sys|vs Full|Kapasitas)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)\\s*%"));
        m.put("cycle", findNumber(txt, "(?i)(?:Cycle|Siklus)[^0-9]{0,18}([0-9]+)"));
        m.put("skor", findNumber(txt, "(?i)(?:SkorTot|Skor Total)[^0-9]{0,18}([0-9]+(?:\\.[0-9]+)?)"));
        return m;
    }

    private double findNumber(String text, String regex) {
        if (text == null || text.length() == 0) {
            return -1.0;
        }
        Matcher matcher = Pattern.compile(regex).matcher(text);
        if (matcher.find()) {
            try {
                return Double.parseDouble(matcher.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1.0;
    }

    private String escHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private String fmt(double v, int dec) {
        return String.format(Locale.US, "%." + dec + "f", v);
    }

    private String buildTxtReport(JSONObject j, int tesNo, String stamp) {
        JSONObject cap = j.optJSONObject("capacity");
        JSONObject hl = j.optJSONObject("healthDetail");
        JSONObject el = j.optJSONObject("electrical");
        JSONObject sp = j.optJSONObject("speed");
        JSONObject ls = j.optJSONObject("loss");
        JSONObject id = j.optJSONObject("identity");
        JSONObject en = j.optJSONObject("energy");
        JSONObject usb = j.optJSONObject("usb");
        JSONObject lim = j.optJSONObject("limits");
        JSONObject th = j.optJSONObject("thermal");
        JSONObject hw = j.optJSONObject("hardware");
        JSONObject net = j.optJSONObject("network");
        JSONObject dr = j.optJSONObject("drain");
        JSONObject sc = j.optJSONObject("score");
        if (cap == null) cap = new JSONObject();
        if (hl == null) hl = new JSONObject();
        if (el == null) el = new JSONObject();
        if (sp == null) sp = new JSONObject();
        if (ls == null) ls = new JSONObject();
        if (id == null) id = new JSONObject();
        if (en == null) en = new JSONObject();
        if (usb == null) usb = new JSONObject();
        if (lim == null) lim = new JSONObject();
        if (th == null) th = new JSONObject();
        if (hw == null) hw = new JSONObject();
        if (net == null) net = new JSONObject();
        if (dr == null) dr = new JSONObject();
        if (sc == null) sc = new JSONObject();

        StringBuilder sb = new StringBuilder(4096);
        sb.append("==================================================\n");
        sb.append("  BATTERY MONITOR PRO REPORT (TES #").append(tesNo).append(")\n");
        sb.append("  Waktu     : ").append(stamp).append("\n");
        sb.append("  Perangkat : ").append(j.optString("model")).append(" (").append(j.optString("device")).append(")\n");
        sb.append("==================================================\n\n");

        sb.append("[1] STATUS & ROOT\n");
        sb.append("  Root UID  : ").append(j.optString("uid")).append(" (").append(j.optString("user")).append(")\n");
        sb.append("  SELinux   : ").append(j.optString("selinux")).append("\n");
        sb.append("  Sysfs OK  : ").append(j.optInt("sysfsOk")).append(" / 22\n");
        sb.append("  Status    : ").append(j.optString("status")).append("\n");
        sb.append("  Health    : ").append(j.optString("health")).append("\n\n");

        sb.append("[2] KAPASITAS\n");
        sb.append("  SOC Sys   : ").append(fmt(cap.optDouble("sys"), 0)).append(" %\n");
        sb.append("  SOC Dec   : ").append(cap.optString("socDec", "N/A")).append("\n");
        sb.append("  vs Full   : ").append(fmt(cap.optDouble("pctFull"), 4)).append(" % (")
          .append(fmt(cap.optDouble("nowMah"), 2)).append(" / ").append(fmt(cap.optDouble("fullMah"), 2)).append(" mAh)\n");
        sb.append("  vs Design : ").append(fmt(cap.optDouble("pctDesign"), 4)).append(" % (")
          .append(fmt(cap.optDouble("nowMah"), 2)).append(" / ").append(fmt(cap.optDouble("designMah"), 2)).append(" mAh)\n\n");

        sb.append("[3] KESEHATAN (SOH) & DEGRADASI\n");
        sb.append("  SOH       : ").append(fmt(hl.optDouble("soh"), 4)).append(" %\n");
        sb.append("  Degradasi : ").append(fmt(hl.optDouble("degradation"), 4)).append(" % (-")
          .append(fmt(hl.optDouble("lostMah"), 2)).append(" mAh)\n");
        sb.append("  Cycle     : ").append(hl.optString("cycle", "N/A")).append("\n\n");

        sb.append("[4] VOLTASE, ARUS & DAYA\n");
        sb.append("  Voltase   : ").append(fmt(el.optDouble("v"), 4)).append(" V (OCV: ").append(fmt(el.optDouble("vOcv"), 4)).append(" V)\n");
        sb.append("  Delta V   : ").append(fmt(el.optDouble("dV"), 4)).append(" V\n");
        sb.append("  Arus      : ").append(fmt(el.optDouble("iMaSigned"), 2)).append(" mA (|I|: ").append(fmt(el.optDouble("iMa"), 2)).append(" mA)\n");
        sb.append("  Daya Bat  : ").append(fmt(el.optDouble("pW"), 4)).append(" W\n\n");

        sb.append("[5] KECEPATAN & ETA\n");
        sb.append("  Laju      : ").append(fmt(sp.optDouble("mahPerHr"), 1)).append(" mAh/j | ")
          .append(fmt(sp.optDouble("pctPerHr"), 2)).append(" %/j | ").append(fmt(sp.optDouble("cRate"), 4)).append(" C\n");
        sb.append("  ETA       : ").append(fmt(sp.optDouble("etaHrs"), 2)).append(" jam\n\n");

        sb.append("[6] SUHU, RESISTANSI & RUGI PANAS\n");
        sb.append("  Suhu      : ").append(fmt(ls.optDouble("tempC"), 2)).append(" C (").append(ls.optString("tempLabel")).append(")\n");
        sb.append("  R int     : ").append(fmt(ls.optDouble("rMohmEff"), 2)).append(" mohm (").append(ls.optString("rSrc"))
          .append(" / ").append(ls.optString("rGrade")).append(")\n");
        sb.append("  Rugi I2R  : ").append(fmt(ls.optDouble("pJouleW"), 4)).append(" W (")
          .append(fmt(ls.optDouble("jouleJPerMin"), 2)).append(" J/mnt)\n");
        sb.append("  USB In    : ").append(fmt(ls.optDouble("usbV"), 3)).append(" V x ")
          .append(fmt(ls.optDouble("usbA"), 3)).append(" A = ").append(fmt(ls.optDouble("usbW"), 3)).append(" W\n\n");

        sb.append("[7] IDENTITAS BATERAI\n");
        sb.append("  Teknologi : ").append(id.optString("tech")).append("\n");
        sb.append("  Tipe      : ").append(id.optString("type")).append("\n");
        sb.append("  Manufaktur: ").append(id.optString("manufacturer")).append("\n");
        sb.append("  Model     : ").append(id.optString("modelName")).append("\n");
        sb.append("  Serial    : ").append(id.optString("serial")).append("\n");
        sb.append("  Authentic : ").append(id.optString("authentic")).append("\n\n");

        sb.append("[8] ENERGI (Wh / J / C)\n");
        sb.append("  E Sisa    : ").append(fmt(en.optDouble("eNowWh"), 4)).append(" Wh / ").append(fmt(en.optDouble("eNowWh") * 3600.0, 1)).append(" J\n");
        sb.append("  E Full    : ").append(fmt(en.optDouble("eFullWh"), 4)).append(" Wh\n");
        sb.append("  E Desain  : ").append(fmt(en.optDouble("eDesignWh"), 4)).append(" Wh\n");
        sb.append("  SOH Energi: ").append(fmt(en.optDouble("eSohPct"), 2)).append(" %\n");
        sb.append("  Muatan    : ").append(fmt(en.optDouble("coulombNow"), 1)).append(" C\n\n");

        sb.append("[9] USB, CHARGE PUMP & PD\n");
        sb.append("  Real Type : ").append(usb.optString("realType")).append(" | USB: ").append(usb.optString("usbType")).append("\n");
        sb.append("  PD Active : ").append(usb.optString("pdActive")).append(" | Verified: ").append(usb.optString("pdVerified")).append("\n");
        sb.append("  PD Max    : ").append(fmt(usb.optDouble("pdMaxV"), 2)).append(" V / ").append(fmt(usb.optDouble("pdMaxA"), 2))
          .append(" A (").append(fmt(usb.optDouble("pdMaxW"), 1)).append(" W)\n\n");

        sb.append("[10] LIMIT & PROTEKSI\n");
        sb.append("  Max ChgI  : ").append(fmt(lim.optDouble("maxChgIMa"), 0)).append(" mA | Max ChgV: ").append(fmt(lim.optDouble("maxChgV"), 4)).append(" V\n");
        sb.append("  In Limit  : ").append(fmt(lim.optDouble("inLimitMa"), 0)).append(" mA | Suspend: ").append(lim.optString("suspend")).append("\n\n");

        sb.append("[11] THERMAL ZONES\n");
        sb.append("  Status    : ").append(th.optString("statusRaw")).append(" | Sensor: ").append(th.optInt("sensorCount")).append("\n");
        sb.append("  Hotspot   : ").append(fmt(th.optDouble("hotspotC"), 1)).append(" C (").append(th.optString("hotspotName")).append(")\n");
        sb.append("  Min / Avg : ").append(fmt(th.optDouble("minC"), 1)).append(" C / ").append(fmt(th.optDouble("avgC"), 1)).append(" C\n\n");

        sb.append("[13] HARDWARE\n");
        sb.append("  CPU On    : ").append(hw.optString("cpuOnline")).append(" | Load: ").append(hw.optString("loadAvg")).append("\n");
        sb.append("  RAM Use   : ").append(fmt(hw.optDouble("ramUsedGb"), 2)).append(" / ").append(fmt(hw.optDouble("ramTotalGb"), 2)).append(" GB\n");
        sb.append("  ZRAM      : ").append(fmt(hw.optDouble("zramDiskGb"), 1)).append(" GB ").append(hw.optString("zramAlgo")).append("\n");
        sb.append("  Layar     : ").append(hw.optString("displaySize")).append(" @").append(hw.optString("displayDpi")).append("dpi ").append(hw.optString("refreshRate")).append("Hz\n\n");

        sb.append("[14] JARINGAN & DOZE\n");
        sb.append("  WiFi/Data : ").append(net.optString("wifi")).append(" / ").append(net.optString("data")).append("\n");
        sb.append("  Doze D/L  : ").append(net.optString("dozeDeep")).append(" / ").append(net.optString("dozeLight")).append("\n\n");

        sb.append("[15] STATISTIK DRAIN\n");
        sb.append("  OnBatt    : ").append(fmt(dr.optDouble("onBattHrs"), 2)).append(" j (ScreenOn: ").append(fmt(dr.optDouble("screenOnHrs"), 2)).append(" j)\n");
        sb.append("  Drain ON  : ").append(fmt(dr.optDouble("drainOnPctHr"), 2)).append(" %/j (").append(fmt(dr.optDouble("drainOnMa"), 0)).append(" mA)\n");
        sb.append("  Drain OFF : ").append(fmt(dr.optDouble("drainOffPctHr"), 2)).append(" %/j (").append(fmt(dr.optDouble("drainOffMa"), 0)).append(" mA)\n\n");

        sb.append("[16] SKOR KESEHATAN\n");
        sb.append("  SkorTot   : ").append(fmt(sc.optDouble("total"), 2)).append(" / 100 (Grade ").append(sc.optString("grade")).append(")\n");
        sb.append("  SubSkor   : ").append(sc.optString("sub")).append("\n\n");

        sb.append("[RAW]\n").append(j.optString("rawDump")).append("\n");
        return sb.toString();
    }

    private String buildHtmlReport(JSONObject j, int tesNo, String stamp) {
        String txt = buildTxtReport(j, tesNo, stamp);
        JSONObject sc = j.optJSONObject("score");
        String grade = sc != null ? sc.optString("grade", "N/A") : "N/A";
        String total = sc != null ? fmt(sc.optDouble("total"), 2) : "0.00";
        return "<!DOCTYPE html><html lang='id'><head><meta charset='UTF-8'>" +
            "<meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<title>Battery Monitor Pro Tes #" + tesNo + "</title>" +
            "<style>body{background:#05070b;color:#e5eef7;font-family:ui-monospace,Menlo,Consolas,monospace;margin:0;padding:16px;font-size:12px;line-height:1.45}" +
            ".hdr{background:#0d1726;border:1px solid #22d3ee;border-radius:12px;padding:14px;margin-bottom:14px}" +
            ".title{font-size:16px;font-weight:700;color:#22d3ee}.sub{color:#94a3b8;margin-top:4px}" +
            ".badge{display:inline-block;margin-top:8px;padding:4px 10px;border-radius:999px;background:#103425;color:#4ade80;border:1px solid #22c55e;font-weight:700}" +
            "pre{background:#0b1018;border:1px solid #1e293b;border-radius:12px;padding:14px;overflow-x:auto;white-space:pre-wrap;word-break:break-word;color:#d6e4f2}</style>" +
            "</head><body><div class='hdr'><div class='title'>Battery Monitor Pro &mdash; Tes #" + tesNo + "</div>" +
            "<div class='sub'>" + escHtml(stamp) + " &bull; " + escHtml(j.optString("model")) + " (" + escHtml(j.optString("device")) + ")</div>" +
            "<div class='badge'>Skor: " + escHtml(total) + " / 100 [Grade " + escHtml(grade) + "]</div></div>" +
            "<pre>" + escHtml(txt) + "</pre></body></html>";
    }
}
