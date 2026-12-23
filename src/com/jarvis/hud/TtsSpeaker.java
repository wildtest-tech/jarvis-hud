package com.jarvis.hud;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Text-to-speech for JARVIS replies. Init is asynchronous, so anything
 * spoken before the engine is ready is queued and flushed on ready.
 * If the system never delivers its init callback (seen on some Vivo
 * devices when the engine is cold), the engine is recreated once with
 * the explicitly configured engine package.
 */
public final class TtsSpeaker {

    private static final String UTTERANCE = "jarvis_reply";
    private static final long INIT_RETRY_MS = 10000;

    private static TtsSpeaker instance;

    private final Context appContext;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextToSpeech tts;
    private boolean ready;
    private boolean destroyed;
    private String pending = "";
    private int seq;
    private int gen;

    private TtsSpeaker(Context context) {
        this.appContext = context.getApplicationContext();
        startEngine(null);
    }

    /** Lazily creates the shared speaker (safe to call repeatedly). */
    public static TtsSpeaker get(Context context) {
        if (instance == null || instance.destroyed) {
            instance = new TtsSpeaker(context);
        }
        return instance;
    }

    /** Destroys the engine; a later get() creates a fresh one. */
    public static void shutdown() {
        TtsSpeaker s = instance;
        instance = null;
        if (s != null) {
            s.destroyed = true;
            s.gen++;
            if (s.tts != null) {
                try {
                    s.tts.stop();
                    s.tts.shutdown();
                } catch (Exception ignored) {
                    // Already gone.
                }
                s.tts = null;
            }
        }
    }

    /**
     * Creates the engine. When {@code engine} is null the system default
     * is used; otherwise that engine package is requested explicitly.
     */
    private void startEngine(String engine) {
        final int myGen = ++gen;
        ready = false;
        try {
            if (engine == null) {
                tts = new TextToSpeech(appContext, status -> onInit(myGen, status));
            } else {
                tts = new TextToSpeech(appContext, status -> onInit(myGen, status), engine);
            }
        } catch (Exception e) {
            return;
        }
        if (engine != null) {
            return;   // One retry is enough; never loop.
        }
        handler.postDelayed(() -> {
            if (myGen != gen || ready || destroyed) {
                return;
            }
            try {
                if (tts != null) {
                    tts.shutdown();
                }
            } catch (Exception ignored) {
                // Already gone.
            }
            tts = null;
            startEngine(configuredEngine());
        }, INIT_RETRY_MS);
    }

    private String configuredEngine() {
        try {
            String e = Settings.Secure.getString(
                    appContext.getContentResolver(), "tts_default_synth");
            if (e != null && !e.isEmpty()) {
                return e;
            }
        } catch (Exception ignored) {
            // Not readable; fall through.
        }
        return "com.google.android.tts";
    }

    private void onInit(int myGen, int status) {
        if (myGen != gen || destroyed || tts == null) {
            return;   // Stale callback from a replaced engine.
        }
        if (status != TextToSpeech.SUCCESS) {
            return;
        }
        // JARVIS speaks with a British accent; fall back gracefully
        // when the engine has no en-GB voice data installed.
        int result = tts.setLanguage(Locale.UK);
        if (result == TextToSpeech.LANG_MISSING_DATA
                || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            result = tts.setLanguage(Locale.US);
        }
        if (result == TextToSpeech.LANG_MISSING_DATA
                || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            result = tts.setLanguage(Locale.getDefault());
        }
        if (result == TextToSpeech.LANG_MISSING_DATA
                || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            return;
        }
        applyPrefs();
        ready = true;
        if (!pending.isEmpty()) {
            speak(pending);
            pending = "";
        }
    }

    /** Re-applies the saved voice, pitch and speed (safe to call anytime). */
    public void applyPrefs() {
        if (tts == null || destroyed) {
            return;
        }
        try {
            // Deeper and unhurried: the calm, butler-like JARVIS tone.
            tts.setPitch(AiClient.prefs(appContext).getFloat("tts_pitch", 0.8f));
            tts.setSpeechRate(AiClient.prefs(appContext).getFloat("tts_rate", 0.95f));
        } catch (Exception ignored) {
            // Engine quirks; defaults are fine.
        }
        try {
            String name = AiClient.prefs(appContext).getString("tts_voice", "");
            if (!name.isEmpty()) {
                for (android.speech.tts.Voice v : tts.getVoices()) {
                    if (v.getName().equals(name)) {
                        tts.setVoice(v);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
            // Voice list unavailable; the language default stays.
        }
    }

    /**
     * Speaks one reply. Markdown-ish decoration is stripped so the
     * engine reads natural sentences instead of symbols.
     */
    public void speak(String text) {
        if (destroyed || tts == null || text == null || text.trim().isEmpty()) {
            return;
        }
        String clean = sanitize(text);
        if (clean.isEmpty()) {
            return;
        }
        if (!ready) {
            pending = clean;   // latest wins until the engine is up
            return;
        }
        try {
            tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null,
                    UTTERANCE + "_" + (++seq));
        } catch (Exception ignored) {
            // Never let speech crash the UI.
        }
    }

    /** Stops any reply currently being spoken. */
    public void stop() {
        if (tts != null && ready) {
            try {
                tts.stop();
            } catch (Exception ignored) {
                // Not speaking.
            }
        }
    }

    /** Stops speech without creating an engine if none exists yet. */
    public static void stopSpeaking() {
        if (instance != null) {
            instance.stop();
        }
    }

    private static String sanitize(String text) {
        String s = text
                .replaceAll("(?m)^>\\s*", " ")
                .replace('*', ' ')
                .replace('_', ' ')
                .replace('#', ' ')
                .replace('`', ' ')
                .replace("•", ", ")
                .replace("→", " to ")
                .replace("%", " percent")
                .replace("&", " and ")
                .replace("°C", " degrees Celsius")
                .replace("°F", " degrees Fahrenheit")
                .replaceAll("[\\uFE0F\\p{So}\\p{Sk}]", " ")
                .replace(" e.g. ", " for example ")
                .replace(" i.e. ", " that is ")
                .replace(" vs. ", " versus ")
                .replaceAll("\\bhttps?://\\S+", " link ")
                .replaceAll("\\s+", " ")
                .trim();
        // Long dumps (app lists, notification logs) are awful to hear.
        if (s.length() > 320) {
            s = s.substring(0, 317).trim() + ".";
        }
        return s;
    }
}
