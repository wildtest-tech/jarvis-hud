package com.jarvis.hud;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Screen-control agent: reads the visible UI as text and performs taps,
 * swipes and global navigation on the user's behalf. Enabled through
 * Settings -> Accessibility (never programmatically without the user).
 */
public class ScreenAgentService extends AccessibilityService {

    private static volatile ScreenAgentService instance;
    private static volatile String lastPackage = "?";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getPackageName() != null) {
            lastPackage = event.getPackageName().toString();
        }
    }

    @Override
    public void onInterrupt() {
    }

    public static boolean isRunning() {
        return instance != null;
    }

    public static String lastPackage() {
        return lastPackage;
    }

    /** Plain-text summary of everything visible on the active screen. */
    public static String readScreen() {
        ScreenAgentService s = instance;
        if (s == null) {
            return null;
        }
        AccessibilityNodeInfo root;
        try {
            root = s.getRootInActiveWindow();
        } catch (Exception e) {
            return "(screen unavailable)";
        }
        if (root == null) {
            return "(nothing readable on screen)";
        }
        StringBuilder sb = new StringBuilder(512);
        collect(root, sb);
        String out = sb.toString().replaceAll("\\s+", " ").trim();
        return out.isEmpty() ? "(no text on screen)" : out;
    }

    private static void collect(AccessibilityNodeInfo n, StringBuilder sb) {
        if (n == null || sb.length() > 3500) {
            return;
        }
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        if (t != null && t.length() > 0) {
            sb.append(t).append(" | ");
        } else if (d != null && d.length() > 0) {
            sb.append(d).append(" | ");
        }
        int count = n.getChildCount();
        for (int i = 0; i < count && sb.length() <= 3500; i++) {
            AccessibilityNodeInfo child = null;
            try {
                child = n.getChild(i);
            } catch (Exception ignored) {
                // Stale node.
            }
            collect(child, sb);
        }
    }

    /** Taps the visible element whose text matches the label. */
    public static boolean tapLabel(String label) {
        ScreenAgentService s = instance;
        if (s == null || label == null || label.isEmpty()) {
            return false;
        }
        AccessibilityNodeInfo root;
        try {
            root = s.getRootInActiveWindow();
        } catch (Exception e) {
            return false;
        }
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo hit = findByText(root, label.toLowerCase());
        if (hit == null) {
            return false;
        }
        AccessibilityNodeInfo target = hit;
        while (target != null && !target.isClickable()) {
            target = target.getParent();
        }
        if (target != null) {
            return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        android.graphics.Rect r = new android.graphics.Rect();
        hit.getBoundsInScreen(r);
        if (r.isEmpty()) {
            return false;
        }
        return tap(r.centerX(), r.centerY());
    }

    private static AccessibilityNodeInfo findByText(AccessibilityNodeInfo n, String label) {
        if (n == null) {
            return null;
        }
        CharSequence t = n.getText();
        if (t != null && t.toString().toLowerCase().contains(label)) {
            return n;
        }
        CharSequence d = n.getContentDescription();
        if (d != null && d.toString().toLowerCase().contains(label)) {
            return n;
        }
        int count = n.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = null;
            try {
                child = n.getChild(i);
            } catch (Exception ignored) {
                // Stale node.
            }
            AccessibilityNodeInfo found = findByText(child, label);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Taps raw screen coordinates. */
    public static boolean tap(float x, float y) {
        ScreenAgentService s = instance;
        if (s == null || Build.VERSION.SDK_INT < 24) {
            return false;
        }
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 80))
                .build();
        return s.dispatchGesture(g, null, null);
    }

    /**
     * Swipes. dir: 0 = down, 1 = up, 2 = left, 3 = right.
     */
    public static boolean swipe(int dir) {
        ScreenAgentService s = instance;
        if (s == null || Build.VERSION.SDK_INT < 24) {
            return false;
        }
        float w = s.getResources().getDisplayMetrics().widthPixels;
        float h = s.getResources().getDisplayMetrics().heightPixels;
        float cx = w / 2f;
        float cy = h / 2f;
        Path p = new Path();
        switch (dir) {
            case 1: // scroll up (finger moves up)
                p.moveTo(cx, cy + h * 0.25f);
                p.lineTo(cx, cy - h * 0.25f);
                break;
            case 2: // finger moves left
                p.moveTo(cx + w * 0.30f, cy);
                p.lineTo(cx - w * 0.30f, cy);
                break;
            case 3: // finger moves right
                p.moveTo(cx - w * 0.30f, cy);
                p.lineTo(cx + w * 0.30f, cy);
                break;
            default: // scroll down (finger moves down)
                p.moveTo(cx, cy - h * 0.25f);
                p.lineTo(cx, cy + h * 0.25f);
                break;
        }
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 350))
                .build();
        return s.dispatchGesture(g, null, null);
    }

    /** Performs a global action (back / home / recents). */
    public static boolean globalAction(int action) {
        ScreenAgentService s = instance;
        if (s == null) {
            return false;
        }
        try {
            return s.performGlobalAction(action);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Types text into the focused (or first visible) editable field.
     * Returns false when no field is available on screen.
     */
    public static boolean typeText(String text) {
        ScreenAgentService s = instance;
        if (s == null || text == null || text.isEmpty()) {
            return false;
        }
        AccessibilityNodeInfo root;
        try {
            root = s.getRootInActiveWindow();
        } catch (Exception e) {
            return false;
        }
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo field = findEditable(root);
        if (field == null) {
            return false;
        }
        android.os.Bundle args = new android.os.Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true;
        }
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n) {
        if (n == null) {
            return null;
        }
        if (n.isEditable() && n.isVisibleToUser()) {
            return n;
        }
        int count = n.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = null;
            try {
                child = n.getChild(i);
            } catch (Exception ignored) {
                // Stale node.
            }
            AccessibilityNodeInfo found = findEditable(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
