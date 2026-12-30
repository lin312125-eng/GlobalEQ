package com.globaleq.control;

import android.content.Context;
import android.graphics.Typeface;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 公共 UI 小工具：标签、玻璃卡片、按钮、触感 */
public class Ui {
    public static int dp(Context c, float v) {
        return Glass.dp(c, v);
    }

    public static TextView label(Context c, String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setLetterSpacing(0.01f);
        return tv;
    }

    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Glass.card(c));
        int p = dp(c, 16);
        card.setPadding(p, p, p, p);
        return card;
    }

    public static LinearLayout.LayoutParams cardLp(Context c, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topMargin);
        return lp;
    }

    public static View divider(Context c, int top, int bottom) {
        View v = new View(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, dp(c, 1)));
        lp.topMargin = dp(c, top);
        lp.bottomMargin = dp(c, bottom);
        v.setLayoutParams(lp);
        v.setBackgroundColor(Glass.light ? 0x12000000 : 0x1FFFFFFF);
        return v;
    }

    public static TextView button(Context c, String text, boolean primary, View.OnClickListener l) {
        TextView b = label(c, text, 13f, primary ? Glass.onAccent : Glass.textColor, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10));
        b.setBackground(primary ? Glass.accent(c, 14) : Glass.ghost(c, 14));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    public static void haptic(Context c, int ms, int amp) {
        try {
            Vibrator vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            int level = Prefs.haptic(c);
            float dm = level == 0 ? 0.7f : (level == 2 ? 1.35f : 1f);
            float am = level == 0 ? 0.55f : (level == 2 ? 1.6f : 1f);
            int d = Math.max(3, Math.round(ms * dm));
            int a = Math.max(1, Math.min(255, Math.round(amp * am)));
            int style = Prefs.hapticStyle(c);
            android.os.VibrationEffect eff;
            if (style == 0) {
                /* 清脆：极短、干净的一下 */
                long[] timings = {0, Math.max(3, Math.round(d * 0.7f))};
                int[] amps = {0, a};
                eff = android.os.VibrationEffect.createWaveform(timings, amps, -1);
            } else if (style == 2) {
                /* 绵密：两段短脉冲，柔和连续 */
                int a1 = Math.max(1, Math.round(a * 0.62f));
                int a2 = Math.max(1, Math.round(a * 0.85f));
                long d1 = Math.max(3, Math.round(d * 0.55f));
                long d2 = Math.max(3, Math.round(d * 0.75f));
                long[] timings = {0, d1, 3, d2};
                int[] amps = {0, a1, 0, a2};
                eff = android.os.VibrationEffect.createWaveform(timings, amps, -1);
            } else {
                /* 沉稳：稍长、厚实的一下 */
                eff = android.os.VibrationEffect.createOneShot(Math.max(4, Math.round(d * 1.25f)), a);
            }
            vib.vibrate(eff);
        } catch (Throwable ignore) {
        }
    }

    public static void tick(Context c) {
        haptic(c, 6, 80);
    }

    public static void bump(Context c) {
        haptic(c, 16, 170);
    }

    public static void strong(Context c) {
        haptic(c, 30, 255);
    }
}