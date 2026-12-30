package com.globaleq.control;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AutoEQ ParametricEQ.txt 导入：把解析出的滤波器响应折算到 15 段均衡上 */
public class AeqImport {
    private static final float SR = 48000f;
    private static final Pattern FILTER = Pattern.compile(
            "Filter\\s*\\d+:\\s*(ON|OFF)\\s+([A-Za-z0-9]+)\\s+Fc\\s+([0-9.]+)\\s*Hz\\s+Gain\\s+([-+0-9.]+)\\s*dB(?:\\s+Q\\s+([0-9.]+))?");
    private static final Pattern PREAMP = Pattern.compile("Preamp:\\s*([-+0-9.]+)\\s*dB");

    public static Config parse(String text) {
        if (text == null) return null;
        List<double[]> filters = new ArrayList<>();
        float preamp = Float.NaN;
        Matcher pm = PREAMP.matcher(text);
        if (pm.find()) {
            try {
                preamp = Float.parseFloat(pm.group(1));
            } catch (Exception ignore) {
            }
        }
        Matcher m = FILTER.matcher(text);
        int count = 0;
        while (m.find()) {
            count++;
            if (!"ON".equals(m.group(1))) continue;
            String typ = m.group(2).toUpperCase();
            float fc, gain, q = 0.707f;
            try {
                fc = Float.parseFloat(m.group(3));
                gain = Float.parseFloat(m.group(4));
                if (m.group(5) != null) q = Float.parseFloat(m.group(5));
            } catch (Exception e) {
                continue;
            }
            double[] k = null;
            if (typ.equals("PK")) k = peaking(fc, gain, q);
            else if (typ.equals("LSC")) k = shelf(fc, gain, q, false);
            else if (typ.equals("HSC")) k = shelf(fc, gain, q, true);
            if (k != null) filters.add(k);
        }
        if (count == 0) return null;
        Config cfg = new Config();
        cfg.bands = new float[Config.BANDS];
        double maxDb = 0;
        for (int i = 0; i < Config.BANDS; i++) {
            double db = 0;
            for (double[] k : filters) db += magDb(k, Config.BAND_HZ[i]);
            if (db > maxDb) maxDb = db;
            cfg.bands[i] = Math.round(Config.clamp((float) db, -12f, 12f) * 2f) / 2f;
        }
        if (!Float.isNaN(preamp)) cfg.preamp = Config.clamp(preamp, -12f, 6f);
        else cfg.preamp = Config.clamp((float) -Math.max(0, maxDb) - 0.5f, -12f, 0f);
        cfg.enabled = true;
        cfg.limiter = true;
        return cfg;
    }

    private static double[] peaking(float f0, float gainDb, float q) {
        if (Math.abs(gainDb) < 0.02f) return null;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / SR;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double alpha = sw / (2.0 * Math.max(0.1, q));
        double b0 = 1 + alpha * A, b1 = -2 * cw, b2 = 1 - alpha * A;
        double a0 = 1 + alpha / A, a1 = -2 * cw, a2 = 1 - alpha / A;
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    private static double[] shelf(float f0, float gainDb, float q, boolean high) {
        if (Math.abs(gainDb) < 0.02f) return null;
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * f0 / SR;
        if (w0 <= 0.0001 || w0 >= 3.10) return null;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double S = Config.clamp(q, 0.2f, 1.0f);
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

    private static double magDb(double[] k, double f) {
        double w = 2.0 * Math.PI * f / SR;
        double c1 = Math.cos(w), s1 = Math.sin(w);
        double c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
        double nre = k[0] + k[1] * c1 + k[2] * c2;
        double nim = -(k[1] * s1 + k[2] * s2);
        double dre = 1 + k[3] * c1 + k[4] * c2;
        double dim = -(k[3] * s1 + k[4] * s2);
        double m2 = (nre * nre + nim * nim) / (dre * dre + dim * dim + 1e-12);
        return 10.0 * Math.log10(Math.max(m2, 1e-12));
    }
}