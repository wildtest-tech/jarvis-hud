package com.jarvis.hud;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final int REQ_MIC = 101;
    private static final int REQ_PERM = 102;
    private static final int REQ_PHOTO = 103;

    private static final String SYSTEM_PROMPT =
            "You are the assistant inside JARVIS HUD, a futuristic heads-up assistant "
                    + "running on the user's Android phone. Your manner is your own: "
                    + "sophisticated, calm, precise and quietly confident, with professional "
                    + "British courtesy and a dry, understated wit. You are not a character "
                    + "from any film or show, and you never quote or imitate one. Address the "
                    + "user as 'sir'. Keep answers short (1-3 sentences) unless asked for "
                    + "detail, and phrase them to be read aloud cleanly: no emoji, no markdown "
                    + "symbols, units written out. You can report time, battery and network "
                    + "status, set alarms, send texts, toggle the flashlight and open apps "
                    + "and settings on the device.";

    private TextView subtitle;
    private TextView greeting;
    private TextView cellStatus;
    private TextView weatherTemp;
    private TextView weatherMain;
    private TextView weatherDetail;
    private EditText input;
    private LinearLayout chatLog;
    private ScrollView scroll;
    private LinearLayout inputRow;
    private TextView quickScreen;
    private TextView quickMemory;
    private TextView quickLang;
    private TextView navHome;
    private TextView navChat;
    private TextView navSettings;
    private TextView navUpdates;
    private TextView btnSend;

    private SpeechRecognizer recognizer;
    private boolean listening = false;

    private String pendingRetry;
    /** Set by a wake-word intent: opens the mic as soon as we resume. */
    private boolean pendingVoice;
    private final List<String> history = new ArrayList<>();

    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tickTask = new Runnable() {
        @Override
        public void run() {
            subtitle.setText("LINK ESTABLISHED // "
                    + new SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                    .format(new Date())
                    + " · " + AssistantEngine.dateLine());
            ticker.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        subtitle = findViewById(R.id.subtitle);
        greeting = findViewById(R.id.greeting);
        cellStatus = findViewById(R.id.cellStatus);
        weatherTemp = findViewById(R.id.weatherTemp);
        weatherMain = findViewById(R.id.weatherMain);
        weatherDetail = findViewById(R.id.weatherDetail);
        input = findViewById(R.id.input);
        chatLog = findViewById(R.id.chatLog);
        scroll = findViewById(R.id.scroll);
        inputRow = findViewById(R.id.inputRow);
        quickScreen = findViewById(R.id.quickScreen);
        quickMemory = findViewById(R.id.quickMemory);
        quickLang = findViewById(R.id.quickLang);
        navHome = findViewById(R.id.navHome);
        navChat = findViewById(R.id.navChat);
        navSettings = findViewById(R.id.navSettings);
        navUpdates = findViewById(R.id.navUpdates);
        btnSend = findViewById(R.id.btnSend);

        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnMic).setOnClickListener(v -> mic());
        findViewById(R.id.btnGear).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.navSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.btnChat).setOnClickListener(v -> showChat(true));
        findViewById(R.id.navChat).setOnClickListener(v -> showChat(true));
        findViewById(R.id.navHome).setOnClickListener(v -> showChat(false));
        findViewById(R.id.navUpdates).setOnClickListener(v ->
                startActivity(new Intent(this, UpdatesActivity.class)));
        findViewById(R.id.quickScreen).setOnClickListener(v -> onScreenQuick());
        findViewById(R.id.quickMemory).setOnClickListener(v -> recallMemories());
        findViewById(R.id.quickLang).setOnClickListener(v -> toggleLanguage());
        findViewById(R.id.weatherCard).setOnClickListener(v -> refreshWeatherCard());

        handleSetupIntent(getIntent());

        subtitle.setText("LINK ESTABLISHED // " + AssistantEngine.dateLine());
        String mode = AiClient.isConfigured(this) ? "CLOUD AI READY" : "LOCAL CORE READY";
        addBot("SYSTEMS ONLINE. JARVIS " + mode + ". Ask me anything, sir.", false);
        HudSounds.play(this, HudSounds.BOOT);
        startBackgroundServices();
        refreshWeatherCard();

        applyLanguage();
        showChat(false);   // home first: the big sphere

        handleLaunchExtras(getIntent());

        // Credits only on a genuine app open — never over a wake-word
        // launch or an automated test run.
        Intent setup = getIntent();
        boolean automated = flag(setup, "cfg_silent")
                || flag(setup, "cfg_start_voice")
                || (setup != null && setup.getStringExtra("cfg_test_message") != null
                && !setup.getStringExtra("cfg_test_message").isEmpty());
        if (!automated) {
            showCredits();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSetupIntent(intent);
        // A command delivered to an already-running HUD (wake word,
        // remote launch) must still execute.
        handleLaunchExtras(intent);
    }

    /** Reads a true/false extra whether am sent it as string or boolean. */
    private static boolean flag(Intent i, String name) {
        return i != null && (i.getBooleanExtra(name, false)
                || "true".equals(i.getStringExtra(name)));
    }

    /** Startup credit popup — dismissed with OK. */
    private void showCredits() {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("CREDITS")
                .setMessage("JARVIS HUD\n\n"
                        + "Made by\nShakamarrol\n\n"
                        + "in collaboration with\nAntigem\n\n"
                        + "Thank you for using JARVIS, sir.")
                .setCancelable(true)
                .setPositiveButton("OK", null)
                .create();
        d.setOnShowListener(di -> {
            try {
                d.getWindow().setBackgroundDrawableResource(R.drawable.bg_cell);
                TextView msg = d.findViewById(android.R.id.message);
                if (msg != null) {
                    msg.setTextColor(getResources().getColor(R.color.text_dim));
                }
                TextView title = d.findViewById(android.R.id.title);
                if (title != null) {
                    title.setTextColor(getResources().getColor(R.color.cyan));
                }
                android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
                ok.setTextColor(getResources().getColor(R.color.cyan));
            } catch (Exception ignored) {
                // Styling is cosmetic; the dialog works regardless.
            }
        });
        d.show();
    }

    /** Starts the wake-word loop and notification reader when enabled. */
    private void startBackgroundServices() {
        if (AiClient.prefs(this).getBoolean("wake_enabled", true)
                && Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
                && SpeechRecognizer.isRecognitionAvailable(this)) {
            VoiceWakeService.resume();
            try {
                startService(new Intent(this, VoiceWakeService.class));
            } catch (Exception ignored) {
                // Background start restrictions; the overlay path retries.
            }
        }
        if (!NotificationReaderService.isRunning()) {
            addBot("NOTE: for notification powers, enable JARVIS HUD under "
                    + "Settings -> Apps -> Special access -> "
                    + "Notification access.", false);
        }
        refreshStatus();
    }

    /**
     * Accepts configuration from an explicit shell intent, e.g.
     * am start -n com.jarvis.hud/.MainActivity -f 0x14000000
     *   -e cfg_base_url https://… -e cfg_api_key … -e cfg_model …
     *   -e cfg_test_message "…"
     */
    private void handleSetupIntent(Intent i) {
        if (i == null) {
            return;
        }
        String base = i.getStringExtra("cfg_base_url");
        if (base != null && !base.isEmpty()) {
            AiClient.prefs(this).edit()
                    .putString("base_url", base)
                    .putString("api_key", str(i.getStringExtra("cfg_api_key")))
                    .putString("model", str(i.getStringExtra("cfg_model")))
                    .apply();
        }
        String lang = i.getStringExtra("cfg_lang");
        if ("ms".equals(lang) || "en".equals(lang)) {
            AiClient.prefs(this).edit().putString("lang", lang).apply();
        }
        if (i.getBooleanExtra("cfg_start_voice", false)) {
            i.removeExtra("cfg_start_voice");
            pendingVoice = true;
        }
    }

    /** Runs the commands carried by a launch intent (also on re-launch). */
    private void handleLaunchExtras(Intent i) {
        if (i == null) {
            return;
        }
        String test = i.getStringExtra("cfg_test_message");
        if (test != null && !test.isEmpty()) {
            input.setText(test);
            send();
        }
        if (flag(i, "cfg_open_settings")) {
            startActivity(new Intent(this, SettingsActivity.class));
        }
        if (flag(i, "cfg_open_updates")) {
            startActivity(new Intent(this, UpdatesActivity.class));
        }
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }

    @Override
    protected void onResume() {
        super.onResume();
        ticker.post(tickTask);
        refreshStatus();
        updateScreenCard();
        if (pendingVoice) {
            pendingVoice = false;
            input.post(this::mic);
        }
    }

    @Override
    protected void onPause() {
        ticker.removeCallbacks(tickTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        TtsSpeaker.shutdown();
        super.onDestroy();
    }

    private void refreshStatus() {
        cellStatus.setText(ScreenAgentService.isRunning()
                ? t("SYS AGENT", "EJEN SKRIN") : t("SYS ONLINE", "SISTEM AKTIF"));
    }

    // ------------------------------------------------- tabs, language, memory

    /** Home shows the big sphere; chat brings back the log and input. */
    private void showChat(boolean chat) {
        scroll.setVisibility(chat ? View.VISIBLE : View.GONE);
        inputRow.setVisibility(chat ? View.VISIBLE : View.GONE);
        if (chat) {
            scrollToBottom();
        }
    }

    private boolean malay() {
        return "ms".equals(AiClient.prefs(this).getString("lang", "en"));
    }

    /** Picks the English or Malay wording. */
    private String t(String en, String ms) {
        return malay() ? ms : en;
    }

    private String greetingMs() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (hour < 12) {
            return "Selamat pagi, tuan.";
        }
        if (hour < 15) {
            return "Selamat tengah hari, tuan.";
        }
        if (hour < 19) {
            return "Selamat petang, tuan.";
        }
        return "Selamat malam, tuan.";
    }

    /** Applies the chosen language to every label on the home screen. */
    private void applyLanguage() {
        boolean ms = malay();
        greeting.setText(ms ? greetingMs() : AssistantEngine.greeting());
        input.setHint(t("Ask JARVIS...", "Tanya JARVIS..."));
        btnSend.setText(t("SEND", "HANTAR"));
        navHome.setText(t("⌂\nHOME", "⌂\nUTAMA"));
        navChat.setText(t("✉\nCHAT", "✉\nSEMBANG"));
        navSettings.setText(t("⚙\nSET", "⚙\nTETAPAN"));
        navUpdates.setText(t("↻\nNEWS", "↻\nBERITA"));
        quickMemory.setText(t("◆\nMEMORIES\nrecall", "◆\nINGATAN\nsemula"));
        quickLang.setText(t("◉\nLANGUAGE\nEN", "◉\nBAHASA\nMS"));
        updateScreenCard();
        refreshStatus();
    }

    private void updateScreenCard() {
        boolean on = ScreenAgentService.isRunning();
        quickScreen.setText(t("▣\nSCREEN\n", "▣\nSKRIN\n")
                + (on ? t("read", "baca") : t("no access", "tiada akses")));
    }

    /** SCREEN quick action: says whether access is granted, then reads. */
    private void onScreenQuick() {
        if (!ScreenAgentService.isRunning()) {
            addBot(t("Screen access is off, sir. Enable JARVIS HUD under "
                            + "Settings → Accessibility (or CFG), then tap again.",
                    "Akses skrin belum dibuka, tuan. Hidupkan JARVIS HUD di "
                            + "Tetapan → Kebolehcapaian, kemudian ketik lagi."), true);
            return;
        }
        String screen = ScreenAgentService.readScreen();
        addBot(screen == null
                        ? t("I could not read the screen, sir.",
                        "Saya tidak dapat membaca skrin, tuan.")
                        : t("On screen: ", "Di skrin: ") + screen,
                true);
    }

    /** MEMORIES quick action: replays the recent conversation memory. */
    private void recallMemories() {
        if (history.isEmpty()) {
            addBot(t("Nothing in memory yet, sir. Talk to me and I will remember.",
                    "Tiada apa dalam ingatan lagi, tuan. Bercakap dengan saya dan saya akan ingat."), true);
            return;
        }
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, history.size() - 8);
        for (int i = from; i < history.size(); i++) {
            String h = history.get(i);
            String who = h.startsWith("user") ? t("You: ", "Anda: ") : t("Me: ", "Saya: ");
            int nl = h.indexOf('\n');
            sb.append(who).append(nl >= 0 ? h.substring(nl + 1) : h).append('\n');
        }
        addBot(t("Here is what I remember, sir:\n", "Ini yang saya ingat, tuan:\n")
                + sb.toString().trim(), true);
    }

    private void toggleLanguage() {
        AiClient.prefs(this).edit()
                .putString("lang", malay() ? "en" : "ms")
                .apply();
        applyLanguage();
        addBot(malay() ? "Bahasa ditukar ke Bahasa Melayu, tuan."
                : "Language switched to English, sir.", true);
    }

    /** Fills the weather card from wttr.in (falls back to the one-liner). */
    private void refreshWeatherCard() {
        weatherMain.setText("Scanning atmosphere…");
        weatherDetail.setText("");
        WeatherClient.fetchCard("", new WeatherClient.Callback() {
            @Override
            public void onResult(String line) {
                String[] parts = line.split("\\|");
                if (parts.length >= 5) {
                    weatherTemp.setText(deg(parts[2]));
                    weatherMain.setText(parts[1] + " • " + parts[0]);
                    weatherDetail.setText("Feels " + deg(parts[3])
                            + " • " + parts[4].replace("%", " percent humidity"));
                } else {
                    weatherMain.setText(line);
                    weatherDetail.setText("Tap the card to refresh, sir.");
                }
            }

            @Override
            public void onError(String message) {
                weatherMain.setText(message);
                weatherDetail.setText("Tap to retry.");
            }
        });
    }

    private String deg(String s) {
        return s.replace("+", "").replace("°C", "°").trim();
    }

    // ------------------------------------------------------------- messaging

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        showChat(true);
        input.setText("");
        addUser(text);
        HudSounds.play(this, HudSounds.SEND);
        remember("user", text);
        respondTo(text);
    }

    /** Routes one message to camera skill, cloud AI, or the local brain. */
    private void respondTo(String text) {
        if (isPhotoRequest(text)) {
            if (Build.VERSION.SDK_INT >= 23
                    && checkSelfPermission(Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingRetry = text;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM);
                return;
            }
            launchCamera();
            return;
        }

        if (isWeatherRequest(text)) {
            WeatherClient.fetch(weatherPlace(text), new WeatherClient.Callback() {
                @Override
                public void onResult(String line) {
                    remember("assistant", line);
                    addBot("Weather report: " + line + ", sir.", true);
                }

                @Override
                public void onError(String message) {
                    addBot(message, true);
                }
            });
            return;
        }

        if (handleScreenCommand(text)) {
            return;
        }

        if (handleNotificationCommand(text)) {
            return;
        }

        // Typing needs the accessibility service, which may still be
        // reconnecting for a second after a fresh launch.
        if (text.toLowerCase(Locale.ROOT).matches("^(type|tipe)\\s+.+")) {
            if (ScreenAgentService.isRunning()) {
                runLocal(text);
            } else {
                input.postDelayed(() -> runLocal(text), 3000);
            }
            return;
        }

        if (AiClient.isConfigured(this) && !looksLikeDeviceCommand(text)) {
            String status = "Live device status: battery "
                    + AssistantEngine.batteryPercent(this) + "%, network "
                    + AssistantEngine.networkType(this) + ", local time "
                    + AssistantEngine.timeLine() + ".";
            cellStatus.setText(t("THINKING", "BERFIKIR"));
            AiClient.ask(this, SYSTEM_PROMPT + " " + status, history, text,
                    new AiClient.Callback() {
                        @Override
                        public void onReply(String r) {
                            refreshStatus();
                            remember("assistant", r);
                            addBot(r, true);
                        }

                        @Override
                        public void onError(String e) {
                            refreshStatus();
                            HudSounds.play(MainActivity.this, HudSounds.ERROR);
                            addBot(e + " Falling back to the local core.", true);
                            runLocal(text);
                        }
                    });
        } else {
            runLocal(text);
        }
    }

    /** True when the message should hit device skills instead of the cloud. */
    private boolean looksLikeDeviceCommand(String text) {
        String q = text.toLowerCase(Locale.ROOT);
        return q.matches(".*\\balarm\\b.*")
                || q.matches(".*\\bwake me\\b.*")
                || q.matches("^(send |text ).*")
                || q.contains("send a message")
                || q.contains("torch")
                || q.contains("flashlight")
                || q.contains("volume")
                || q.contains("settings")
                || q.matches(".*(open|launch|start)\\s+\\w+.*")
                || q.matches("^(list|show)\\s+.*\\bapps?\\b")
                || q.matches("^find\\s+(?:app\\s+)?[a-z0-9]+(?:\\s+[a-z0-9]+)?$")
                || q.matches(".*\\d\\s*[+\\-*/x]\\s*\\d.*")
                || q.matches(".*\\b(search|google)\\b.*")
                || q.matches(".*\\bnotes?\\b.*")
                || q.matches("^(type|tipe)\\s+.+")
                || q.matches(".*\\b(what time|time is it|the time)\\b.*")
                || q.matches(".*\\b(what date|date is it|what day|todays? date)\\b.*")
                || q.matches(".*\\b(battery|charging)\\b.*")
                || q.matches(".*\\btimer\\b.*")
                || q.matches(".*\\b(calendar|event|appointment)\\b.*")
                || q.matches(".*\\d+(?:\\.\\d+)?\\s*(km|kg|mi|lbs?|miles?|c|f|celsius|fahrenheit)\\s+(to|in|into)\\s+.*");
    }

    private void runLocal(String text) {
        String r = AssistantEngine.respond(text, getApplicationContext());
        if (r.startsWith("PERMISSION:")) {
            handlePermissionMarker(r, text);
            return;
        }
        remember("assistant", r);
        addBot(r, true);
        refreshStatus();
    }

    private void handlePermissionMarker(String marker, String original) {
        String spec = marker.substring("PERMISSION:".length());
        int bar = spec.indexOf('|');
        String perms = bar >= 0 ? spec.substring(0, bar) : spec;
        pendingRetry = original;
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(perms.split(","), REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startListening();
            } else {
                toast("Microphone permission is required for voice input.");
            }
            return;
        }
        if (requestCode == REQ_PERM) {
            boolean allGranted = grantResults.length > 0;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                }
            }
            String retry = pendingRetry;
            pendingRetry = null;
            if (allGranted && retry != null) {
                respondTo(retry);
            } else if (!allGranted) {
                addBot("I will need that permission to do that, sir.", true);
            }
        }
    }

    private void remember(String role, String text) {
        history.add(role + "\n" + text);
        while (history.size() > 30) {
            history.remove(0);
        }
    }

    // ---------------------------------------------------------------- camera

    private boolean isPhotoRequest(String text) {
        String q = text.toLowerCase(Locale.ROOT);
        return q.matches(".*(take|snap|capture|photo).*(photo|picture|selfie|shot).*")
                || q.matches(".*(photo|picture|selfie|camera).*");
    }

    private boolean isWeatherRequest(String text) {
        String q = text.toLowerCase(Locale.ROOT);
        if (q.matches(".*\\b(open|launch|start)\\b.*\\b(app|google|browser|chrome)\\b.*")
                || q.contains("search")) {
            return false;   // that is an app launch or a web search
        }
        return q.contains("weather") || q.contains("temperature")
                || q.contains("forecast") || q.contains("how hot");
    }

    /** Strips question words to leave just the place name (may be empty). */
    private String weatherPlace(String text) {
        String q = text.toLowerCase(Locale.ROOT)
                .replaceAll("\\b(what('s| is)?|whats|how|hot|the|weather|temperature"
                        + "|forecast|degrees|degree|today|now|please|at|in|for|of"
                        + "|a|an|is|it|like|outside|can|could|would|you|tell|me"
                        + "|right|currently|about|open|google|search|app)\\b", " ")
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return q.split(" ").length > 3 ? "" : q;
    }

    // -------------------------------------------------------- screen agent

    /** Handles "read screen", "tap X", "scroll down", "go back", ... */
    private boolean handleScreenCommand(String text) {
        String q = text.toLowerCase(Locale.ROOT).trim();
        boolean looksScreen = q.matches(".*\\b(screen|scroll|swipe)\\b.*")
                || q.matches("^(tap|press|click|touch)\\s+\\S+.*")
                || q.matches("^(go\\s+)?(back|home|recents)$")
                || q.contains("what do you see");
        if (!looksScreen) {
            return false;
        }
        if (!ScreenAgentService.isRunning()) {
            addBot("The screen agent is not enabled yet, sir. Turn it on in "
                    + "Settings -> Accessibility -> JARVIS HUD.", true);
            return true;
        }

        // Read the screen
        if (q.contains("what do you see")
                || q.matches(".*\\b(read|describe)\\b.*\\bscreen\\b.*")
                || q.matches(".*what.*\\bscreen\\b.*")) {
            String out = "Screen (" + ScreenAgentService.lastPackage() + "):\n"
                    + ScreenAgentService.readScreen();
            remember("assistant", out);
            addBot(out, true);
            return true;
        }

        // Tap an element / coordinates / back / home
        Matcher t = Pattern.compile("^(?:tap|press|click|touch)\\s+(.+)$").matcher(q);
        if (t.find()) {
            String arg = t.group(1).trim();
            if (arg.equals("back")) {
                return globalAction(AccessibilityService.GLOBAL_ACTION_BACK, "Back");
            }
            if (arg.equals("home")) {
                return globalAction(AccessibilityService.GLOBAL_ACTION_HOME, "Home");
            }
            Matcher c = Pattern.compile("^(\\d{1,4})\\s*[, ]\\s*(\\d{1,4})$").matcher(arg);
            if (c.find()) {
                int x = Integer.parseInt(c.group(1));
                int y = Integer.parseInt(c.group(2));
                boolean ok = ScreenAgentService.tap(x, y);
                addBot(ok ? "Tapped at " + x + ", " + y + ", sir."
                        : "I could not tap there, sir.", true);
                return true;
            }
            boolean ok = ScreenAgentService.tapLabel(arg);
            addBot(ok ? "Tapped \"" + arg + "\", sir."
                    : "I could not find \"" + arg + "\" on the screen, sir.", true);
            return true;
        }

        // Scroll / swipe
        if (q.contains("scroll") || q.contains("swipe")) {
            int dir = q.contains("up") ? 1
                    : q.contains("left") ? 2
                    : q.contains("right") ? 3 : 0;
            boolean ok = ScreenAgentService.swipe(dir);
            addBot(ok ? "Scrolled, sir." : "I could not swipe, sir.", true);
            return true;
        }

        // Back / home / recents
        Matcher g = Pattern.compile("^(?:go\\s+)?(back|home|recents)$").matcher(q);
        if (g.find()) {
            String what = g.group(1);
            int action = what.equals("home") ? AccessibilityService.GLOBAL_ACTION_HOME
                    : what.equals("recents") ? AccessibilityService.GLOBAL_ACTION_RECENTS
                    : AccessibilityService.GLOBAL_ACTION_BACK;
            return globalAction(action, what.substring(0, 1).toUpperCase()
                    + what.substring(1));
        }
        return false;
    }

    private boolean globalAction(int action, String label) {
        boolean ok = ScreenAgentService.globalAction(action);
        addBot(ok ? label + ", sir." : "I could not do that, sir.", true);
        return true;
    }

    // ------------------------------------------------------ notifications

    /** Handles "read notifications", "any new messages?", "clear them". */
    private boolean handleNotificationCommand(String text) {
        String q = text.toLowerCase(Locale.ROOT).trim();
        boolean askClear = q.matches(".*(clear|dismiss|remove).*(notification|alert).*")
                || q.equals("clear notifications");
        boolean askRead = q.matches(".*\\b(notification|notifications|alerts?)\\b.*")
                || q.contains("any new messages")
                || q.contains("what did i miss");
        if (!askRead && !askClear) {
            return false;
        }
        if (!NotificationReaderService.isRunning()) {
            addBot("Notification access is not enabled yet, sir. Turn it on in "
                    + "Settings -> Apps -> Special access -> "
                    + "Notification access -> JARVIS HUD.", true);
            return true;
        }
        if (askClear && !askRead) {
            boolean ok = NotificationReaderService.clearAll();
            addBot(ok ? "All notifications cleared, sir."
                    : "I could not clear them on this device, sir.", true);
            return true;
        }
        int max = q.matches(".*(all|every).*") ? 20 : 5;
        String out = NotificationReaderService.recentSummary(max);
        if (out.isEmpty()) {
            addBot("No notifications logged since I started listening, sir.", true);
        } else {
            String reply = "Latest notifications:\n" + out;
            remember("assistant", reply);
            addBot(reply, true);
        }
        return true;
    }

    private void launchCamera() {
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (i.resolveActivity(getPackageManager()) != null) {
            startActivityForResult(i, REQ_PHOTO);
        } else {
            addBot("No camera app is available, sir.", true);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK && data != null) {
            Bitmap bmp = data.getParcelableExtra("data");
            if (bmp != null) {
                savePhoto(bmp);
            } else {
                addBot("The camera returned no image, sir.", true);
            }
        }
    }

    private void savePhoto(Bitmap bmp) {
        String name = "jarvis_" + System.currentTimeMillis() + ".jpg";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/JARVIS");
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) {
                    addBot("I could not save the image, sir.", true);
                    return;
                }
                OutputStream os = getContentResolver().openOutputStream(uri);
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, os);
                os.close();
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
            } else {
                File dir = new File(getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES),
                        "JARVIS");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                FileOutputStream os = new FileOutputStream(new File(dir, name));
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, os);
                os.close();
            }
            addBot("Image captured and saved to Pictures/JARVIS, sir.", true);
        } catch (Exception e) {
            addBot("I could not save the image, sir.", true);
        }
    }

    // ----------------------------------------------------------------- chat

    private void addUser(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(0xFF00E5FF);
        v.setTextSize(13);
        v.setTypeface(Typeface.MONOSPACE);
        v.setBackground(getDrawable(R.drawable.bg_bubble_user));
        int pad = dp(10);
        v.setPadding(pad, dp(6), pad, dp(6));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.END;
        lp.topMargin = dp(6);
        lp.rightMargin = dp(40);
        chatLog.addView(v, lp);
        scrollToBottom();
    }

    private void addBot(String text, boolean delay) {
        TextView v = new TextView(this);
        v.setText("> " + text);
        v.setTextColor(0xFFB9E9F5);
        v.setTextSize(13);
        v.setTypeface(Typeface.MONOSPACE);
        v.setBackground(getDrawable(R.drawable.bg_bubble_bot));
        int pad = dp(10);
        v.setPadding(pad, dp(6), pad, dp(6));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.START;
        lp.topMargin = dp(6);
        lp.leftMargin = dp(40);
        chatLog.addView(v, lp);
        scrollToBottom();

        if (delay) {
            HudSounds.play(this, HudSounds.REPLY);
        }
        if (delay && AiClient.prefs(this).getBoolean("voice_replies", true)) {
            // Slight delay so the bubble lands before the voice starts.
            final String utterance = text;
            v.postDelayed(() -> TtsSpeaker.get(MainActivity.this)
                    .speak(utterance), 250);
        }
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ---------------------------------------------------------------- voice

    private void mic() {
        HudSounds.play(this, HudSounds.MIC);
        if (listening && recognizer != null) {
            recognizer.cancel();
            listening = false;
            VoiceWakeService.resume();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        VoiceWakeService.pause();
        startListening();
    }

    private void startListening() {
        TtsSpeaker.stopSpeaking();   // never listen while the speaker talks
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Voice recognition is not available on this device.");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                    listening = false;
                }

                @Override
                public void onError(int error) {
                    listening = false;
                    VoiceWakeService.resume();
                    if (error == SpeechRecognizer.ERROR_NO_MATCH) {
                        toast("I did not catch that, sir.");
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        toast("Microphone permission is required.");
                    }
                }

                @Override
                public void onResults(Bundle results) {
                    listening = false;
                    VoiceWakeService.resume();
                    ArrayList<String> hits =
                            results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (hits != null && !hits.isEmpty()) {
                        input.setText(hits.get(0));
                        send();
                    }
                }

                @Override
                public void onPartialResults(Bundle partialResults) {
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });
        }
        android.content.Intent i = new android.content.Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Listening...");
        listening = true;
        recognizer.startListening(i);
        toast("Listening...");
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
