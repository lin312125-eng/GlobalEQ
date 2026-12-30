package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** 24 段对数频谱柱状图（带渐变与倒影） */
public class SpectrumView extends View {
    private final float[] shown = new float[24];
    private final float[] target = new float[24];
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cap = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refl = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public SpectrumView(Context c) {
        super(c);
        text.setColor(Glass.dimColor);
        text.setTextSize(dp(8f));
        text.setTextAlign(Paint.Align.LEFT);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        super.onMeasure(wSpec, hSpec);
        setMeasuredDimension(getMeasuredWidth(), (int) dp(150));
    }

    public void update(int[] spec) {
        for (int i = 0; i < target.length; i++) {
            float v = (spec != null && i < spec.length) ? spec[i] / 1000f : 0f;
            target[i] = Config.clamp(v, 0f, 1f);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float top = dp(6), bottom = h - dp(26);
        float gap = dp(3.5f);
        float bw = (w - gap * (target.length - 1)) / target.length;
        if (bw <= 1f) return;

        bar.setShader(new LinearGradient(0, top, 0, bottom,
                new int[]{Glass.accent3, Glass.accent2, Glass.accent, 0xFFB8F5FF},
                new float[]{0f, 0.38f, 0.75f, 1f}, Shader.TileMode.CLAMP));

        for (int i = 0; i < target.length; i++) {
            // 平滑上升 / 快速回落
            if (target[i] > shown[i]) shown[i] += (target[i] - shown[i]) * 0.45f;
            else shown[i] += (target[i] - shown[i]) * 0.16f;
            float v = Config.clamp(shown[i], 0f, 1f);
            float x = i * (bw + gap);
            float bh = Math.max(dp(2), (bottom - top) * v);
            r.set(x, bottom - bh, x + bw, bottom);
            bar.setAlpha(235);
            canvas.drawRoundRect(r, dp(3), dp(3), bar);
            cap.setColor(Color.WHITE);
            cap.setAlpha(190);
            canvas.drawRoundRect(x, bottom - bh - dp(1.6f), x + bw, bottom - bh + dp(0.8f), dp(2), dp(2), cap);
            // 倒影
            refl.setColor(Glass.withAlpha(Glass.accent, 0.16f));
            r.set(x, bottom + dp(2), x + bw, bottom + dp(2) + bh * 0.28f);
            canvas.drawRoundRect(r, dp(3), dp(3), refl);
        }
        // 频率刻度
        float ty = h - dp(6);
        canvas.drawText("20", 0, ty, text);
        text.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("200", w * 0.33f, ty, text);
        canvas.drawText("2k", w * 0.66f, ty, text);
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("20k Hz", w, ty, text);
        text.setTextAlign(Paint.Align.LEFT);

        boolean still = false;
        for (int i = 0; i < target.length; i++) {
            if (Math.abs(target[i] - shown[i]) > 0.004f) still = true;
        }
        if (still) postInvalidateDelayed(40);
    }
}