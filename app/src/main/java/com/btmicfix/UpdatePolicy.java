package com.btmicfix;

/** Pure update rules, testable without Android. Only versionCode decides what is newer. */
final class UpdatePolicy {
    static final long OPEN_INTERVAL_MS = 30L * 60 * 1000;
    static final long BACKGROUND_INTERVAL_MS = 24L * 60 * 60 * 1000;

    private UpdatePolicy() { }

    static boolean newer(int offered, int installed) { return offered > installed; }

    static boolean due(long now, long last) {
        return last <= 0 || now < last || now - last >= OPEN_INTERVAL_MS;
    }

    /** Each version is announced once in the background. */
    static boolean announce(int offered, int installed, int announced) {
        return newer(offered, installed) && offered != announced;
    }

    static boolean validHash(String hash) { return hash != null && hash.matches("[0-9a-f]{64}"); }

    /** The installer may only come from the download folder of this app's own site. */
    static boolean trusted(String url, String site) {
        return url != null && url.startsWith(site + "/download/") && !url.contains("..");
    }
}
