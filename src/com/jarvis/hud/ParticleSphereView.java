package com.jarvis.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Random;

/**
 * Original particle-sphere HUD animation: a slowly rotating globe of
 * glowing dots inside a halo ring, drawn entirely from code.
 * Touch and drag it: the sphere follows your finger and settles like
 * a calm wave when you let go.
 */
public class ParticleSphereView extends View {

    private static final int POINTS = 950;
    private static final float TILT = -0.35f;
    private static final float MAX_TILT = 0.6f;

    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Unit-sphere point cloud.
    private final float[] px = new float[POINTS];
    private final float[] py = new float[POINTS];
    private final float[] pz = new float[POINTS];

    private ValueAnimator spin;
    private float yaw;
    private float cx, cy, radius;
    private Shader glowShader;

    // Drag state: the finger adds to the slow orbit and settles back.
    private float dragYaw;
    private float dragTilt;
    private float velYaw;
    private float velTilt;
    private boolean touching;
    private float lastX, lastY;

    public ParticleSphereView(Context context) {
        this(context, null);
    }

    public ParticleSphereView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ParticleSphereView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        // Fibonacci sphere gives an even distribution, plus a little
        // jitter so it reads as a cloud rather than a grid.
        Random rnd = new Random(7);
        float golden = (float) (Math.PI * (3 - Math.sqrt(5)));
        for (int i = 0; i < POINTS; i++) {
            float y = 1 - (i / (float) (POINTS - 1)) * 2f;
            float r = (float) Math.sqrt(Math.max(0f, 1 - y * y));
            float theta = golden * i;
            px[i] = (float) Math.cos(theta) * r + (rnd.nextFloat() - 0.5f) * 0.04f;
            py[i] = y + (rnd.nextFloat() - 0.5f) * 0.04f;
            pz[i] = (float) Math.sin(theta) * r + (rnd.nextFloat() - 0.5f) * 0.04f;
        }

        dot.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);

        spin = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
        spin.setDuration(26000);
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.addUpdateListener(a -> {
            yaw = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        spin.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        spin.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.min(w, h) * 0.37f;
        glowShader = new RadialGradient(cx, cy, radius * 1.6f,
                new int[]{0x662E5BFF, 0x222E5BFF, 0x00000000},
                new float[]{0.15f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
        ring.setStrokeWidth(radius * 0.012f);
        ring.setColor(0x2E5C7CFF);
    }

    // ------------------------------------------------------------- touching

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                lastX = e.getX();
                lastY = e.getY();
                velYaw = 0f;
                velTilt = 0f;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - lastX;
                float dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                dragYaw += dx * 0.008f;
                dragTilt = clamp(dragTilt + dy * 0.005f);
                velYaw = dx * 0.008f;
                velTilt = dy * 0.005f;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                postOnAnimation(settle);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    /** Inertia after release: the ball glides and eases back, like a wave. */
    private final Runnable settle = new Runnable() {
        @Override
        public void run() {
            if (touching) {
                return;
            }
            velYaw *= 0.92f;
            velTilt *= 0.92f;
            dragYaw += velYaw;
            dragTilt = clamp(dragTilt + velTilt);
            dragTilt *= 0.985f;   // tilt drifts home
            invalidate();
            if (Math.abs(velYaw) > 0.0002f || Math.abs(velTilt) > 0.0002f
                    || Math.abs(dragTilt) > 0.001f) {
                postOnAnimation(this);
            }
        }
    };

    private static float clamp(float tilt) {
        return Math.max(-MAX_TILT, Math.min(MAX_TILT, tilt));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (radius <= 0) {
            return;
        }
        // Ambient glow and the halo ring.
        glow.setShader(glowShader);
        canvas.drawCircle(cx, cy, radius * 1.6f, glow);
        canvas.drawCircle(cx, cy, radius * 1.18f, ring);

        float totalYaw = yaw + dragYaw;
        float totalTilt = TILT + dragTilt;
        float sinY = (float) Math.sin(totalYaw);
        float cosY = (float) Math.cos(totalYaw);
        float sinX = (float) Math.sin(totalTilt);
        float cosX = (float) Math.cos(totalTilt);

        for (int i = 0; i < POINTS; i++) {
            // Rotate around Y (spin), then X (tilt).
            float x1 = px[i] * cosY - pz[i] * sinY;
            float z1 = px[i] * sinY + pz[i] * cosY;
            float y2 = py[i] * cosX - z1 * sinX;
            float z2 = py[i] * sinX + z1 * cosX;

            float persp = 2.4f / (2.4f + z2);
            float sx = cx + x1 * radius * persp;
            float sy = cy + y2 * radius * persp;

            float depth = (z2 + 1f) / 2f;   // 0 far .. 1 near
            int alpha = 25 + (int) (165 * depth);
            int r = (int) (70 + (130 - 70) * depth);
            int g = (int) (110 + (235 - 110) * depth);
            dot.setColor((alpha << 24) | (r << 16) | (g << 8) | 255);
            float size = radius * (0.004f + 0.007f * depth);
            canvas.drawCircle(sx, sy, size, dot);
        }
    }
}
