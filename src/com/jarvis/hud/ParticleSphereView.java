package com.jarvis.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Random;

/**
 * Original particle-sphere HUD animation: a slowly rotating globe of
 * glowing dots inside a halo ring, drawn entirely from code.
 */
public class ParticleSphereView extends View {

    private static final int POINTS = 950;
    private static final float TILT = -0.35f;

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

    @Override
    protected void onDraw(Canvas canvas) {
        if (radius <= 0) {
            return;
        }
        // Ambient glow and the halo ring.
        glow.setShader(glowShader);
        canvas.drawCircle(cx, cy, radius * 1.6f, glow);
        canvas.drawCircle(cx, cy, radius * 1.18f, ring);

        float sinY = (float) Math.sin(yaw);
        float cosY = (float) Math.cos(yaw);
        float sinX = (float) Math.sin(TILT);
        float cosX = (float) Math.cos(TILT);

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
