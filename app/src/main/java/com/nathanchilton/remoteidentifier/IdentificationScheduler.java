package com.nathanchilton.remoteidentifier;

/**
 * Decides when the identification has to be announced. This has no Android dependencies, so that the
 * rules can be unit tested. All times are in milliseconds, from a clock which never jumps.
 */
class IdentificationScheduler {

    static final long NEVER = Long.MIN_VALUE / 2;

    private static final long MINUTE = 60 * 1000;
    private static final long REQUIRED_QUIET = 1500;
    private static final long SQUELCH_TAIL = 30 * 1000;

    private long lastIdentification = NEVER;
    private long lastSound = NEVER;
    private boolean owed = false;

    /** Continue from the state which was saved by an earlier instance. */
    void restore(long lastIdentification, boolean owed) {
        this.lastIdentification = lastIdentification;
        this.owed = owed;
        this.lastSound = owed ? lastIdentification + MINUTE + 1 : NEVER;
    }

    /** Report whether the most recent stretch of audio was louder than the threshold. */
    void onSample(long now, long duration, boolean loud) {
        // ignore sounds for 30 seconds after the last announcement
        // (so the repeater's squelch tail is not interpreted as another transmission)
        if (loud && now - lastIdentification > SQUELCH_TAIL) {
            lastSound = now;
            owed = true;
        }
    }

    boolean isDue(long now, int intervalMinutes, boolean aligned, int minuteOfHour) {
        // if the last sound heard was at least 1.5 seconds ago
        return now - REQUIRED_QUIET > lastSound
                // and it was at least one minute after the last announcement
                && owed && lastSound - MINUTE > lastIdentification
                // and the number of minutes specified in the "interval" has elapsed
                && (now - lastIdentification >= intervalMinutes * MINUTE
                // or the "alignment" option is enabled and the current minute is a multiple of the "interval"
                || (aligned && minuteOfHour % intervalMinutes == 0));
    }

    void onIdentified(long now) {
        lastIdentification = now;
        owed = false;
    }

    /** True if something has been transmitted since the last identification. */
    boolean isOwed() {
        return owed;
    }

    long getLastIdentification() {
        return lastIdentification;
    }
}
