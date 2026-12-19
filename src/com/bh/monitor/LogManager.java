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

public final class LogManager {

    public static final String LOG_DIR = "/storage/emulated/0/pengetesan baterai";

    private LogManager() {
    }

    public static String writeSnapshot(Context context, String stem, String csvContent, String htmlContent, String txtContent) {
        String baseName = (stem != null && !stem.trim().isEmpty())
                ? stem.trim()
                : defaultStem();

        try {
            ensureTargetDir();

            if (csvContent != null) {
                publishFile(context, baseName + ".csv", csvContent);
            }
            if (htmlContent != null) {
                publishFile(context, baseName + ".html", htmlContent);
            }
            if (txtContent != null) {
                publishFile(context, baseName + ".txt", txtContent);
            }
            return "OK:" + LOG_DIR + "/" + baseName;
        } catch (Exception e) {
            return "ERR:" + formatError(e);
        }
    }

    public static String appendCsvRow(Context context, String sessionStem, String headerLine, String rowLine) {
        String fileName = sessionStem + ".csv";
        File cacheFile = new File(context.getCacheDir(), "pending_" + fileName);
        File targetFile = new File(LOG_DIR, fileName);

        try {
            ensureTargetDir();

            StringBuilder sb = new StringBuilder();
            if (!rootFileExists(targetFile.getAbsolutePath()) && headerLine != null) {
                sb.append(headerLine).append('\n');
            }
            if (rowLine != null) {
                sb.append(rowLine).append('\n');
            }

            writeUtf8(cacheFile, sb.toString());

            String cmd = "cat " + shQuote(cacheFile.getAbsolutePath())
                    + " >> " + shQuote(targetFile.getAbsolutePath())
                    + " && chown media_rw:media_rw " + shQuote(targetFile.getAbsolutePath())
                    + " && chmod 0664 " + shQuote(targetFile.getAbsolutePath());

            ShellResult res = runRoot(cmd);
            safeDelete(cacheFile);

            if (!res.ok) {
                return "ERR:RootShell:" + summarizeOutput(res.output);
            }
            return "OK:" + targetFile.getAbsolutePath();
        } catch (Exception e) {
            safeDelete(cacheFile);
            return "ERR:" + formatError(e);
        }
    }

    public static List<String> listLogFiles() throws IOException {
        ensureTargetDir();
        String cmd = "ls -1t " + shQuote(LOG_DIR) + " 2>&1";
        ShellResult res = runRoot(cmd);
        if (!res.ok) {
            throw new IOException("ls gagal: " + summarizeOutput(res.output));
        }

        List<String> files = new ArrayList<>();
        if (res.output == null || res.output.trim().isEmpty()) {
            return files;
        }
        for (String line : res.output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("ls:")) {
                files.add(trimmed);
            }
        }
        return files;
    }

    public static String readLogFile(String fileName) throws IOException {
        String safeName = new File(fileName).getName();
        String target = LOG_DIR + "/" + safeName;
        ShellResult res = runRoot("cat " + shQuote(target) + " 2>&1");
        if (!res.ok) {
            throw new IOException("cat gagal: " + summarizeOutput(res.output));
        }
        return res.output != null ? res.output : "";
    }

    private static void publishFile(Context context, String fileName, String content) throws IOException {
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

    private static void ensureTargetDir() throws IOException {
        String cmd = "mkdir -p " + shQuote(LOG_DIR)
                + " && chown media_rw:media_rw " + shQuote(LOG_DIR)
                + " && chmod 2770 " + shQuote(LOG_DIR);
        ShellResult res = runRoot(cmd);
        if (!res.ok) {
            throw new IOException("mkdir gagal: " + summarizeOutput(res.output));
        }
    }

    private static boolean rootFileExists(String path) {
        ShellResult res = runRoot("[ -e " + shQuote(path) + " ] && echo 1 || echo 0");
        return res.ok && res.output != null && res.output.trim().endsWith("1");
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

    private static String defaultStem() {
        String ts = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
        return "bh_" + ts + "_snap";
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
            // Sesuaikan pemanggilan ini dengan method di RootShell.java milikmu.
            // Contoh: String out = RootShell.exec(command);
            String out = RootShell.exec(command);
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
