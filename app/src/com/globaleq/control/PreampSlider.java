package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** 水平滑块：前级增益 (-12dB ~ +6dB)，中点刻度对应 0 dB */
public class PreampSlider extends View {
    public interface Listener {
        void onValueChanged(float db, boolean committed);
    }

    public static final float MIN_DB = -12f;
    public static final float MAX_DB = 6f;

    private float value = 0f;
    private Listener listener;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbCore = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float left, right;
    private boolean dragging = false;

    public PreampSlider(Context c) {
        super(c);
        bgPaint.setColor(0x24FFFFFF);
        thumbPaint.setColor(Color.WHITE);
        thumbCore.setColor(0xFF37E6D3);
        zeroPaint.setColor(0x33FFFFFF);
        zeroPaint.setStrokeWidth(dp(1.5f));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), (int) dp(44));
    }

    public float getValue() {
        return value;
    }

    public void setValue(float v) {
        value = clamp(v);
        invalidate();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    private float clamp(float v) {
        if (v < MIN_DB) v = MIN_DB;
        if (v > MAX_DB) v = MAX_DB;
        return Math.round(v * 2f) / 2f;
    }

    private float xForValue(float v) {
        float t = (v - MIN_DB) / (MAX_DB - MIN_DB);
        return left + t * (right - left);
    }

    private float valueForX(float x) {
        float t = (x - left) / (right - left);
        return clamp(MIN_DB + t * (MAX_DB - MIN_DB));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cy = getHeight() / 2f;
        left = dp(14);
        right = getWidth() - dp(14);
        float th = dp(8);

        // 轨道
        rect.set(left, cy - th / 2f, right, cy + th / 2f);
        canvas.drawRoundRect(rect, th / 2f, th / 2f, bgPaint);

        // 0 dB 刻度
        float zx = xForValue(0f);
        canvas.drawLine(zx, cy - dp(9), zx, cy + dp(9), zeroPaint);

        // 填充：从 0 到当前值
        float xv = xForValue(value);
        if (Math.abs(value) > 0.01f) {
            float l = Math.min(zx, xv), r = Math.max(zx, xv);
            fillPaint.setShader(new LinearGradient(left, 0, right, 0, 0xFF37E6D3, 0xFF8A7BFF, Shader.TileMode.CLAMP));
            rect.set(l, cy - th / 2f, r, cy + th / 2f);
            canvas.drawRoundRect(rect, th / 2f, th / 2f, fillPaint);
        }

        // 滑块
        canvas.drawCircle(xv, cy, dp(10f), thumbPaint);
        canvas.drawCircle(xv, cy, dp(4.2f), thumbCore);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                update(e.getX(), false);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) update(e.getX(), false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    update(e.getX(), true);
                    dragging = false;
                }
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void update(float x, boolean committed) {
        float nv = valueForX(x);
        if (Math.abs(nv - value) > 0.001f || committed) {
            value = nv;
            invalidate();
            if (listener != null) listener.onValueChanged(value, committed);
        }
    }
}