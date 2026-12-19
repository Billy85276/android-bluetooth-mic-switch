package com.btmicfix;

/** Host-side checks of deadlines and automatic restart policy; no Android mocks/dependencies. */
public final class SessionPolicyTest {
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    private static RoutePhase phase(boolean permission, boolean bluetooth, boolean headset, boolean requested,
            boolean matches, boolean paused, boolean armed) {
        return RoutePhase.of(permission, bluetooth, headset, false, requested, matches, false, paused, armed);
    }

    public static void main(String[] args) {
        long start = 12_345;
        SessionDeadline timer = new SessionDeadline();
        timer.start(start, 5);
        check(!timer.expired(start + 299_999), "Five-minute session ended early");
        check(timer.expired(start + 300_000), "Deadline boundary must expire");
        check(!timer.extend(start + 300_001), "An expired session must not be resurrected");
        timer.start(start, 10);
        check(timer.extend(start + 60_000), "Live session should extend");
        check(timer.remaining(start + 60_000) == 840_000, "Extend adds to original deadline, not current time");
        check(timer.expired(start + 900_000), "Extended session must still expire");
        timer.start(start, 0);
        check(!timer.timed() && !timer.expired(start + 86_400_000), "Until-stop must not expire");
        check(!timer.extend(start + 1), "Indefinite session must stay indefinite");
        timer.start(start, Integer.MAX_VALUE);
        check(timer.at() == start + 300_000, "Invalid saved duration must fall back to five minutes");
        timer.start(start, -1);
        check(timer.at() == start + 300_000, "Negative duration must not bypass auto-stop");
        timer.clear();
        check(!timer.timed(), "Stop must clear the deadline");

        AutomaticPolicy auto = new AutomaticPolicy();
        auto.update(true);
        check(auto.mayStart(), "Recording start should allow routing");
        auto.suppressUntilIdle();
        auto.update(true);
        check(!auto.mayStart(), "Repeated active/config changes must not restart a timed-out session");
        auto.update(false);
        check(!auto.mayStart(), "Idle must not start routing");
        auto.update(true);
        check(auto.mayStart(), "A new recording after idle should allow routing again");
        auto.clear();
        check(!auto.recording() && !auto.mayStart(), "Disabling automatic mode must clear its state");

        check(phase(false, true, true, false, false, false, false) == RoutePhase.PERMISSION, "Permission comes first");
        check(phase(true, false, false, false, false, false, false) == RoutePhase.BLUETOOTH_OFF, "Bluetooth off");
        check(phase(true, true, false, false, false, false, false) == RoutePhase.NO_HEADSET, "No headset");
        check(phase(true, true, true, false, false, false, false) == RoutePhase.READY, "Connected, not enabled");
        check(phase(true, true, true, true, true, false, false) == RoutePhase.ACTIVE, "Routed is active");
        check(phase(true, true, true, true, false, false, false) == RoutePhase.LOST, "Taken over must not look active");
        check(phase(true, true, true, false, false, true, false) == RoutePhase.PAUSED, "Pause is visible");
        check(phase(true, true, true, false, false, false, true) == RoutePhase.STANDBY, "Armed is standby");
        check(phase(true, true, false, false, false, true, false) == RoutePhase.NO_HEADSET,
                "Paused without a headset must ask for the headset");
        check(!RoutePhase.BLUETOOTH_OFF.canStart() && RoutePhase.PAUSED.canStart(), "Only ready states can start");
        String hash = "0123456789abcdef".repeat(4);
        check(UpdatePolicy.newer(9, 8) && !UpdatePolicy.newer(8, 8) && !UpdatePolicy.newer(7, 8),
                "Only a higher version code is an update");
        check(UpdatePolicy.announce(9, 8, 0) && !UpdatePolicy.announce(9, 8, 9), "Announce each version once");
        check(UpdatePolicy.due(10, 0) && !UpdatePolicy.due(1_000_000, 999_000) && UpdatePolicy.due(5, 10),
                "Check interval, including a clock moved back");
        check(UpdatePolicy.validHash(hash) && !UpdatePolicy.validHash(hash.substring(1)), "SHA-256 format");
        String site = "https://example.com";
        check(UpdatePolicy.trusted(site + "/download/latest.apk", site), "Own site is trusted");
        check(!UpdatePolicy.trusted("https://example.com.evil.test/download/a.apk", site)
                && !UpdatePolicy.trusted("http://example.com/download/a.apk", site)
                && !UpdatePolicy.trusted(site + "/download/../a.apk", site), "Other sources are rejected");
        System.out.println("Session deadline and automatic restart checks passed");
    }
}
