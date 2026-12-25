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
        return scheduler.isDue(now, interval, aligned, (int) (now / MINUTE % 60));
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
        assertEquals(12 * SECOND, lastDue);
    }

    @Test
    public void doesNotIdentifyAgainWhileNothingElseIsHeard() {
        talk(10 * SECOND);
        quiet(60 * MINUTE);
        assertEquals(12 * SECOND, lastDue);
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
        assertEquals(10 * MINUTE, lastDue);
    }

    @Test
    public void restoresWhatWasOwedBeforeARestart() {
        now = 20 * MINUTE;
        scheduler.restore(now - 11 * MINUTE, true);
        assertTrue(scheduler.isOwed());
        quiet(3 * SECOND);
        assertTrue(lastDue > 0);
        assertFalse(scheduler.isOwed());
    }
}
