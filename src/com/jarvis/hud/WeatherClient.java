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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keyless current-conditions lookup. Tries wttr.in first, then falls
 * back to IP geolocation plus open-meteo so weather keeps working when
 * one service is down.
 */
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
            String out = tryWttr(p);
            if (out == null && !p.isEmpty()) {
                out = tryWttr("");   // wttr.in guesses location by IP
            }
            if (out == null) {
                String[] geo = ipLocation();   // {city, lat, lon}
                if (geo != null) {
                    String meteo = tryOpenMeteo(geo[1], geo[2]);
                    if (meteo != null) {
                        out = geo[0] + ": " + meteo;
                    }
                }
            }
            if (out == null) {
                onError(cb, "The weather service is unreachable right now, sir.");
                return;
            }
            onResult(cb, out);
        }, "jarvis-weather").start();
    }

    /** Card fields, pipe separated: place|condition|temp|feels|humidity. */
    public static void fetchCard(String place, Callback cb) {
        final String p = place == null ? "" : place.trim();
        new Thread(() -> {
            String out = tryWttrFormat(p);
            if (out == null && !p.isEmpty()) {
                out = tryWttrFormat("");
            }
            if (out != null) {
                onResult(cb, out);
            } else {
                // Last resort: the plain one-liner still fills the card.
                fetch(p, cb);
            }
        }, "jarvis-weather-card").start();
    }

    // ------------------------------------------------------------- providers

    private static String tryWttrFormat(String place) {
        try {
            String encoded = place.isEmpty() ? ""
                    : URLEncoder.encode(place, "UTF-8").replace("+", "%20");
            HttpURLConnection conn = open(
                    "https://wttr.in/" + encoded + "?format=%l|%C|%t|%f|%h");
            String body = read(conn);
            conn.disconnect();
            if (body == null) {
                return null;
            }
            String out = body.trim();
            if (out.isEmpty() || out.startsWith("<") || out.startsWith("Unknown")
                    || out.startsWith("Sorry") || out.contains("3 requests")) {
                return null;
            }
            String[] parts = out.split("\\|");
            if (parts.length < 5) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 5; i++) {
                if (i > 0) {
                    sb.append('|');
                }
                sb.append(clean(parts[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String tryWttr(String place) {
        try {
            String encoded = place.isEmpty() ? ""
                    : URLEncoder.encode(place, "UTF-8").replace("+", "%20");
            HttpURLConnection conn = open("https://wttr.in/" + encoded + "?format=3");
            String body = read(conn);
            conn.disconnect();
            if (body == null) {
                return null;
            }
            String out = body.trim();
            if (out.isEmpty() || out.startsWith("<") || out.startsWith("Unknown")
                    || out.startsWith("Sorry") || out.contains("3 requests")) {
                return null;
            }
            return clean(out);
        } catch (Exception e) {
            return null;
        }
    }

    /** Returns {city, latitude, longitude} or null. */
    private static String[] ipLocation() {
        try {
            HttpURLConnection conn = open("https://ipapi.co/json/");
            String body = read(conn);
            conn.disconnect();
            if (body == null) {
                return null;
            }
            String city = group(body, "\"city\"\\s*:\\s*\"([^\"]+)\"");
            String lat = group(body, "\"latitude\"\\s*:\\s*(-?[0-9.]+)");
            String lon = group(body, "\"longitude\"\\s*:\\s*(-?[0-9.]+)");
            if (lat == null || lon == null) {
                return null;
            }
            return new String[]{city == null ? "your area" : city, lat, lon};
        } catch (Exception e) {
            return null;
        }
    }

    private static String tryOpenMeteo(String lat, String lon) {
        try {
            HttpURLConnection conn = open("https://api.open-meteo.com/v1/forecast"
                    + "?latitude=" + lat + "&longitude=" + lon + "&current_weather=true");
            String body = read(conn);
            conn.disconnect();
            if (body == null) {
                return null;
            }
            String temp = group(body, "\"temperature\"\\s*:\\s*(-?[0-9.]+)");
            String code = group(body, "\"weathercode\"\\s*:\\s*(\\d+)");
            if (temp == null) {
                return null;
            }
            int t = (int) Math.round(Double.parseDouble(temp));
            return describe(code == null ? -1 : Integer.parseInt(code))
                    + ", " + (t >= 0 ? "+" : "") + t + "°C";
        } catch (Exception e) {
            return null;
        }
    }

    /** WMO weather code to a short spoken description. */
    private static String describe(int code) {
        if (code == 0) {
            return "clear";
        }
        if (code >= 1 && code <= 3) {
            return "partly cloudy";
        }
        if (code == 45 || code == 48) {
            return "foggy";
        }
        if (code >= 51 && code <= 57) {
            return "drizzle";
        }
        if (code >= 61 && code <= 67) {
            return "rain";
        }
        if (code >= 71 && code <= 77) {
            return "snow";
        }
        if (code >= 80 && code <= 82) {
            return "showers";
        }
        if (code >= 95) {
            return "thunderstorm";
        }
        return "cloudy";
    }

    // --------------------------------------------------------------- helpers

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "curl/8");
        return conn;
    }

    private static String read(HttpURLConnection conn) throws Exception {
        InputStream is = conn.getInputStream();
        BufferedReader r = new BufferedReader(
                new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) {
            sb.append(line).append('\n');
        }
        r.close();
        return sb.toString();
    }

    private static String group(String body, String regex) {
        Matcher m = Pattern.compile(regex).matcher(body);
        return m.find() ? m.group(1) : null;
    }

    /** Keeps only characters that read well aloud (drops emoji etc.). */
    private static String clean(String s) {
        return s.replaceAll("[^\\p{L}\\p{N}\\s.,:;'\\-+/%°()]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static void onResult(Callback cb, String text) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onResult(text));
    }

    private static void onError(Callback cb, String msg) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onError(msg));
    }
}
