package com.globaleq.control;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** 磁贴长按弹出的预设快速选择器（QS_TILE_PREFERENCES） */
public class PresetPickActivity extends Activity {
    private int d(float v) {
        return Glass.dp(this, v);
    }

    private String t(String zh, String en) {
        return Prefs.t(this, zh, en);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Glass.configure(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        setContentView(build());
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) c.setSystemBarsAppearance(Glass.light ? android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        }
    }

    private View build() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(new AuroraView(this), new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = d(20);
        col.setPadding(pad, d(34), pad, d(28));
        col.addView(Ui.label(this, t("选择预设", "Choose a preset"), 24, Glass.textColor, true));
        col.addView(Ui.label(this, t("点按立即应用到全局音效", "Tap to apply globally"), 12, Glass.subColor, false));

        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = d(14);
        col.addView(card, clp);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        card.addView(grid);
        Config cur = Engine.readConfigObj();
        int match = cur.matchPreset();
        String[] names = Prefs.isEn(this) ? Config.PRESET_NAMES_EN : Config.PRESET_NAMES;
        for (int row = 0; row < 6; row++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row > 0) rlp.topMargin = d(8);
            for (int c = 0; c < 3; c++) {
                final int idx = row * 3 + c;
                if (idx >= Config.CUSTOM_IDX) break;
                TextView chip = Ui.label(this, names[idx], 12.5f, idx == match ? Glass.chipTextSel : Glass.chipText, true);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(d(4), d(11), d(4), d(11));
                chip.setBackground(Glass.pill(this, idx == match));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.rightMargin = c < 2 ? d(8) : 0;
                r.addView(chip, lp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.bump(PresetPickActivity.this);
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                Engine.applyPresetIndex(getApplicationContext(), idx);
                                EqService.poke(getApplicationContext());
                                mainPostFinish();
                            }
                        }).start();
                    }
                });
            }
            grid.addView(r, rlp);
        }

        List<PresetStore.Slot> slots = PresetStore.list(this);
        if (!slots.isEmpty()) {
            TextView h = Ui.label(this, t("我的槽位", "My slots"), 14, Glass.textColor, true);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = d(16);
            col.addView(h, hlp);
            LinearLayout sc = Ui.card(this);
            LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sclp.topMargin = d(8);
            col.addView(sc, sclp);
            for (final PresetStore.Slot s : slots) {
                TextView b = Ui.button(this, s.name, false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.bump(PresetPickActivity.this);
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                Engine.applyPreset(getApplicationContext(), s.name);
                                EqService.poke(getApplicationContext());
                                mainPostFinish();
                            }
                        }).start();
                    }
                });
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.topMargin = d(8);
                sc.addView(b, blp);
            }
        }
        col.addView(Ui.button(this, t("取消", "Cancel"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.addView(col);
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private void mainPostFinish() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
    }
}