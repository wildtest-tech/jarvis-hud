package com.jarvis.hud;

import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/** Floating, draggable arc-reactor bubble that reopens the HUD on tap. */
public class OverlayService extends Service {

    private static final String CHANNEL_ID = "jarvis_overlay";

    private WindowManager wm;
    private View bubble;
    private boolean added;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        int size = (int) (62 * getResources().getDisplayMetrics().density);

        FrameLayout fl = new FrameLayout(this);
        fl.addView(new ArcReactorView(this),
                new FrameLayout.LayoutParams(size, size));

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        final WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = 0;
        p.y = 320;

        fl.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startY;
            private int baseX;
            private int baseY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = ev.getRawX();
                        startY = ev.getRawY();
                        baseX = p.x;
                        baseY = p.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (ev.getRawX() - startX);
                        int dy = (int) (ev.getRawY() - startY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
                            dragged = true;
                        }
                        p.x = baseX + dx;
                        p.y = baseY + dy;
                        if (added) {
                            wm.updateViewLayout(bubble, p);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            Intent i = new Intent(OverlayService.this, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            startActivity(i);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        bubble = fl;
        try {
            wm.addView(bubble, p);
            added = true;
        } catch (Exception e) {
            stopSelf();
            return;
        }
        startAsForeground();
    }

    private void startAsForeground() {
        android.app.NotificationManager nm = (android.app.NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            android.app.NotificationChannel ch = new android.app.NotificationChannel(
                    CHANNEL_ID, "JARVIS overlay",
                    android.app.NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }

        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new android.app.Notification.Builder(this, CHANNEL_ID)
                : new android.app.Notification.Builder(this);
        android.app.Notification n = b
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("JARVIS overlay active")
                .setOngoing(true)
                .build();
        startForeground(1, n);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (added && bubble != null) {
            try {
                wm.removeView(bubble);
            } catch (Exception ignored) {
            }
            added = false;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
