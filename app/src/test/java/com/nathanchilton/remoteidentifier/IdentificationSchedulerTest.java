package com.nathanchilton.remoteidentifier;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Plays out a conversation on the repeater, half a second at a time.
 */
public class IdentificationSchedulerTest {

    private static final long STEP = 500;
    private static final long SECOND = 1000;
    private static final long MINUTE = 60 * SECOND;

    private final IdentificationScheduler scheduler = new IdentificationScheduler();
    private final int interval = 10;
    private boolean aligned = false;
    private boolean evenIfBusy = false;
    private long now = 0;
    private long lastDue = -1;

    /** Let time pass, identifying whenever it is due. */
    private void pass(long duration, boolean loud) {
        for (long end = now + duration; now < end; ) {
            now += STEP;
            scheduler.onSample(now, STEP, loud);
            if (isDue()) {
                lastDue = now;
                scheduler.onIdentified(now);
            }
        }
    }

    private boolean isDue() {
        return scheduler.isDue(now, interval, aligned, (int) (now / MINUTE % 60), evenIfBusy);
    }

    private void talk(long duration) {
        pass(duration, true);
    }

    private void quiet(long duration) {
        pass(duration, false);
    }

    private void identified() {
        scheduler.onIdentified(now);
    }

    @Test
    public void staysSilentWhenNothingIsHeard() {
        quiet(60 * MINUTE);
        assertEquals(-1, lastDue);
    }

    @Test
    public void identifiesJustAfterTheFirstTransmission() {
        talk(10 * SECOND);
        assertEquals(-1, lastDue);
        quiet(3 * SECOND);
        assertEquals(11.5 * SECOND, lastDue, STEP);
    }

    @Test
    public void doesNotIdentifyAgainWhileNothingElseIsHeard() {
        talk(10 * SECOND);
        quiet(60 * MINUTE);
        assertEquals(11.5 * SECOND, lastDue, STEP);
    }

    @Test
    public void ignoresTheSquelchTail() {
        identified();
        quiet(5 * SECOND);
        talk(SECOND);
        quiet(60 * MINUTE);
        assertEquals(-1, lastDue);
    }

    @Test
    public void alignmentIdentifiesOnAMultipleOfTheInterval() {
        aligned = true;
        quiet(4 * MINUTE);
        identified();
        quiet(2 * MINUTE);
        talk(MINUTE);
        quiet(10 * MINUTE);
        assertEquals(10 * MINUTE, lastDue, 2 * SECOND);
    }

    @Test
    public void restoresWhatWasOwedBeforeARestart() {
        now = 20 * MINUTE;
        scheduler.restore(now - 11 * MINUTE, now - 5 * MINUTE);
        assertTrue(scheduler.isOwed());
        quiet(3 * SECOND);
        assertTrue(lastDue > 0);
        assertFalse(scheduler.isOwed());
    }

    @Test
    public void usesAPauseShortlyBeforeTheDeadline() {
        identified();
        quiet(2 * MINUTE);
        talk(7 * MINUTE + 20 * SECOND);
        quiet(3 * SECOND);
        talk(5 * MINUTE);
        assertEquals(9 * MINUTE + 21.5 * SECOND, lastDue, STEP);
    }

    @Test
    public void doesNotUseAPauseLongBeforeTheDeadline() {
        identified();
        quiet(2 * MINUTE);
        talk(MINUTE);
        quiet(5 * MINUTE);
        assertEquals(-1, lastDue);
    }

    @Test
    public void countsATransmissionWithinAMinuteOfTheIdentification() {
        identified();
        quiet(35 * SECOND);
        talk(5 * SECOND);
        quiet(20 * MINUTE);
        assertEquals(9 * MINUTE, lastDue, STEP);
    }

    @Test
    public void countsATransmissionRightAfterTheIdentification() {
        identified();
        quiet(2 * SECOND);
        talk(8 * SECOND);
        quiet(20 * MINUTE);
        assertEquals(9 * MINUTE, lastDue, STEP);
    }

