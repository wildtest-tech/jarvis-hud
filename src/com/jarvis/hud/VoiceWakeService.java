package com.jarvis.hud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Always-on wake word: keeps the system speech recognizer running in a
 * restart loop and reacts when it hears "Jarvis" (plus common
 * misrecognitions). On a hit it opens the HUD and either runs the
 * spoken command or starts the microphone for follow-up speech.
 */
public class VoiceWakeService extends Service {

    private static final String CHANNEL_ID = "jarvis_wake";
    private static final Pattern WAKE =
            Pattern.compile("\\b(jarvis|jervis|javis|jarves|charvis)\\b");

    private static volatile VoiceWakeService instance;
    private static volatile boolean paused = false;

    private SpeechRecognizer recognizer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean listening;
    private boolean destroyed;

    private final Runnable restartLoop = new Runnable() {
        @Override
        public void run() {
            startListening();
        }
    };

    /** Pauses the loop while the app's own microphone is in use. */
    public static void pause() {
        paused = true;
        VoiceWakeService s = instance;
        if (s != null && s.recognizer != null) {
            try {
                s.recognizer.cancel();
            } catch (Exception ignored) {
                // Not listening right now.
            }
        }
    }

    /** Resumes the loop (no-op if the service is not running). */
    public static void resume() {
        paused = false;
        VoiceWakeService s = instance;
        if (s != null && !s.destroyed) {
            s.handler.removeCallbacks(s.restartLoop);
            s.handler.post(s.restartLoop);
        }
    }

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        startAsForeground();
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!paused) {
            handler.removeCallbacks(restartLoop);
            handler.post(restartLoop);
        }
        return START_STICKY;
    }

    private void startListening() {
        if (destroyed || paused || listening) {
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(listener);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        listening = true;
        try {
            recognizer.startListening(i);
        } catch (Exception e) {
            listening = false;
            schedule(1000);
        }
    }

    private void schedule(long delayMs) {
        handler.removeCallbacks(restartLoop);
        handler.postDelayed(restartLoop, delayMs);
    }

    private void checkResults(Bundle b) {
        ArrayList<String> hits = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (hits == null) {
            return;
        }
        for (String raw : hits) {
            if (raw == null) {
                continue;
            }
            if (WAKE.matcher(raw.toLowerCase(Locale.ROOT)).find()) {
                String command = raw
                        .replaceFirst("(?i).*(jarvis|jervis|javis|jarves|charvis)[,\\s]*",
                                "")
                        .trim();
                fireWake(command);
                return;
            }
        }
    }

    private void fireWake(String command) {
        handler.removeCallbacks(restartLoop);
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (command.isEmpty()) {
            i.putExtra("cfg_start_voice", true);
        } else {
            i.putExtra("cfg_test_message", command);
        }
        try {
            startActivity(i);
        } catch (Exception ignored) {
            // Screen may be locked; the loop continues either way.
        }
        schedule(900);
    }

    private final RecognitionListener listener = new RecognitionListener() {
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
        public void onPartialResults(Bundle partialResults) {
            checkResults(partialResults);
        }

        @Override
        public void onResults(Bundle results) {
            listening = false;
            checkResults(results);
            schedule(400);
        }

        @Override
        public void onError(int error) {
            listening = false;
            if (paused || destroyed) {
                return;
            }
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stopSelf();
                return;
            }
            long delay = (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) ? 700 : 300;
            schedule(delay);
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    };

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "JARVIS listening",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification n = b
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("JARVIS is listening for \"Hey JARVIS\"")
                .setOngoing(true)
                .build();
        startForeground(2, n);
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(restartLoop);
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
                // Already idle.
            }
            recognizer.destroy();
            recognizer = null;
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
