package com.nathanchilton.remoteidentifier;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.util.Calendar;

/**
 * Listens to the radio and announces the identification. The activity only displays what this service
 * is doing, so listening continues when Android recreates or destroys the activity.
 * <p>
 * The service is bound while the activity is visible, and started while it is listening.
 * Everything here runs on the main thread.
 */
public class SoundDetectionService extends Service {

    private static final String TAG = "SoundDetectionService";
    private static final int NOTIFICATION_ID = 1;
    private static final int STOPPED_NOTIFICATION_ID = 2;
    private static final String NOTIFICATION_CHANNEL_ID = "SoundDetectionChannel";
    private static final String STOPPED_CHANNEL_ID = "ListeningStoppedChannel";
    private static final long MICROPHONE_RETRY_DELAY = 5 * 1000;
    private static final long MICROPHONE_TIMEOUT = 10 * 1000;

    class LocalBinder extends Binder {
        SoundDetectionService getService() {
            return SoundDetectionService.this;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable openMicrophone = this::openMicrophone;
    private final Runnable microphoneTimeout = () -> onMicrophoneError("No audio was received");
    private final IdentificationScheduler scheduler = new IdentificationScheduler();

    private AppSettings settings;
    private IdentificationLog identificationLog;
    private Announcer announcer;
    private LevelMeter levelMeter;
    private PowerManager.WakeLock wakeLock;
    private Runnable stateListener;

    private boolean listening = false;
    private String microphoneProblem;
    private String announcementProblem;
    private String shownProblem;
    private String announcementDetail = "";
    private int level = 0;
    private long timeOfLastSound = 0;
    private int levelOfLastSound = 0;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return new LocalBinder();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        settings = new AppSettings(this);
        identificationLog = new IdentificationLog(getFilesDir());
        announcer = new Announcer(this, new Handler(Looper.getMainLooper()), this::onAnnouncementFinished);
        createNotificationChannels();

        // Earlier versions saved everything they heard to this file
        new File(getExternalFilesDir(null), "recording.3gp").delete();

        // Obtain a WakeLock to keep the CPU running
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                    "SoundDetectionService:WakeLockTag");
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Android passes a null intent when it restarts the service after killing the process
        boolean restarted = intent == null;
        if (restarted && !settings.isListeningWanted()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        // Android 14 and later throw an exception if the app isn't allowed to use the microphone now,
        // which includes some cases where the service is started without the app being visible.
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException("The microphone permission has not been granted");
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, createNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (SecurityException | IllegalStateException e) {
            Log.e(TAG, "Unable to start listening", e);
            stopListening();
            showStoppedNotification();
            log(false, getString(R.string.log_not_resumed));
            stopSelf();
            return START_NOT_STICKY;
        }

        startListening();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopListening();
        announcer.shutdown();
        super.onDestroy();
    }

    /** Stop listening because the user asked for it. */
    void stop() {
        settings.setListeningWanted(false);
        stopListening();
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    /** Make an announcement now, whether or not one is due. */
    void announce() {
        announce(getString(R.string.log_manual));
    }

    private void announce(String detail) {
        if (announcer.isBusy()) {
            return;
        }
        announcementDetail = detail;
        announcer.announce(settings.getIdentificationText(), settings.isVoxToneEnabled());
        notifyStateListener();
    }

    private void onAnnouncementFinished(@Nullable String error) {
        if (error == null) {
            announcementProblem = null;
            scheduler.onIdentified(now());
            settings.saveIdentification(System.currentTimeMillis());
        } else {
            announcementProblem = getString(R.string.identification_failed, error);
            scheduler.onFailed(now());
        }
        log(error == null, error == null ? announcementDetail : error);
        updateNotification();
        notifyStateListener();
    }

    private void log(boolean successful, String detail) {
        try {
            identificationLog.add(System.currentTimeMillis(), successful, detail);
        } catch (IOException e) {
            Log.e(TAG, "Unable to write to the identification log", e);
        }
    }

    private void startListening() {
        if (listening) {
            return;
        }
        listening = true;
        // Do this first, because it depends on whether the user stopped listening
        restoreSchedule();
        settings.setListeningWanted(true);
        getSystemService(NotificationManager.class).cancel(STOPPED_NOTIFICATION_ID);
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }
        openMicrophone();
        notifyStateListener();
    }

    private void stopListening() {
        listening = false;
        microphoneProblem = null;
        closeMicrophone();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        notifyStateListener();
    }

    private void restoreSchedule() {
        // Anything heard before the user last pressed stop is over and done with
        if (!settings.isListeningWanted()) {
            settings.setIdentificationOwedSince(0);
        }
        long owedSince = settings.getIdentificationOwedSince();
        long owedFor = System.currentTimeMillis() - owedSince;
        long elapsed = System.currentTimeMillis() - settings.getLastIdentificationTime();
        scheduler.restore(
                settings.getLastIdentificationTime() > 0 && elapsed >= 0 ? now() - elapsed : IdentificationScheduler.NEVER,
                // still owed if the clock was put back, but then it isn't known for how long
                owedSince > 0 ? now() - Math.max(owedFor, 0) : IdentificationScheduler.NEVER);
    }

