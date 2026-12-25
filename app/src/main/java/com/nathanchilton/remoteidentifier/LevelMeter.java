package com.nathanchilton.remoteidentifier;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.util.Log;

/**
 * Measures how loud the microphone input is. The audio is only ever held in a small buffer in memory.
 * Each instance can be started once. The listener is called on the handler's thread, and never after
 * stop() has been called on that thread.
 */
class LevelMeter {

    interface Listener {
        /**
         * @param peak     the highest amplitude (0 to 32767) in the last WINDOW_MILLISECONDS
         * @param silenced true if Android is withholding the real audio from this app
         */
        void onLevel(int peak, boolean silenced);

        /** The microphone can't be read. The meter has stopped. */
        void onError(String message);
    }

    static final int WINDOW_MILLISECONDS = 500;

    // 8000 is what MediaRecorder used for AMR_NB, so existing threshold settings keep their meaning.
    // 44100 is the only rate which is guaranteed to work on every device.
    private static final int[] SAMPLE_RATES = {8000, 44100};
    private static final String TAG = "LevelMeter";

    private final Handler handler;
    private final Listener listener;
    private volatile boolean stopped = false;

    LevelMeter(Handler handler, Listener listener) {
        this.handler = handler;
        this.listener = listener;
    }

    void start() {
        new Thread(this::run, "LevelMeter").start();
    }

    /** The microphone is released by the meter's own thread, shortly afterwards. */
    void stop() {
        stopped = true;
    }

    private void run() {
        AudioRecord audioRecord = null;
        try {
            audioRecord = open();
            audioRecord.startRecording();
            if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("It may be in use by another app");
            }
            short[] window = new short[audioRecord.getSampleRate() * WINDOW_MILLISECONDS / 1000];
            while (!stopped) {
                fill(audioRecord, window);
                int peak = peak(window, window.length);
                boolean silenced = isSilenced(audioRecord);
                post(() -> listener.onLevel(peak, silenced));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read the microphone", e);
            post(() -> listener.onError(e.getMessage()));
        } finally {
            if (audioRecord != null) {
                audioRecord.release();
            }
        }
    }

    private void post(Runnable runnable) {
        handler.post(() -> {
            if (!stopped) {
                runnable.run();
            }
        });
    }

    @SuppressLint("MissingPermission") // the service checks this before it starts listening
    private static AudioRecord open() {
        for (int sampleRate : SAMPLE_RATES) {
            int minimum = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) {
                continue;
            }
            // room for two seconds of 16-bit audio, so that a delay doesn't lose any
            AudioRecord audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minimum, sampleRate * 2 * 2));
            if (audioRecord.getState() == AudioRecord.STATE_INITIALIZED) {
                return audioRecord;
            }
            audioRecord.release();
        }
        throw new IllegalStateException("The microphone could not be opened");
    }

    private void fill(AudioRecord audioRecord, short[] window) {
        int filled = 0;
        while (filled < window.length && !stopped) {
            int count = audioRecord.read(window, filled, window.length - filled);
            if (count <= 0) {
                throw new IllegalStateException("Reading failed with code " + count);
            }
            filled += count;
        }
    }

    private static boolean isSilenced(AudioRecord audioRecord) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        AudioRecordingConfiguration configuration = audioRecord.getActiveRecordingConfiguration();
        return configuration != null && configuration.isClientSilenced();
    }

    static int peak(short[] samples, int count) {
        int peak = 0;
        for (int i = 0; i < count; i++) {
            // widened to an int first, because -32768 has no positive short
            peak = Math.max(peak, Math.abs((int) samples[i]));
        }
        return Math.min(peak, Short.MAX_VALUE);
    }
}
