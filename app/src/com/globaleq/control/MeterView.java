package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** 实时电平表：左右声道峰值条 + 压缩器增益衰减条 + 削波指示灯 */
public class MeterView extends View {
    private float pl, pr, rms, gr;
    private int clips;
    private int lastClips;
    private float clipFlash;
    private boolean active;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint led = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public MeterView(Context c) {
        super(c);
        track.setColor(Glass.light ? 0x20000000 : 0x24FFFFFF);
        text.setTextSize(dp(9f));
        text.setColor(Glass.dimColor);
        text.setFakeBoldText(true);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        super.onMeasure(wSpec, hSpec);
        setMeasuredDimension(getMeasuredWidth(), (int) dp(58));
    }

    public void update(float pl, float pr, float rms, float grDb, int clipsTotal) {
        this.pl = pl;
        this.pr = pr;
        this.rms = rms;
        this.gr = grDb;
        if (clipsTotal > lastClips) clipFlash = 1f;
        lastClips = clipsTotal;
        this.clips = clipsTotal;
        active = pl > 0.0005f || pr > 0.0005f;
        postInvalidate();
    }

    private float level(float peak) {
        // -54 dB .. 0 dB -> 0..1
        double db = 20.0 * Math.log10(Math.max(peak, 1e-5));
        return Config.clamp((float) ((db + 54.0) / 54.0), 0f, 1f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float pad = dp(0);
        float barH = dp(9);
        float gap = dp(6);
        float top = dp(2);
        float labelW = dp(18);
        float rightReserve = dp(76);

        track.setColor(Glass.light ? 0x22000000 : 0x24FFFFFF);
        for (int row = 0; row < 2; row++) {
            float y = top + row * (barH + gap);
            float lv = level(row == 0 ? pl : pr);
            r.set(pad, y, w - rightReserve, y + barH);
            canvas.drawRoundRect(r, barH / 2, barH / 2, track);
            if (lv > 0.005f) {
                bar.setShader(new LinearGradient(pad, 0, w - rightReserve, 0,
                        new int[]{Glass.accent, Glass.accent2, 0xFFFFD166, 0xFFFF5C7A},
                        new float[]{0f, 0.55f, 0.82f, 1f}, Shader.TileMode.CLAMP));
                r.set(pad, y, pad + (w - rightReserve - pad) * lv, y + barH);
                canvas.drawRoundRect(r, barH / 2, barH / 2, bar);
            }
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(Glass.dimColor);
            canvas.drawText(row == 0 ? "L" : "R", w - rightReserve + dp(6), y + barH - dp(1), text);
        }

        // 右侧：GR 数值 + 削波灯
        float xr = w - dp(58);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(gr > 0.3f ? 0xFFFFD166 : Glass.dimColor);
        canvas.drawText(String.format(java.util.Locale.US, "GR %.1f", gr), xr, top + barH, text);
        text.setColor(active ? Glass.subColor : Glass.dimColor);
        canvas.drawText(String.format(java.util.Locale.US, "%.0f dB", rms > 1e-5 ? 20 * Math.log10(rms) : -99.0),
                xr, top + barH + gap + barH, text);

        // 削波灯
        if (clipFlash > 0.01f) {
            led.setColor(Glass.withAlpha(0xFFFF5C7A, 0.35f + 0.65f * clipFlash));
            clipFlash *= 0.92f;
            if (clipFlash < 0.08f) clipFlash = 0f;
            postInvalidateDelayed(60);
        } else {
            led.setColor(Glass.light ? 0x22000000 : 0x2AFFFFFF);
        }
        canvas.drawCircle(w - dp(10), dp(10), dp(5), led);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Glass.dimColor);
        text.setTextSize(dp(7f));
        canvas.drawText("CLIP", w - dp(10), dp(24), text);
        text.setTextSize(dp(9f));
    }
}