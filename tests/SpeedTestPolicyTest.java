package com.bh.monitor;

public final class SpeedTestPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void checkNear(double actual, double expected, double eps, String message) {
        if (Math.abs(actual - expected) > eps) {
            throw new AssertionError(message + " (expected " + expected + ", got " + actual + ")");
        }
    }

    public static void main(String[] args) {
        check("light".equals(SpeedTestPolicy.resolveProfile("light").id), "Light profile");
        check("thorough".equals(SpeedTestPolicy.resolveProfile("THOROUGH").id), "Thorough profile");
        check("standard".equals(SpeedTestPolicy.resolveProfile("unknown").id), "Default standard profile");

        checkNear(SpeedTestPolicy.computeMbps(12_500_000L, 1_000_000_000L), 100.0, 1e-6, "100 Mbps SI math");
        checkNear(SpeedTestPolicy.computeMbps(0L, 1_000_000_000L), 0.0, 1e-9, "Zero bytes");
        checkNear(SpeedTestPolicy.computeMbps(1000L, 0L), 0.0, 1e-9, "Zero elapsed");

        double[] odd = {30.0, 12.0, 18.0};
        checkNear(SpeedTestPolicy.medianMs(odd), 18.0, 1e-6, "Odd median");
        double[] even = {10.0, 20.0, 30.0, 40.0};
        checkNear(SpeedTestPolicy.medianMs(even), 25.0, 1e-6, "Even median");
        checkNear(SpeedTestPolicy.minMs(odd), 12.0, 1e-6, "Min ping");
        checkNear(SpeedTestPolicy.jitterMs(new double[]{10.0, 14.0, 12.0, 18.0}), 4.0, 1e-6, "Mean abs diff jitter");
        checkNear(SpeedTestPolicy.medianMs(new double[]{}), -1.0, 1e-9, "Empty median");

        check("CGK".equals(SpeedTestPolicy.parseCfPop("8f21abc123456-CGK")), "Parse CF POP CGK");
        check("SIN".equals(SpeedTestPolicy.parseCfPop("abc-sin")), "Parse lowercase CF POP");
        check("".equals(SpeedTestPolicy.parseCfPop("invalid")), "Invalid cf-ray ignored");

        check(SpeedTestPolicy.isValidHttpsEndpoint("https://speed.cloudflare.com"), "Default endpoint valid");
        check(SpeedTestPolicy.isValidHttpsEndpoint("https://speed.example.com/"), "Trailing slash allowed");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("http://speed.cloudflare.com"), "HTTP rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://localhost"), "localhost rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://127.0.0.1"), "loopback rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://192.168.1.10"), "RFC1918 192.168 rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://10.0.0.1"), "RFC1918 10.x rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://172.16.0.5"), "RFC1918 172.16 rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://[::1]"), "IPv6 loopback rejected");
        check(!SpeedTestPolicy.isValidHttpsEndpoint("https://speed.example.com?a=1"), "Query rejected");

        check("https://speed.cloudflare.com/__down?bytes=0".equals(
                SpeedTestPolicy.buildDownloadUrl("https://speed.cloudflare.com/", 0)), "Download URL built");
        check("https://speed.cloudflare.com/__up".equals(
                SpeedTestPolicy.buildUploadUrl("https://speed.cloudflare.com/")), "Upload URL built");

        byte[] payload = new byte[64];
        SpeedTestPolicy.fillTestPayload(payload);
        boolean nonZero = false;
        for (byte b : payload) {
            if (b != 0) { nonZero = true; break; }
        }
        check(nonZero, "Deterministic payload filled");

        System.out.println("SpeedTestPolicy tests passed");
    }
}
