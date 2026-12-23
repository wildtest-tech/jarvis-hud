package com.jarvis.hud;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Thin client for any OpenAI-compatible chat-completions endpoint. */
public final class AiClient {

    public interface Callback {
        void onReply(String text);

        void onError(String message);
    }

    private AiClient() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("jarvis_cfg", Context.MODE_PRIVATE);
    }

    public static boolean isConfigured(Context ctx) {
        return !prefs(ctx).getString("api_key", "").trim().isEmpty();
    }

    public static void ask(Context ctx, String systemPrompt, List<String> history,
                           String userText, Callback cb) {
        SharedPreferences p = prefs(ctx);
        final String base = p.getString("base_url", "https://api.openai.com/v1").trim();
        final String key = p.getString("api_key", "").trim();
        final String model = p.getString("model", "gpt-4o-mini").trim();
        final List<String> hist = new ArrayList<>(history);

        new Thread(() -> {
            try {
                URL url = new URL(base + "/chat/completions");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(25000);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Authorization", "Bearer " + key);
                conn.setDoOutput(true);

                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray msgs = new JSONArray();

                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", systemPrompt);
                msgs.put(sys);

                for (String h : hist) {
                    int sep = h.indexOf('\n');
                    if (sep <= 0) {
                        continue;
                    }
                    JSONObject m = new JSONObject();
                    m.put("role", h.substring(0, sep));
                    m.put("content", h.substring(sep + 1));
                    msgs.put(m);
                }

                JSONObject um = new JSONObject();
                um.put("role", "user");
                um.put("content", userText);
                msgs.put(um);

                body.put("messages", msgs);
                body.put("temperature", 0.7);

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.close();

                int code = conn.getResponseCode();
                InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(is, StandardCharsets.UTF_8));
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line);
                    }
                    r.close();
                }
                conn.disconnect();

                if (code >= 400) {
                    onError(cb, "The AI service replied with error " + code + ".");
                    return;
                }

                JSONObject root = new JSONObject(sb.toString());
                String content = root.getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                        .trim();
                onReply(cb, content.isEmpty() ? "(empty reply)" : content);
            } catch (Exception e) {
                onError(cb, "I could not reach the AI service ("
                        + e.getClass().getSimpleName() + ").");
            }
        }, "jarvis-ai").start();
    }

    private static void onReply(Callback cb, String text) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onReply(text));
    }

    private static void onError(Callback cb, String msg) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onError(msg));
    }
}
