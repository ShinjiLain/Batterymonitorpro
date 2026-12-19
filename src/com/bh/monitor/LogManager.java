package com.bh.monitor;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class LogManager {

    public static final String LOG_DIR = "/storage/emulated/0/pengetesan baterai";
    private static final long ROOT_TIMEOUT_MS = 8000L;

    private final Context context;
    private boolean recording = false;
    private int recRows = 0;
    private String recFileName = "";
    private String recHeader = "";

    public LogManager(Context context) {
        this.context = context.getApplicationContext();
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

    public JSONObject saveSnapshot(JSONObject snap) {
        try {
            ensureTargetDir();
            String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            String base = "bh_" + ts + "_snap";
            String jsonStr = (snap != null) ? snap.toString(2) : "{}";

            publishFile(base + ".txt", jsonStr);
            publishFile(base + ".html", buildHtml(base, jsonStr));
            return okJson("Saved snapshot", LOG_DIR + "/" + base + ".txt");
        } catch (Exception e) {
            return errJson(formatError(e));
        }
    }

    public JSONObject startCsvRecording() {
        try {
            ensureTargetDir();
            String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            recFileName = "bh_" + ts + "_rec.csv";
            recRows = 0;
            recHeader = "Timestamp,status,soc_sys,voltage_v,current_ma_signed,power_w,temp_c";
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
                return errJson("RootShell: " + summarizeOutput(res.output));
            }
            return okJson("Recording started", target.getAbsolutePath());
        } catch (Exception e) {
            recording = false;
            return errJson(formatError(e));
        }
    }

    public JSONObject stopCsvRecording() {
        String lastFile = recFileName;
        int total = recRows;
        recording = false;
        recFileName = "";
        recRows = 0;
        JSONObject res = okJson("Recording stopped", LOG_DIR + "/" + lastFile);
        try {
            res.put("rows", total);
        } catch (Exception ignored) {
        }
        return res;
    }

    public JSONObject appendCsvRow(String rowLine) {
        if (!recording || recFileName.isEmpty()) {
            return errJson("Not recording");
        }
        File cacheFile = new File(context.getCacheDir(), "row_" + recFileName);
        File target = new File(LOG_DIR, recFileName);
        try {
            ensureTargetDir();
            writeUtf8(cacheFile, (rowLine != null ? rowLine : "") + "\n");
            String cmd = "cat " + shQuote(cacheFile.getAbsolutePath())
                    + " >> " + shQuote(target.getAbsolutePath())
                    + " && chown media_rw:media_rw " + shQuote(target.getAbsolutePath())
                    + " && chmod 0664 " + shQuote(target.getAbsolutePath());
            ShellResult res = runRoot(cmd);
            safeDelete(cacheFile);
            if (!res.ok) {
                return errJson("RootShell: " + summarizeOutput(res.output));
            }
            recRows++;
            return okJson("Row appended", target.getAbsolutePath());
        } catch (Exception e) {
            safeDelete(cacheFile);
            return errJson(formatError(e));
        }
    }

    public JSONObject listLogs() {
        try {
            ensureTargetDir();
            ShellResult res = runRoot("ls -1t " + shQuote(LOG_DIR) + " 2>&1");
            if (!res.ok) {
                return errJson("ls gagal: " + summarizeOutput(res.output));
            }
            JSONArray arr = new JSONArray();
            if (res.output != null) {
                for (String line : res.output.split("\\r?\\n")) {
                    String t = line.trim();
                    if (!t.isEmpty() && !t.startsWith("ls:")) {
                        arr.put(t);
                    }
                }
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

    private static String buildHtml(String title, String jsonStr) {
        String escaped = jsonStr.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<!doctype html><html><head><meta charset='utf-8'><title>" + title
                + "</title></head><body style='background:#0b0f14;color:#e6edf3;font-family:monospace'>"
                + "<h3>" + title + "</h3><pre>" + escaped + "</pre></body></html>";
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

    private static ShellResult runRoot(String command) {
        try {
            String out = RootShell.exec(command, ROOT_TIMEOUT_MS);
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
