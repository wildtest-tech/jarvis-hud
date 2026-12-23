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
        // Notes: "open note app and make a new note and type hello"
        if (q.matches(".*\\bnotes?\\b.*")
                && q.matches(".*\\b(make|new|create|write|add|type|tipe|take|open|save)\\b.*")) {
            return writeNote(raw, ctx);
        }

        // Typing into whatever field is on screen: "type hello"
        if (q.matches("^(type|tipe)\\s+.+")) {
            return typeIntoField(raw);
        }

        // Web search: "search google for X" / "open google and search the weather"
        if ((q.contains("search") || q.contains("google"))
                && !q.contains("alarm") && !q.contains("app")) {
            return webSearch(raw, ctx);
        }

        // Timer: "timer for 5 minutes" / "set a timer 10 min"
        if (q.contains("timer") || q.matches(".*\\bremind me in\\b.*")) {
            Matcher tm = Pattern.compile(
                    "(\\d+)\\s*(hours?|hrs?|minutes?|mins?|seconds?|secs?)").matcher(q);
            if (tm.find()) {
                int n = Integer.parseInt(tm.group(1));
                String unit = tm.group(2);
                int seconds = unit.startsWith("h") ? n * 3600
                        : unit.startsWith("m") ? n * 60 : n;
                try {
                    Intent t = new Intent(AlarmClock.ACTION_SET_TIMER);
                    t.putExtra(AlarmClock.EXTRA_LENGTH, seconds);
                    t.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS timer");
                    t.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    ctx.startActivity(t);
                    return "Timer set for " + n + " " + unit + ", sir.";
                } catch (Exception e) {
                    return "I could not reach a clock app to set the timer, sir.";
                }
            }
            return "How long should the timer run, sir? Example: timer for 5 minutes";
        }

        // Calendar: "add event meeting tomorrow at 3pm"
        if (q.matches(".*\\b(calendar|event|appointment)\\b.*")
                && q.matches(".*\\b(add|create|schedule|new|put|set)\\b.*")) {
            return addEvent(raw, ctx);
        }

        // Conversions: "10 km to miles", "30 c in f", "5 kg to pounds"
        String conv = convert(q);
        if (conv != null) {
            return conv;
        }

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

        // Diagnostics: "list apps", "find whatsapp"
        if (q.matches("^(list|show)\\s+(?:my\\s+|all\\s+)?(?:installed\\s+)?apps?\\b.*")
                || q.contains("what apps do you have")) {
            return listApps(ctx);
        }
        Matcher fm = Pattern.compile("^find\\s+(?:app\\s+)?([a-z0-9][a-z0-9 .'_-]*)$")
                .matcher(q);
        if (fm.find()) {
            String found = findApp(fm.group(1), ctx);
            if (found != null) {
                return found;
            }
        }

        // Launch another app: "open youtube", "please open the gallery",
        // "launch telegram for me" — the verb may appear anywhere.
        Matcher om = Pattern.compile(
                "\\b(?:open|launch|start)\\s+(?:the\\s+|my\\s+|an?\\s+)?"
                        + "([a-z0-9][a-z0-9 .'_-]*)").matcher(q);
        if (om.find()) {
            String name = cleanAppName(om.group(1));
            if (!name.isEmpty()) {
                ResolveInfo hit = matchApp(name, ctx);
                if (hit != null) {
                    return launchApp(hit, ctx);
                }
                // Only complain when it was phrased as a direct order.
                if (q.matches("^(open|launch|start)\\b.*")) {
                    return "I could not find an app called \"" + name
                            + "\", sir. Say \"list apps\" to see what I can open.";
                }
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
        if (q.matches("^(hello|hi|hey|yo|good (morning|afternoon|evening|night)).*")) {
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

    /** Words stripped from a spoken app name before matching. */
    private static final List<String> APP_FILLER = java.util.Arrays.asList(
            "the", "my", "an", "a", "app", "apps", "application", "please",
            "kindly", "now", "for", "me", "up", "on", "to", "and", "of",
            "some", "this", "that", "is", "it", "device", "phone", "sir");

    /** Short spoken forms mapped to the real name. */
    private static final java.util.Map<String, String> APP_ALIASES = new java.util.HashMap<>();

    static {
        APP_ALIASES.put("yt", "youtube");
        APP_ALIASES.put("wa", "whatsapp");
        APP_ALIASES.put("wapp", "whatsapp");
        APP_ALIASES.put("ig", "instagram");
        APP_ALIASES.put("insta", "instagram");
        APP_ALIASES.put("fb", "facebook");
        APP_ALIASES.put("tw", "twitter");
        APP_ALIASES.put("tg", "telegram");
        APP_ALIASES.put("msg", "messages");
        APP_ALIASES.put("sms", "messages");
        APP_ALIASES.put("cal", "calendar");
        APP_ALIASES.put("cam", "camera");
        APP_ALIASES.put("gm", "gmail");
        APP_ALIASES.put("maps", "maps");
        APP_ALIASES.put("store", "play store");
        APP_ALIASES.put("play", "play store");
    }

    /** Lowercases, drops punctuation and removes filler words. */
    private static String cleanAppName(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 .'_-]", " ")
                .replaceAll("\\b(open|launch|start)\\b.*$", "")
                .replaceAll("\\s+", " ")
                .trim();
        StringBuilder sb = new StringBuilder(s.length());
        for (String token : s.split(" ")) {
            if (token.isEmpty() || APP_FILLER.contains(token)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(token);
        }
        return sb.toString();
    }

    private static List<ResolveInfo> launcherApps(Context ctx) {
        Intent probe = new Intent(Intent.ACTION_MAIN);
        probe.addCategory(Intent.CATEGORY_LAUNCHER);
        return ctx.getPackageManager().queryIntentActivities(probe, 0);
    }

    /**
     * Best-scoring match for a spoken name against installed launcher
     * apps. Scores: 0 exact, 1 prefix, 2 substring, 3 package segment.
     */
    private static ResolveInfo matchApp(String name, Context ctx) {
        String want = cleanAppName(name);
        if (want.isEmpty()) {
            return null;
        }
        String alias = APP_ALIASES.get(want);
        String alt = alias != null ? alias : want;
        PackageManager pm = ctx.getPackageManager();
        ResolveInfo best = null;
        int bestScore = 99;
        for (ResolveInfo ri : launcherApps(ctx)) {
            if (ri.activityInfo == null) {
                continue;
            }
            String label = ri.loadLabel(pm).toString().toLowerCase(Locale.ROOT);
            String pkg = ri.activityInfo.packageName.toLowerCase(Locale.ROOT);
            String seg = pkg.substring(pkg.lastIndexOf('.') + 1);
            int score = 99;
            if (label.equals(alt) || seg.equals(alt)) {
                score = 0;
            } else if (label.startsWith(alt)
                    || (alt.startsWith(label) && label.length() >= 4)) {
                score = 1;
            } else if ((label.contains(alt) || alt.contains(label))
                    && Math.min(label.length(), alt.length()) >= 3) {
                score = 2;
            } else if (alt.length() >= 3 && seg.contains(alt)) {
                score = 3;
            }
            if (score < bestScore) {
                bestScore = score;
                best = ri;
            }
        }
        return bestScore <= 3 ? best : null;
    }

    private static String launchApp(ResolveInfo ri, Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String label = ri.loadLabel(pm).toString();
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setComponent(new ComponentName(
                    ri.activityInfo.packageName, ri.activityInfo.name));
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(launch);
            return "Opening " + label + ", sir.";
        } catch (Exception e) {
            return "I could not open " + label + ", sir.";
        }
    }

    /** Dry-run resolution used by "find X". */
    private static String findApp(String name, Context ctx) {
        ResolveInfo hit = matchApp(name, ctx);
        if (hit == null) {
            return "I could not find an app called \"" + cleanAppName(name)
                    + "\", sir. Say \"list apps\" to see what I can open.";
        }
        PackageManager pm = ctx.getPackageManager();
        return "Found " + hit.loadLabel(pm).toString() + " ("
                + hit.activityInfo.packageName + "), sir. Say \"open "
                + hit.loadLabel(pm).toString() + "\" to launch it.";
    }

    private static String listApps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        java.util.TreeSet<String> labels = new java.util.TreeSet<>();
        for (ResolveInfo ri : launcherApps(ctx)) {
            if (ri.activityInfo != null) {
                labels.add(ri.loadLabel(pm).toString());
            }
        }
        if (labels.isEmpty()) {
            return "I cannot see any apps to open, sir.";
        }
        int total = labels.size();
        StringBuilder sb = new StringBuilder();
        sb.append("I can open ").append(total).append(" apps, sir: ");
        int shown = 0;
        for (String label : labels) {
            if (shown >= 40) {
                sb.append("…");
                break;
            }
            if (shown > 0) {
                sb.append(", ");
            }
            sb.append(label);
            shown++;
        }
        if (total > shown) {
            // Trailing ellipsis already appended above when capped.
        }
        return sb.toString();
    }

    /** Resolves a contact name to {number, display name}, or null. */
    // ------------------------------------------------------- notes & typing

    private static String writeNote(String raw, Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String[] candidates = {"com.vivo.notes", "com.google.android.keep",
                "com.daybook.diary", "com.android.notes"};
        String text = noteText(raw);
        if (text.isEmpty()) {
            for (String p : candidates) {
                Intent launch = pm.getLaunchIntentForPackage(p);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return "Notes open, sir.";
                }
            }
            return "What should I write in the note, sir? "
                    + "Try: make a note saying call the plumber";
        }
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        ResolveInfo ri = null;
        String pkg = null;
        for (String p : candidates) {
            send.setPackage(p);
            ri = pm.resolveActivity(send, 0);
            if (ri != null) {
                pkg = p;
                break;
            }
        }
        send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (pkg != null) {
                ctx.startActivity(send);
                CharSequence label = ri.loadLabel(pm);
                return "New note with \"" + text + "\" is ready in "
                        + label + ", sir. Just tap save.";
            }
            if (ScreenAgentService.isRunning() && ScreenAgentService.typeText(text)) {
                return "Typed \"" + text + "\" into the field on screen, sir.";
            }
            return "I could not find a notes app to write into, sir.";
        } catch (Exception e) {
            return "The notes app refused the note, sir.";
        }
    }

    /** The text to keep from a "make a note saying ..." style command. */
    private static String noteText(String raw) {
        String t = raw == null ? "" : raw.trim();
        Matcher m = Pattern.compile(
                "(?i)^.*\\b(?:type|tipe|write|say|saying|with|containing|text)\\s+(.+)$")
                .matcher(t);
        String out = null;
        if (m.find()) {
            out = m.group(1);
        } else {
            m = Pattern.compile("(?i)\\bnote\\b\\s*(?:saying|that says|:)?\\s*(.+)$").matcher(t);
            if (m.find()) {
                out = m.group(1);
            }
        }
        if (out == null) {
            return "";
        }
        return out.replaceFirst("(?i)\\s+(in|into|to)\\s+(a\\s+)?notes?.*$", "")
                .replaceAll("^[\"'`\\s]+|[\"'`\\s]+$", "")
                .trim();
    }

    private static String typeIntoField(String raw) {
        String text = raw == null ? "" : raw.trim()
                .replaceFirst("(?i)^(type|tipe)\\s+", "");
        if (text.isEmpty()) {
            return "What should I type, sir?";
        }
        if (!ScreenAgentService.isRunning()) {
            return "I need the screen agent to type, sir. Enable it in CFG first.";
        }
        boolean ok = ScreenAgentService.typeText(text);
        return ok ? "Typed it, sir."
                : "I could not find a text field on screen, sir. Open one first.";
    }

    private static String webSearch(String raw, Context ctx) {
        String query = raw == null ? "" : raw.trim()
                .replaceAll("(?i)\\b(can|could|would|you|please|open|google|search|look|up|for|the|web|online|about|internet|me|tell)\\b", " ")
                .replaceAll("[^\\p{L}\\p{N}\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        String url = query.isEmpty() ? "https://www.google.com/"
                : "https://www.google.com/search?q=" + Uri.encode(query);
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return query.isEmpty() ? "Opening Google, sir."
                    : "Searching Google for \"" + query + "\", sir.";
        } catch (Exception e) {
            return "I could not open a browser, sir.";
        }
    }

    // ---------------------------------------------------- calendar & units

    private static String addEvent(String raw, Context ctx) {
        String title = raw == null ? "" : raw.trim()
                .replaceAll("(?i)^(add|create|schedule|new|set|put)\\s+", "")
                .replaceAll("(?i)\\b(event|appointment|to (the )?calendar|in (the )?calendar)\\b", " ")
                .replaceAll("(?i)\\b(at|on|tomorrow|today)\\b.*$", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (title.isEmpty()) {
            title = "Event";
        }
        Intent i = new Intent(Intent.ACTION_INSERT)
                .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, title);
        java.util.Calendar begin = parseWhen(raw);
        String when = "";
        if (begin != null) {
            i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,
                    begin.getTimeInMillis());
            i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,
                    begin.getTimeInMillis() + 3600_000L);
            when = " (" + whenLabel(begin) + ")";
        }
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Opening your calendar with \"" + title + "\"" + when
                    + ", sir. Confirm and save.";
        } catch (Exception e) {
            return "I could not find a calendar app, sir.";
        }
    }

    /** Reads "tomorrow at 3pm" / "today 14:30" / "at 9 am" into a time. */
    private static java.util.Calendar parseWhen(String raw) {
        String q = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        Matcher m = Pattern.compile(
                "(?:\\bat\\s+)?\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b").matcher(q);
        if (!m.find()) {
            m = Pattern.compile("\\bat\\s+(\\d{1,2})(?::(\\d{2}))?\\b").matcher(q);
            if (!m.find()) {
                return null;
            }
        }
        int hour = Integer.parseInt(m.group(1));
        int minute = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
        String mer = m.groupCount() >= 3 ? m.group(3) : null;
        if ("pm".equals(mer) && hour < 12) {
            hour += 12;
        }
        if ("am".equals(mer) && hour == 12) {
            hour = 0;
        }
        if (hour > 23 || minute > 59) {
            return null;
        }
        java.util.Calendar c = java.util.Calendar.getInstance();
        if (q.contains("tomorrow")) {
            c.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        c.set(java.util.Calendar.HOUR_OF_DAY, hour);
        c.set(java.util.Calendar.MINUTE, minute);
        c.set(java.util.Calendar.SECOND, 0);
        return c;
    }

    private static String whenLabel(java.util.Calendar c) {
        java.util.Calendar now = java.util.Calendar.getInstance();
        String day = c.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
                ? "today" : "tomorrow";
        return day + " at " + String.format(Locale.US, "%02d:%02d",
                c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }

    /** Handles "10 km to miles" style conversions; null if not one. */
    private static String convert(String q) {
        Matcher m = Pattern.compile(
                "(\\d+(?:\\.\\d+)?)\\s*(km|kilometers?|mi|miles?|kg|kilograms?|lbs?|pounds?"
                        + "|c|f|celsius|fahrenheit)\\s+(?:to|in|into)\\s+"
                        + "(km|kilometers?|mi|miles?|kg|kilograms?|lbs?|pounds?"
                        + "|c|f|celsius|fahrenheit)").matcher(q);
        if (!m.find()) {
            return null;
        }
        double v = Double.parseDouble(m.group(1));
        String from = normUnit(m.group(2));
        String to = normUnit(m.group(3));
        String fromLabel = unitLabel(from);
        String toLabel = unitLabel(to);
        double out;
        if ("c".equals(from) && "f".equals(to)) {
            out = v * 9 / 5 + 32;
        } else if ("f".equals(from) && "c".equals(to)) {
            out = (v - 32) * 5 / 9;
        } else if ("km".equals(from) && "mi".equals(to)) {
            out = v / 1.609344;
        } else if ("mi".equals(from) && "km".equals(to)) {
            out = v * 1.609344;
        } else if ("kg".equals(from) && "lb".equals(to)) {
            out = v / 0.45359237;
        } else if ("lb".equals(from) && "kg".equals(to)) {
            out = v * 0.45359237;
        } else {
            return "Those units do not convert into each other, sir.";
        }
        return round2(v) + " " + fromLabel + " is " + round2(out) + " " + toLabel + ", sir.";
    }

    /** Two decimals at most, whole numbers without a decimal point. */
    private static String round2(double v) {
        if (Math.abs(v - Math.round(v)) < 0.005) {
            return String.valueOf(Math.round(v));
        }
        return String.format(Locale.US, "%.2f", v);
    }

    private static String normUnit(String s) {
        if (s.contains("kilometer") || s.equals("km")) {
            return "km";
        }
        if (s.contains("kilogram") || s.equals("kg")) {
            return "kg";
        }
        if (s.contains("mile") || s.equals("mi")) {
            return "mi";
        }
        if (s.contains("pound") || s.equals("lb") || s.equals("lbs")) {
            return "lb";
        }
        if (s.contains("celsius") || s.equals("c")) {
            return "c";
        }
        return "f";
    }

    private static String unitLabel(String u) {
        switch (u) {
            case "km": return "kilometers";
            case "mi": return "miles";
            case "kg": return "kilograms";
            case "lb": return "pounds";
            case "c": return "degrees Celsius";
            default: return "degrees Fahrenheit";
        }
    }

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
