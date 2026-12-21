package com.bh.monitor;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Pure validation and normalization helpers shared by AppPowerController and its tests. */
final class AppPowerPolicy {
    private static final Pattern PKG_PATTERN =
            Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$");
    static final Set<String> VALID_BUCKETS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("active", "working_set", "frequent", "rare", "restricted")));
    static final Set<String> PROTECTED_PACKAGES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList(
                    "com.bh.monitor",
                    "com.android.systemui",
                    "com.android.settings",
                    "com.android.phone",
                    "com.android.providers.settings",
                    "com.android.shell")));

    private AppPowerPolicy() {}

    static boolean isValidPackage(String pkg) {
        return pkg != null && pkg.length() <= 120 && PKG_PATTERN.matcher(pkg).matches();
    }

    static boolean isProtectedPackage(String pkg) {
        return pkg == null || PROTECTED_PACKAGES.contains(pkg) || pkg.startsWith("com.android.providers.");
    }

    static boolean isAllowedBucket(String bucket) {
        if (bucket == null) return false;
        return VALID_BUCKETS.contains(bucket.trim().toLowerCase(Locale.US));
    }

    static String sanitizeFilter(String rawFilter) {
        if (rawFilter == null) return "";
        return rawFilter.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9._-]", "");
    }

    static String shQuote(String value) {
        if (value == null) return "''";
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }

    static String extractReadBack(String output) {
        if (output == null) return "";
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("RB=")) {
                return trimmed.substring(3).trim();
            }
        }
        return output.trim();
    }

    static String normalizeBucket(String raw) {
        if (raw == null) return "unknown";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.equals("5") || s.equals("10") || s.equals("active")) return "active";
        if (s.equals("20") || s.equals("working_set")) return "working_set";
        if (s.equals("30") || s.equals("frequent")) return "frequent";
        if (s.equals("40") || s.equals("rare")) return "rare";
        if (s.equals("45") || s.equals("restricted")) return "restricted";
        if (s.equals("50") || s.equals("never")) return "never";
        if (VALID_BUCKETS.contains(s)) return s;
        return s.isEmpty() || s.startsWith("__err__") ? "unknown" : s;
    }

    static String normalizeAppOpMode(String raw) {
        if (raw == null) return "default";
        String low = raw.trim().toLowerCase(Locale.US);
        if (low.contains("ignore")) return "ignore";
        if (low.contains("deny")) return "deny";
        if (low.contains("allow")) return "allow";
        if (low.contains("foreground")) return "foreground";
        if (low.contains("no operations") || low.contains("default") || low.isEmpty()) return "allow";
        return "unknown";
    }
}