    private void openMicrophone() {
        closeMicrophone();
        levelMeter = new LevelMeter(handler, new LevelMeter.Listener() {
            @Override
            public void onLevel(int peak, boolean silenced) {
                SoundDetectionService.this.onLevel(peak, silenced);
            }

            @Override
            public void onError(String message) {
                onMicrophoneError(message);
            }
        });
        levelMeter.start();
        handler.postDelayed(microphoneTimeout, MICROPHONE_TIMEOUT);
    }

    private void closeMicrophone() {
        handler.removeCallbacks(openMicrophone);
        handler.removeCallbacks(microphoneTimeout);
        if (levelMeter != null) {
            levelMeter.stop();
            levelMeter = null;
        }
        level = 0;
    }

    private void onMicrophoneError(String message) {
        closeMicrophone();
        microphoneProblem = getString(R.string.microphone_unavailable, message);
        scheduler.onUnknown();
        handler.postDelayed(openMicrophone, MICROPHONE_RETRY_DELAY);
        // The radio can still transmit, so an identification which can't wait for a pause is made on time
        identifyIfDue();
        updateNotification();
        notifyStateListener();
    }

    private void onLevel(int peak, boolean silenced) {
        handler.removeCallbacks(microphoneTimeout);
        handler.postDelayed(microphoneTimeout, MICROPHONE_TIMEOUT);

        level = peak;
        microphoneProblem = silenced ? getString(R.string.microphone_silenced) : null;
        if (silenced || announcer.isBusy()) {
            scheduler.onUnknown();
        } else {
            onSound(peak > settings.getThreshold());
        }
        identifyIfDue();
        updateNotification();
        notifyStateListener();
    }

    private void identifyIfDue() {
        if (!announcer.isBusy() && scheduler.isDue(now(), settings.getAnnouncementFrequency(), settings.isTimeAlignmentEnabled(),
                Calendar.getInstance().get(Calendar.MINUTE), settings.isIdentifyWhenBusyEnabled())) {
            long overdue = scheduler.getOverdue(now(), settings.getAnnouncementFrequency()) / 1000;
            announce(overdue > 0 ? getString(R.string.log_late, overdue) : "");
        }
    }

    private void onSound(boolean loud) {
        boolean wasOwed = scheduler.isOwed();
        scheduler.onSample(now(), LevelMeter.WINDOW_MILLISECONDS, loud);
        if (loud) {
            timeOfLastSound = System.currentTimeMillis();
            levelOfLastSound = level;
        }
        if (scheduler.isOwed() != wasOwed) {
            settings.setIdentificationOwedSince(System.currentTimeMillis());
        }
    }

    private static long now() {
        return SystemClock.elapsedRealtime();
    }

    // What the activity displays

    void setStateListener(@Nullable Runnable listener) {
        stateListener = listener;
    }

    private void notifyStateListener() {
        if (stateListener != null) {
            stateListener.run();
        }
    }

    boolean isListening() {
        return listening;
    }

    /** A description of what is preventing the identification from working, or null. */
    @Nullable
    String getProblem() {
        return announcementProblem != null ? announcementProblem : microphoneProblem;
    }

    int getLevel() {
        return level;
    }

    /** The wall clock time when the threshold was last exceeded, or 0. */
    long getTimeOfLastSound() {
        return timeOfLastSound;
    }

    int getLevelOfLastSound() {
        return levelOfLastSound;
    }

    boolean isSoundHeardSinceLastIdentification() {
        return scheduler.isOwed();
    }

    /** Minutes since the last identification, or -1 if there has not been one. */
    long getMinutesSinceLastIdentification() {
        long last = scheduler.getLastIdentification();
        return last == IdentificationScheduler.NEVER ? -1 : (now() - last) / 1000 / 60;
    }

    // Notifications

    private void createNotificationChannels() {
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(new NotificationChannel(NOTIFICATION_CHANNEL_ID,
                "Sound Detection Service",
                NotificationManager.IMPORTANCE_LOW));
        notificationManager.createNotificationChannel(new NotificationChannel(STOPPED_CHANNEL_ID,
                getString(R.string.listening_stopped),
                NotificationManager.IMPORTANCE_HIGH));
    }

    private void updateNotification() {
        String problem = getProblem();
        if (listening && !java.util.Objects.equals(problem, shownProblem)) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, createNotification());
        }
    }

    private Notification createNotification() {
        shownProblem = getProblem();
        return new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setContentTitle("Sound Detection Service")
                .setContentText(shownProblem == null ? getString(R.string.listening) : shownProblem)
                .setSmallIcon(R.drawable.ic_notification_icon)
                .setContentIntent(createOpenAppIntent())
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW) // Change priority based on your needs
                .build();
    }

    private void showStoppedNotification() {
        getSystemService(NotificationManager.class).notify(STOPPED_NOTIFICATION_ID,
                new NotificationCompat.Builder(this, STOPPED_CHANNEL_ID)
                        .setContentTitle(getString(R.string.listening_stopped))
                        .setContentText(getString(R.string.listening_interrupted))
                        .setSmallIcon(R.drawable.ic_notification_icon)
                        .setContentIntent(createOpenAppIntent())
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .build());
    }

    private PendingIntent createOpenAppIntent() {
        // Return to the existing activity instead of opening a second one on top of it
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 42, intent, PendingIntent.FLAG_IMMUTABLE);
    }
}
