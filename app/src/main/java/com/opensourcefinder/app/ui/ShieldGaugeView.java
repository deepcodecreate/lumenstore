package com.opensourcefinder.app.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

public class ShieldGaugeView extends View {
    private static final float START_ANGLE = 135f;
    private static final float SWEEP_ANGLE = 270f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint radarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulsePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private final RectF radarBounds = new RectF();
    private final float density;

    private float progress;
    private int color;
    private boolean hasScore;
    private boolean scanning;
    private float spin;
    private float pulse;
    private String caption = "";
    private ValueAnimator scoreAnimator;
    private ValueAnimator spinAnimator;
    private ValueAnimator pulseAnimator;

    public ShieldGaugeView(Context context) {
        this(context, null);
    }

    public ShieldGaugeView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        color = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0xFF4FD1C5);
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

        radarPaint.setStyle(Paint.Style.STROKE);
        radarPaint.setStrokeCap(Paint.Cap.ROUND);
        radarPaint.setStrokeWidth(3 * density);

        pulsePaint.setStyle(Paint.Style.STROKE);
        pulsePaint.setStrokeWidth(2 * density);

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

    public void setScanning(boolean value) {
        if (scanning == value) return;
        scanning = value;
        if (value) {
            if (scoreAnimator != null) scoreAnimator.cancel();
            progress = 0f;
            startMotion();
        } else {
            stopMotion();
        }
        invalidate();
    }

    private void startMotion() {
        if (AppPreferences.isReduceMotion(getContext())) return;
        if (!isAttachedToWindow()) return;
        if (spinAnimator == null) {
            spinAnimator = ValueAnimator.ofFloat(0f, 1f);
            spinAnimator.setDuration(1600);
            spinAnimator.setInterpolator(new LinearInterpolator());
            spinAnimator.setRepeatCount(ValueAnimator.INFINITE);
            spinAnimator.addUpdateListener(a -> {
                spin = (float) a.getAnimatedValue();
                invalidate();
            });
        }
        if (pulseAnimator == null) {
            pulseAnimator = ValueAnimator.ofFloat(0f, 1f);
            pulseAnimator.setDuration(1400);
            pulseAnimator.setInterpolator(new DecelerateInterpolator());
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
            float ringRadius = radius + stroke / 2f + pulse * 10 * density;
            pulsePaint.setColor(ColorUtils.setAlphaComponent(color, Math.round(90 * (1f - pulse))));
            canvas.drawCircle(cx, cy, ringRadius, pulsePaint);
        }

        canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE, false, trackPaint);

        if (hasScore && progress > 0f) {
            arcPaint.setColor(color);
            canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE * progress, false, arcPaint);
        }

        if (scanning) {
            float inner = radius - stroke - 10 * density;
            radarBounds.set(cx - inner, cy - inner, cx + inner, cy + inner);
            radarPaint.setColor(ColorUtils.setAlphaComponent(color, 220));
            int save = canvas.save();
            canvas.rotate(spin * 360f, cx, cy);
            canvas.drawArc(radarBounds, -90f, 70f, false, radarPaint);
            radarPaint.setColor(ColorUtils.setAlphaComponent(color, 90));
            canvas.drawArc(radarBounds, -150f, 60f, false, radarPaint);
            canvas.restoreToCount(save);
        }

        String text = hasScore ? String.valueOf(Math.round(progress * 100f)) : "\u2014";
        Paint.FontMetrics metrics = scorePaint.getFontMetrics();
        float textY = cy - (metrics.ascent + metrics.descent) / 2f - 6 * density;
        if (!scanning) canvas.drawText(text, cx, textY, scorePaint);
        if (!caption.isEmpty()) {
            float captionY = scanning ? cy - (captionPaint.ascent() + captionPaint.descent()) / 2f
                    : textY + 28 * density;
            canvas.drawText(caption, cx, captionY, captionPaint);
        }
    }
}
