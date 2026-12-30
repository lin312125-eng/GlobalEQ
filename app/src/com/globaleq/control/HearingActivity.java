package com.globaleq.control;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 听力保护：耳机大音量提醒 · 每日音量剂量统计 · 音量上限锁 */
public class HearingActivity extends Activity {
    private ToggleView swOn;
    private ToggleView swCap;
    private HSlider sCap;
    private TextView tvCap, tvDose, tvPeak, tvLevel;
    private boolean suppress;

    private int d(float v) {
        return Glass.dp(this, v);
    }

    private String t(String zh, String en) {
        return Prefs.t(this, zh, en);
    }

    private String today() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Glass.configure(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        setContentView(build());
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) c.setSystemBarsAppearance(Glass.light ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private View build() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int l = d(20), tp = d(30), r = d(20), b = d(28);
        col.setPadding(l, tp, r, b);

        TextView back = Ui.label(this, "‹ " + t("返回", "Back"), 15, Glass.subColor, true);
        back.setPadding(0, d(6), 0, d(6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        col.addView(back);
        TextView title = Ui.label(this, t("听力保护", "Hearing protection"), 26, Glass.textColor, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = d(4);
        col.addView(title, tlp);

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = d(16);
        col.addView(c1, clp);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.label(this, t("启用听力保护", "Enable protection"), 15, Glass.textColor, true));
        tx.addView(Ui.label(this, t("后台统计耳机音量暴露，超限时提醒并限制最大音量", "Tracks headphone exposure in background, alerts and caps volume"), 11, Glass.subColor, false));
        swRow.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swOn = new ToggleView(this);
        swRow.addView(swOn);
        c1.addView(swRow);
        swOn.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Prefs.setHearingOn(HearingActivity.this, checked);
                Ui.bump(HearingActivity.this);
                EqService.sync(HearingActivity.this);
                updateEnabled();
            }
        });

        LinearLayout capHead = new LinearLayout(this);
        capHead.setOrientation(LinearLayout.HORIZONTAL);
        capHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.topMargin = d(18);
        c1.addView(capHead, chlp);
        LinearLayout capTx = new LinearLayout(this);
        capTx.setOrientation(LinearLayout.VERTICAL);
        capTx.addView(Ui.label(this, t("音量上限锁", "Volume cap"), 14, Glass.textColor, true));
        capTx.addView(Ui.label(this, t("自动把媒体音量限制在设定百分比以内", "Keeps media volume at or below this percentage"), 10.5f, Glass.dimColor, false));
        capHead.addView(capTx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swCap = new ToggleView(this);
        capHead.addView(swCap);
        swCap.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Prefs.setHearingCap(HearingActivity.this, checked ? Math.max(60, Prefs.hearingCap(HearingActivity.this)) : 0);
                Ui.bump(HearingActivity.this);
                refresh();
            }
        });

        tvCap = Ui.label(this, "", 13, Glass.chipTextSel, true);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvlp.topMargin = d(12);
        c1.addView(tvCap, tvlp);
        sCap = new HSlider(this);
        sCap.setRange(50f, 100f, 5f);
        sCap.setCenter(100f, false);
        sCap.setListener(new HSlider.Listener() {
            @Override
            public void onValue(float value, boolean committed, boolean tick) {
                if (suppress) return;
                if (tick) Ui.tick(HearingActivity.this);
                if (committed) {
                    Prefs.setHearingCap(HearingActivity.this, Math.round(value));
                    refresh();
                }
            }
        });
        c1.addView(sCap);

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2lp.topMargin = d(14);
        col.addView(c2, c2lp);
        c2.addView(Ui.label(this, t("今日统计", "Today"), 15, Glass.textColor, true));
        tvDose = Ui.label(this, "", 14, Glass.chipTextSel, true);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = d(10);
        c2.addView(tvDose, dlp);
        tvPeak = Ui.label(this, "", 13, Glass.subColor, false);
        tvPeak.setPadding(0, d(4), 0, 0);
        c2.addView(tvPeak);
        tvLevel = Ui.label(this, "", 12, Glass.subColor, false);
        tvLevel.setPadding(0, d(4), 0, 0);
        c2.addView(tvLevel);
        TextView reset = Ui.button(this, t("清零今日统计", "Reset today's stats"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(HearingActivity.this);
                android.content.SharedPreferences sp = getSharedPreferences("globaleq_hearing", MODE_PRIVATE);
                sp.edit().remove("dose_" + today()).remove("peak_" + today()).remove("exp_" + today()).apply();
                refresh();
                Toast.makeText(HearingActivity.this, t("已清零", "Cleared"), Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(14);
        c2.addView(reset, rlp);

        TextView note = Ui.label(this, t("说明：按 100% 音量连续 8 小时计为 100% 日剂量（近似估算，仅供参考，不能替代医学建议）。建议使用耳机时不超过 60% / 60 分钟。",
                "Note: 100% dose ≈ 8h at full volume (approximate). Keep headphones under 60% / 60 min."), 10.5f, Glass.dimColor, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = d(14);
        col.addView(note, nlp);

        sv.addView(col);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int il = 0, it = 0, ir = 0, ib = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    il = bars.left; it = bars.top; ir = bars.right; ib = bars.bottom;
                }
                col.setPadding(l + il, tp + it, r + ir, b + ib);
                return in;
            }
        });
        root.addView(new AuroraView(this), new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private void updateEnabled() {
        boolean on = Prefs.hearingOn(this);
        if (sCap != null) sCap.setEnabled(on);
        if (swCap != null) swCap.setEnabled(on);
        if (sCap != null) sCap.setAlpha(on ? 1f : 0.4f);
        if (swCap != null) swCap.setAlpha(on ? 1f : 0.4f);
    }

    private void refresh() {
        suppress = true;
        boolean on = Prefs.hearingOn(this);
        swOn.setChecked(on);
        int cap = Prefs.hearingCap(this);
        swCap.setChecked(cap > 0);
        sCap.setValue(cap > 0 ? cap : 80);
        tvCap.setText(t("上限 ", "Cap ") + (cap > 0 ? cap + "%" : t("未开启", "Off")));
        suppress = false;
        updateEnabled();
        android.content.SharedPreferences sp = getSharedPreferences("globaleq_hearing", MODE_PRIVATE);
        float dose = sp.getFloat("dose_" + today(), 0f);
        int peak = sp.getInt("peak_" + today(), 0);
        int expMin = sp.getInt("exp_" + today(), 0) / 60;
        tvDose.setText(String.format(Locale.US, t("日剂量 %.1f%%", "Daily dose %.1f%%"), dose));
        tvDose.setTextColor(dose > 100 ? 0xFFFF7A90 : (dose > 60 ? 0xFFFFB36B : Glass.accent));
        tvPeak.setText(t("今日最高音量：", "Peak volume today: ") + (peak > 0 ? peak + "%" : "—"));
        tvLevel.setText(t("耳机大音量累计时长：约 ", "Loud headphone exposure: about ") + expMin + t(" 分钟", " min"));
    }
}