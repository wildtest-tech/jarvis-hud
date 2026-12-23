package com.jarvis.hud;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SettingsActivity extends Activity {

    private EditText editUrl;
    private EditText editKey;
    private EditText editModel;
    private Switch switchBubble;
    private Switch switchWake;
    private Switch switchVoice;
    private Switch switchSound;
    private Spinner spinnerVoice;
    private SeekBar seekPitch;
    private SeekBar seekRate;
    private TextView lblPitch;
    private TextView lblRate;

    private TextToSpeech voiceLister;
    private final List<String> voiceLabels = new ArrayList<>();
    private final List<String> voiceNames = new ArrayList<>();
    private ArrayAdapter<String> voiceAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        editUrl = findViewById(R.id.editUrl);
        editKey = findViewById(R.id.editKey);
        editModel = findViewById(R.id.editModel);
        switchBubble = findViewById(R.id.switchBubble);
        switchWake = findViewById(R.id.switchWake);
        switchVoice = findViewById(R.id.switchVoice);
        switchSound = findViewById(R.id.switchSound);
        spinnerVoice = findViewById(R.id.spinnerVoice);
        seekPitch = findViewById(R.id.seekPitch);
        seekRate = findViewById(R.id.seekRate);
        lblPitch = findViewById(R.id.lblPitch);
        lblRate = findViewById(R.id.lblRate);
        TextView save = findViewById(R.id.btnSave);

        editUrl.setText(AiClient.prefs(this).getString("base_url", "https://api.openai.com/v1"));
        editKey.setText(AiClient.prefs(this).getString("api_key", ""));
        editModel.setText(AiClient.prefs(this).getString("model", "gpt-4o-mini"));
        switchBubble.setChecked(OverlayServiceRunning());
        switchWake.setChecked(AiClient.prefs(this).getBoolean("wake_enabled", true));
        switchVoice.setChecked(AiClient.prefs(this).getBoolean("voice_replies", true));
        switchSound.setChecked(AiClient.prefs(this).getBoolean("hud_sounds", true));

        // Pitch 0.4..1.5 and speed 0.5..1.6, stored as floats.
        float pitch = AiClient.prefs(this).getFloat("tts_pitch", 0.8f);
        float rate = AiClient.prefs(this).getFloat("tts_rate", 0.95f);
        seekPitch.setProgress(Math.round((pitch - 0.4f) * 10));
        seekRate.setProgress(Math.round((rate - 0.5f) * 20));
        updateLabels();
        seekPitch.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                updateLabels();
            }
        });
        seekRate.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                updateLabels();
            }
        });

        // Populate the voice list once the engine answers (async).
        voiceAdapter = new ArrayAdapter<>(this, R.layout.spinner_item, voiceLabels);
        voiceAdapter.setDropDownViewResource(R.layout.spinner_dropdown);
        spinnerVoice.setAdapter(voiceAdapter);
        voiceLister = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                populateVoices();
            }
        });

        findViewById(R.id.btnTestVoice).setOnClickListener(v -> {
            persistVoiceSettings();
            TtsSpeaker speaker = TtsSpeaker.get(this);
            speaker.applyPrefs();
            speaker.speak("Good evening, sir. All systems are online.");
        });

        // One-tap persona presets: pitch/speed combinations to audition.
        findViewById(R.id.btnPresetCalm).setOnClickListener(
                v -> applyPreset(0.8f, 0.9f));
        findViewById(R.id.btnPresetCrisp).setOnClickListener(
                v -> applyPreset(1.0f, 1.05f));
        findViewById(R.id.btnPresetDeep).setOnClickListener(
                v -> applyPreset(0.6f, 0.85f));

        // Cycles the picker so each installed voice can be heard in turn.
        findViewById(R.id.btnNextVoice).setOnClickListener(v -> {
            int count = voiceNames.size();
            if (count == 0) {
                return;
            }
            int next = (spinnerVoice.getSelectedItemPosition() + 1) % count;
            spinnerVoice.setSelection(next);
            persistVoiceSettings();
            TtsSpeaker speaker = TtsSpeaker.get(this);
            speaker.applyPrefs();
            speaker.speak("Good evening, sir. All systems are online.");
        });

        findViewById(R.id.btnTtsSettings).setOnClickListener(v -> {
            try {
                startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Exception ignored) {
                    Toast.makeText(this, "No settings screen available, sir.",
                            Toast.LENGTH_SHORT).show();
                }
            }
        });

        save.setOnClickListener(v -> save());

        findViewById(R.id.btnFree).setOnClickListener(v -> {
            String url = "https://text.pollinations.ai/v1";
            editUrl.setText(url);
            editKey.setText("free");
            editModel.setText("openai");
            AiClient.prefs(this).edit()
                    .putString("base_url", url)
                    .putString("api_key", "free")
                    .putString("model", "openai")
                    .apply();
            Toast.makeText(this,
                    "Free cloud configured. Note: free tier allows about "
                            + "one reply every 45 seconds.",
                    Toast.LENGTH_LONG).show();
        });

        switchBubble.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) {
                if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                    btn.setChecked(false);
                    Toast.makeText(this,
                            "Allow \"Display over other apps\" for JARVIS, then toggle again.",
                            Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                    return;
                }
                startService(new Intent(this, OverlayService.class));
                AiClient.prefs(this).edit().putBoolean("bubble_on", true).apply();
                Toast.makeText(this, "Bubble active, sir.", Toast.LENGTH_SHORT).show();
            } else {
                stopService(new Intent(this, OverlayService.class));
                AiClient.prefs(this).edit().putBoolean("bubble_on", false).apply();
                Toast.makeText(this, "Bubble hidden, sir.", Toast.LENGTH_SHORT).show();
            }
        });
        switchWake.setOnCheckedChangeListener((btn, checked) -> {
            AiClient.prefs(this).edit().putBoolean("wake_enabled", checked).apply();
            if (checked) {
                if (Build.VERSION.SDK_INT >= 23
                        && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 77);
                    return;
                }
                VoiceWakeService.resume();
                startService(new Intent(this, VoiceWakeService.class));
                Toast.makeText(this, "Listening for \"Hey JARVIS\", sir.",
                        Toast.LENGTH_SHORT).show();
            } else {
                VoiceWakeService.pause();
                stopService(new Intent(this, VoiceWakeService.class));
                Toast.makeText(this, "Wake word off, sir.", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.btnNotifAccess).setOnClickListener(v -> {
            if (NotificationReaderService.isRunning()) {
                Toast.makeText(this, "Notification access already granted, sir.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                startActivity(new Intent(
                        "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });

        findViewById(R.id.btnA11yAccess).setOnClickListener(v -> {
            if (ScreenAgentService.isRunning()) {
                Toast.makeText(this, "Screen agent already active, sir.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (voiceLister != null) {
            voiceLister.shutdown();
            voiceLister = null;
        }
        super.onDestroy();
    }

    /** Fills the spinner with every English voice the engine offers. */
    private void populateVoices() {
        Set<Voice> voices;
        try {
            voices = voiceLister.getVoices();
        } catch (Exception e) {
            voices = null;
        }
        voiceLabels.clear();
        voiceNames.clear();
        voiceLabels.add("System default");
        voiceNames.add("");
        if (voices != null) {
            List<Voice> english = new ArrayList<>();
            for (Voice v : voices) {
                if (v.getLocale() != null
                        && "en".equals(v.getLocale().getLanguage())) {
                    english.add(v);
                }
            }
            english.sort((a, b) -> a.getName().compareTo(b.getName()));
            for (Voice v : english) {
                voiceNames.add(v.getName());
                voiceLabels.add(v.getName().replace("en-", "")
                        + "  [" + v.getLocale().toString().replace('_', '-') + "]");
            }
        }
        voiceAdapter.notifyDataSetChanged();

        String saved = AiClient.prefs(this).getString("tts_voice", "");
        int index = voiceNames.indexOf(saved);
        if (index >= 0) {
            spinnerVoice.setSelection(index);
        }
    }

    /** Moves the sliders to a preset and auditions it immediately. */
    private void applyPreset(float pitch, float rate) {
        seekPitch.setProgress(Math.round((pitch - 0.4f) * 10));
        seekRate.setProgress(Math.round((rate - 0.5f) * 20));
        updateLabels();
        persistVoiceSettings();
        TtsSpeaker speaker = TtsSpeaker.get(this);
        speaker.applyPrefs();
        speaker.speak("Good evening, sir. All systems are online.");
    }

    private void updateLabels() {
        lblPitch.setText(String.format(Locale.US, "Pitch: %.1f",
                0.4f + seekPitch.getProgress() / 10f));
        lblRate.setText(String.format(Locale.US, "Speed: %.2f",
                0.5f + seekRate.getProgress() / 20f));
    }

    private void persistVoiceSettings() {
        int voiceIndex = spinnerVoice.getSelectedItemPosition();
        String voice = voiceIndex >= 0 && voiceIndex < voiceNames.size()
                ? voiceNames.get(voiceIndex) : "";
        AiClient.prefs(this).edit()
                .putString("tts_voice", voice)
                .putFloat("tts_pitch", 0.4f + seekPitch.getProgress() / 10f)
                .putFloat("tts_rate", 0.5f + seekRate.getProgress() / 20f)
                .putBoolean("voice_replies", switchVoice.isChecked())
                .putBoolean("hud_sounds", switchSound.isChecked())
                .apply();
    }

    private boolean OverlayServiceRunning() {
        // Cheap heuristic: persisted flag set whenever the service is started.
        return AiClient.prefs(this).getBoolean("bubble_on", false);
    }

    private void save() {
        persistVoiceSettings();
        AiClient.prefs(this).edit()
                .putString("base_url", editUrl.getText().toString().trim())
                .putString("api_key", editKey.getText().toString().trim())
                .putString("model", editModel.getText().toString().trim())
                .putBoolean("bubble_on", switchBubble.isChecked())
                .putBoolean("wake_enabled", switchWake.isChecked())
                .apply();
        Toast.makeText(this, "Configuration saved, sir.", Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Adapter so each SeekBar only has to override what it needs. */
    private abstract static class SimpleSeekListener
            implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}
