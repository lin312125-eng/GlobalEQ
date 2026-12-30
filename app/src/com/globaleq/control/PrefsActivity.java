package com.globaleq.control;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 语言 / 通知栏 / 悬浮球 设置页（主题、通透度、触感在主界面「更多 → 外观与触感」里） */
public class PrefsActivity extends Activity {
    private ToggleView swNotif, swBubble;
    private final TextView[] langBtns = new TextView[2];
    private final TextView[][] gestureBtns = new TextView[3][3];
    private boolean suppress;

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
    }

    @Override
    protected void onResume() {
        super.onResume();
        Glass.configure(this);
        if (swBubble != null) {
            boolean b = Prefs.bubble(this);
            suppress = true;
            swBubble.setChecked(b);
            suppress = false;
            if (b && !Settings.canDrawOverlays(this)) {
                Prefs.setBubble(this, false);
                suppress = true;
                swBubble.setChecked(false);
                suppress = false;
            }
            EqService.sync(this);
        }
    }

    private String t(String zh, String en) {
        return Prefs.t(this, zh, en);
    }

    private View build() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(new AuroraView(this), new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int baseL = Ui.dp(this, 20), baseT = Ui.dp(this, 22), baseR = Ui.dp(this, 20), baseB = Ui.dp(this, 30);
        col.setPadding(baseL, baseT, baseR, baseB);

        TextView back = Ui.label(this, "‹ " + t("返回", "Back"), 15, Glass.subColor, true);
        back.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        col.addView(back);
        TextView title = Ui.label(this, t("通知栏与悬浮球", "Notifications & Bubble"), 27, Glass.textColor, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 6);
        col.addView(title, tlp);

        // -------- Card 语言
        LinearLayout c1 = Ui.card(this);
        col.addView(c1, Ui.cardLp(this, 16));
        c1.addView(Ui.label(this, t("语言", "Language"), 16, Glass.textColor, true));
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrlp.topMargin = Ui.dp(this, 14);
        c1.addView(langRow, lrlp);
        final String[] langNames = {"中文", "English"};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            TextView chip = Ui.label(this, langNames[i], 12.5f, Glass.chipText, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.rightMargin = i == 0 ? Ui.dp(this, 7) : 0;
            langRow.addView(chip, cp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setLang(PrefsActivity.this, idx == 1 ? "en" : "zh");
                    recreate();
                }
            });
            langBtns[i] = chip;
        }

        // -------- Card 控制方式
        LinearLayout c2 = Ui.card(this);
        col.addView(c2, Ui.cardLp(this, 16));
        c2.addView(Ui.label(this, t("通知栏与悬浮球", "Notification & bubble"), 16, Glass.textColor, true));
        c2.addView(toggleRow(t("通知栏常驻控制", "Persistent notification"), t("显示当前预设 + 开关 / 下一预设 / 低延迟按钮", "Current preset + toggle / next / low-lat"),
                swNotif = new ToggleView(this), new ToggleView.OnChanged() {
                    @Override
                    public void onChanged(boolean checked) {
                        if (suppress) return;
                        Prefs.setNotif(PrefsActivity.this, checked);
                        if (checked && Build.VERSION.SDK_INT >= 33) {
                            try {
                                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 11);
                            } catch (Throwable ignore) {
                            }
                        }
                        EqService.sync(PrefsActivity.this);
                        Ui.bump(PrefsActivity.this);
                    }
                }));
        c2.addView(toggleRow(t("桌面悬浮球", "Floating ball"), t("任意界面悬浮，一键开关 / 下一预设 / 低延迟", "Floats anywhere: toggle / next / low-lat"),
                swBubble = new ToggleView(this), new ToggleView.OnChanged() {
                    @Override
                    public void onChanged(boolean checked) {
                        if (suppress) return;
                        Ui.bump(PrefsActivity.this);
                        if (checked && !Settings.canDrawOverlays(PrefsActivity.this)) {
                            Prefs.setBubble(PrefsActivity.this, true);
                            Toast.makeText(PrefsActivity.this, t("请允许“显示在其他应用上层”", "Allow 'Display over other apps'"),
                                    Toast.LENGTH_LONG).show();
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Throwable ignore) {
                            }
                            return;
                        }
                        Prefs.setBubble(PrefsActivity.this, checked);
                        EqService.sync(PrefsActivity.this);
                    }
                }));

        // 悬浮球手势自定义
        String[] gNames = {t("单击", "Tap"), t("双击", "Double-tap"), t("长按", "Long-press")};
        String[] aNames = {t("开关", "Toggle"), t("下一预设", "Next preset"), t("低延迟", "Low-latency")};
        for (int g = 0; g < 3; g++) {
            TextView gl = Ui.label(this, t("悬浮球 · ", "Bubble · ") + gNames[g], 12, Glass.subColor, false);
            LinearLayout.LayoutParams gllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gllp.topMargin = Ui.dp(this, g == 0 ? 12 : 8);
            c2.addView(gl, gllp);
            LinearLayout gr = new LinearLayout(this);
            gr.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams grlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            grlp.topMargin = Ui.dp(this, 5);
            for (int a = 0; a < 3; a++) {
                final int gg = g, aa = a;
                TextView chip = Ui.label(this, aNames[a], 12, Glass.chipText, true);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (a > 0) cp.leftMargin = Ui.dp(this, 6);
                gr.addView(chip, cp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Prefs.setBubbleGesture(PrefsActivity.this, gg, aa);
                        Ui.tick(PrefsActivity.this);
                        refreshChips();
                    }
                });
                gestureBtns[g][a] = chip;
            }
            c2.addView(gr, grlp);
        }
        c2.addView(hint(t("悬浮球已改为直接执行动作（不再弹出面板）", "Bubble gestures run actions directly")));

        TextView foot = Ui.label(this, t("设置即时生效 · 重启 App 后仍保留", "Applied instantly · kept across restarts"),
                10.5f, Glass.dimColor, false);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(this, 16);
        col.addView(foot, flp);

        sv.addView(col);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l = 0, tt = 0, r = 0, b = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    l = bars.left;
                    tt = bars.top;
                    r = bars.right;
                    b = bars.bottom;
                }
                col.setPadding(baseL + l, baseT + tt, baseR + r, baseB + b);
                return in;
            }
        });
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private View toggleRow(String title, String desc, ToggleView sw, ToggleView.OnChanged l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 12);
        row.setLayoutParams(rlp);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.label(this, title, 14.5f, Glass.textColor, true));
        TextView d = Ui.label(this, desc, 11, Glass.subColor, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(this, 2);
        tx.addView(d, dlp);
        row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        sw.setOnChanged(l);
        return row;
    }

    private TextView hint(String s) {
        TextView tv = Ui.label(this, s, 10.5f, Glass.dimColor, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void refreshChips() {
        boolean en = Prefs.isEn(this);
        for (int i = 0; i < langBtns.length; i++) {
            boolean sel = (i == 1) == en;
            langBtns[i].setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
            langBtns[i].setBackground(Glass.pill(this, sel));
        }
        for (int g = 0; g < 3; g++) {
            int cur = g == 0 ? Prefs.bubbleTap(this) : (g == 1 ? Prefs.bubbleDouble(this) : Prefs.bubbleLong(this));
            for (int a = 0; a < 3; a++) {
                boolean sel = cur == a;
                gestureBtns[g][a].setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
                gestureBtns[g][a].setBackground(Glass.pill(this, sel));
            }
        }
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        suppress = true;
        if (swNotif != null) swNotif.setChecked(Prefs.notif(this));
        if (swBubble != null) swBubble.setChecked(Prefs.bubble(this));
        suppress = false;
        refreshChips();
    }
}