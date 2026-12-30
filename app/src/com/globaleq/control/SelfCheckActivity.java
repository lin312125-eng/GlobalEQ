package com.globaleq.control;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** 一键自检与修复：检查内核模块 / 音效库 / 配置 / 引擎连接状态，并支持一键修复 */
public class SelfCheckActivity extends Activity {
    private LinearLayout list;
    private LinearLayout backendBox;
    private TextView summary;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean anyBad = false;
    private String pendingCfg = null;
    private Runnable backendListener;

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
        pendingCfg = getIntent() == null ? null : getIntent().getStringExtra("cfg");
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        setContentView(build());
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) c.setSystemBarsAppearance(Glass.light ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        runCheck();
    }

    private View build() {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(new AuroraView(this), new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        TextView title = Ui.label(this, t("自检与修复", "Self-check & repair"), 26, Glass.textColor, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = d(4);
        col.addView(title, tlp);
        summary = Ui.label(this, t("正在检查…", "Checking…"), 13, Glass.chipTextSel, true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = d(6);
        col.addView(summary, slp);

        LinearLayout bcard = Ui.card(this);
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bclp.topMargin = d(16);
        col.addView(bcard, bclp);
        backendBox = new LinearLayout(this);
        backendBox.setOrientation(LinearLayout.VERTICAL);
        bcard.addView(backendBox);

        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = d(16);
        col.addView(card, clp);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        card.addView(list);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = d(16);
        col.addView(btns, blp);
        btns.addView(Ui.button(this, t("一键修复异常项", "Fix all issues"), true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(SelfCheckActivity.this);
                runFixAll();
            }
        }));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(10);
        btns.addView(row, rlp);
        row.addView(Ui.button(this, t("重新挂载音效", "Remount effect"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(SelfCheckActivity.this);
                runFixAll();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView restart = Ui.button(this, t("重启音频服务", "Restart audio"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(SelfCheckActivity.this);
                exec(t("正在重启音频服务（声音会中断约 1 秒）…", "Restarting audio service (~1s silence)…"), "setprop ctl.restart audioserver");
            }
        });
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp2.leftMargin = d(8);
        row.addView(restart, rlp2);

        TextView rewrite = Ui.button(this, t("重写配置文件", "Rewrite config"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(SelfCheckActivity.this);
                String cfg = pendingCfg;
                if (cfg == null || cfg.trim().isEmpty()) {
                    cfg = Engine.readConfig();
                }
                if (cfg == null || cfg.trim().isEmpty()) cfg = new Config().toText();
                exec(t("正在重写配置…", "Rewriting config…"), "cat > " + Engine.CONF + " <<'GEEOF'\n" + cfg + "\nGEEOF\nchmod 666 " + Engine.CONF);
            }
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = d(10);
        btns.addView(rewrite, wlp);
        btns.addView(Ui.button(this, t("重新检查", "Check again"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(SelfCheckActivity.this);
                runCheck();
            }
        }));
        TextView hint = Ui.label(this, t("修复只重启音频服务或重写配置，不会重启手机。", "Repair never reboots the phone; it only restarts the audio service or rewrites config."),
                10.5f, Glass.dimColor, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = d(10);
        btns.addView(hint, hlp);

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
        root.addView(sv, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (backendBox != null) {
            renderBackend();
            BackendManager bm = BackendManager.get(this);
            if (backendListener == null) {
                backendListener = new Runnable() {
                    @Override public void run() {
                        renderBackend();
                        runCheck();
                    }
                };
            }
            bm.addListener(backendListener);
            bm.detectAsync(null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        BackendManager bm = BackendManager.get(this);
        if (bm != null && backendListener != null) bm.removeListener(backendListener);
    }

    private void renderBackend() {
        if (backendBox == null) return;
        BackendManager bm = BackendManager.get(this);
        if (bm == null) return;
        backendBox.removeAllViews();
        backendBox.addView(Ui.label(this, t("音效挂载层 · 自动检测", "Audio backend · auto detect"), 15, Glass.textColor, true));
        TextView cur = Ui.label(this, t("当前生效：", "Active: ") + BackendManager.tierName(bm.activeTier())
                        + (bm.activeStrategy() == null || bm.activeStrategy().isEmpty() ? "" : " · " + bm.activeStrategy()),
                12.5f, Glass.accent, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = d(6);
        backendBox.addView(cur, clp);
        if (bm.activeDetail() != null && !bm.activeDetail().isEmpty()) {
            backendBox.addView(Ui.label(this, bm.activeDetail(), 10.5f, Glass.subColor, false));
        }
        backendBox.addView(backendRow(bm.probe(BackendManager.TIER_NORMAL), t("1. 普通免 root", "1. Normal (no root)"),
                t("免 root 免 Shizuku；自动试 session 0 全局，被 ROM 拦截就挂播放器会话", "No root/Shizuku; tries global session 0, falls back to player sessions")));
        backendBox.addView(backendRow(bm.probe(BackendManager.TIER_SHIZUKU), t("2. Shizuku 增强", "2. Shizuku"),
                t("检测 Shizuku 服务与授权，走系统效果器会话挂载", "Detects Shizuku service/permission for session mount")));
        backendBox.addView(backendRow(bm.probe(BackendManager.TIER_ROOT), t("3. Root 自研引擎", "3. Root engine"),
                t("KernelSU/Magisk 模块 + HAL IEffect，完整 C 音效链与最低延迟", "KernelSU/Magisk module + HAL IEffect, full C DSP")));

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(10);
        backendBox.addView(r1, rlp);
        r1.addView(modeBtn(bm, BackendManager.MODE_AUTO, t("自动", "Auto")), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        m1.leftMargin = d(8);
        r1.addView(modeBtn(bm, BackendManager.MODE_NORMAL, t("普通", "Normal")), m1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp2.topMargin = d(8);
        backendBox.addView(r2, rlp2);
        r2.addView(modeBtn(bm, BackendManager.MODE_SHIZUKU, "Shizuku"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        m2.leftMargin = d(8);
        r2.addView(modeBtn(bm, BackendManager.MODE_ROOT, "Root"), m2);
    }

    private View backendRow(BackendManager.TierProbe p, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = d(9);
        row.setLayoutParams(lp);
        boolean ok = p != null && p.available;
        row.addView(Ui.label(this, (ok ? "● " : "○ ") + title, 12.5f, ok ? Glass.textColor : Glass.dimColor, true));
        String det = p == null ? "" : (p.detail == null ? "" : p.detail);
        if (p != null && p.strategy != null && !p.strategy.equals("none")) det = "[" + p.strategy + "] " + det;
        if (det.isEmpty()) det = sub;
        row.addView(Ui.label(this, det + " · " + sub, 10.5f, Glass.subColor, false));
        return row;
    }

    private TextView modeBtn(BackendManager bm, final int mode, String label) {
        final boolean primary = bm.preferredMode() == mode;
        TextView b = Ui.button(this, (primary ? "✓ " : "") + label, primary, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.bump(SelfCheckActivity.this);
                BackendManager m = BackendManager.get(SelfCheckActivity.this);
                if (mode == BackendManager.MODE_SHIZUKU) {
                    BackendManager.TierProbe sp = m.probe(BackendManager.TIER_SHIZUKU);
                    if (sp != null && "shizuku_no_permission".equals(sp.strategy)) {
                        m.requestShizukuPermission();
                        Toast.makeText(SelfCheckActivity.this, t("请在 Shizuku 中允许本应用", "Allow GlobalEQ in Shizuku"), Toast.LENGTH_LONG).show();
                    } else if (sp == null || !sp.available) {
                        Toast.makeText(SelfCheckActivity.this, t("未检测到 Shizuku 服务，将回退到普通挂载", "Shizuku not running — falling back to Normal"), Toast.LENGTH_SHORT).show();
                    }
                }
                m.setMode(mode);
                renderBackend();
                runCheck();
            }
        });
        return b;
    }

    private void runCheck() {
        summary.setText(t("正在检查…", "Checking…"));
        summary.setTextColor(Glass.accent);
        list.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final BackendManager bm = BackendManager.get(SelfCheckActivity.this);
                if (bm != null && bm.isMountedNonRoot()) {
                    final int tier = bm.activeTier();
                    final String strategy = bm.activeStrategy();
                    final String detail = bm.activeDetail();
                    main.post(new Runnable() {
                        @Override public void run() {
                            list.removeAllViews();
                            addRow(t("当前挂载层", "Active backend"), true,
                                    BackendManager.tierName(tier) + " · " + strategy);
                            addRow(t("自动检测结果", "Auto-detection"), true,
                                    detail == null ? "" : detail);
                            addRow(t("系统效果器", "System AudioEffect"), true,
                                    t("免 root 全局/会话挂载已就绪；不支持的效果会自动跳过", "Rootless session/global effects mounted; unsupported stages skipped"));
                            addRow(t("说明", "Note"), true,
                                    t("Root 自研引擎未启用；想用完整 C 音效链需安装 Root 模块", "Root C engine inactive; install the root module for full DSP"));
                            anyBad = false;
                            summary.setText(t("● 免 root 挂载已生效", "● Rootless backend active"));
                            summary.setTextColor(Glass.chipTextSel);
                        }
                    });
                    return;
                }
                final String root = su("id");
                final boolean hasRoot = root != null && root.contains("uid=0");
                final String mod = su("ls /data/adb/modules/globaleq/module.prop 2>&1");
                final boolean modOk = mod != null && !mod.contains("No such file");
                final String md5 = su("md5sum /vendor/lib64/soundfx/libglobaleq.so 2>&1; md5sum /data/adb/modules/globaleq/vendor/lib64/soundfx/libglobaleq.so 2>&1");
                final String xml = su("grep -c globaleq /vendor/etc/audio/sku_kalama/audio_effects.xml 2>&1");
                final boolean xmlOk = xml != null && xml.replaceAll("[^0-9]", "").length() > 0 && !xml.trim().startsWith("0");
                final String conf = su("grep -m1 enabled " + Engine.CONF + " 2>&1");
                final boolean confOk = conf != null && conf.contains("enabled");
                final String aud = su("pidof audioserver 2>&1");
                final boolean audOk = aud != null && aud.trim().length() > 0;
                final String loaded = su("ls -l /data/vendor/audio/globaleq.meter 2>&1");
                final boolean effOk = loaded != null && loaded.contains("globaleq.meter");
                final String mode = su("cat " + Engine.MODE_FILE + " 2>&1");
                final boolean low = mode != null && mode.contains("low");
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        boolean libOk = false;
                        if (md5 != null) {
                            String[] lines = md5.trim().split("\n");
                            if (lines.length >= 2) {
                                String a = lines[0].trim().split("\\s+")[0];
                                String b = lines[1].trim().split("\\s+")[0];
                                libOk = a.equals(b) && !a.contains("No such");
                            }
                        }
                        int bad = 0;
                        bad += addRow(t("Root 权限", "Root access"), hasRoot, hasRoot ? t("已授权", "Granted") : t("未授权（请在 KernelSU 中允许本应用）", "Denied (allow in KernelSU)"));
                        bad += addRow(t("KernelSU 模块", "KernelSU module"), modOk, modOk ? t("已安装", "Installed") : t("模块目录缺失，请重新刷入模块", "Module missing — reflash module"));
                        bad += addRow(t("音效库文件一致", "Effect library match"), libOk, libOk ? "vendor = module" : t("vendor 与模块内库不一致", "vendor lib differs from module"));
                        bad += addRow(t("audio_effects 注册", "audio_effects registration"), xmlOk, xmlOk ? t("已注册 globaleq", "globaleq registered") : t("未注册，需重新挂载", "Missing — remount needed"));
                        bad += addRow(t("运行配置文件", "Runtime config"), confOk, confOk ? t("可读 · 正常", "Readable") : t("缺失或不可读", "Missing / unreadable"));
                        bad += addRow(t("audioserver 进程", "audioserver process"), audOk, audOk ? "PID " + aud.trim() : t("未运行", "Not running"));
                        bad += addRow(t("音效库已实例化", "Effect instantiated"), effOk, effOk ? t("已输出电平与频谱数据", "Meter & spectrum data present") : t("暂无运行记录：播放任意声音后会自动加载", "No run record yet — play any audio to load"));
                        addRow(t("当前模式", "Current mode"), !low, low ? t("低延迟模式（GlobalEQ 暂停）", "Low-latency (paused)") : t("正常处理", "Normal processing"));
                        anyBad = bad > 0;
                        summary.setText(bad == 0 ? t("● 全部正常，全局音效正在工作", "● All good — GlobalEQ is active") : t("● 发现 " + bad + " 项异常", "● " + bad + " issue(s) found"));
                        summary.setTextColor(bad == 0 ? Glass.chipTextSel : 0xFFFFB36B);
                    }
                });
            }
        }).start();
    }

    private int addRow(String name, boolean ok, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(12);
        row.setLayoutParams(rlp);
        TextView dot = Ui.label(this, ok ? "●" : "▲", 13, ok ? Glass.accent : 0xFFFF7A90, true);
        row.addView(dot);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txlp.leftMargin = d(10);
        tx.addView(Ui.label(this, name, 14, Glass.textColor, true));
        tx.addView(Ui.label(this, desc, 11, ok ? Glass.subColor : 0xFFFF9EAA, false));
        row.addView(tx, txlp);
        list.addView(row);
        return ok ? 0 : 1;
    }

    private void exec(String doing, final String cmd) {
        summary.setText("● " + doing);
        summary.setTextColor(0xFFFFB36B);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out = su(cmd);
                final boolean ok = Engine.readConfig() != null || out == null || !out.contains("error");
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        Ui.bump(SelfCheckActivity.this);
                        Toast.makeText(SelfCheckActivity.this, t("操作已执行，正在重新检查", "Done — rechecking"), Toast.LENGTH_SHORT).show();
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                runCheck();
                            }
                        }, 1500);
                    }
                });
            }
        }).start();
    }

    private void runFixAll() {
        summary.setText("● " + t("正在修复：重新挂载音效服务并校验配置…", "Repairing: remounting effect & validating config…"));
        summary.setTextColor(0xFFFFB36B);
        new Thread(new Runnable() {
            @Override
            public void run() {
                BackendManager bm = BackendManager.get(SelfCheckActivity.this);
                if (bm != null && bm.isMountedNonRoot()) {
                    bm.detectNow();
                    String cfg = pendingCfg;
                    if (cfg == null || cfg.trim().isEmpty()) cfg = bm.readLocalConfig();
                    bm.writeLocalConfig(cfg);
                } else {
                    su("sh /data/adb/modules/globaleq/mode.sh normal");
                }
                String cfg = pendingCfg;
                if (cfg == null || cfg.trim().isEmpty()) cfg = Engine.readConfig();
                if (cfg == null || cfg.trim().isEmpty()) cfg = new Config().toText();
                try {
                    Engine.writeConfig(cfg);
                } catch (Throwable ignore) {
                }
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        Ui.bump(SelfCheckActivity.this);
                        runCheck();
                    }
                }, 1800);
            }
        }).start();
    }

    /** 在 root shell 中执行命令，返回输出（失败返回 null） */
    public static String su(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-M", "-c", cmd});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[1024];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            p.waitFor();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) p.destroy();
        }
    }
}