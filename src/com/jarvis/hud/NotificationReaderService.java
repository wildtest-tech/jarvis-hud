package com.jarvis.hud;

import android.app.Notification;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Keeps a rolling log of posted notifications so JARVIS can read them
 * back on request. Enabled through Settings -> Notification access.
 */
public class NotificationReaderService extends NotificationListenerService {

    private static final int MAX_ENTRIES = 40;
    private static final Object LOCK = new Object();
    /** Entries are "postTime|label: title — text", oldest first. */
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    private static volatile NotificationReaderService instance;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification sbn : active) {
                    record(sbn);
                }
            }
        } catch (Throwable ignored) {
            // Older devices may not expose active notifications.
        }
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        record(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // Kept in the log on purpose: JARVIS reports what *came in*.
    }

    public static boolean isRunning() {
        return instance != null;
    }

    private static void record(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) {
            return;
        }
        Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        if (text == null) {
            text = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        }
        if (title == null && text == null) {
            return;
        }
        String line = labelFor(sbn.getPackageName()) + ": "
                + trim(title) + (text != null && text.length() > 0
                ? " — " + trim(text) : "");
        synchronized (LOCK) {
            LOG.addLast(sbn.getPostTime() + "|" + line);
            while (LOG.size() > MAX_ENTRIES) {
                LOG.removeFirst();
            }
        }
    }

    private static String trim(CharSequence s) {
        if (s == null) {
            return "";
        }
        String out = s.toString().replaceAll("\\s+", " ").trim();
        return out.length() > 160 ? out.substring(0, 157) + "..." : out;
    }

    private static String labelFor(String pkg) {
        NotificationReaderService s = instance;
        if (s != null) {
            try {
                return s.getPackageManager()
                        .getApplicationLabel(s.getPackageManager()
                                .getApplicationInfo(pkg, 0)).toString();
            } catch (Exception ignored) {
                // Fall through to the package-name heuristic.
            }
        }
        int dot = pkg.lastIndexOf('.');
        return (dot >= 0 && dot + 1 < pkg.length()) ? pkg.substring(dot + 1) : pkg;
    }

    /** Newest-first summary of the last `max` notifications. */
    public static String recentSummary(int max) {
        List<String> newestFirst = new ArrayList<>();
        synchronized (LOCK) {
            for (String entry : LOG) {
                newestFirst.add(0, entry);
            }
        }
        if (newestFirst.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        long now = System.currentTimeMillis();
        int shown = 0;
        for (String entry : newestFirst) {
            if (shown >= max) {
                break;
            }
            int sep = entry.indexOf('|');
            if (sep <= 0) {
                continue;
            }
            long when;
            try {
                when = Long.parseLong(entry.substring(0, sep));
            } catch (NumberFormatException e) {
                when = now;
            }
            sb.append("\u2022 ").append(age(now - when)).append(" \u2014 ")
                    .append(entry.substring(sep + 1)).append('\n');
            shown++;
        }
        return sb.toString().trim();
    }

    private static String age(long deltaMs) {
        if (deltaMs < 60_000) {
            return "just now";
        }
        if (deltaMs < 3_600_000) {
            return (deltaMs / 60_000) + "m ago";
        }
        if (deltaMs < 86_400_000) {
            return (deltaMs / 3_600_000) + "h ago";
        }
        return new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date());
    }

    /** Clears all notifications JARVIS can see. */
    public static boolean clearAll() {
        NotificationReaderService s = instance;
        if (s == null) {
            return false;
        }
        synchronized (LOCK) {
            LOG.clear();
        }
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                s.cancelAllNotifications();
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }
}
