package com.opensourcefinder.app.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import java.text.NumberFormat;

public class ShieldGaugeView extends View {
    private static final float START_ANGLE = 135f;
    private static final float SWEEP_ANGLE = 270f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulsePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private final float density;
    private final int primaryColor;

    private float progress;
    private float scanProgress;
    private int percentValue = -1;
    private String percentText = "";
    private int color;
    private boolean hasScore;
    private boolean scanning;
    private float spin;
    private float pulse;
    private String caption = "";
    private SweepGradient sweepShader;
    private int sweepColor;
    private float sweepCx;
    private float sweepCy;
    private ValueAnimator scoreAnimator;
    private ValueAnimator scanAnimator;
    private ValueAnimator spinAnimator;
    private ValueAnimator pulseAnimator;

    public ShieldGaugeView(Context context) {
        this(context, null);
    }

    public ShieldGaugeView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        primaryColor = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0xFF4FD1C5);
        color = primaryColor;
        int track = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF333333);
        int onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        int onVariant = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFAAAAAA);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeWidth(12 * density);
        trackPaint.setColor(track);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(12 * density);

        sweepPaint.setStyle(Paint.Style.FILL);

        pulsePaint.setStyle(Paint.Style.STROKE);
        pulsePaint.setStrokeWidth(2 * density);

        headPaint.setStyle(Paint.Style.FILL);

        scorePaint.setColor(onSurface);
        scorePaint.setTextAlign(Paint.Align.CENTER);
        scorePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        scorePaint.setTextSize(52 * density);

        captionPaint.setColor(onVariant);
        captionPaint.setTextAlign(Paint.Align.CENTER);
        captionPaint.setTextSize(13 * density);
    }

    public void setCaption(String text) {
        caption = text == null ? "" : text;
        invalidate();
    }

    public void setScore(int score, int targetColor, boolean animate) {
        int clamped = Math.max(0, Math.min(100, score));
        float target = clamped / 100f;
        if (scoreAnimator != null) scoreAnimator.cancel();
        hasScore = true;
        setContentDescription(clamped + "/100");
        if (!animate || AppPreferences.isReduceMotion(getContext())) {
            progress = target;
            color = targetColor;
            invalidate();
            return;
        }
        final float fromProgress = progress;
        final int fromColor = color;
        ArgbEvaluator evaluator = new ArgbEvaluator();
        scoreAnimator = ValueAnimator.ofFloat(0f, 1f);
        scoreAnimator.setDuration(MotionHelper.getDuration(getContext(), 800, 1100));
        scoreAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        scoreAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            progress = fromProgress + (target - fromProgress) * f;
            color = (int) evaluator.evaluate(f, fromColor, targetColor);
            invalidate();
        });
        scoreAnimator.start();
    }

    public void clearScore() {
        if (scoreAnimator != null) scoreAnimator.cancel();
        hasScore = false;
        progress = 0f;
        invalidate();
    }

    public void setScanProgress(int percent) {
        float target = Math.max(0, Math.min(100, percent)) / 100f;
        if (scanAnimator != null) scanAnimator.cancel();
        if (!isAttachedToWindow() || AppPreferences.isReduceMotion(getContext())) {
            scanProgress = target;
            refreshPercent();
            invalidate();
            return;
        }
        final float from = scanProgress;
        scanAnimator = ValueAnimator.ofFloat(from, target);
        scanAnimator.setDuration(420);
        scanAnimator.setInterpolator(new DecelerateInterpolator());
        scanAnimator.addUpdateListener(a -> {
            scanProgress = (float) a.getAnimatedValue();
            refreshPercent();
            invalidate();
        });
        scanAnimator.start();
    }

    private void refreshPercent() {
        int value = Math.round(scanProgress * 100f);
        if (value == percentValue) return;
        percentValue = value;
        percentText = NumberFormat.getPercentInstance().format(value / 100.0);
        setContentDescription(percentText);
    }

    public void setScanning(boolean value) {
        if (scanning == value) return;
        scanning = value;
        if (value) {
            if (scoreAnimator != null) scoreAnimator.cancel();
            progress = 0f;
            scanProgress = 0f;
            color = primaryColor;
            refreshPercent();
            startMotion();
        } else {
            if (scanAnimator != null) scanAnimator.cancel();
            stopMotion();
        }
        invalidate();
    }

    private void startMotion() {
        if (AppPreferences.isReduceMotion(getContext())) return;
        if (!isAttachedToWindow()) return;
        if (spinAnimator == null) {
            spinAnimator = ValueAnimator.ofFloat(0f, 1f);
            spinAnimator.setDuration(2200);
            spinAnimator.setInterpolator(new LinearInterpolator());
            spinAnimator.setRepeatCount(ValueAnimator.INFINITE);
            spinAnimator.addUpdateListener(a -> {
                spin = (float) a.getAnimatedValue();
                invalidate();
            });
        }
        if (pulseAnimator == null) {
            pulseAnimator = ValueAnimator.ofFloat(0f, 1f);
            pulseAnimator.setDuration(2000);
            pulseAnimator.setInterpolator(new LinearInterpolator());
            pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
            pulseAnimator.addUpdateListener(a -> pulse = (float) a.getAnimatedValue());
        }
        if (!spinAnimator.isStarted()) spinAnimator.start();
        if (!pulseAnimator.isStarted()) pulseAnimator.start();
    }

    private void stopMotion() {
        if (spinAnimator != null) spinAnimator.cancel();
        if (pulseAnimator != null) pulseAnimator.cancel();
        spin = 0f;
        pulse = 0f;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (scanning) startMotion();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (scoreAnimator != null) scoreAnimator.cancel();
        if (scanAnimator != null) scanAnimator.cancel();
        stopMotion();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = (int) (200 * density);
        int w = resolveSize(size, widthMeasureSpec);
        int h = resolveSize(size, heightMeasureSpec);
        int side = Math.min(w, h);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float stroke = trackPaint.getStrokeWidth();
        float radius = Math.min(w, h) / 2f - stroke - 4 * density;
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);

        if (scanning) {
            for (int i = 0; i < 2; i++) {
                float phase = (pulse + i * 0.5f) % 1f;
                float ring = radius + stroke / 2f + phase * 18 * density;
                pulsePaint.setColor(ColorUtils.setAlphaComponent(color, Math.round(90 * (1f - phase))));
                canvas.drawCircle(cx, cy, ring, pulsePaint);
            }
            drawSweep(canvas, cx, cy, radius - stroke - 6 * density);
        }

        canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE, false, trackPaint);

        if (scanning) {
            float sweep = SWEEP_ANGLE * scanProgress;
            arcPaint.setColor(color);
            if (sweep > 0.5f) canvas.drawArc(arcBounds, START_ANGLE, sweep, false, arcPaint);
            double angle = Math.toRadians(START_ANGLE + sweep);
            float hx = cx + (float) (radius * Math.cos(angle));
            float hy = cy + (float) (radius * Math.sin(angle));
            float wave = (float) (0.5 + 0.5 * Math.sin(pulse * Math.PI * 2));
            headPaint.setColor(ColorUtils.setAlphaComponent(color, 70));
            canvas.drawCircle(hx, hy, stroke * (1.2f + 0.5f * wave), headPaint);
            headPaint.setColor(color);
            canvas.drawCircle(hx, hy, stroke * 0.62f, headPaint);
        } else if (hasScore && progress > 0f) {
            arcPaint.setColor(color);
            canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE * progress, false, arcPaint);
        }

        String text;
        if (scanning) text = percentText;
        else text = hasScore ? NumberFormat.getInstance().format(Math.round(progress * 100f)) : "\u2014";
        Paint.FontMetrics metrics = scorePaint.getFontMetrics();
        float textY = cy - (metrics.ascent + metrics.descent) / 2f - 6 * density;
        canvas.drawText(text, cx, textY, scorePaint);
        if (!caption.isEmpty()) canvas.drawText(caption, cx, textY + 28 * density, captionPaint);
    }

    private void drawSweep(Canvas canvas, float cx, float cy, float inner) {
        if (inner <= 0) return;
        if (sweepShader == null || sweepColor != color || sweepCx != cx || sweepCy != cy) {
            sweepColor = color;
            sweepCx = cx;
            sweepCy = cy;
            sweepShader = new SweepGradient(cx, cy,
                    new int[]{
                            ColorUtils.setAlphaComponent(color, 0),
                            ColorUtils.setAlphaComponent(color, 0),
                            ColorUtils.setAlphaComponent(color, 110)
                    },
                    new float[]{0f, 0.55f, 1f});
            sweepPaint.setShader(sweepShader);
        }
        int save = canvas.save();
        canvas.rotate(spin * 360f, cx, cy);
        canvas.drawCircle(cx, cy, inner, sweepPaint);
        canvas.restoreToCount(save);
    }
}
