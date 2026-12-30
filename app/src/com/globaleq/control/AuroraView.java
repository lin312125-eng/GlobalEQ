package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** 动态极光背景：多团柔光缓慢流动（可关闭动画），支持深色 / 浅色 / 纯黑 OLED / 随时间主题 */
public class AuroraView extends View {
    private final Paint base = new Paint();
    private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint veil = new Paint();
    private long t0 = System.currentTimeMillis();
    private boolean running;

    public AuroraView(Context c) {
        super(c);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    private void tick() {
        if (!running) return;
        invalidate();
        postDelayed(new Runnable() {
            @Override
            public void run() {
                tick();
            }
        }, 50);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        tick();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    private static int alphaOf(int color, float a) {
        int al = Math.round(255 * Config.clamp(a, 0f, 1f));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        boolean motion = Prefs.auroraMotion(getContext());
        double t = motion ? (System.currentTimeMillis() - t0) / 1000.0 : 0.0;

        if (Glass.light) base.setColor(0xFFF4F5F8);
        else if (Glass.oled) base.setColor(0xFF000000);
        else base.setColor(0xFF0B0D12);
        canvas.drawRect(0, 0, w, h, base);

        float k = Glass.oled ? 0.25f : 1f;
        float amp = w * 0.06f;
        if (Glass.light) {
            /* 浅色：只用很淡的壁纸色温做底纹，安静、不抢内容 */
            drawBlob(canvas, w * 0.10f + (float) Math.sin(t * 0.23) * amp, h * 0.04f, w * 0.95f, alphaOf(Glass.bgA, 0.75f));
            drawBlob(canvas, w * 0.95f + (float) Math.cos(t * 0.17) * amp, h * 0.20f, w * 0.85f, alphaOf(Glass.bgB, 0.70f));
            drawBlob(canvas, w * 0.08f + (float) Math.sin(t * 0.15 + 1.7) * amp, h * 0.95f, w * 0.85f, alphaOf(Glass.bgC, 0.65f));
        } else {
            drawBlob(canvas, w * 0.10f + (float) Math.sin(t * 0.23) * amp, h * 0.05f + (float) Math.cos(t * 0.19) * amp,
                    w * 0.95f, alphaOf(Glass.accent, 0.22f * k));
            drawBlob(canvas, w * 0.95f + (float) Math.cos(t * 0.17) * amp, h * 0.24f + (float) Math.sin(t * 0.21) * amp,
                    w * 0.90f, alphaOf(Glass.accent2, 0.18f * k));
            drawBlob(canvas, w * 0.08f + (float) Math.sin(t * 0.15 + 1.7) * amp, h * 0.88f + (float) Math.cos(t * 0.18) * amp,
                    w * 0.85f, alphaOf(Glass.accent3, 0.14f * k));
        }

        if (Glass.light) {
            veil.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0x00FFFFFF, 0x00000000, 0x00000000, 0x00000000}, null, Shader.TileMode.CLAMP));
        } else {
            veil.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0x33000000, 0x00000000, 0x00000000, 0x66000000}, null, Shader.TileMode.CLAMP));
        }
        canvas.drawRect(0, 0, w, h, veil);
    }

    private void drawBlob(Canvas canvas, float cx, float cy, float radius, int color) {
        int outer = color & 0x00FFFFFF;
        blob.setShader(new RadialGradient(cx, cy, Math.max(1f, radius),
                new int[]{color, outer}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, blob);
    }
}