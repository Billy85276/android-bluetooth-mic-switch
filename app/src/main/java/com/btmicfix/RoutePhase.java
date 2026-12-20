package com.btmicfix;

/** What the user should see right now. Pure decision logic so it can be checked without a phone. */
enum RoutePhase {
    PERMISSION, BLUETOOTH_OFF, NO_HEADSET, NO_CALL_MIC, WAITING, READY, STANDBY, CONNECTING, ACTIVE, LOST, PAUSED, CALL;

    static RoutePhase of(boolean permission, boolean bluetoothOn, boolean headset, boolean mediaOnly,
            boolean requested, boolean matches, boolean settling, boolean paused, boolean armed, boolean waiting,
            boolean call) {
        if (!permission) return PERMISSION;
        if (requested) return matches ? ACTIVE : settling ? CONNECTING : LOST;
        if (call) return CALL;
        if (waiting) return WAITING;
        if (!bluetoothOn) return BLUETOOTH_OFF;
        if (!headset) return mediaOnly ? NO_CALL_MIC : NO_HEADSET;
        if (paused) return PAUSED;
        return armed ? STANDBY : READY;
    }

    /** A tap can start routing straight away, with nothing for the user to fix first. */
    boolean canStart() { return this == READY || this == STANDBY || this == PAUSED || this == LOST; }
    boolean routing() { return this == ACTIVE || this == CONNECTING; }
}
