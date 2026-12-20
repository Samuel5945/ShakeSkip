package com.dsh.shakeskip;

public final class VersionUtilTest {
    private VersionUtilTest() { }

    public static void main(String[] args) {
        equal("0.1", VersionUtil.normalizeVersion("v0.1"));
        equal("1.2.3", VersionUtil.normalizeVersion("V1.2.3"));
        equal("0.1", VersionUtil.normalizeVersion("0.1-beta"));
        equal(0, VersionUtil.compareVersions("0.1", "0.1"));
        equal(0, VersionUtil.compareVersions("v0.1", "0.1.0"));
        equal(1, VersionUtil.compareVersions("0.2", "0.1"));
        equal(-1, VersionUtil.compareVersions("0.9", "0.10"));
        equal(1, VersionUtil.compareVersions("0.1.1", "0.1"));
        equal(1, VersionUtil.compareVersions("v1.0", "0.99"));
        equal(0, VersionUtil.compareVersions("", "0"));
        if (!VersionUtil.isNewer("0.2", "0.1")
                || VersionUtil.isNewer("0.1", "0.1")) {
            throw new AssertionError("isNewer failed");
        }
        System.out.println("All VersionUtil tests passed.");
    }

    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected=" + expected + " actual=" + actual);
        }
    }

    private static void equal(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("expected=" + expected + " actual=" + actual);
        }
    }
}