    @Test
    public void waitsForAPauseUnlessToldOtherwise() {
        identified();
        quiet(2 * MINUTE);
        talk(20 * MINUTE);
        assertEquals(-1, lastDue);
        quiet(3 * SECOND);
        assertEquals(22 * MINUTE + 1.5 * SECOND, lastDue, STEP);
    }

    @Test
    public void canIdentifyAtTheDeadlineWithoutAPause() {
        evenIfBusy = true;
        identified();
        quiet(2 * MINUTE);
        talk(11 * MINUTE);
        assertEquals(12 * MINUTE, lastDue, STEP); // ten minutes after the conversation started
    }

    @Test
    public void doesNotInterruptTheFirstTransmissionAfterALongSilence() {
        evenIfBusy = true;
        identified();
        quiet(60 * MINUTE);
        talk(MINUTE);
        assertEquals(-1, lastDue);
        quiet(3 * SECOND);
        assertEquals(61 * MINUTE + 1.5 * SECOND, lastDue, STEP);
    }

    @Test
    public void alignmentIsNotSpoiledByStartingEarly() {
        aligned = true;
        identified();
        quiet(2 * MINUTE);
        talk(MINUTE);
        quiet(6 * MINUTE + 50 * SECOND);
        assertEquals(-1, lastDue);
        quiet(MINUTE);
        assertEquals(10 * MINUTE, lastDue, STEP);
    }

    @Test
    public void doesNotMistakeAnUnknownLevelForAPause() {
        talk(10 * SECOND);
        quiet(SECOND);
        scheduler.onUnknown();
        quiet(SECOND);
        assertEquals(-1, lastDue);
    }

    @Test
    public void aOneMinuteIntervalDoesNotRepeatImmediately() {
        assertFalse(isDueAfter(30 * SECOND, 1));
        assertTrue(isDueAfter(54 * SECOND, 1));
    }

    private boolean isDueAfter(long elapsed, int minutes) {
        scheduler.restore(now, now);
        for (long i = 0; i < elapsed; i += STEP) {
            scheduler.onSample(now + i, STEP, false);
        }
        return scheduler.isDue(now + elapsed, minutes, false, 1, false);
    }

    @Test
    public void aFailedAnnouncementIsStillOwedAndIsRetried() {
        talk(10 * SECOND);
        scheduler.onFailed(now);
        assertTrue(scheduler.isOwed());
        quiet(9 * SECOND);
        assertEquals(-1, lastDue);
        quiet(2 * SECOND);
        assertEquals(20 * SECOND, lastDue, STEP);
    }

    @Test
    public void repeatedFailuresAreRetriedLessOften() {
        talk(10 * SECOND);
        for (int i = 0; i < 20; i++) {
            scheduler.onFailed(now);
        }
        quiet(4 * MINUTE);
        assertEquals(-1, lastDue);
        quiet(2 * MINUTE);
        assertTrue(lastDue > 0);
    }

    @Test
    public void aFailureDoesNotResetTheTimeOfTheLastIdentification() {
        identified();
        scheduler.onFailed(now + 5 * MINUTE);
        assertEquals(0, scheduler.getLastIdentification());
    }

    @Test
    public void restartBeforeTheFirstIdentificationIsNotReportedAsLate() {
        IdentificationScheduler restarted = new IdentificationScheduler();
        restarted.restore(IdentificationScheduler.NEVER, 90_000);
        assertTrue(restarted.getOverdue(100_000, 10) <= 0);
        restarted.onSample(100_000, 2000, false);
        assertTrue(restarted.isDue(102_000, 10, false, 5, false));
    }

    @Test
    public void restartDuringAConversationAfterALongSilenceIsNotReportedAsLate() {
        now = 5 * 60 * MINUTE;
        scheduler.restore(0, now - 5 * SECOND);
        assertTrue(scheduler.getOverdue(now, interval) <= 0);
        evenIfBusy = true;
        talk(MINUTE);
        assertEquals(-1, lastDue); // the first transmission isn't interrupted
    }
}
