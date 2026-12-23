package com.jarvis.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Original animated arc-reactor style HUD widget.
 * Everything is drawn from code: rotating segmented rings, pulsing core,
 * lightning-bolt emblem and corner brackets.
 */
public class ArcReactorView extends View {

    private static final int CYAN = 0xFF00E5FF;
    private static final int CYAN_SOFT = 0xFF4FD8FF;

    private final Paint baseRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guideRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerSeg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF arc = new RectF();
    private final Path bolt = new Path();

    private ValueAnimator spinOuter;
    private ValueAnimator spinInner;
    private ValueAnimator pulse;

    private float rotOuter;
    private float rotInner;
    private float pulseVal = 0.5f;

    private float cx, cy, radius;
    private Shader glowShader;
    private Shader coreShader;

    public ArcReactorView(Context context) {
        this(context, null);
    }

    public ArcReactorView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ArcReactorView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        baseRing.setStyle(Paint.Style.STROKE);
        baseRing.setStrokeCap(Paint.Cap.BUTT);
        baseRing.setColor(0xFF0E3A47);

        guideRing.setStyle(Paint.Style.STROKE);
        guideRing.setColor(0x4400E5FF);

        segPaint.setStyle(Paint.Style.STROKE);
        segPaint.setStrokeCap(Paint.Cap.ROUND);
        segPaint.setColor(CYAN);

        innerSeg.setStyle(Paint.Style.STROKE);
        innerSeg.setStrokeCap(Paint.Cap.BUTT);
        innerSeg.setColor(CYAN_SOFT);

        bracketPaint.setStyle(Paint.Style.STROKE);
        bracketPaint.setStrokeCap(Paint.Cap.ROUND);
        bracketPaint.setColor(0x6600E5FF);

        glowPaint.setStyle(Paint.Style.FILL);
        corePaint.setStyle(Paint.Style.FILL);
        boltPaint.setStyle(Paint.Style.FILL);
        boltPaint.setColor(0xFF03222B);

        spinOuter = ValueAnimator.ofFloat(0f, 360f);
        spinOuter.setDuration(14000);
        spinOuter.setRepeatCount(ValueAnimator.INFINITE);
        spinOuter.setInterpolator(new LinearInterpolator());
        spinOuter.addUpdateListener(a -> {
            rotOuter = (Float) a.getAnimatedValue();
            invalidate();
        });

        spinInner = ValueAnimator.ofFloat(0f, -360f);
        spinInner.setDuration(9000);
        spinInner.setRepeatCount(ValueAnimator.INFINITE);
        spinInner.setInterpolator(new LinearInterpolator());
        spinInner.addUpdateListener(a -> {
            rotInner = (Float) a.getAnimatedValue();
            invalidate();
        });

        pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setDuration(1700);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.addUpdateListener(a -> {
            pulseVal = (Float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        spinOuter.start();
        spinInner.start();
        pulse.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        spinOuter.cancel();
        spinInner.cancel();
        pulse.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.min(w, h) * 0.46f;

        glowShader = new RadialGradient(cx, cy, radius * 1.2f,
                new int[]{0x5500E5FF, 0x1100E5FF, 0x0000E5FF},
                new float[]{0.45f, 0.8f, 1f},
                Shader.TileMode.CLAMP);

        coreShader = new RadialGradient(cx, cy, radius * 0.40f,
                new int[]{0xFFFFFFFF, 0xFFB7F4FF, 0x2200E5FF},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (radius <= 0f) {
            return;
        }

        // Ambient glow behind the reactor.
        glowPaint.setShader(glowShader);
        canvas.drawCircle(cx, cy, radius * 1.2f, glowPaint);

        // Base circle.
        baseRing.setStrokeWidth(radius * 0.030f);
        canvas.drawCircle(cx, cy, radius, baseRing);

        // Outer segmented ring (slow rotation).
        segPaint.setStrokeWidth(radius * 0.075f);
        arc.set(cx - radius * 0.86f, cy - radius * 0.86f,
                cx + radius * 0.86f, cy + radius * 0.86f);
        for (int i = 0; i < 12; i++) {
            float start = rotOuter + i * 30f + 4f;
            canvas.drawArc(arc, start, 22f, false, segPaint);
        }

        // Inner triple arc (counter-rotation).
        innerSeg.setStrokeWidth(radius * 0.050f);
        arc.set(cx - radius * 0.62f, cy - radius * 0.62f,
                cx + radius * 0.62f, cy + radius * 0.62f);
        for (int i = 0; i < 3; i++) {
            float start = rotInner + i * 120f + 12f;
            canvas.drawArc(arc, start, 88f, false, innerSeg);
        }

        // Thin guide circle around the core.
        guideRing.setStrokeWidth(radius * 0.014f);
        canvas.drawCircle(cx, cy, radius * 0.46f, guideRing);

        // Pulsing core.
        float coreR = radius * (0.30f + 0.06f * pulseVal);
        corePaint.setShader(coreShader);
        corePaint.setAlpha(160 + (int) (80 * pulseVal));
        canvas.drawCircle(cx, cy, coreR, corePaint);
        corePaint.setAlpha(255);

        // Lightning-bolt emblem in the core.
        float u = radius * 0.0165f;
        bolt.reset();
        bolt.moveTo(cx + 3f * u, cy - 15f * u);
        bolt.lineTo(cx - 7f * u, cy + 2f * u);
        bolt.lineTo(cx - 1f * u, cy + 2f * u);
        bolt.lineTo(cx - 3f * u, cy + 16f * u);
        bolt.lineTo(cx + 7f * u, cy - 3f * u);
        bolt.lineTo(cx + 1f * u, cy - 3f * u);
        bolt.close();
        canvas.drawPath(bolt, boltPaint);

        // Corner brackets around the whole reactor.
        bracketPaint.setStrokeWidth(radius * 0.030f);
        arc.set(cx - radius * 1.08f, cy - radius * 1.08f,
                cx + radius * 1.08f, cy + radius * 1.08f);
        float[] angles = {45f, 135f, 225f, 315f};
        for (float a : angles) {
            canvas.drawArc(arc, a - 11f, 22f, false, bracketPaint);
        }
    }
}
