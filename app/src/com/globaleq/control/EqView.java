package com.globaleq.control;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** 15 段垂直均衡器滑块视图：渐变填充 + 白色滑块 + 数值/频率标签，支持拖动与双击归零 */
public class EqView extends View {
    public interface Listener {
        void onGainChanged(int index, float db, boolean committed);
    }

    public static final int BANDS = Config.BANDS;
    public static final float RANGE_DB = 12f;
    public static final String[] FREQ_LABELS = {"25", "40", "63", "100", "160", "250", "400", "630",
            "1k", "1.6k", "2.5k", "4k", "6.3k", "10k", "16k"};

    private final float[] gains = new float[BANDS];
    private Listener listener;

    private final Paint bgTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint freqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();

    private float trackTop, trackBottom, zeroY, colW, padH;
    private int active = -1;
    private long lastTapTime = 0;
    private int lastTapIndex = -1;
    private ValueAnimator animator;

    private final int colorAccent;
    private final int colorDim;

    public EqView(Context c) {
        super(c);
        bgTrack.setColor(Glass.light ? 0x1A000000 : 0x24FFFFFF);
        thumbPaint.setColor(Color.WHITE);
        colorAccent = Glass.accent;
        colorDim = Glass.light ? 0xFF6B7794 : 0xFF7C86A6;
        thumbCore.setColor(colorAccent);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sp(8.5f));
        textPaint.setFakeBoldText(true);
        freqPaint.setTextAlign(Paint.Align.CENTER);
        freqPaint.setTextSize(sp(8.5f));
        freqPaint.setColor(colorDim);
        zeroLine.setColor(Glass.light ? 0x22000000 : 0x16FFFFFF);
        zeroLine.setStrokeWidth(dp(1));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public float[] getGains() {
        return gains.clone();
    }

    public void setGains(float[] g) {
        if (animator != null) animator.cancel();
        for (int i = 0; i < BANDS; i++) gains[i] = i < g.length ? g[i] : 0f;
        invalidate();
    }

    public void setGainsAnimated(float[] target) {
        if (animator != null) animator.cancel();
        final float[] start = gains.clone();
        final float[] tgt = new float[BANDS];
        for (int i = 0; i < BANDS; i++) tgt[i] = i < target.length ? target[i] : 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(260);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                for (int i = 0; i < BANDS; i++) gains[i] = start[i] + (tgt[i] - start[i]) * t;
                invalidate();
            }
        });
        animator.start();
    }

    private void computeGeometry() {
        padH = dp(2);
        float topLabel = dp(22);
        float bottomLabel = dp(24);
        trackTop = topLabel;
        trackBottom = getHeight() - bottomLabel;
        zeroY = (trackTop + trackBottom) / 2f;
        colW = (getWidth() - 2 * padH) / BANDS;
    }

    private float yForGain(float db) {
        float half = (trackBottom - trackTop) / 2f;
        return zeroY - (db / RANGE_DB) * half;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        computeGeometry();
        fillPaint.setShader(new LinearGradient(0, trackTop, 0, trackBottom,
                Glass.accent2, colorAccent, Shader.TileMode.CLAMP));
        float tw = Math.max(dp(4), Math.min(dp(7), colW * 0.32f));
        float radius = tw / 2f;

        canvas.drawLine(dp(4), zeroY, getWidth() - dp(4), zeroY, zeroLine);

        for (int i = 0; i < BANDS; i++) {
            float cx = padH + colW * (i + 0.5f);
            float g = gains[i];
            float yv = yForGain(g);

            tmpRect.set(cx - tw / 2f, trackTop, cx + tw / 2f, trackBottom);
            canvas.drawRoundRect(tmpRect, radius, radius, bgTrack);

            if (Math.abs(g) > 0.01f) {
                float top = Math.min(yv, zeroY);
                float bottom = Math.max(yv, zeroY);
                if (bottom - top < dp(6)) {
                    if (yv < zeroY) top = bottom - dp(6); else bottom = top + dp(6);
                }
                tmpRect.set(cx - tw / 2f, top, cx + tw / 2f, bottom);
                canvas.drawRoundRect(tmpRect, radius, radius, fillPaint);
            }

            float thumbR = Math.max(dp(5.5f), Math.min(dp(9f), colW * 0.36f));
            canvas.drawCircle(cx, yv, thumbR, thumbPaint);
            thumbCore.setColor(Math.abs(g) > 0.01f ? colorAccent : 0xFFB9C2DC);
            canvas.drawCircle(cx, yv, thumbR * 0.42f, thumbCore);

            textPaint.setColor(Math.abs(g) > 0.01f ? colorAccent : colorDim);
            String val = Math.abs(g) < 0.01f ? "0" : String.format("%+.1f", g);
            canvas.drawText(val, cx, dp(13), textPaint);

            canvas.drawText(FREQ_LABELS[i], cx, getHeight() - dp(5), freqPaint);
        }
    }

    private int columnAt(float x) {
        int idx = (int) ((x - padH) / colW);
        if (idx < 0) idx = 0;
        if (idx >= BANDS) idx = BANDS - 1;
        return idx;
    }

    private float dbAt(float y) {
        float half = (trackBottom - trackTop) / 2f;
        float db = (zeroY - y) / half * RANGE_DB;
        if (db > RANGE_DB) db = RANGE_DB;
        if (db < -RANGE_DB) db = -RANGE_DB;
        return Math.round(db * 2f) / 2f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        computeGeometry();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                active = columnAt(e.getX());
                long now = System.currentTimeMillis();
                if (active == lastTapIndex && now - lastTapTime < 300) {
                    gains[active] = 0f;
                    invalidate();
                    if (listener != null) listener.onGainChanged(active, 0f, true);
                    lastTapIndex = -1;
                    active = -1;
                    return true;
                }
                lastTapTime = now;
                lastTapIndex = active;
                getParent().requestDisallowInterceptTouchEvent(true);
                updateFromTouch(e.getY(), false);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (active >= 0) {
                    int ni = columnAt(e.getX());
                    if (ni != active) active = ni;
                    updateFromTouch(e.getY(), false);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (active >= 0) {
                    updateFromTouch(e.getY(), true);
                    active = -1;
                }
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void updateFromTouch(float y, boolean committed) {
        if (active < 0) return;
        float db = dbAt(y);
        if (Math.abs(db - gains[active]) > 0.001f || committed) {
            gains[active] = db;
            invalidate();
            if (listener != null) listener.onGainChanged(active, db, committed);
        }
    }
}