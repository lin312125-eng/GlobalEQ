package com.globaleq.control;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.widget.RemoteViews;

/** 桌面 2×2 小组件：预设名 + 实时曲线预览 + 开关状态；点按一键开关 */
public class EqWidget extends AppWidgetProvider {

    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        ComponentName cn = new ComponentName(c, EqWidget.class);
        int[] ids = m.getAppWidgetIds(cn);
        RemoteViews rv = build(c);
        for (int id : ids) {
            m.updateAppWidget(id, rv);
        }
    }

    private static RemoteViews build(Context c) {
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget_eq);
        Intent i = new Intent(c, EqWidget.class).setAction(Engine.ACTION_WIDGET_TOGGLE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.widget_root, pi);
        try {
            rv.setImageViewBitmap(R.id.widget_img, render(c));
        } catch (Throwable ignore) {
        }
        return rv;
    }

    private static Bitmap render(Context c) {
        Config cfg = Config.parse(Engine.readConfig());
        int W = 360, H = 360;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // 背景：深色柔光渐变
        RectF full = new RectF(0, 0, W, H);
        p.setShader(new LinearGradient(0, 0, W, H,
                new int[]{0xF2121A2C, 0xF20B1120, 0xF2080C18}, null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(full, 56, 56, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setColor(0x38FFFFFF);
        cv.drawRoundRect(new RectF(2, 2, W - 2, H - 2), 54, 54, p);
        p.setStyle(Paint.Style.FILL);

        // 标题
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setTextSize(34f);
        p.setColor(0xFFF4F7FF);
        cv.drawText("GlobalEQ", 34, 58, p);

        int m = cfg.matchPreset();
        String preset = c.getResources().getConfiguration().getLocales().get(0).getLanguage().startsWith("en")
                ? Config.PRESET_NAMES_EN[m] : Config.PRESET_NAMES[m];
        p.setTextSize(26f);
        p.setColor(cfg.enabled ? 0xFF37E6D3 : 0xFF8C96B8);
        cv.drawText((cfg.enabled ? "● " : "○ ") + preset, 34, 100, p);

        // 曲线区域
        float left = 30, right = W - 30, top = 140, bottom = 280;
        float cy = (top + bottom) / 2f;
        p.setStrokeWidth(2f);
        p.setColor(0x22FFFFFF);
        cv.drawLine(left, cy, right, cy, p);
        Path line = new Path();
        Path fill = new Path();
        int n = 60;
        float[] xs = new float[n], ys = new float[n];
        float preamp = cfg.enabled ? cfg.preamp : 0f;
        for (int i = 0; i < n; i++) {
            double f = 40.0 * Math.pow(200.0, i / (double) (n - 1));
            double db = preamp + curveDb(cfg, f);
            if (db > 12) db = 12;
            if (db < -12) db = -12;
            xs[i] = left + (right - left) * i / (float) (n - 1);
            ys[i] = cy - (float) (db / 12.0) * (bottom - top) / 2f;
        }
        fill.moveTo(xs[0], bottom);
        for (int i = 0; i < n; i++) fill.lineTo(xs[i], ys[i]);
        fill.lineTo(xs[n - 1], bottom);
        fill.close();
        p.setShader(new LinearGradient(0, top, 0, bottom, 0x6637E6D3, 0x0D8A7BFF, Shader.TileMode.CLAMP));
        cv.drawPath(fill, p);
        p.setShader(null);
        line.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) line.lineTo(xs[i], ys[i]);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setShader(new LinearGradient(left, 0, right, 0, new int[]{0xFF37E6D3, 0xFF8A7BFF, 0xFFFF7AC6}, null, Shader.TileMode.CLAMP));
        cv.drawPath(line, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);

        // 底部状态
        p.setTextSize(24f);
        p.setColor(0xFFA7B0CE);
        cv.drawText(cfg.enabled ? "全局音效已开启 · 点按切换" : "已关闭（直通） · 点按开启", 34, H - 28, p);
        return bmp;
    }

    private static double curveDb(Config c, double f) {
        double db = 0.0;
        final double SR = 48000.0;
        if (c.highpass >= 10f) db += bqDb(f, highpass(c.highpass), SR);
        db += bqDb(f, shelf(120f, c.lowShelf, false), SR);
        for (int i = 0; i < Config.BANDS; i++) {
            db += bqDb(f, peaking(Config.BAND_HZ[i], c.bands[i], 1.4f), SR);
        }
        db += bqDb(f, shelf(6000f, c.highShelf, true), SR);
        if (c.vocal > 0.05f) db += bqDb(f, peaking(2800f, c.vocal, 1.0f), SR);
        return db;
    }

    private static double bqDb(double f, double[] k, double SR) {
        if (k == null) return 0.0;
        double w = 2.0 * Math.PI * f / SR;
        double c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
        double nre = k[0] + k[1] * c1 + k[2] * c2;
        double nim = -(k[1] * s1 + k[2] * s2);
        double dre = 1 + k[3] * c1 + k[4] * c2;
        double dim = -(k[3] * s1 + k[4] * s2);
        double m2 = (nre * nre + nim * nim) / (dre * dre + dim * dim + 1e-12);
        return 10.0 * Math.log10(Math.max(m2, 1e-12));
    }

    private static double[] peaking(float f0, float gainDb, float q) {
        if (Math.abs(gainDb) < 0.02f) return null;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / 48000.0;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double alpha = sw / (2.0 * q);
        double b0 = 1 + alpha * A, b1 = -2 * cw, b2 = 1 - alpha * A;
        double a0 = 1 + alpha / A, a1 = -2 * cw, a2 = 1 - alpha / A;
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    private static double[] shelf(float f0, float gainDb, boolean high) {
        if (Math.abs(gainDb) < 0.02f) return null;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / 48000.0;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double S = 0.8;
        double alpha = sw * 0.5 * Math.sqrt((A + 1 / A) * (1 / S - 1) + 2);
        double s2 = 2 * Math.sqrt(A) * alpha;
        double b0, b1, b2, a0, a1, a2;
        if (!high) {
            b0 = A * ((A + 1) - (A - 1) * cw + s2);
            b1 = 2 * A * ((A - 1) - (A + 1) * cw);
            b2 = A * ((A + 1) - (A - 1) * cw - s2);
            a0 = (A + 1) + (A - 1) * cw + s2;
            a1 = -2 * ((A - 1) + (A + 1) * cw);
            a2 = (A + 1) + (A - 1) * cw - s2;
        } else {
            b0 = A * ((A + 1) + (A - 1) * cw + s2);
            b1 = -2 * A * ((A - 1) + (A + 1) * cw);
            b2 = A * ((A + 1) + (A - 1) * cw - s2);
            a0 = (A + 1) - (A - 1) * cw + s2;
            a1 = 2 * ((A - 1) - (A + 1) * cw);
            a2 = (A + 1) - (A - 1) * cw - s2;
        }
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    private static double[] highpass(float f0) {
        if (f0 <= 0f) return null;
        double w0 = 2.0 * Math.PI * f0 / 48000.0;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double alpha = sw / (2.0 * 0.70710678);
        double b0 = (1 + cw) * 0.5, b1 = -(1 + cw), b2 = (1 + cw) * 0.5;
        double a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha;
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        RemoteViews rv = build(context);
        for (int id : appWidgetIds) {
            appWidgetManager.updateAppWidget(id, rv);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && Engine.ACTION_WIDGET_TOGGLE.equals(intent.getAction())) {
            final Context app = context.getApplicationContext();
            final PendingResult pr = goAsync();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Engine.toggle(app);
                    } finally {
                        pr.finish();
                    }
                }
            }).start();
            return;
        }
        super.onReceive(context, intent);
    }
}