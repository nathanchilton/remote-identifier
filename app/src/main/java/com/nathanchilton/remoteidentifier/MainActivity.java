package com.nathanchilton.remoteidentifier;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_RECORD_AUDIO_PERMISSION = 200;
    private final String[] permissions = Build.VERSION.SDK_INT >= 33
            ? new String[]{Manifest.permission.RECORD_AUDIO, "android.permission.POST_NOTIFICATIONS"}
            : new String[]{Manifest.permission.RECORD_AUDIO};
    EditText thresholdEditText;
    EditText identificationText;
    EditText announcementFrequencyEditText;
    TextView currentAmplitude;
    TextView soundHeardSinceLastId;
    MaterialSwitch voxTone;
    MaterialSwitch timeAlignment;
    MaterialSwitch identifyWhenBusy;
    private TextView timestampTextView;
    private AppSettings settings;
    private SoundDetectionService service;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((SoundDetectionService.LocalBinder) binder).getService();
            service.setStateListener(MainActivity.this::showState);
            showState();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            showState();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settings = new AppSettings(this);

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sound_detection);

        timestampTextView = findViewById(R.id.timestampTextView);

        currentAmplitude = findViewById(R.id.currentAmplitude);
        identificationText = findViewById(R.id.identificationText);
        announcementFrequencyEditText = findViewById(R.id.announcementFrequency);
        thresholdEditText = findViewById(R.id.thresholdEditText);
        soundHeardSinceLastId = findViewById(R.id.soundHeardSinceLastId);
        timeAlignment = findViewById(R.id.timeAlignment);
        voxTone = findViewById(R.id.voxTone);
        identifyWhenBusy = findViewById(R.id.identifyWhenBusy);

        ActivityCompat.requestPermissions(this, permissions, REQUEST_RECORD_AUDIO_PERMISSION);

        loadSettings();

        Button testSpeech = findViewById(R.id.testSpeech);
        testSpeech.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null && checkIdentificationText()) {
                    Toast.makeText(getApplicationContext(), getIdentificationText(), Toast.LENGTH_SHORT).show();
                    service.announce();
                }
            }
        });

        findViewById(R.id.startButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startListening();
            }
        });

        findViewById(R.id.stopButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (service != null) {
                    service.stop();
                }
            }
        });

        findViewById(R.id.logButton).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, LogActivity.class));
            }
        });

        thresholdEditText.addTextChangedListener(new TextWatcher() {

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                saveSettings();
            }

            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                // Not used in this implementation
            }

            @Override
            public void afterTextChanged(Editable editable) {
                // Not used in this implementation
            }
        });

        announcementFrequencyEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                saveSettings();
            }

            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                // Not used in this implementation
            }

            @Override
            public void afterTextChanged(Editable editable) {
                // Not used in this implementation
            }
        });

        identificationText.addTextChangedListener(new TextWatcher() {
            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                saveSettings();
            }

            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
                // Not used in this implementation
            }

            @Override
            public void afterTextChanged(Editable editable) {
                // Not used in this implementation
            }
        });

        timeAlignment.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
            }
        });

        voxTone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
            }
        });

        identifyWhenBusy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
            }
        });
    }

    public void loadSettings() {
        thresholdEditText.setText(String.valueOf(settings.getThreshold()));
        announcementFrequencyEditText.setText(String.valueOf(settings.getAnnouncementFrequency()));
        identificationText.setText(settings.getIdentificationText());
        voxTone.setChecked(settings.isVoxToneEnabled());
        timeAlignment.setChecked(settings.isTimeAlignmentEnabled());
        identifyWhenBusy.setChecked(settings.isIdentifyWhenBusyEnabled());
    }

    public void saveSettings() {
        SharedPreferences.Editor editor = settings.edit();
        editor.putInt("threshold", getThreshold());
        editor.putInt("announcementFrequency", getAnnouncementFrequency());
        editor.putString("identificationText", getIdentificationText());
        editor.putBoolean("voxTone", voxTone.isChecked());
        editor.putBoolean("timeAlignment", timeAlignment.isChecked());
        editor.putBoolean("identifyWhenBusy", identifyWhenBusy.isChecked());

        editor.apply();
    }

    private int getThreshold() {
        int threshold = AppSettings.DEFAULT_THRESHOLD;
        try {
            threshold = Integer.parseInt(thresholdEditText.getText().toString());
        } catch (Exception e) {
            System.out.println("Failed to parse value for threshold:\n" + e.getMessage());
            e.printStackTrace();
        }
        return threshold;
    }

    private int getAnnouncementFrequency() {
        int howManyMinutes = AppSettings.DEFAULT_ANNOUNCEMENT_FREQUENCY;
        try {
            int parsed = Integer.parseInt(announcementFrequencyEditText.getText().toString());
            if (parsed > 0) {
                howManyMinutes = parsed;
            }
        } catch (Exception e) {
            System.out.println("Failed to parse value for announcementFrequency:\n" + e.getMessage());
            e.printStackTrace();
        }
        return howManyMinutes;
    }

    private String getIdentificationText() {
        String returnValue = identificationText.getText().toString();
        return returnValue;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // The results are empty if the request was interrupted, for instance by recreating the activity
        for (int i = 0; i < grantResults.length; i++) {
            if (Manifest.permission.RECORD_AUDIO.equals(permissions[i])
                    && grantResults[i] != PackageManager.PERMISSION_GRANTED) {
                finish();
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, SoundDetectionService.class), serviceConnection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (service != null) {
            service.setStateListener(null);
            service = null;
        }
        unbindService(serviceConnection);
    }

    private boolean checkIdentificationText() {
        if (getIdentificationText().trim().isEmpty()) {
            identificationText.setError(getString(R.string.no_identification_text));
            identificationText.requestFocus();
            return false;
        }
        return true;
    }

    private void startListening() {
        if (!checkIdentificationText()) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.microphone_permission_needed, Toast.LENGTH_LONG).show();
            ActivityCompat.requestPermissions(this, permissions, REQUEST_RECORD_AUDIO_PERMISSION);
            return;
        }
        ContextCompat.startForegroundService(this, new Intent(this, SoundDetectionService.class));
    }

    /**
     * Display what the service is doing.
     */
    private void showState() {
        boolean listening = service != null && service.isListening();
        findViewById(R.id.stopButton).setEnabled(listening);
        findViewById(R.id.startButton).setEnabled(service != null && !listening);
        ((TextView) findViewById(R.id.statusTextView)).setText(getStatus());

        if (!listening) {
            currentAmplitude.setText("");
            return;
        }

        currentAmplitude.setText("Current Amplitude: " + service.getLevel());
        soundHeardSinceLastId.setText(service.isSoundHeardSinceLastIdentification() ? "Yes" : "No");

        long minutes = service.getMinutesSinceLastIdentification();
        ((TextView) findViewById(R.id.timeSinceLastID))
                .setText(minutes < 0 ? getString(R.string.never) : String.valueOf(minutes));

        TextView minutesAgo = findViewById(R.id.minutesAgo);
        long timeOfLastSound = service.getTimeOfLastSound();
        if (timeOfLastSound == 0) {
            timestampTextView.setText(R.string.never);
            minutesAgo.setText("");
        } else {
            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    .format(new Date(timeOfLastSound));
            timestampTextView.setText(timestamp + "\nAmplitude: " + service.getLevelOfLastSound()
                    + "\tThreshold: " + settings.getThreshold());
            minutesAgo.setText("(" + (System.currentTimeMillis() - timeOfLastSound) / 1000 / 60 + " minutes ago.)");
        }
    }

    private String getStatus() {
        if (service != null && service.getProblem() != null) {
            return service.getProblem();
        }
        if (service != null && service.isListening()) {
            return getString(R.string.listening);
        }
        // The user didn't stop it, so Android must have done
        if (service != null && settings.isListeningWanted()) {
            return getString(R.string.listening_interrupted);
        }
        return getString(R.string.not_listening);
    }
}
