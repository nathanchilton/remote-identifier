package com.nathanchilton.remoteidentifier;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Speaks the identification, after a tone to trigger VOX if that is wanted, and reports whether it was
 * really spoken. Used on the main thread only.
 */
class Announcer {

    interface Listener {
        /** @param error why the text was not spoken completely, or null if it was */
        void onFinished(@Nullable String error);
    }

    private static final String TAG = "Announcer";
    private static final float TONE_FREQUENCY = 440.0f;
    private static final int TONE_MILLISECONDS = 1000;
    private static final int SAMPLE_RATE = 44100; // Standard audio sample rate
    // Very slow speech, plus the time to start the speech engine
    private static final int TIMEOUT_MILLISECONDS = 30 * 1000;
    private static final int TIMEOUT_MILLISECONDS_PER_CHARACTER = 250;

    private final Context context;
    private final Handler handler;
    private final Listener listener;
    private TextToSpeech textToSpeech;
    private AudioTrack audioTrack;
    private boolean ready = false;

    // The current announcement
    private boolean busy = false;
    private int number = 0;
    private String text;
    private boolean withTone;

    /** @param handler for the main thread, and not used for anything else */
    Announcer(Context context, Handler handler, Listener listener) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        this.listener = listener;
        startEngine();
    }

    /** True from announce() until the listener has been called. */
    boolean isBusy() {
        return busy;
    }

    /** Does nothing if an announcement is already in progress. */
    void announce(String text, boolean withTone) {
        if (busy) {
            return;
        }
        busy = true;
        number++;
        this.text = text;
        this.withTone = withTone;

        if (text.trim().isEmpty()) {
            finish(number, context.getString(R.string.no_identification_text));
        } else if (isMuted()) {
            finish(number, context.getString(R.string.media_volume_is_off));
        } else {
            int current = number;
            handler.postDelayed(() -> finish(current, context.getString(R.string.speech_timed_out)),
                    TIMEOUT_MILLISECONDS + (long) TIMEOUT_MILLISECONDS_PER_CHARACTER * text.length());
            if (textToSpeech == null) {
                startEngine();
            } else if (ready) {
                playToneAndSpeak();
            } // otherwise onInit will continue
        }
    }

    void shutdown() {
        finish(number, context.getString(R.string.speech_interrupted));
        stopEngine();
        handler.removeCallbacksAndMessages(null);
    }

    private void finish(int finished, @Nullable String error) {
        if (!busy || finished != number) {
            return;
        }
        busy = false;
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        if (error != null) {
            Log.w(TAG, "The announcement failed: " + error);
            // The engine may have crashed or been updated, so use a new one for the next announcement
            stopEngine();
        }
        listener.onFinished(error);
    }

    private void startEngine() {
        TextToSpeech[] engine = new TextToSpeech[1];
        // If there is no engine, then this is called before the constructor returns, hence the post
        engine[0] = new TextToSpeech(context, status -> handler.post(() -> onInit(engine[0], status)));
        textToSpeech = engine[0];
    }

    private void stopEngine() {
        ready = false;
        if (textToSpeech != null) {
            textToSpeech.shutdown();
            textToSpeech = null;
        }
    }

    private void onInit(TextToSpeech engine, int status) {
        if (engine != textToSpeech) {
            return;
        }
        if (status != TextToSpeech.SUCCESS) {
            stopEngine();
            finish(number, context.getString(R.string.speech_engine_unavailable));
            return;
        }
        if (textToSpeech.setLanguage(Locale.UK) < TextToSpeech.LANG_AVAILABLE) {
            textToSpeech.setLanguage(Locale.getDefault());
        }
        textToSpeech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            // These are called on another thread

            @Override
            public void onStart(String utteranceId) {
                // Not used in this implementation
            }

            @Override
            public void onDone(String utteranceId) {
                report(utteranceId, null);
            }

            @Override
            public void onError(String utteranceId) {
                report(utteranceId, context.getString(R.string.speech_failed, TextToSpeech.ERROR));
            }

            @Override
            public void onError(String utteranceId, int errorCode) {
                report(utteranceId, context.getString(R.string.speech_failed, errorCode));
            }

            @Override
            public void onStop(String utteranceId, boolean interrupted) {
                report(utteranceId, context.getString(R.string.speech_interrupted));
            }

            private void report(String utteranceId, String error) {
                handler.post(() -> finish(Integer.parseInt(utteranceId), error));
            }
        });
        ready = true;
        if (busy) {
            playToneAndSpeak();
        }
    }

    private void playToneAndSpeak() {
        if (withTone) {
            try {
                playTone();
                handler.postDelayed(this::speak, TONE_MILLISECONDS);
                return;
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to play the tone", e);
            }
        }
        speak();
    }

    private void speak() {
        releaseTone();
        int result = textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(number));
        if (result != TextToSpeech.SUCCESS) {
            finish(number, context.getString(R.string.speech_failed, result));
        }
    }

    private boolean isMuted() {
        AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return !audioManager.isVolumeFixed() && audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
    }

    private void playTone() {
        releaseTone();
        short[] samples = new short[SAMPLE_RATE * TONE_MILLISECONDS / 1000];
        for (int i = 0; i < samples.length; ++i) {
            samples[i] = (short) (Math.sin(2 * Math.PI * i / (SAMPLE_RATE / TONE_FREQUENCY)) * 32767);
        }

        audioTrack = new AudioTrack.Builder()
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(samples.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        audioTrack.write(samples, 0, samples.length);
        audioTrack.play();
    }

    private void releaseTone() {
        if (audioTrack != null) {
            audioTrack.release();
            audioTrack = null;
        }
    }
}
