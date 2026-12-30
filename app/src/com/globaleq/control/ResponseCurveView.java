package com.globaleq.control;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 频响曲线：把 15 段 peaking + 低/高 shelf + 低切 + 人声 + 前级 叠加响应实时画出来；支持直接拖动 15 个控制点调音 */
public class ResponseCurveView extends View {
    private static final float SR = 48000f;
    private static final float RANGE_DB = 18f;
    private static final int N_POINTS = 160;

    public interface Listener {
        void onBandDrag(int index, float db, boolean committed);
    }

    private final List<double[]> filters = new ArrayList<>();
    private float preampDb = 0f;
    private boolean enabled = true;
    private float[] bands = new float[Config.BANDS];
    private Listener listener;
    private int dragIndex = -1;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotActive = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path fillPath = new Path();
    private final Path targetPath = new Path();
    private final Paint targetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] targetBands = null;

    public ResponseCurveView(Context c) {
        super(c);
        gridPaint.setColor(Glass.light ? 0x18000000 : 0x14FFFFFF);
        gridPaint.setStrokeWidth(dp(1));
        zeroPaint.setColor(Glass.light ? 0x33000000 : 0x33FFFFFF);
        zeroPaint.setStrokeWidth(dp(1));
        linePaint.setStrokeWidth(dp(2.2f));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setColor(Glass.light ? 0xFF16203A : 0xFFFFFFFF);
        dotActive.setColor(Glass.accent);
        glowPaint.setColor(Glass.withAlpha(Glass.accent, 0.35f));
        targetPaint.setColor(Glass.light ? 0x9964748B : 0xAA9AA8C0);
        targetPaint.setStrokeWidth(dp(1.8f));
        targetPaint.setStyle(Paint.Style.STROKE);
        targetPaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(6), dp(5)}, 0));
    }

    /** 设置目标曲线（15 段增益）；null 取消叠加 */
    public void setTarget(float[] bands) {
        targetBands = bands == null ? null : bands.clone();
        invalidate();
    }

    private double targetDbAt(double f) {
        if (targetBands == null) return 0.0;
        double db = 0.0;
        for (int i = 0; i < Config.BANDS; i++) {
            if (Math.abs(targetBands[i]) < 0.02f) continue;
            double[] k = peaking(Config.BAND_HZ[i], targetBands[i], 1.4f);
            if (k == null) continue;
            double w = 2.0 * Math.PI * f / SR;
            double c1 = Math.cos(w), s1 = Math.sin(w);
            double c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
            double nre = k[0] + k[1] * c1 + k[2] * c2;
            double nim = -(k[1] * s1 + k[2] * s2);
            double dre = 1 + k[3] * c1 + k[4] * c2;
            double dim = -(k[3] * s1 + k[4] * s2);
            double m2 = (nre * nre + nim * nim) / (dre * dre + dim * dim + 1e-12);
            db += 10.0 * Math.log10(Math.max(m2, 1e-12));
        }
        return db;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setConfig(Config c) {
        bands = c.bands.clone();
        preampDb = c.preamp;
        enabled = c.enabled;
        rebuildFilters(c);
        invalidate();
    }

    private void rebuildFilters(Config c) {
        filters.clear();
        if (c.highpass >= 10f) add(highpass(c.highpass));
        add(shelf(120f, c.lowShelf, false));
        for (int i = 0; i < Config.BANDS; i++) {
            if (Math.abs(c.bands[i]) >= 0.02f) add(peaking(Config.BAND_HZ[i], c.bands[i], 1.4f));
        }
        add(shelf(6000f, c.highShelf, true));
        if (c.vocal > 0.05f) add(peaking(2800f, c.vocal, 1.0f));
    }

    private void add(double[] k) {
        if (k != null) filters.add(k);
    }

    /** RBJ peaking，返回 {b0,b1,b2,a1,a2} */
    private static double[] peaking(float f0, float gainDb, float q) {
        if (Math.abs(gainDb) < 0.02f) return null;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / SR;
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
        double w0 = 2.0 * Math.PI * f0 / SR;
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

    /** RBJ 2 阶 Butterworth 高通 */
    private static double[] highpass(float f0) {
        if (f0 <= 0f) return null;
        double w0 = 2.0 * Math.PI * f0 / SR;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double alpha = sw / (2.0 * 0.70710678);
        double b0 = (1 + cw) * 0.5, b1 = -(1 + cw), b2 = (1 + cw) * 0.5;
        double a0 = 1 + alpha, a1 = -2 * cw, a2 = 1 - alpha;
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    private double dbAt(double f) {
        if (!enabled) return 0.0;
        double db = preampDb;
        double w = 2.0 * Math.PI * f / SR;
        double c1 = Math.cos(w), s1 = Math.sin(w);
        double c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
        for (double[] k : filters) {
            double nre = k[0] + k[1] * c1 + k[2] * c2;
            double nim = -(k[1] * s1 + k[2] * s2);
            double dre = 1 + k[3] * c1 + k[4] * c2;
            double dim = -(k[3] * s1 + k[4] * s2);
            double m2 = (nre * nre + nim * nim) / (dre * dre + dim * dim + 1e-12);
            db += 10.0 * Math.log10(Math.max(m2, 1e-12));
        }
        return db;
    }

    private float bandX(int i, float w) {
        double f = Config.BAND_HZ[i];
        return (float) (w * Math.log(f / 20.0) / Math.log(1000.0));
    }

    private float cy() {
        float padTop = dp(8), padBot = dp(6);
        return (padTop + getHeight() - padBot) / 2f;
    }

    private float halfH() {
        float padTop = dp(8), padBot = dp(6);
        return (getHeight() - padTop - padBot) / 2f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float cy = cy();
        float half = halfH();

        for (int d = -12; d <= 12; d += 6) {
            float y = cy - (d / RANGE_DB) * half;
            if (d == 0) canvas.drawLine(0, y, w, y, zeroPaint);
            else canvas.drawLine(0, y, w, y, gridPaint);
        }

        float[] ys = new float[N_POINTS];
        float[] xs = new float[N_POINTS];
        float minY = h, maxY = 0;
        for (int i = 0; i < N_POINTS; i++) {
            double f = 20.0 * Math.pow(1000.0, i / (double) (N_POINTS - 1));
            double db = dbAt(f);
            if (db > RANGE_DB) db = RANGE_DB;
            if (db < -RANGE_DB) db = -RANGE_DB;
            xs[i] = w * i / (float) (N_POINTS - 1);
            ys[i] = cy - (float) (db / RANGE_DB) * half;
            if (ys[i] < minY) minY = ys[i];
            if (ys[i] > maxY) maxY = ys[i];
        }

        fillPath.reset();
        fillPath.moveTo(xs[0], cy);
        for (int i = 0; i < N_POINTS; i++) fillPath.lineTo(xs[i], ys[i]);
        fillPath.lineTo(xs[N_POINTS - 1], cy);
        fillPath.close();
        fillPaint.setShader(new LinearGradient(0, minY, 0, maxY,
                Glass.withAlpha(Glass.accent, 0.34f), Glass.withAlpha(Glass.accent2, 0.06f), Shader.TileMode.CLAMP));
        canvas.drawPath(fillPath, fillPaint);

        path.reset();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < N_POINTS; i++) path.lineTo(xs[i], ys[i]);
        linePaint.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{Glass.accent, Glass.accent2, Glass.accent3}, null, Shader.TileMode.CLAMP));
        canvas.drawPath(path, linePaint);

        if (targetBands != null) {
            targetPath.reset();
            for (int i = 0; i < N_POINTS; i++) {
                double f = 20.0 * Math.pow(1000.0, i / (double) (N_POINTS - 1));
                double db = targetDbAt(f);
                if (db > RANGE_DB) db = RANGE_DB;
                if (db < -RANGE_DB) db = -RANGE_DB;
                float x = w * i / (float) (N_POINTS - 1);
                float y = cy - (float) (db / RANGE_DB) * half;
                if (i == 0) targetPath.moveTo(x, y); else targetPath.lineTo(x, y);
            }
            targetPath.close();
            canvas.drawPath(targetPath, targetPaint);
        }

        for (int i = 0; i < Config.BANDS; i++) {
            float xd = bandX(i, w);
            double db = dbAt(Config.BAND_HZ[i]);
            if (db > RANGE_DB) db = RANGE_DB;
            if (db < -RANGE_DB) db = -RANGE_DB;
            float yd = cy - (float) (db / RANGE_DB) * half;
            if (i == dragIndex) {
                canvas.drawCircle(xd, yd, dp(10), glowPaint);
                canvas.drawCircle(xd, yd, dp(5.5f), dotActive);
            } else {
                dotPaint.setAlpha(Math.abs(bands[i]) > 0.05f || !enabled ? 230 : 110);
                canvas.drawCircle(xd, yd, dp(2.6f), dotPaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float w = getWidth();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int best = -1;
                float bestDx = dp(26);
                for (int i = 0; i < Config.BANDS; i++) {
                    float dx = Math.abs(e.getX() - bandX(i, w));
                    if (dx < bestDx) {
                        bestDx = dx;
                        best = i;
                    }
                }
                if (best >= 0) {
                    dragIndex = best;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    updateDrag(e.getY(), false);
                    invalidate();
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragIndex >= 0) {
                    updateDrag(e.getY(), false);
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragIndex >= 0) {
                    updateDrag(e.getY(), true);
                    dragIndex = -1;
                    invalidate();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                }
                return false;
            }
        }
        return super.onTouchEvent(e);
    }

    private void updateDrag(float y, boolean committed) {
        if (dragIndex < 0) return;
        float half = halfH();
        float db = (cy() - y) / half * RANGE_DB;
        db = Config.clamp(db, -12f, 12f);
        db = Math.round(db * 2f) / 2f; // 0.5 dB 步进
        if (Math.abs(db - bands[dragIndex]) > 0.001f || committed) {
            bands[dragIndex] = db;
            invalidate();
            if (listener != null) listener.onBandDrag(dragIndex, db, committed);
        }
    }
}