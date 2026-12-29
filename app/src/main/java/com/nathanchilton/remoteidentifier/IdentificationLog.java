package com.nathanchilton.remoteidentifier;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A list of when the app identified, or tried to. It is kept in a text file with one line per entry:
 * the time in milliseconds, "OK" or "FAILED", and a description, separated by tabs.
 */
class IdentificationLog {

    static class Entry {
        final long time;
        final boolean successful;
        final String detail;

        Entry(long time, boolean successful, String detail) {
            this.time = time;
            this.successful = successful;
            this.detail = detail;
        }
    }

    // More than a month of identifying every ten minutes, day and night
    static final int MAXIMUM_ENTRIES = 5000;

    private final File file;
    private final int maximumEntries;

    IdentificationLog(File directory) {
        this(directory, MAXIMUM_ENTRIES);
    }

    IdentificationLog(File directory, int maximumEntries) {
        file = new File(directory, "identifications.log");
        this.maximumEntries = maximumEntries;
    }

    void add(long time, boolean successful, String detail) throws IOException {
        Entry entry = new Entry(time, successful, detail.replaceAll("\\s+", " "));
        List<Entry> entries = read();
        if (entries.size() < maximumEntries) {
            boolean unfinished = endsWithUnfinishedLine();
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                if (unfinished) {
                    writer.write("\n");
                }
                write(writer, entry);
            }
            return;
        }

        // Drop a tenth of them, so that the file isn't rewritten each time
        entries.add(entry);
        File replacement = new File(file.getPath() + ".new");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(replacement), StandardCharsets.UTF_8)) {
            for (Entry kept : entries.subList(maximumEntries / 10 + 1, entries.size())) {
                write(writer, kept);
            }
        }
        if (!replacement.renameTo(file)) {
            throw new IOException("Unable to replace " + file);
        }
    }

    /** All entries, oldest first. */
    List<Entry> read() throws IOException {
        List<Entry> entries = new ArrayList<>();
        if (!file.exists()) {
            return entries;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] fields = line.split("\t", 3);
                try {
                    entries.add(new Entry(Long.parseLong(fields[0]), fields[1].equals("OK"), fields[2]));
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                    // Only part of the line was written, for instance because the battery ran out
                }
            }
        }
        return entries;
    }

    private boolean endsWithUnfinishedLine() throws IOException {
        if (file.length() == 0) {
            return false;
        }
        try (RandomAccessFile reader = new RandomAccessFile(file, "r")) {
            reader.seek(reader.length() - 1);
            return reader.read() != '\n';
        }
    }

    private static void write(Writer writer, Entry entry) throws IOException {
        writer.write(entry.time + "\t" + (entry.successful ? "OK" : "FAILED") + "\t" + entry.detail + "\n");
    }
}
