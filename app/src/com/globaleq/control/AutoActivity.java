package com.globaleq.control;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 场景自动化设置页 */
public class AutoActivity extends Activity {
    private LinearLayout appBox, gameBox, deviceBox;
    private ToggleView swAuto, swNight, swGame, swVg;
    private TextView tvNight, tvCharge, tvWifi, tvUsage;
    private ToggleView swCharge, swWifi;
    private HSlider sVgPct, sVgDb;
    private TextView tvVgPct, tvVgDb;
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
        refreshAll();
    }

    private String t(String zh, String en) {
        return Prefs.t(this, zh, en);
    }

    private String presetLabel(String key) {
        int idx = Config.presetIndexByKey(key);
        if (idx >= 0) return Prefs.t(this, Config.PRESET_NAMES[idx], Config.PRESET_NAMES_EN[idx]);
        return key;
    }

    private View build() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackground(Glass.aurora(this));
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
        col.addView(Ui.label(this, t("场景自动化", "Automation"), 27, Glass.textColor, true));

        // ---- 总开关
        LinearLayout c0 = Ui.card(this);
        col.addView(c0, Ui.cardLp(this, 16));
        LinearLayout row0 = new LinearLayout(this);
        row0.setOrientation(LinearLayout.HORIZONTAL);
        row0.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx0 = new LinearLayout(this);
        tx0.setOrientation(LinearLayout.VERTICAL);
        tx0.addView(Ui.label(this, t("启用自动化引擎", "Automation engine"), 16, Glass.textColor, true));
        tx0.addView(Ui.label(this, t("常驻后台按规则自动切换预设 / 低延迟", "Runs in background and switches presets / low-latency"), 11.5f, Glass.subColor, false));
        row0.addView(tx0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swAuto = new ToggleView(this);
        row0.addView(swAuto);
        c0.addView(row0);
        swAuto.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                AutoRules.setEnabled(AutoActivity.this, checked);
                EqService.sync(AutoActivity.this);
                EqService.poke(AutoActivity.this);
            }
        });
        TextView usageHint = Ui.label(this, t("分应用规则需要“使用情况访问”权限", "Per-app rules need Usage Access permission"), 11, Glass.dimColor, false);
        LinearLayout.LayoutParams uhlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uhlp.topMargin = Ui.dp(this, 10);
        c0.addView(usageHint, uhlp);
        tvUsage = Ui.label(this, "", 12, Glass.chipTextSel, true);
        tvUsage.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        tvUsage.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                } catch (Throwable ignore) {
                }
            }
        });
        c0.addView(tvUsage);

        // ---- 时段
        LinearLayout c1 = Ui.card(this);
        col.addView(c1, Ui.cardLp(this, 16));
        c1.addView(Ui.label(this, t("时段自动切换", "Scheduled preset"), 15.5f, Glass.textColor, true));
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.topMargin = Ui.dp(this, 8);
        c1.addView(row1, r1lp);
        tvNight = Ui.label(this, "", 13.5f, Glass.textColor, true);
        row1.addView(tvNight, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swNight = new ToggleView(this);
        row1.addView(swNight);
        swNight.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                AutoRules.setNight(AutoActivity.this, checked, AutoRules.nightStart(AutoActivity.this),
                        AutoRules.nightEnd(AutoActivity.this), AutoRules.nightTarget(AutoActivity.this));
                EqService.poke(AutoActivity.this);
            }
        });
        tvNight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editNight();
            }
        });
        c1.addView(hint(t("点时间/预设可修改时段与目标预设", "Tap the row to edit hours and target preset")));

        // ---- 分应用
        LinearLayout c2 = Ui.card(this);
        col.addView(c2, Ui.cardLp(this, 16));
        c2.addView(Ui.label(this, t("分应用自动切换", "Per-app presets"), 15.5f, Glass.textColor, true));
        c2.addView(hint(t("播放某 App 时自动切到指定预设，离开后恢复", "Switches preset while an app is in foreground")));
        appBox = new LinearLayout(this);
        appBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ablp.topMargin = Ui.dp(this, 6);
        c2.addView(appBox, ablp);
        TextView addApp = Ui.button(this, "＋ " + t("添加应用规则", "Add app rule"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(AutoActivity.this);
                pickApp(new Callback() {
                    @Override
                    public void on(String pkg) {
                        choosePreset(new Callback() {
                            @Override
                            public void on(String key) {
                                AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_APP, pkg, key));
                                refreshAll();
                                EqService.poke(AutoActivity.this);
                                if (AutoRules.enabled(AutoActivity.this)) EqService.sync(AutoActivity.this);
                            }
                        });
                    }
                });
            }
        });
        LinearLayout.LayoutParams aalp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aalp.topMargin = Ui.dp(this, 8);
        c2.addView(addApp, aalp);

        // ---- 设备
        LinearLayout c3 = Ui.card(this);
        col.addView(c3, Ui.cardLp(this, 16));
        c3.addView(Ui.label(this, t("耳机 / 蓝牙设备规则", "Headphone / Bluetooth rules"), 15.5f, Glass.textColor, true));
        c3.addView(hint(t("连接指定名称的耳机/蓝牙时自动切换预设，断开恢复", "Switches preset when a matching output device connects")));
        deviceBox = new LinearLayout(this);
        deviceBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dblp.topMargin = Ui.dp(this, 6);
        c3.addView(deviceBox, dblp);
        TextView addDev = Ui.button(this, "＋ " + t("为当前输出设备添加规则", "Add current output device"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(AutoActivity.this);
                pickDevice(new Callback() {
                    @Override
                    public void on(String name) {
                        choosePreset(new Callback() {
                            @Override
                            public void on(String key) {
                                AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_DEVICE, name, key));
                                refreshAll();
                                EqService.poke(AutoActivity.this);
                                if (AutoRules.enabled(AutoActivity.this)) EqService.sync(AutoActivity.this);
                            }
                        });
                    }
                });
            }
        });
        c3.addView(addDev, aalp);

        // ---- 充电 / Wi-Fi
        LinearLayout c4 = Ui.card(this);
        col.addView(c4, Ui.cardLp(this, 16));
        c4.addView(Ui.label(this, t("充电 / Wi-Fi 场景", "Charging / Wi-Fi scenes"), 15.5f, Glass.textColor, true));
        LinearLayout rowCharge = new LinearLayout(this);
        rowCharge.setOrientation(LinearLayout.HORIZONTAL);
        rowCharge.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rclp.topMargin = Ui.dp(this, 10);
        c4.addView(rowCharge, rclp);
        tvCharge = Ui.label(this, t("充电时", "While charging") + " → " + presetLabel("平直"), 13.5f, Glass.textColor, true);
        rowCharge.addView(tvCharge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swCharge = new ToggleView(this);
        rowCharge.addView(swCharge);
        tvCharge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePreset(new Callback() {
                    @Override
                    public void on(String key) {
                        AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_CHARGE, "1", key));
                        refreshAll();
                        EqService.poke(AutoActivity.this);
                    }
                });
            }
        });
        swCharge.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                if (checked) {
                    AutoRules.Rule r = AutoRules.findRule(AutoActivity.this, AutoRules.K_CHARGE, "1");
                    if (r == null) AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_CHARGE, "1", "平直"));
                } else {
                    removeRule(AutoRules.K_CHARGE, "1");
                }
                refreshAll();
                EqService.poke(AutoActivity.this);
            }
        });

        LinearLayout rowWifi = new LinearLayout(this);
        rowWifi.setOrientation(LinearLayout.HORIZONTAL);
        rowWifi.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rwlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rwlp.topMargin = Ui.dp(this, 10);
        c4.addView(rowWifi, rwlp);
        tvWifi = Ui.label(this, t("连接 Wi-Fi 时", "On Wi-Fi") + " → " + presetLabel("平直"), 13.5f, Glass.textColor, true);
        rowWifi.addView(tvWifi, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swWifi = new ToggleView(this);
        rowWifi.addView(swWifi);
        tvWifi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePreset(new Callback() {
                    @Override
                    public void on(String key) {
                        AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_WIFI, "1", key));
                        refreshAll();
                        EqService.poke(AutoActivity.this);
                    }
                });
            }
        });
        swWifi.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                if (checked) {
                    AutoRules.Rule r = AutoRules.findRule(AutoActivity.this, AutoRules.K_WIFI, "1");
                    if (r == null) AutoRules.addRule(AutoActivity.this, new AutoRules.Rule(AutoRules.K_WIFI, "1", "平直"));
                } else {
                    removeRule(AutoRules.K_WIFI, "1");
                }
                refreshAll();
                EqService.poke(AutoActivity.this);
            }
        });

        // ---- 游戏低延迟
        LinearLayout c5 = Ui.card(this);
        col.addView(c5, Ui.cardLp(this, 16));
        LinearLayout row5 = new LinearLayout(this);
        row5.setOrientation(LinearLayout.HORIZONTAL);
        row5.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx5 = new LinearLayout(this);
        tx5.setOrientation(LinearLayout.VERTICAL);
        tx5.addView(Ui.label(this, t("游戏自动低延迟", "Game low-latency"), 15.5f, Glass.textColor, true));
        tx5.addView(Ui.label(this, t("打开指定游戏时自动摘除音效链，退出恢复（会重启音频服务）", "Detaches effects while listed games run"), 11.5f, Glass.subColor, false));
        row5.addView(tx5, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swGame = new ToggleView(this);
        row5.addView(swGame);
        c5.addView(row5);
        swGame.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                AutoRules.setGameLowLat(AutoActivity.this, checked);
                EqService.poke(AutoActivity.this);
                if (AutoRules.enabled(AutoActivity.this)) EqService.sync(AutoActivity.this);
            }
        });
        gameBox = new LinearLayout(this);
        gameBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gblp.topMargin = Ui.dp(this, 6);
        c5.addView(gameBox, gblp);
        TextView addGame = Ui.button(this, "＋ " + t("添加游戏", "Add game"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(AutoActivity.this);
                pickApp(new Callback() {
                    @Override
                    public void on(String pkg) {
                        AutoRules.addGame(AutoActivity.this, pkg);
                        refreshAll();
                        EqService.poke(AutoActivity.this);
                    }
                });
            }
        });
        c5.addView(addGame, aalp);

        // ---- 音量保护
        LinearLayout c6 = Ui.card(this);
        col.addView(c6, Ui.cardLp(this, 16));
        LinearLayout row6 = new LinearLayout(this);
        row6.setOrientation(LinearLayout.HORIZONTAL);
        row6.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx6 = new LinearLayout(this);
        tx6.setOrientation(LinearLayout.VERTICAL);
        tx6.addView(Ui.label(this, t("高音量联动保护", "Volume guard"), 15.5f, Glass.textColor, true));
        tx6.addView(Ui.label(this, t("音量超过阈值时自动压低前级并强制限幅，降低后恢复", "Reduces preamp and forces limiter at high volume"), 11.5f, Glass.subColor, false));
        row6.addView(tx6, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swVg = new ToggleView(this);
        row6.addView(swVg);
        c6.addView(row6);
        swVg.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(AutoActivity.this);
                AutoRules.setVolGuard(AutoActivity.this, checked);
                EqService.poke(AutoActivity.this);
                if (AutoRules.enabled(AutoActivity.this)) EqService.sync(AutoActivity.this);
            }
        });
        tvVgPct = Ui.label(this, t("触发阈值", "Threshold") + "  " + AutoRules.volPct(this) + "%", 13.5f, Glass.textColor, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(this, 12);
        c6.addView(tvVgPct, vlp);
        sVgPct = new HSlider(this);
        sVgPct.setRange(50f, 100f, 5f);
        sVgPct.setCenter(80f, true);
        sVgPct.setValue(AutoRules.volPct(this));
        sVgPct.setListener(new HSlider.Listener() {
            @Override
            public void onValue(float value, boolean committed, boolean tick) {
                if (tick) Ui.tick(AutoActivity.this);
                if (committed) {
                    AutoRules.setVolParams(AutoActivity.this, Math.round(value), AutoRules.volDb(AutoActivity.this));
                    refreshVg();
                }
            }
        });
        c6.addView(sVgPct);
        tvVgDb = Ui.label(this, t("压低幅度", "Reduction") + "  -" + String.format(Locale.US, "%.1f", AutoRules.volDb(this)) + " dB", 13.5f, Glass.textColor, true);
        LinearLayout.LayoutParams vdlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vdlp.topMargin = Ui.dp(this, 8);
        c6.addView(tvVgDb, vdlp);
        sVgDb = new HSlider(this);
        sVgDb.setRange(1f, 6f, 0.5f);
        sVgDb.setCenter(3f, true);
        sVgDb.setValue(AutoRules.volDb(this));
        sVgDb.setListener(new HSlider.Listener() {
            @Override
            public void onValue(float value, boolean committed, boolean tick) {
                if (tick) Ui.tick(AutoActivity.this);
                if (committed) {
                    AutoRules.setVolParams(AutoActivity.this, AutoRules.volPct(AutoActivity.this), value);
                    refreshVg();
                }
            }
        });
        c6.addView(sVgDb);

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

    private TextView hint(String s) {
        TextView tv = Ui.label(this, s, 10.5f, Glass.dimColor, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void refreshVg() {
        tvVgPct.setText(t("触发阈值", "Threshold") + "  " + AutoRules.volPct(this) + "%");
        tvVgDb.setText(t("压低幅度", "Reduction") + "  -" + String.format(Locale.US, "%.1f", AutoRules.volDb(this)) + " dB");
    }

    private void refreshAll() {
        if (swAuto == null) return;
        suppress = true;
        swAuto.setChecked(AutoRules.enabled(this));
        swNight.setChecked(AutoRules.nightOn(this));
        swGame.setChecked(AutoRules.gameLowLat(this));
        swVg.setChecked(AutoRules.volGuard(this));
        swCharge.setChecked(AutoRules.findRule(this, AutoRules.K_CHARGE, "1") != null);
        swWifi.setChecked(AutoRules.findRule(this, AutoRules.K_WIFI, "1") != null);
        suppress = false;
        tvNight.setText(String.format(Locale.US, "%02d:00 – %02d:00 → %s", AutoRules.nightStart(this),
                AutoRules.nightEnd(this), presetLabel(AutoRules.nightTarget(this))));
        AutoRules.Rule cr = AutoRules.findRule(this, AutoRules.K_CHARGE, "1");
        tvCharge.setText(t("充电时", "While charging") + " → " + (cr == null ? "—" : presetLabel(cr.target)));
        AutoRules.Rule wr = AutoRules.findRule(this, AutoRules.K_WIFI, "1");
        tvWifi.setText(t("连接 Wi-Fi 时", "On Wi-Fi") + " → " + (wr == null ? "—" : presetLabel(wr.target)));
        refreshVg();
        boolean granted = usageGranted();
        tvUsage.setText(granted ? "✓ " + t("已获得使用情况访问权限", "Usage access granted")
                : "⚠ " + t("点击前往授予“使用情况访问”权限", "Tap to grant Usage Access"));

        // app rules
        appBox.removeAllViews();
        final List<AutoRules.Rule> all = AutoRules.rules(this);
        int appCount = 0, devCount = 0;
        for (int i = 0; i < all.size(); i++) {
            final AutoRules.Rule r = all.get(i);
            final int idx = i;
            if (AutoRules.K_APP.equals(r.kind)) {
                appBox.addView(ruleRow(appLabel(r.match) + "  →  " + presetLabel(r.target), new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        confirmRemove(idx);
                        return true;
                    }
                }));
                appCount++;
            } else if (AutoRules.K_DEVICE.equals(r.kind)) {
                deviceBox.addView(ruleRow("🎧 " + r.match + "  →  " + presetLabel(r.target), new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        confirmRemove(idx);
                        return true;
                    }
                }));
                devCount++;
            }
        }
        if (appCount == 0) appBox.addView(emptyHint(t("暂无应用规则", "No app rules")));
        if (devCount == 0) deviceBox.addView(emptyHint(t("暂无设备规则", "No device rules")));

        gameBox.removeAllViews();
        final List<String> games = AutoRules.games(this);
        for (int i = 0; i < games.size(); i++) {
            final int idx = i;
            gameBox.addView(ruleRow("🎮 " + appLabel(games.get(i)), new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    AutoRules.removeGame(AutoActivity.this, idx);
                    refreshAll();
                    return true;
                }
            }));
        }
        if (games.isEmpty()) gameBox.addView(emptyHint(t("暂无游戏", "No games")));
    }

    private TextView emptyHint(String s) {
        TextView tv = Ui.label(this, s, 11.5f, Glass.dimColor, false);
        tv.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        return tv;
    }

    private TextView ruleRow(String text, View.OnLongClickListener l) {
        TextView tv = Ui.label(this, text, 13, Glass.textColor, true);
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        tv.setBackground(Glass.ghost(this, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        tv.setLayoutParams(lp);
        tv.setOnLongClickListener(l);
        return tv;
    }

    private void removeRule(String kind, String match) {
        List<AutoRules.Rule> all = AutoRules.rules(this);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).kind.equals(kind) && all.get(i).match.equals(match)) {
                AutoRules.removeRule(this, i);
                return;
            }
        }
    }

    private void confirmRemove(final int idx) {
        Ui.strong(this);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t("删除规则", "Delete rule"))
                .setPositiveButton(t("删除", "Delete"), (d, w) -> {
                    AutoRules.removeRule(this, idx);
                    refreshAll();
                    EqService.poke(this);
                })
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private boolean usageGranted() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName())
                    : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    // --------------------------------------------------------------- dialogs
    private interface Callback {
        void on(String value);
    }

    private String[] presetKeys() {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < Config.CUSTOM_IDX; i++) keys.add(Config.PRESET_NAMES[i]);
        for (PresetStore.Slot s : PresetStore.list(this)) keys.add(s.name);
        return keys.toArray(new String[0]);
    }

    private void choosePreset(final Callback cb) {
        final String[] keys = presetKeys();
        String[] labels = new String[keys.length];
        for (int i = 0; i < keys.length; i++) labels[i] = presetLabel(keys[i]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t("选择目标预设", "Choose preset"))
                .setItems(labels, (d, which) -> cb.on(keys[which]))
                .show();
    }

    private void editNight() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), 0);
        box.addView(Ui.label(this, t("开始小时 (0-23)", "Start hour (0-23)") + " · " + t("结束小时", "End hour"), 12, Glass.subColor, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        EditText e1 = new EditText(this);
        e1.setInputType(InputType.TYPE_CLASS_NUMBER);
        e1.setText(String.valueOf(AutoRules.nightStart(this)));
        e1.setTextColor(Glass.light ? Color.BLACK : Color.WHITE);
        EditText e2 = new EditText(this);
        e2.setInputType(InputType.TYPE_CLASS_NUMBER);
        e2.setText(String.valueOf(AutoRules.nightEnd(this)));
        e2.setTextColor(Glass.light ? Color.BLACK : Color.WHITE);
        row.addView(e1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(e2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(row);
        final TextView target = Ui.label(this, t("目标预设", "Target") + "：" + presetLabel(AutoRules.nightTarget(this)), 13, Glass.chipTextSel, true);
        target.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        box.addView(target);
        final String[] chosen = {AutoRules.nightTarget(this)};
        target.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePreset(new Callback() {
                    @Override
                    public void on(String key) {
                        chosen[0] = key;
                        target.setText(t("目标预设", "Target") + "：" + presetLabel(key));
                    }
                });
            }
        });
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t("夜间时段", "Night schedule"))
                .setView(box)
                .setPositiveButton(t("保存", "Save"), (d, w) -> {
                    int s = 23, e = 7;
                    try {
                        s = Integer.parseInt(e1.getText().toString().trim());
                    } catch (Exception ignore) {
                    }
                    try {
                        e = Integer.parseInt(e2.getText().toString().trim());
                    } catch (Exception ignore) {
                    }
                    s = Math.max(0, Math.min(23, s));
                    e = Math.max(0, Math.min(23, e));
                    AutoRules.setNight(this, true, s, e, chosen[0]);
                    refreshAll();
                    EqService.poke(this);
                })
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private void pickApp(final Callback cb) {
        final PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris;
        try {
            ris = pm.queryIntentActivities(launcher, 0);
        } catch (Throwable t) {
            ris = new ArrayList<>();
        }
        final List<String[]> items = new ArrayList<>();
        for (ResolveInfo ri : ris) {
            final String pkg = ri.activityInfo.packageName;
            boolean dup = false;
            for (String[] it : items) if (it[0].equals(pkg)) { dup = true; break; }
            if (dup) continue;
            String label;
            try {
                label = ri.loadLabel(pm).toString();
            } catch (Exception e) {
                label = pkg;
            }
            items.add(new String[]{pkg, label});
        }
        Collections.sort(items, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        final String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) labels[i] = items.get(i)[1];
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t("选择应用", "Choose app"))
                .setItems(labels, (d, which) -> cb.on(items.get(which)[0]))
                .show();
    }

    private void pickDevice(final Callback cb) {
        List<String> names = new ArrayList<>();
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : devs) {
                int ty = d.getType();
                boolean ok = ty == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || ty == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || ty == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || ty == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || ty == AudioDeviceInfo.TYPE_USB_HEADSET || ty == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || ty == AudioDeviceInfo.TYPE_BLE_SPEAKER;
                if (!ok) continue;
                CharSequence pn = d.getProductName();
                if (pn != null && pn.length() > 0 && !names.contains(pn.toString())) names.add(pn.toString());
            }
        } catch (Throwable ignore) {
        }
        if (names.isEmpty()) {
            Toast.makeText(this, t("请先连接耳机或蓝牙设备", "Connect a headset or Bluetooth device first"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] arr = names.toArray(new String[0]);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(t("选择输出设备", "Choose output device"))
                .setItems(arr, (d, which) -> cb.on(arr[which]))
                .show();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return cs == null ? pkg : cs.toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}