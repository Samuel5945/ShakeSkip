package com.dsh.shakeskip;

/** 版本号比较（"v0.1" 与 "0.1" 视为相同）。 */
final class VersionUtil {
    private VersionUtil() { }

    static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String s = version.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int end = 0;
        while (end < s.length()) {
            char c = s.charAt(end);
            if ((c >= '0' && c <= '9') || c == '.') {
                end++;
            } else {
                break;
            }
        }
        String numeric = s.substring(0, end);
        while (numeric.endsWith(".")) {
            numeric = numeric.substring(0, numeric.length() - 1);
        }
        return numeric.isEmpty() ? s : numeric;
    }

    static int compareVersions(String a, String b) {
        String[] as = normalizeVersion(a).split("\\.");
        String[] bs = normalizeVersion(b).split("\\.");
        int count = Math.max(as.length, bs.length);
        for (int i = 0; i < count; i++) {
            int av = i < as.length ? parseInt(as[i]) : 0;
            int bv = i < bs.length ? parseInt(bs[i]) : 0;
            if (av != bv) {
                return av < bv ? -1 : 1;
            }
        }
        return 0;
    }

    static boolean isNewer(String remote, String current) {
        return compareVersions(remote, current) > 0;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }
}
