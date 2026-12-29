package com.nathanchilton.remoteidentifier;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LevelMeterTest {

    @Test
    public void peakIsTheLargestSampleInEitherDirection() {
        assertEquals(900, LevelMeter.peak(new short[]{0, 100, -900, 800}, 4));
    }

    @Test
    public void peakIgnoresSamplesAfterCount() {
        assertEquals(100, LevelMeter.peak(new short[]{0, 100, -900, 800}, 2));
    }

    @Test
    public void peakOfTheLowestSampleIsNotNegative() {
        assertEquals(32767, LevelMeter.peak(new short[]{Short.MIN_VALUE}, 1));
    }

    @Test
    public void peakOfSilenceIsZero() {
        assertEquals(0, LevelMeter.peak(new short[8], 8));
    }
}
