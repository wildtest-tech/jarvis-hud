package com.jarvis.hud;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {

    private EditText editUrl;
    private EditText editKey;
    private EditText editModel;
    private Switch switchBubble;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        editUrl = findViewById(R.id.editUrl);
        editKey = findViewById(R.id.editKey);
        editModel = findViewById(R.id.editModel);
        switchBubble = findViewById(R.id.switchBubble);
        TextView save = findViewById(R.id.btnSave);

        editUrl.setText(AiClient.prefs(this).getString("base_url", "https://api.openai.com/v1"));
        editKey.setText(AiClient.prefs(this).getString("api_key", ""));
        editModel.setText(AiClient.prefs(this).getString("model", "gpt-4o-mini"));
        switchBubble.setChecked(OverlayServiceRunning());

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
    }

    private boolean OverlayServiceRunning() {
        // Cheap heuristic: persisted flag set whenever the service is started.
        return AiClient.prefs(this).getBoolean("bubble_on", false);
    }

    private void save() {
        AiClient.prefs(this).edit()
                .putString("base_url", editUrl.getText().toString().trim())
                .putString("api_key", editKey.getText().toString().trim())
                .putString("model", editModel.getText().toString().trim())
                .putBoolean("bubble_on", switchBubble.isChecked())
                .apply();
        Toast.makeText(this, "Configuration saved, sir.", Toast.LENGTH_SHORT).show();
        finish();
    }
}
