package com.jarvis.hud;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Keyless current-conditions lookup via wttr.in (plain-text one-liner). */
public final class WeatherClient {

    public interface Callback {
        void onResult(String line);

        void onError(String message);
    }

    private WeatherClient() {
    }

    public static void fetch(String place, Callback cb) {
        final String p = place == null ? "" : place.trim();
        new Thread(() -> {
            try {
                String encoded = p.isEmpty() ? ""
                        : URLEncoder.encode(p, "UTF-8").replace("+", "%20");
                URL url = new URL("https://wttr.in/" + encoded + "?format=3");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "curl/8");

                InputStream is = conn.getInputStream();
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        sb.append(line.trim()).append(' ');
                    }
                }
                r.close();
                conn.disconnect();

                String out = sb.toString().trim();
                if (out.isEmpty() || out.startsWith("Unknown")
                        || out.startsWith("Sorry") || out.contains("3 requests")) {
                    onError(cb, "I could not read the weather for that place, sir.");
                    return;
                }
                onResult(cb, out);
            } catch (Exception e) {
                onError(cb, "The weather service is unreachable right now, sir.");
            }
        }, "jarvis-weather").start();
    }

    private static void onResult(Callback cb, String text) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onResult(text));
    }

    private static void onError(Callback cb, String msg) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onError(msg));
    }
}
