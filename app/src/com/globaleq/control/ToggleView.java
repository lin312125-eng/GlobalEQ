package com.globaleq.control;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/** 自定义玻璃质感滑动开关：支持长按临时直通（A/B 对比） */
public class ToggleView extends View {
    public interface OnChanged {
        void onChanged(boolean checked);
    }

    public interface OnHold {
        void onHoldStart();

        void onHoldEnd();
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final int trackOff = 0x33FFFFFF;
    private final LinearGradient onShader;
    private boolean checked = false;
    private float anim = 0f;
    private OnChanged listener;
    private OnHold holdListener;
    private ValueAnimator animator;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean down;
    private boolean holding;
    private float downX, downY;
    private final Runnable holdRunnable = new Runnable() {
        @Override
        public void run() {
            if (down && !holding) {
                holding = true;
                if (holdListener != null) holdListener.onHoldStart();
                invalidate();
            }
        }
    };

    public ToggleView(Context c) {
        super(c);
        setClickable(true);
        onShader = new LinearGradient(0, 0, dp(54), 0,
                new int[]{Glass.accent, Glass.accent2, Glass.accent3},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        knobPaint.setColor(Color.WHITE);
        glowPaint.setColor(Glass.withAlpha(Glass.accent, 0.33f));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dp(1.2f));
        strokePaint.setColor(0x55FFFFFF);
        dotPaint.setColor(Glass.accent);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension((int) dp(56), (int) dp(34));
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean b) {
        if (checked == b) return;
        checked = b;
        anim = b ? 1f : 0f;
        invalidate();
    }

    public void setCheckedAnimated(boolean b) {
        if (checked == b) return;
        checked = b;
        animateTo(b ? 1f : 0f);
    }

    public void setOnChanged(OnChanged l) {
        listener = l;
    }

    public void setOnHold(OnHold l) {
        holdListener = l;
    }

    private void animateTo(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(anim, target);
        animator.setDuration(200);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                anim = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                holding = false;
                downX = e.getX();
                downY = e.getY();
                handler.postDelayed(holdRunnable, 330);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (down && !holding && (Math.abs(e.getX() - downX) > dp(12) || Math.abs(e.getY() - downY) > dp(12))) {
                    cancelHold();
                    down = false;
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasHolding = holding;
                cancelHold();
                down = false;
                if (wasHolding) {
                    holding = false;
                    if (holdListener != null) holdListener.onHoldEnd();
                    invalidate();
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    checked = !checked;
                    animateTo(checked ? 1f : 0f);
                    performClick();
                    if (listener != null) listener.onChanged(checked);
                }
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void cancelHold() {
        handler.removeCallbacks(holdRunnable);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float th = dp(32);
        float top = (h - th) / 2f;
        trackRect.set(dp(2), top, w - dp(2), top + th);
        float r = th / 2f;

        if (anim > 0.01f) {
            trackPaint.setShader(onShader);
            trackPaint.setAlpha((int) (255 * Math.min(1f, anim * 1.25f)));
        } else {
            trackPaint.setShader(null);
            trackPaint.setColor(Glass.light ? 0xFFD8DDE7 : 0xFF343B49);
        }
        strokePaint.setColor(Glass.light ? 0x141E38 : 0x3A4656);
        canvas.drawRoundRect(trackRect, r, r, trackPaint);
        canvas.drawRoundRect(trackRect, r, r, strokePaint);

        float kr = dp(12f);
        float pad = dp(4f);
        float cx = dp(2) + pad + kr + anim * (w - 2 * dp(2) - 2 * pad - 2 * kr);
        float cy = h / 2f;
        glowPaint.setAlpha((int) (80 * anim));
        canvas.drawCircle(cx, cy, kr + dp(3.5f), glowPaint);
        canvas.drawCircle(cx, cy, kr, knobPaint);
        if (checked) {
            canvas.drawCircle(cx, cy, kr * 0.4f, dotPaint);
        }
    }
}