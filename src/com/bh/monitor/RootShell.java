package com.bh.monitor;

import android.util.Base64;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

public class RootShell {
    private Process process;
    private BufferedWriter writer;
    private BufferedReader reader;
    private volatile boolean connected = false;
    private volatile String uid = "";
    private volatile String userName = "";
    private volatile String selinux = "N/A";
    private volatile String lastError = "";
    private long seq = 0L;

    public boolean isConnected() {
        return connected && isProcessAlive();
    }

    public String getUid() {
        return uid;
    }

    public String getUserName() {
        return userName;
    }

    public String getSelinux() {
        return selinux;
    }

    public String getLastError() {
        return lastError;
    }

    private boolean isProcessAlive() {
        if (process == null) {
            return false;
        }
        try {
            process.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    public synchronized boolean connect() {
        disconnect();
        lastError = "";
        try {
            process = Runtime.getRuntime().exec("su");
            writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), "UTF-8"));
            reader = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"), 16384);
            final InputStream errStream = process.getErrorStream();
            Thread errDrainer = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] buf = new byte[1024];
                    try {
                        while (errStream.read(buf) != -1) {
                            // Drain stderr to prevent buffer deadlock
                        }
                    } catch (IOException ignored) {
                    }
                }
            }, "bh-su-stderr");
            errDrainer.setDaemon(true);
            errDrainer.start();

            // Wait up to 20s in case KernelSU Next / Magisk shows permission dialog
            String out = execRaw("export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH; id -u; id -un 2>/dev/null; getenforce 2>/dev/null", 20000L);
            if (out == null || out.length() == 0) {
                lastError = "Tidak ada respons dari su (ditolak atau timeout)";
                disconnect();
                return false;
            }
            String[] lines = out.split("\\n");
            String gotUid = lines.length > 0 ? lines[0].trim() : "";
            String gotUser = lines.length > 1 ? lines[1].trim() : "root";
            String gotSe = lines.length > 2 ? lines[2].trim() : "N/A";
            if (!"0".equals(gotUid)) {
                lastError = "UID bukan 0 (didapat: " + gotUid + ")";
                disconnect();
                return false;
            }
            uid = gotUid;
            userName = gotUser.length() > 0 ? gotUser : "root";
            selinux = gotSe.length() > 0 ? gotSe : "N/A";
            connected = true;
            return true;
        } catch (Exception e) {
            lastError = "Gagal membuka su: " + e.getMessage();
            disconnect();
            return false;
        }
    }

    public synchronized void disconnect() {
        connected = false;
        try {
            if (writer != null) {
                writer.write("exit\n");
                writer.flush();
            }
        } catch (Exception ignored) {
        }
        try {
            if (writer != null) {
                writer.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (reader != null) {
                reader.close();
            }
        } catch (Exception ignored) {
        }
        if (process != null) {
            try {
                process.destroy();
            } catch (Exception ignored) {
            }
        }
        writer = null;
        reader = null;
        process = null;
    }

    public synchronized String exec(String command, long timeoutMs) {
        if (!isConnected()) {
            return "";
        }
        String res = execRaw(command, timeoutMs);
        if (res == null) {
            connected = false;
            return "";
        }
        return res;
    }

    private String execRaw(String command, long timeoutMs) {
        if (writer == null || reader == null || !isProcessAlive()) {
            return null;
        }
        seq++;
        String marker = "__BH_END_" + seq + "_" + System.nanoTime() + "__";
        try {
            writer.write(command);
            writer.write("\nprintf '\\n%s\\n' '");
            writer.write(marker);
            writer.write("'\n");
            writer.flush();
        } catch (IOException e) {
            lastError = e.getMessage() != null ? e.getMessage() : "IO write error";
            return null;
        }

        StringBuilder sb = new StringBuilder(4096);
        long start = System.currentTimeMillis();
        long deadline = start + timeoutMs;
        try {
            while (System.currentTimeMillis() < deadline) {
                if (reader.ready()) {
                    String line = reader.readLine();
                    if (line == null) {
                        return null;
                    }
                    if (marker.equals(line)) {
                        int len = sb.length();
                        if (len > 0 && sb.charAt(len - 1) == '\n') {
                            sb.setLength(len - 1);
                        }
                        return sb.toString();
                    }
                    sb.append(line).append('\n');
                } else {
                    if (!isProcessAlive()) {
                        return null;
                    }
                    long elapsed = System.currentTimeMillis() - start;
                    try {
                        Thread.sleep(elapsed < 30L ? 1L : 4L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return sb.toString();
                    }
                }
            }
            lastError = "Timeout (" + timeoutMs + "ms)";
            connected = false;
            return null;
        } catch (IOException e) {
            lastError = e.getMessage() != null ? e.getMessage() : "IO read error";
            return null;
        }
    }

    public static String sq(String s) {
        if (s == null) {
            return "''";
        }
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public synchronized boolean writeBytes(String filePath, byte[] data, boolean append) {
        if (!isConnected() || filePath == null || data == null) {
            return false;
        }
        String quoted = sq(filePath);
        int chunkSize = 3000;
        if (data.length == 0) {
            String cmd = (append ? ">> " : "> ") + quoted;
            exec(": " + cmd, 4000L);
            return true;
        }
        for (int off = 0; off < data.length; off += chunkSize) {
            int len = Math.min(chunkSize, data.length - off);
            byte[] slice;
            if (off == 0 && len == data.length) {
                slice = data;
            } else {
                slice = new byte[len];
                System.arraycopy(data, off, slice, 0, len);
            }
            String b64 = Base64.encodeToString(slice, Base64.NO_WRAP);
            String op = (off == 0 && !append) ? "> " : ">> ";
            String cmd = "printf '%s' '" + b64 + "' | base64 -d " + op + quoted;
            exec(cmd, 8000L);
            if (!isConnected()) {
                return false;
            }
        }
        return true;
    }
}
