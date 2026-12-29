package com.nathanchilton.remoteidentifier;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IdentificationLogTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void isEmptyAtFirst() throws IOException {
        assertTrue(new IdentificationLog(folder.getRoot()).read().isEmpty());
    }

    @Test
    public void entriesSurviveReopening() throws IOException {
        new IdentificationLog(folder.getRoot()).add(1000, true, "");
        new IdentificationLog(folder.getRoot()).add(2000, false, "No\tspeech\nengine");

        List<IdentificationLog.Entry> entries = new IdentificationLog(folder.getRoot()).read();
        assertEquals(2, entries.size());
        assertEquals(1000, entries.get(0).time);
        assertTrue(entries.get(0).successful);
        assertEquals("", entries.get(0).detail);
        assertEquals(2000, entries.get(1).time);
        assertFalse(entries.get(1).successful);
        assertEquals("No speech engine", entries.get(1).detail);
    }

    @Test
    public void dropsTheOldestEntriesWhenFull() throws IOException {
        IdentificationLog log = new IdentificationLog(folder.getRoot(), 20);
        for (int i = 1; i <= 100; i++) {
            log.add(i, true, "");
            assertTrue(log.read().size() <= 20);
        }
        List<IdentificationLog.Entry> entries = log.read();
        assertTrue(entries.size() >= 18);
        assertEquals(100, entries.get(entries.size() - 1).time);
        assertEquals(100 - entries.size() + 1, entries.get(0).time);
    }

    @Test
    public void ignoresADamagedLine() throws IOException {
        IdentificationLog log = new IdentificationLog(folder.getRoot());
        log.add(1000, true, "");
        try (FileOutputStream stream = new FileOutputStream(new File(folder.getRoot(), "identifications.log"), true)) {
            stream.write("20\n".getBytes());
        }
        log.add(3000, true, "");
        assertEquals(2, log.read().size());
    }

    @Test
    public void anUnfinishedLineDoesNotSpoilTheNextEntry() throws IOException {
        IdentificationLog log = new IdentificationLog(folder.getRoot());
        log.add(1000, true, "");
        try (FileOutputStream stream = new FileOutputStream(new File(folder.getRoot(), "identifications.log"), true)) {
            stream.write("2000\tO".getBytes());
        }
        log.add(3000, true, "");
        List<IdentificationLog.Entry> entries = log.read();
        assertEquals(3000, entries.get(entries.size() - 1).time);
        assertTrue(entries.get(entries.size() - 1).successful);
    }
}
