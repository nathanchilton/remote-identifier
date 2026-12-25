package com.nathanchilton.remoteidentifier;

/**
 * Decides when the identification has to be announced. This has no Android dependencies, so that the
 * rules can be unit tested. All times are in milliseconds, from a clock which never jumps.
 */
class IdentificationScheduler {

    static final long NEVER = Long.MIN_VALUE / 2;

    private static final long MINUTE = 60 * 1000;
    private static final long REQUIRED_QUIET = 1500;
    // A repeater's hang time and squelch tail follow each announcement, and must not be mistaken for
    // another transmission. Within this time, only sounds which add up to more than a tail are counted.
    private static final long SQUELCH_TAIL_WINDOW = 30 * 1000;
    private static final long LONGEST_SQUELCH_TAIL = 3 * 1000;

    private static final long FIRST_RETRY_DELAY = 10 * 1000;
    private static final long LONGEST_RETRY_DELAY = 5 * MINUTE;

    private long lastIdentification = NEVER;
    private long owedSince = NEVER;
    private long quietDuration = 0;
    private long tailDuration = 0;
    private boolean owed = false;
    private long retryDelay = 0;
    private long retryTime = NEVER;

    /** Continue from the state which was saved by an earlier instance. */
    void restore(long lastIdentification, boolean owed) {
        this.lastIdentification = lastIdentification;
        this.owed = owed;
        owedSince = NEVER;
        quietDuration = 0;
        tailDuration = 0;
        retryDelay = 0;
        retryTime = NEVER;
    }

    /** Report whether the most recent stretch of audio was louder than the threshold. */
    void onSample(long now, long duration, boolean loud) {
        if (!loud) {
            quietDuration += duration;
            return;
        }
        quietDuration = 0;
        if (now - lastIdentification <= SQUELCH_TAIL_WINDOW) {
            tailDuration += duration;
            if (tailDuration <= LONGEST_SQUELCH_TAIL) {
                return;
            }
        }
        if (!owed) {
            owed = true;
            owedSince = now;
        }
    }

    /** Report that it's not known whether anyone is talking. */
    void onUnknown() {
        quietDuration = 0;
    }

    /**
     * @param aligned     prefer minutes of the hour which are a multiple of the interval
     * @param evenIfBusy  once the deadline is reached, don't wait for a pause
     */
    boolean isDue(long now, int intervalMinutes, boolean aligned, int minuteOfHour, boolean evenIfBusy) {
        if (!owed || now < retryTime) {
            return false;
        }
        if (evenIfBusy && getOverdue(now, intervalMinutes) >= 0) {
            return true;
        }
        if (quietDuration < REQUIRED_QUIET) {
            return false;
        }
        long elapsed = now - lastIdentification;
        if (aligned) {
            return elapsed >= intervalMinutes * MINUTE
                    || (elapsed >= MINUTE && minuteOfHour % intervalMinutes == 0);
        }
        // Take a pause shortly before the deadline, because the next one could be too late
        long headStart = Math.min(MINUTE, intervalMinutes * MINUTE / 10);
        return elapsed >= intervalMinutes * MINUTE - headStart;
    }

    /**
     * How long ago the identification should have been made, or a negative number if there is still
     * time. The interval starts at the previous identification, or at the first transmission since
     * then, whichever is later.
     */
    long getOverdue(long now, int intervalMinutes) {
        long start = Math.max(lastIdentification, owedSince);
        if (start == NEVER) {
            // Restarted before the first identification, so it's due but not known to be late
            return 0;
        }
        return now - start - intervalMinutes * MINUTE;
    }

    void onIdentified(long now) {
        lastIdentification = now;
        owed = false;
        owedSince = NEVER;
        quietDuration = 0;
        tailDuration = 0;
        retryDelay = 0;
        retryTime = NEVER;
    }

    /** Nothing was transmitted, so the identification is still due. Try again, but less and less often. */
    void onFailed(long now) {
        quietDuration = 0;
        retryDelay = Math.min(Math.max(retryDelay * 2, FIRST_RETRY_DELAY), LONGEST_RETRY_DELAY);
        retryTime = now + retryDelay;
    }

    /** True if something has been transmitted since the last identification. */
    boolean isOwed() {
        return owed;
    }

    long getLastIdentification() {
        return lastIdentification;
    }
}
