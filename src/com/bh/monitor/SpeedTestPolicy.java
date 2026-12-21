package com.bh.monitor;

import java.net.URI;
import java.util.Arrays;
import java.util.Locale;

/**
 * Pure configuration, validation, and math helpers for SpeedTestEngine.
 * Kept Android-free so it compiles and tests standalone on JVM (Java 8+).
 */
final class SpeedTestPolicy {
    static final String DEFAULT_BASE_URL = "https://speed.cloudflare.com";
    static final int PING_WARMUP_COUNT = 1;
    static final int PING_SAMPLE_COUNT = 8;
    static final long WARMUP_NANOS = 450_000_000L;

    static final class Profile {
        final String id;
        final String label;
        final int downStreams;
        final int upStreams;
        final int downChunkBytes;
        final int upChunkBytes;
        final long downDurationMs;
        final long upDurationMs;
        final int estimatedMb;

        Profile(String id, String label, int downStreams, int upStreams,
                int downChunkBytes, int upChunkBytes,
                long downDurationMs, long upDurationMs, int estimatedMb) {
            this.id = id;
            this.label = label;
            this.downStreams = downStreams;
            this.upStreams = upStreams;
            this.downChunkBytes = downChunkBytes;
            this.upChunkBytes = upChunkBytes;
            this.downDurationMs = downDurationMs;
            this.upDurationMs = upDurationMs;
            this.estimatedMb = estimatedMb;
        }
    }

    private static final Profile LIGHT = new Profile(
            "light", "Ringan", 2, 1, 4_000_000, 1_000_000, 4500L, 3500L, 15);
    private static final Profile STANDARD = new Profile(
            "standard", "Standar", 4, 2, 10_000_000, 2_000_000, 6500L, 5000L, 45);
    private static final Profile THOROUGH = new Profile(
            "thorough", "Akurat", 6, 3, 25_000_000, 4_000_000, 9500L, 7000L, 120);

    private SpeedTestPolicy() {}

    static Profile resolveProfile(String id) {
        if ("light".equalsIgnoreCase(id)) return LIGHT;
        if ("thorough".equalsIgnoreCase(id)) return THOROUGH;
        return STANDARD;
    }

    static double computeMbps(long bytes, long elapsedNanos) {
        if (bytes <= 0L || elapsedNanos <= 0L) return 0.0;
        double seconds = elapsedNanos / 1_000_000_000.0;
        return (bytes * 8.0) / seconds / 1_000_000.0;
    }

    static double medianMs(double[] values) {
        if (values == null || values.length == 0) return -1.0;
        int valid = 0;
        double[] copy = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            double v = values[i];
            if (Double.isFinite(v) && v >= 0.0) {
                copy[valid++] = v;
            }
        }
        if (valid == 0) return -1.0;
        Arrays.sort(copy, 0, valid);
        int mid = valid / 2;
        if ((valid & 1) == 1) return copy[mid];
        return (copy[mid - 1] + copy[mid]) / 2.0;
    }

    static double minMs(double[] values) {
        if (values == null || values.length == 0) return -1.0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < values.length; i++) {
            double v = values[i];
            if (Double.isFinite(v) && v >= 0.0 && v < best) best = v;
        }
        return best == Double.MAX_VALUE ? -1.0 : best;
    }

    static double jitterMs(double[] values) {
        if (values == null || values.length < 2) return 0.0;
        double sum = 0.0;
        int count = 0;
        double prev = -1.0;
        for (int i = 0; i < values.length; i++) {
            double v = values[i];
            if (!Double.isFinite(v) || v < 0.0) continue;
            if (prev >= 0.0) {
                sum += Math.abs(v - prev);
                count++;
            }
            prev = v;
        }
        return count == 0 ? 0.0 : sum / count;
    }

    static String parseCfPop(String cfRay) {
        if (cfRay == null) return "";
        int dash = cfRay.lastIndexOf('-');
        if (dash < 0 || dash >= cfRay.length() - 1) return "";
        String pop = cfRay.substring(dash + 1).trim().toUpperCase(Locale.US);
        if (pop.matches("[A-Z]{3}")) return pop;
        return "";
    }

    static String normalizeBaseUrl(String raw) {
        if (raw == null) return DEFAULT_BASE_URL;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return DEFAULT_BASE_URL;
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    static boolean isValidHttpsEndpoint(String raw) {
        String url = normalizeBaseUrl(raw);
        if (url.length() > 200) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= 0x20 || c >= 0x7F) return false;
        }
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return false;
            }
            String lower = host.toLowerCase(Locale.US);
            if ("localhost".equals(lower) || lower.endsWith(".localhost") || lower.endsWith(".local")) {
                return false;
            }
            if (isDisallowedIpLiteral(lower)) return false;
            int port = uri.getPort();
            if (port != -1 && (port < 1 || port > 65535)) return false;
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isDisallowedIpLiteral(String host) {
        String h = host;
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.contains(":")) {
            // Reject loopback, unspecified, link-local, and unique-local IPv6 literals.
            return "::1".equals(h) || "::".equals(h) || h.startsWith("fe80:")
                    || h.startsWith("fc") || h.startsWith("fd");
        }
        if (!h.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+")) return false;
        String[] parts = h.split("\\.");
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            if (a == 0 || a == 10 || a == 127) return true;
            if (a == 169 && b == 254) return true;
            if (a == 192 && b == 168) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 100 && b >= 64 && b <= 127) return true;
            return false;
        } catch (NumberFormatException ignored) {
            return true;
        }
    }

    static String buildDownloadUrl(String baseUrl, int bytes) {
        int safeBytes = Math.max(0, bytes);
        return normalizeBaseUrl(baseUrl) + "/__down?bytes=" + safeBytes;
    }

    static String buildUploadUrl(String baseUrl) {
        return normalizeBaseUrl(baseUrl) + "/__up";
    }

    static void fillTestPayload(byte[] buffer) {
        if (buffer == null || buffer.length == 0) return;
        int state = 0x5A3C9E17;
        for (int i = 0; i < buffer.length; i++) {
            state ^= (state << 13);
            state ^= (state >>> 17);
            state ^= (state << 5);
            buffer[i] = (byte) state;
        }
    }
}
