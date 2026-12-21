package com.bh.monitor;

public final class AppPowerPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(AppPowerPolicy.isValidPackage("com.example.app"), "Standard package name");
        check(AppPowerPolicy.isValidPackage("org.test_1.sub2"), "Underscore and digits allowed");
        check(!AppPowerPolicy.isValidPackage("invalid"), "Single segment rejected");
        check(!AppPowerPolicy.isValidPackage("com.example;rm -rf /"), "Shell injection rejected");
        check(!AppPowerPolicy.isValidPackage("1com.example.app"), "Leading digit rejected");
        check(!AppPowerPolicy.isValidPackage(null), "Null package rejected");

        check(AppPowerPolicy.isProtectedPackage("com.bh.monitor"), "Self package protected");
        check(AppPowerPolicy.isProtectedPackage("com.android.systemui"), "SystemUI protected");
        check(AppPowerPolicy.isProtectedPackage("com.android.providers.telephony"), "Providers prefix protected");
        check(!AppPowerPolicy.isProtectedPackage("com.example.social"), "Third-party package editable");

        check(AppPowerPolicy.isAllowedBucket("active"), "active allowed");
        check(AppPowerPolicy.isAllowedBucket("RESTRICTED"), "case-insensitive bucket allowed");
        check(!AppPowerPolicy.isAllowedBucket("never"), "never bucket excluded");
        check(!AppPowerPolicy.isAllowedBucket("bad"), "unknown bucket rejected");

        check("active".equals(AppPowerPolicy.normalizeBucket("5")), "5 -> active");
        check("active".equals(AppPowerPolicy.normalizeBucket("10")), "10 -> active");
        check("working_set".equals(AppPowerPolicy.normalizeBucket("20")), "20 -> working_set");
        check("frequent".equals(AppPowerPolicy.normalizeBucket("30")), "30 -> frequent");
        check("rare".equals(AppPowerPolicy.normalizeBucket("40")), "40 -> rare");
        check("restricted".equals(AppPowerPolicy.normalizeBucket("45")), "45 -> restricted");
        check("never".equals(AppPowerPolicy.normalizeBucket("50")), "50 -> never");
        check("unknown".equals(AppPowerPolicy.normalizeBucket("__ERR__:exit=1")), "error -> unknown");

        check("ignore".equals(AppPowerPolicy.normalizeAppOpMode("RUN_IN_BACKGROUND: ignore; time=+1m")), "ignore parsed");
        check("deny".equals(AppPowerPolicy.normalizeAppOpMode("Uid mode: RUN_IN_BACKGROUND: deny")), "deny parsed");
        check("allow".equals(AppPowerPolicy.normalizeAppOpMode("No operations.")), "no operations -> allow");
        check("allow".equals(AppPowerPolicy.normalizeAppOpMode("default")), "default -> allow");
        check("foreground".equals(AppPowerPolicy.normalizeAppOpMode("RUN_IN_BACKGROUND: foreground")), "foreground parsed");

        check("restricted".equals(AppPowerPolicy.extractReadBack("ok\nRB=restricted\n")), "extract RB line");
        check("active".equals(AppPowerPolicy.extractReadBack("active")), "fallback raw output");

        check("com.meta_app-1.".equals(AppPowerPolicy.sanitizeFilter("  Com.Meta_App-1.;$! ")), "filter sanitized");
        check("'a'\"'\"'b'".equals(AppPowerPolicy.shQuote("a'b")), "single quote escaped safely");

        System.out.println("AppPowerPolicy tests passed");
    }
}
