package com.nathanchilton.remoteidentifier;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The saved settings, shared by the screen (which edits them) and the service (which uses them).
 */
class AppSettings {

    static final int DEFAULT_ANNOUNCEMENT_FREQUENCY = 15;
    static final int DEFAULT_THRESHOLD = 700;

    private static final String PREFERENCES_NAME = "Remote Identifier";

    private final SharedPreferences preferences;

    AppSettings(Context context) {
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    SharedPreferences.Editor edit() {
        return preferences.edit();
    }

    int getThreshold() {
        return preferences.getInt("threshold", DEFAULT_THRESHOLD);
    }

    int getAnnouncementFrequency() {
        int minutes = preferences.getInt("announcementFrequency", DEFAULT_ANNOUNCEMENT_FREQUENCY);
        return minutes > 0 ? minutes : DEFAULT_ANNOUNCEMENT_FREQUENCY;
    }

    String getIdentificationText() {
        return preferences.getString("identificationText", "");
    }

    boolean isVoxToneEnabled() {
        return preferences.getBoolean("voxTone", false);
    }

    boolean isTimeAlignmentEnabled() {
        return preferences.getBoolean("timeAlignment", false);
    }

    boolean isIdentifyWhenBusyEnabled() {
        return preferences.getBoolean("identifyWhenBusy", false);
    }

    /**
     * True from when the user starts listening until they stop it. If this is set while the service
     * is not running, then something other than the user stopped it.
     */
    boolean isListeningWanted() {
        return preferences.getBoolean("listeningWanted", false);
    }

    void setListeningWanted(boolean wanted) {
        preferences.edit().putBoolean("listeningWanted", wanted).apply();
    }

    /** The wall clock time of the last identification, or 0 if there has not been one. */
    long getLastIdentificationTime() {
        return preferences.getLong("lastIdentificationTime", 0);
    }

    /** The wall clock time of the first transmission since the last identification, or 0 if there has not been one. */
    long getIdentificationOwedSince() {
        return preferences.getLong("identificationOwedSince", 0);
    }

    void setIdentificationOwedSince(long wallClockTime) {
        preferences.edit().putLong("identificationOwedSince", wallClockTime).apply();
    }

    void saveIdentification(long wallClockTime) {
        preferences.edit()
                .putLong("lastIdentificationTime", wallClockTime)
                .putLong("identificationOwedSince", 0)
                .apply();
    }
}
