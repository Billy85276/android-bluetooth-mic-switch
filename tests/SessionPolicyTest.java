package com.btmicfix;

/** Host-side checks of the shown phase, updates and automatic restart policy; no Android mocks/dependencies. */
public final class SessionPolicyTest {
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    private static RoutePhase phase(boolean permission, boolean bluetooth, boolean headset, boolean requested,
            boolean matches, boolean paused, boolean armed) {
        return RoutePhase.of(permission, bluetooth, headset, false, requested, matches, false, paused, armed, false, false);
    }

    public static void main(String[] args) {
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
        auto.suppressUntilIdle();
        auto.update(true);
        check(auto.mayStart(), "A failed start without a recording must not block the next recording");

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
        check(RoutePhase.of(true, false, false, false, false, false, false, false, false, true, false) == RoutePhase.WAITING,
                "Waiting for the headset is visible, even before Bluetooth is on");
        check(RoutePhase.of(true, true, true, false, false, false, false, false, true, false, true) == RoutePhase.CALL,
                "During a call the headset belongs to the call");
        check(!RoutePhase.CALL.canStart() && !RoutePhase.CALL.routing(), "A tap must not take a call over");
        check(!RoutePhase.WAITING.canStart() && !RoutePhase.WAITING.routing(), "Waiting is not in use");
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
        System.out.println("Phase, update and automatic restart checks passed");
    }
}
