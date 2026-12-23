package com.jarvis.hud;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * In-app update feed: release notes fetched from the project's GitHub
 * releases, rendered as HUD cards. Falls back to a short static list
 * when offline.
 */
public class UpdatesActivity extends Activity {

    private LinearLayout list;
    private TextView hint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_updates);
        list = findViewById(R.id.updatesList);
        hint = findViewById(R.id.updatesHint);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        showStatic();          // instant content, replaced when the fetch lands
        fetchReleases();
    }

    private void fetchReleases() {
        new Thread(() -> {
            String body = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/wildtest-tech/jarvis-hud/releases")
                        .openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "jarvis-hud");
                InputStream is = conn.getInputStream();
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
                r.close();
                conn.disconnect();
                body = sb.toString();
            } catch (Exception ignored) {
                // Offline; the static list stays.
            }
            final String json = body;
            if (json == null) {
                return;
            }
            runOnUiThread(() -> render(json));
        }, "jarvis-updates").start();
    }

    private void render(String json) {
        try {
            JSONArray arr = new JSONArray(json);
            if (arr.length() == 0) {
                return;
            }
            list.removeAllViews();
            hint.setText("Latest from the channel");
            int shown = Math.min(arr.length(), 6);
            for (int i = 0; i < shown; i++) {
                JSONObject rel = arr.getJSONObject(i);
                String title = rel.optString("name", rel.optString("tag_name", "Release"));
                String date = rel.optString("published_at", "");
                if (date.length() > 10) {
                    date = date.substring(0, 10);
                }
                String notes = rel.optString("body", "");
                notes = notes.replaceAll("(?m)^#+\\s*", "")
                        .replaceAll("\\*\\*", "")
                        .replaceAll("\\r", "")
                        .trim();
                addCard(title + (date.isEmpty() ? "" : "  ·  " + date), notes);
            }
        } catch (Exception ignored) {
            // Malformed feed; keep what is on screen.
        }
    }

    private void showStatic() {
        hint.setText("Latest builds");
        addCard("JARVIS HUD v3.1", "New dashboard, particle sphere animation, "
                + "live weather card, quick actions and bottom navigation.");
        addCard("JARVIS HUD v3.0", "HUD sound effects, timer, calendar events "
                + "and unit conversions.");
        addCard("JARVIS HUD v2.11", "Weather reliability, notes and typing "
                + "skills, Google search, faster local answers.");
    }

    private void addCard(String title, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(getDrawable(R.drawable.bg_card));
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = pad;
        card.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xFF00E5FF);
        t.setTextSize(13);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        card.addView(t);

        if (!body.isEmpty()) {
            TextView b = new TextView(this);
            b.setText(body);
            b.setTextColor(0xFF9FD9E8);
            b.setTextSize(11);
            b.setPadding(0, pad / 2, 0, 0);
            b.setGravity(Gravity.START);
            card.addView(b);
        }
        list.addView(card);
    }
}
