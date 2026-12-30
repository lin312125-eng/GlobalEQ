package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** 通用横向滑杆：支持任意范围/步进、渐变填充、可选中点（0 刻度） */
public class HSlider extends View {
    public interface Listener {
        default void onStart() {
        }

        void onValue(float value, boolean committed, boolean tick);
    }

    private float min = -12f, max = 6f, step = 0.5f, value = 0f;
    private float center = 0f;
    private boolean hasCenter = true;
    private Listener listener;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean dragging;
    private float downX, downY;
    private int slop;

    public HSlider(Context c) {
        super(c);
        slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
        trackPaint.setColor(0x26FFFFFF);
        thumbPaint.setColor(0xFFFFFFFF);
        corePaint.setColor(0xFF37E6D3);
        tickPaint.setColor(0x55FFFFFF);
        tickPaint.setStrokeWidth(dp(1.5f));
        shadowPaint.setColor(0x33000000);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setRange(float min, float max, float step) {
        this.min = min;
        this.max = max;
        this.step = step;
        invalidate();
    }

    public void setCenter(float center, boolean enabled) {
        this.center = center;
        this.hasCenter = enabled;
        invalidate();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public float getValue() {
        return value;
    }

    public void setValue(float v) {
        value = Config.clamp(snap(v), min, max);
        invalidate();
    }

    private float snap(float v) {
        if (step <= 0f) return v;
        return Math.round(v / step) * step;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        super.onMeasure(wSpec, hSpec);
        setMeasuredDimension(getMeasuredWidth(), (int) dp(40));
    }

    private float xToValue(float x) {
        float pad = dp(14);
        float w = getWidth() - 2 * pad;
        if (w <= 0) return min;
        float t = (x - pad) / w;
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        return min + (max - min) * t;
    }

    private float valueToX(float v) {
        float pad = dp(14);
        float w = getWidth() - 2 * pad;
        float t = (v - min) / (max - min);
        return pad + w * t;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cy = getHeight() / 2f;
        float th = dp(7);
        float pad = dp(14);
        float left = pad, right = getWidth() - pad;

        // 轨道（随主题变化，浅色下也能看清）
        trackPaint.setColor(Glass.light ? 0x1C000000 : 0x26FFFFFF);
        tickPaint.setColor(Glass.light ? 0x33000000 : 0x55FFFFFF);
        r.set(left, cy - th / 2, right, cy + th / 2);
        canvas.drawRoundRect(r, th / 2, th / 2, trackPaint);

        // 填充：居中则从中心向两侧，否则从左端
        float xv = valueToX(value);
        float baseX = hasCenter ? valueToX(Config.clamp(center, min, max)) : left;
        float fl = Math.min(baseX, xv), fr = Math.max(baseX, xv);
        if (fr - fl < dp(3)) fr = fl + dp(3);
        fillPaint.setShader(new LinearGradient(left, 0, right, 0,
                Glass.accent, Glass.accent2, Shader.TileMode.CLAMP));
        r.set(fl, cy - th / 2, fr, cy + th / 2);
        canvas.drawRoundRect(r, th / 2, th / 2, fillPaint);

        // 中心刻度
        if (hasCenter) {
            float cx = valueToX(Config.clamp(center, min, max));
            canvas.drawLine(cx, cy - dp(9), cx, cy + dp(9), tickPaint);
        }

        // 滑块
        boolean active = Math.abs(value - (hasCenter ? center : min)) > 0.001f;
        shadowPaint.setColor(Glass.light ? 0x26000000 : 0x55000000);
        canvas.drawCircle(xv, cy + dp(1.2f), dp(11.5f), shadowPaint);
        canvas.drawCircle(xv, cy, dp(11f), thumbPaint);
        corePaint.setColor(active ? Glass.accent : (Glass.light ? 0xFF9AA5BF : 0xFFB9C2DC));
        canvas.drawCircle(xv, cy, dp(4.4f), corePaint);
        if (dragging) {
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setColor(Glass.withAlpha(Glass.accent, 0.25f));
            canvas.drawCircle(xv, cy, dp(17f), glow);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            // 只记录起点：等确认是横向拖动后才接管触摸，避免抢走列表的纵向滚动
            dragging = false;
            if (listener != null) listener.onStart();
            downX = e.getX();
            downY = e.getY();
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float dx = e.getX() - downX;
            float dy = e.getY() - downY;
            if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (dragging) {
                update(xToValue(e.getX()), false);
                invalidate();
            }
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float dx = e.getX() - downX;
            float dy = e.getY() - downY;
            if (dragging) {
                dragging = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                if (listener != null) listener.onValue(value, true, false);
                invalidate();
            } else if (Math.abs(dx) <= slop && Math.abs(dy) <= slop) {
                // 视为点击：直接把滑块移到点击位置
                update(xToValue(e.getX()), false);
                if (listener != null) listener.onValue(value, true, false);
                invalidate();
            }
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (dragging) {
                dragging = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                if (listener != null) listener.onValue(value, true, false);
                invalidate();
            }
            return true;
        }
        return super.onTouchEvent(e);
    }

    private void update(float raw, boolean committed) {
        float v = Config.clamp(snap(raw), min, max);
        boolean tick = Math.abs(v - value) > 0.0001f;
        value = v;
        invalidate();
        if (listener != null) listener.onValue(v, committed, tick);
    }
}