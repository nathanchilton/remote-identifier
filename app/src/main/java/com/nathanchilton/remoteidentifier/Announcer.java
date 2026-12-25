package com.nathanchilton.remoteidentifier;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Speaks the identification, after a tone to trigger VOX if that is wanted.
 */
class Announcer {

    private static final float TONE_FREQUENCY = 440.0f;
    private static final int TONE_MILLISECONDS = 1000;
    private static final int SAMPLE_RATE = 44100; // Standard audio sample rate

    private final Handler handler;
    private final TextToSpeech textToSpeech;
    private AudioTrack audioTrack;

    Announcer(Context context, Handler handler) {
        this.handler = handler;
        textToSpeech = new TextToSpeech(context.getApplicationContext(), this::onInit);
    }

    private void onInit(int status) {
        if (status != TextToSpeech.ERROR) {
            textToSpeech.setLanguage(Locale.UK);
        }
    }

    void announce(String text, boolean withTone) {
        if (withTone) {
            playTone();
            handler.postDelayed(() -> speak(text), TONE_MILLISECONDS);
        } else {
            speak(text);
        }
    }

    void shutdown() {
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        textToSpeech.shutdown();
    }

    private void speak(String text) {
        releaseTone();
        textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, null);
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
