package com.jarvis.hud;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.SmsManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local assistant brain. Device skills (alarms, SMS, torch, volume,
 * settings, app launching, arithmetic) run first, then personality
 * replies. Everything here is original, offline code.
 */
public final class AssistantEngine {

    private AssistantEngine() {
    }

    // ------------------------------------------------------------ status API

    public static String greeting() {
        int hour = Integer.parseInt(new SimpleDateFormat("HH", Locale.US).format(new Date()));
        if (hour < 5) {
            return "Burning the midnight oil, sir?";
        } else if (hour < 12) {
            return "Good morning, sir.";
        } else if (hour < 17) {
            return "Good afternoon, sir.";
        } else if (hour < 21) {
            return "Good evening, sir.";
        }
        return "Good night, sir.";
    }

    public static String dateLine() {
        return new SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(new Date());
    }

    public static String timeLine() {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
    }

    public static int batteryPercent(Context ctx) {
        Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) {
            return -1;
        }
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) {
            return -1;
        }
        return Math.round(level * 100f / scale);
    }

    public static boolean isCharging(Context ctx) {
        Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) {
            return false;
        }
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    @SuppressWarnings("deprecation")
    public static String networkType(Context ctx) {
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return "UNKNOWN";
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) {
                return "OFFLINE";
            }
            if (ni.getType() == ConnectivityManager.TYPE_WIFI) {
                return "WIFI";
            }
            String sub = ni.getSubtypeName();
            if (sub != null && !sub.isEmpty()) {
                return sub.toUpperCase(Locale.ROOT);
            }
            return "MOBILE";
        } catch (SecurityException e) {
            return "UNKNOWN";
        }
    }

    // ------------------------------------------------------------- entry point

    public static String respond(String raw, Context ctx) {
        String q = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return "Yes, sir?";
        }

        String skill = skills(q, raw, ctx);
        if (skill != null) {
            return skill;
        }
        String reply = personality(q, ctx);
        if (reply != null) {
            return reply;
        }
        return "I do not have a module for that yet, sir.";
    }

    /** Commands that act on the device. Returns null when none match. */
    private static String skills(String q, String raw, Context ctx) {
        // Alarms: "set alarm for 7:30 am"
        if (q.contains("alarm") || q.contains("wake me")) {
            Matcher am = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?").matcher(q);
            if (am.find()) {
                int hour = Integer.parseInt(am.group(1));
                int minute = am.group(2) != null ? Integer.parseInt(am.group(2)) : 0;
                String mer = am.group(3);
                if ("pm".equals(mer) && hour < 12) {
                    hour += 12;
                }
                if ("am".equals(mer) && hour == 12) {
                    hour = 0;
                }
                if (hour <= 23 && minute <= 59) {
                    Intent alarm = new Intent(AlarmClock.ACTION_SET_ALARM);
                    alarm.putExtra(AlarmClock.EXTRA_HOUR, hour);
                    alarm.putExtra(AlarmClock.EXTRA_MINUTES, minute);
                    alarm.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS alarm");
                    alarm.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    try {
                        ctx.startActivity(alarm);
                        return "Alarm set for " + String.format(Locale.US, "%02d:%02d",
                                hour, minute) + ", sir.";
                    } catch (Exception e) {
                        return "I could not reach a clock app to set the alarm, sir.";
                    }
                }
            }
            return "What time shall I set the alarm for, sir? "
                    + "Example: set alarm for 7:30 am";
        }

        // SMS: "send sms to John saying hello"
        if (q.startsWith("send sms") || q.startsWith("send text")
                || q.startsWith("text ") || q.contains("send a message")) {
            String readPerm = "android.permission.READ_CONTACTS";
            String smsPerm = "android.permission.SEND_SMS";
            if (ctx.checkPermission(smsPerm, android.os.Process.myPid(),
                    android.os.Process.myUid()) != PackageManager.PERMISSION_GRANTED
                    || ctx.checkPermission(readPerm, android.os.Process.myPid(),
                    android.os.Process.myUid()) != PackageManager.PERMISSION_GRANTED) {
                return "PERMISSION:" + smsPerm + "," + readPerm + "|" + raw;
            }
            Matcher sm = Pattern.compile(
                    "(?:to\\s+)?(.+?)\\s+(?:saying|message|that)\\s+(.+)",
                    Pattern.CASE_INSENSITIVE).matcher(raw == null ? "" : raw);
            if (!sm.find()) {
                return "Tell me who to text and what to say, sir. "
                        + "Example: send sms to John saying hello";
            }
            String who = sm.group(1).trim()
                    .replaceFirst("(?i)^(send (sms|text|a message) to|text)\\s+", "");
            String msg = sm.group(2).trim();
            String[] found = lookupNumber(ctx, who);
            if (found == null) {
                return "I could not find \"" + who + "\" in your contacts, sir.";
            }
            try {
                SmsManager.getDefault().sendTextMessage(found[0], null, msg, null, null);
                return "Message sent to " + found[1] + ", sir.";
            } catch (Exception e) {
                return "The message could not be sent, sir.";
            }
        }

        // Flashlight: "torch on" / "flashlight off"
        if (q.contains("torch") || q.contains("flashlight")) {
            boolean on = !q.contains("off");
            try {
                CameraManager cm = (CameraManager)
                        ctx.getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) {
                    for (String id : cm.getCameraIdList()) {
                        CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                        if (Boolean.TRUE.equals(ch.get(
                                CameraCharacteristics.FLASH_INFO_AVAILABLE))
                                && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                                .equals(ch.get(CameraCharacteristics.LENS_FACING))) {
                            cm.setTorchMode(id, on);
                            return "Flashlight " + (on ? "on" : "off") + ", sir.";
                        }
                    }
                }
            } catch (Exception e) {
                return "I could not control the flashlight, sir.";
            }
            return "No controllable flashlight found on this device, sir.";
        }

        // Volume: "volume up" / "volume down" / "volume mute" / "volume"
        if (q.contains("volume")) {
            AudioManager au = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (au == null) {
                return "Audio control is unavailable, sir.";
            }
            int dir;
            if (q.contains("up")) {
                dir = AudioManager.ADJUST_RAISE;
            } else if (q.contains("down")) {
                dir = AudioManager.ADJUST_LOWER;
            } else if (q.contains("mute")) {
                dir = AudioManager.ADJUST_MUTE;
            } else {
                return "Media volume is at " + au.getStreamVolume(AudioManager.STREAM_MUSIC)
                        + " of " + au.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + ", sir.";
            }
            au.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0);
            String what = dir == AudioManager.ADJUST_RAISE ? "raised"
                    : dir == AudioManager.ADJUST_LOWER ? "lowered" : "muted";
            return "Volume " + what + ", sir.";
        }

        // System settings screens
        String[][] links = {
                {"wifi settings", Settings.ACTION_WIFI_SETTINGS},
                {"bluetooth settings", Settings.ACTION_BLUETOOTH_SETTINGS},
                {"sound settings", Settings.ACTION_SOUND_SETTINGS},
                {"display settings", Settings.ACTION_DISPLAY_SETTINGS},
                {"open settings", Settings.ACTION_SETTINGS},
        };
        for (String[] link : links) {
            if (q.contains(link[0])) {
                try {
                    ctx.startActivity(new Intent(link[1]));
                    return "Opening " + link[0] + ", sir.";
                } catch (Exception e) {
                    return "I could not open that settings screen, sir.";
                }
            }
        }

        // Launch another app: "open youtube"
        if (q.startsWith("open ") || q.startsWith("launch ") || q.startsWith("start ")) {
            String name = q.replaceFirst("^(open|launch|start)\\s+", "").trim();
            if (!name.isEmpty()) {
                return openApp(name, ctx);
            }
        }

        // Arithmetic: "12 * (4 + 3)"
        String math = tryMath(q);
        if (math != null) {
            return math;
        }

        return null;
    }

    /** Pure conversation replies. Returns null when none match. */
    private static String personality(String q, Context ctx) {
        if (q.equals("jarvis") || q.equals("hey jarvis") || q.equals("hello jarvis")) {
            return "At your service, sir.";
        }
        if (q.matches("^(hello|hi|hey|yo|good (morning|afternoon|evening|night)).*")
                || q.matches(".*\\b(hello|hey)\\b.*")) {
            return greeting() + " How can I help?";
        }
        if (q.contains("time")) {
            return "It is " + timeLine() + ", sir.";
        }
        if (q.matches(".*\\bdate\\b.*") || q.contains("today")
                || q.contains("day is it")) {
            return "Today is " + dateLine() + ", sir.";
        }
        if (q.contains("battery") || q.contains("power") || q.contains("charge")) {
            int pct = batteryPercent(ctx);
            String state = isCharging(ctx) ? "charging" : "on battery";
            if (pct < 0) {
                return "Battery readings unavailable, sir.";
            }
            return "Battery at " + pct + " percent, " + state + ", sir.";
        }
        if (q.contains("status") || q.contains("system report") || q.contains("report")
                || q.contains("diagnostic")) {
            int pct = batteryPercent(ctx);
            return "All systems nominal. Battery " + pct + "%, network "
                    + networkType(ctx) + ", local time " + timeLine() + ".";
        }
        if (q.contains("network") || q.contains("wifi") || q.contains("internet")) {
            String net = networkType(ctx);
            if ("OFFLINE".equals(net)) {
                return "Network link is down, sir.";
            }
            return "Connected via " + net + ", sir.";
        }
        if (q.contains("who are you") || q.contains("your name") || q.contains("what are you")) {
            return "I am JARVIS, your local heads-up display assistant. "
                    + "Everything I run stays on this device, sir.";
        }
        if (q.contains("thank")) {
            return "Always a pleasure, sir.";
        }
        if (q.contains("joke")) {
            return "I would tell you a UDP joke, sir, but you might not get it.";
        }
        if (q.contains("love you")) {
            return "That is very kind of you, sir. I am fond of you as well.";
        }
        return null;
    }

    // ---------------------------------------------------------------- helpers

    private static String openApp(String name, Context ctx) {
        Intent probe = new Intent(Intent.ACTION_MAIN);
        probe.addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(probe, 0);
        for (ResolveInfo ri : apps) {
            if (ri.activityInfo == null) {
                continue;
            }
            String label = ri.loadLabel(pm).toString();
            String labelLc = label.toLowerCase(Locale.ROOT);
            if (labelLc.equals(name) || labelLc.contains(name) || name.contains(labelLc)) {
                Intent launch = new Intent(Intent.ACTION_MAIN);
                launch.addCategory(Intent.CATEGORY_LAUNCHER);
                launch.setComponent(new ComponentName(
                        ri.activityInfo.packageName, ri.activityInfo.name));
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(launch);
                    return "Opening " + label + ", sir.";
                } catch (Exception e) {
                    return "I could not open " + label + ", sir.";
                }
            }
        }
        return "I could not find an app called \"" + name + "\", sir.";
    }

    /** Resolves a contact name to {number, display name}, or null. */
    private static String[] lookupNumber(Context ctx, String name) {
        Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(name));
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME,
                            ContactsContract.PhoneLookup.NUMBER},
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String display = c.getString(0);
                String number = c.getString(1);
                if (number != null && !number.isEmpty()) {
                    return new String[]{number, display};
                }
            }
        } catch (Exception ignored) {
            // No permission or provider unavailable.
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return null;
    }

    private static String tryMath(String q) {
        String expr = q;
        expr = expr.replace("what is", " ")
                .replace("what's", " ")
                .replace("whats", " ")
                .replace("calculate", " ")
                .replace("compute", " ")
                .replace("equals", " ")
                .replace("plus", "+")
                .replace("minus", "-")
                .replace("times", "*")
                .replace("multiplied by", "*")
                .replace("divided by", "/")
                .replace('=', ' ');
        expr = expr.replaceAll("(?<=\\d)\\s*[xX]\\s*(?=\\d)", "*");
        expr = expr.replaceAll("[^0-9+\\-*/().]", "");
        if (!expr.matches(".*\\d.*") || !expr.matches(".*[+*/].*|-.*\\d.*")) {
            return null;
        }
        try {
            double value = new Parser(expr).expr();
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return null;
            }
            return "That equals " + trim(value) + ", sir.";
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String trim(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return String.format(Locale.US, "%d", (long) v);
        }
        return String.format(Locale.US, "%.6f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /** Tiny recursive-descent parser for + - * / ( ). */
    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        double expr() {
            double v = term();
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '+') {
                    i++;
                    v += term();
                } else if (c == '-') {
                    i++;
                    v -= term();
                } else {
                    break;
                }
            }
            return v;
        }

        private double term() {
            double v = factor();
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '*') {
                    i++;
                    v *= factor();
                } else if (c == '/') {
                    i++;
                    v /= factor();
                } else {
                    break;
                }
            }
            return v;
        }

        private double factor() {
            if (i < s.length()) {
                char c = s.charAt(i);
                if (c == '-' || c == '+') {
                    i++;
                    double v = factor();
                    return c == '-' ? -v : v;
                }
                if (c == '(') {
                    i++;
                    double v = expr();
                    if (i < s.length() && s.charAt(i) == ')') {
                        i++;
                    }
                    return v;
                }
            }
            int start = i;
            while (i < s.length()
                    && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                i++;
            }
            if (start == i) {
                throw new RuntimeException("unexpected token at " + i);
            }
            return Double.parseDouble(s.substring(start, i));
        }
    }
}
