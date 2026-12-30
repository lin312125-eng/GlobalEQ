package com.globaleq.control;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** GlobalEQ v4.0 控制端：抽屉式导航 + 动态极光 + 工具/音质/外观全面升级 */
public class MainActivity extends Activity {
    // ---- pages
    private static final int PAGE_COUNT = 10;
    private static final int P_CONSOLE = 0, P_TONE = 1, P_SPACE = 2, P_DYN = 3, P_PRESET = 4, P_SPEC = 5,
            P_QUICK = 6, P_TOOLS = 7, P_LOOK = 8, P_MORE = 9;
    private static int lastPage = 0;

    /** 底部 5 个主 Tab：调音 / 音色 / 动态 / 预设 / 更多 */
    private static final int[] TAB_PAGES = {P_CONSOLE, P_TONE, P_DYN, P_PRESET, P_MORE};
    private static final int[] TAB_ICONS = {0, 1, 2, 3, 9};
    private static final String[][] TAB_NAMES = {
            {"调音", "Tune"}, {"音色", "Tone"}, {"动态", "Dynamics"}, {"预设", "Presets"}, {"更多", "More"}
    };

    private FrameLayout rootFrame;
    private FrameLayout drawerRoot;
    private View scrim;
    private LinearLayout drawerPanel;
    private LinearLayout pageHost;
    private LinearLayout bottomNav;
    private TextView headerTitle, headerSub, btnBack;
    private TextView btnUndo, btnRedo;
    private final List<NavIconView> tabIcons = new ArrayList<>();
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<LinearLayout> tabBoxes = new ArrayList<>();
    private final View[] pages = new View[PAGE_COUNT];
    private int currentPage = 0;
    private final List<View> navRows = new ArrayList<>();
    private final List<NavIconView> navIcons = new ArrayList<>();
    private final List<TextView> navTitles = new ArrayList<>();
    private final List<TextView> navSubs = new ArrayList<>();
    private boolean drawerOpen = false;

    // ---- widgets
    private EqView eq;
    private ResponseCurveView curve;
    private MeterView meter;
    private SpectrumView spectrum;
    private HSlider sPre, sLow, sHigh, sBal, sWidth, sCf, sHp, sVocal, sVbass, sReverb, sRoom;
    private HSlider sLimit, sCompT, sCompR, sCompA, sCompRl, sAgcT, sDeqTh, sDeqMax, sGlass;
    private ToggleView swEnabled, swLimiter, swComp, swAgc, swLowLat, swDeq, swAurora, swWpAccent;
    private TextView tvPre, tvLow, tvHigh, tvBal, tvWidth, tvCf, tvHp, tvVocal, tvVbass, tvReverb, tvRoom;
    private TextView tvLimit, tvCompT, tvCompR, tvCompA, tvCompRl, tvAgcT, tvDeqTh, tvDeqMax, tvGlass;
    private TextView tvLufs, tvTp, tvDr, tvExclInfo, autoSummary, tvAutoStatus;
    private final List<TextView> presetChips = new ArrayList<>();
    private final List<TextView> targetChips = new ArrayList<>();
    private final List<TextView> themeChips = new ArrayList<>();
    private final List<TextView> hapticLevelChips = new ArrayList<>();
    private final List<TextView> hapticStyleChips = new ArrayList<>();
    private final List<TextView> customChips = new ArrayList<>();
    private LinearLayout customRow;
    private TextView chipA, chipB;
    private TextView tvSlotHint;
    private boolean cfgLoaded = false;
    private boolean suppress = false;

    // ---- state
    private Config cfg = new Config();
    private String activeSlot = null;
    private boolean connected = false;
    private boolean bypassing = false;
    private int abSelA = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MeterReader meterReader;
    private boolean applyInFlight = false;
    private boolean applyAgain = false;

    // ---- undo / redo
    private final List<Config> undoStack = new ArrayList<>();
    private final List<Config> redoStack = new ArrayList<>();
    private Config pendingBefore = null;

    // ---- target curves
    private int targetIdx = -1; // -1 off, 0 flat, 1 harman, 2 external, 3 custom
    private static final float[] T_HARMAN = {-3f, -2f, 0f, 1f, 2f, 2.5f, 1.5f, 0.5f, 0f, 0.5f, 1.5f, 2.5f, 3f, 2.5f, 1.5f};
    private static final float[] T_EXTERNAL = {-12f, -10f, -6f, -2f, 1f, 3f, 2f, 1f, 0f, 1f, 2f, 2f, 1f, 0f, -2f};

    // ---- request codes
    private static final int REQ_IMPORT = 101, REQ_BACKUP_IMPORT = 102;

    // ---- nav text
    private static final String[][] NAV = {
            {"调音", "Tune", "曲线 · 电平 · 均衡"},
            {"音色", "Tone", "均衡 · 低频 · 激励 · 瞬态"},
            {"声场与环绕", "Spatial", "中置 · 环绕 · 混响 · 左右微调"},
            {"动态", "Dynamics", "限幅 · 压缩 · 噪声门 · 响度"},
            {"预设", "Presets", "内置预设 · 槽位 · 设备自适应"},
            {"频率分析", "Analyzer", "频谱 · LUFS · 真峰值 · 动态范围"},
            {"自动化与快捷", "Automation", "场景规则 · 低延迟 · 快捷入口"},
            {"工具与测试", "Tools", "自检 · 听力保护 · 排除名单 · 测试"},
            {"外观与触感", "Look & Feel", "主题 · 材质 · 触感 · 动效"},
            {"更多", "More", "声场 · 分析 · 自动化 · 工具 · 外观"}
    };
    private static final int[] NAV_ICON = {0, 1, 8, 2, 3, 4, 5, 6, 7, 9};

    private int d(float v) {
        return Glass.dp(this, v);
    }

    private String t(String zh, String en) {
        return Prefs.t(this, zh, en);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ============================================================ lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Glass.configure(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        currentPage = lastPage;
        setContentView(buildUi());
        applySystemBars();
        handleIntent(getIntent());
        refreshFromEngine(false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent it) {
        if (it == null) return;
        Uri data = it.getData();
        if (data != null) {
            String s = data.toString();
            if (s.contains("globaleq://")) {
                Config c = Config.fromShareCode(s);
                if (c != null) applyLoadedConfig(c, t("已从分享链接载入", "Loaded from link"));
            }
        }
    }

    private void applySystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(Glass.light ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            View dv = getWindow().getDecorView();
            int f = 0;
            if (Glass.light) f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            dv.setSystemUiVisibility(f);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        startMeter();
        refreshFromEngine(false);
        if (pages[P_LOOK] != null && themeChangedExternally()) {
            // PrefsActivity 可能改了主题，回到本页时同步外观
            recreate();
        }
    }

    private boolean themeChangedExternally() {
        return Glass.themeMode != Prefs.theme(this);
    }

    @Override
    protected void onPause() {
        if (meterReader != null) {
            meterReader.stop();
            meterReader = null;
        }
        super.onPause();
    }

    private void startMeter() {
        if (meterReader != null) return;
        meterReader = new MeterReader();
        meterReader.setStatListener(new MeterReader.StatListener() {
            @Override
            public void onStats(float lufs, float truePeakDb, float drDb) {
                if (tvLufs != null) tvLufs.setText(String.format(Locale.US, "%.1f LUFS", lufs));
                if (tvTp != null) tvTp.setText(String.format(Locale.US, "%.2f dBFS", truePeakDb));
                if (tvDr != null) tvDr.setText(String.format(Locale.US, "%.1f dB", drDb));
            }
        });
        meterReader.setSpecListener(new MeterReader.SpecListener() {
            @Override
            public void onSpec(int[] bands) {
                if (spectrum != null) spectrum.update(bands);
            }
        });
        meterReader.start(new MeterReader.Listener() {
            @Override
            public void onMeter(float pl, float pr, float rms, float grDb, int clips) {
                if (meter != null) meter.update(pl, pr, rms, grDb, clips);
            }
        });
    }

    // ============================================================ UI skeleton
    private View buildUi() {
        rootFrame = new FrameLayout(this);
        rootFrame.addView(new AuroraView(this), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);

        // ---- top bar（去掉汉堡，标题左对齐，右侧仅撤销/重做 + 应用）
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(d(20), d(34), d(14), d(8));
        btnBack = Ui.label(this, "‹", 30, Glass.textColor, false);
        btnBack.setGravity(Gravity.CENTER);
        btnBack.setVisibility(View.GONE);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(MainActivity.this);
                selectPage(P_MORE, false);
            }
        });
        top.addView(btnBack, new LinearLayout.LayoutParams(d(30), d(42)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = d(2);
        top.addView(titles, tlp);
        headerTitle = Ui.label(this, NAV[currentPage][0], 24, Glass.textColor, true);
        headerSub = Ui.label(this, t("正在连接引擎…", "Connecting…"), 11.5f, Glass.subColor, false);
        headerSub.setSingleLine(true);
        headerSub.setPadding(0, d(2), 0, 0);
        headerSub.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(MainActivity.this);
                refreshFromEngine(true);
            }
        });
        titles.addView(headerTitle);
        titles.addView(headerSub);

        btnUndo = roundBtn("↶", t("撤销", "Undo"));
        btnUndo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doUndo();
            }
        });
        top.addView(btnUndo, new LinearLayout.LayoutParams(d(32), d(38)));
        btnRedo = roundBtn("↷", t("重做", "Redo"));
        btnRedo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRedo();
            }
        });
        top.addView(btnRedo, new LinearLayout.LayoutParams(d(32), d(38)));

        TextView apply = Ui.label(this, t("应用", "Apply"), 12.5f, Glass.onAccent, true);
        apply.setGravity(Gravity.CENTER);
        apply.setBackground(Glass.accent(this, 14));
        apply.setPadding(d(15), d(9), d(15), d(9));
        apply.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.strong(MainActivity.this);
                scheduleApply(true);
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aplp.leftMargin = d(4);
        top.addView(apply, aplp);
        shell.addView(top);

        // ---- page host
        pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        shell.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- bottom tabs
        View navLine = new View(this);
        navLine.setBackgroundColor(Glass.light ? 0xFFE6E9EF : 0xFF232833);
        shell.addView(navLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, d(1))));

        bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setGravity(Gravity.CENTER_VERTICAL);
        bottomNav.setBackgroundColor(Glass.light ? 0xFFFFFFFF : 0xFF12151C);
        bottomNav.setPadding(d(6), d(6), d(6), d(8));
        tabIcons.clear();
        tabLabels.clear();
        tabBoxes.clear();
        for (int i = 0; i < TAB_PAGES.length; i++) {
            final int idx = TAB_PAGES[i];
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(d(4), d(4), d(4), d(4));
            NavIconView icon = new NavIconView(this, TAB_ICONS[i]);
            box.addView(icon, new LinearLayout.LayoutParams(d(23), d(23)));
            TextView lbl = Ui.label(this, t(TAB_NAMES[i][0], TAB_NAMES[i][1]), 10.5f, Glass.dimColor, false);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = d(3);
            box.addView(lbl, llp);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.tick(MainActivity.this);
                    selectPage(idx, true);
                }
            });
            bottomNav.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabBoxes.add(box);
            tabIcons.add(icon);
            tabLabels.add(lbl);
        }
        shell.addView(bottomNav);

        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rootFrame.addView(shell, slp);
        shell.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int il = 0, it = 0, ir = 0, ib = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    il = bars.left; it = bars.top; ir = bars.right; ib = bars.bottom;
                }
                top.setPadding(d(20) + il, d(12) + it, d(14) + ir, d(8));
                bottomNav.setPadding(d(6) + il, d(6), d(6) + ir, d(8) + ib);
                return in;
            }
        });

        refreshUndoButtons();
        refreshNav();
        selectPage(currentPage, false);
        return rootFrame;
    }

    private TextView roundBtn(String glyph, String desc) {
        TextView b = Ui.label(this, glyph, 21, Glass.subColor, false);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription(desc);
        return b;
    }

    // ============================================================ drawer
    private android.graphics.drawable.GradientDrawable drawerBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Glass.light ? 0xF4FFFFFF : (Glass.oled ? 0xFF08080A : 0xF40C1322),
                        Glass.light ? 0xEEEDF2FB : (Glass.oled ? 0xFF050506 : 0xEE080D18)});
        g.setCornerRadii(new float[]{0, 0, d(26), d(26), d(26), d(26), 0, 0});
        g.setStroke(d(1), Glass.light ? 0x30000000 : 0x24FFFFFF);
        return g;
    }

    private void buildDrawerOverlay() {
        drawerRoot = new FrameLayout(this);
        drawerRoot.setVisibility(View.GONE);
        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDrawer();
            }
        });
        drawerRoot.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setBackground(drawerBg());
        int w = Math.min(d(318), getResources().getDisplayMetrics().widthPixels - d(48));
        drawerPanel.setPadding(d(18), d(44), d(14), d(18));
        drawerPanel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 阻止穿透到 scrim
            }
        });
        drawerPanel.setClickable(true);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(d(6), 0, 0, d(4));
        TextView logo = Ui.label(this, "G", 20, Glass.onAccent, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(Glass.accent(this, 12));
        brand.addView(logo, new LinearLayout.LayoutParams(d(38), d(38)));
        LinearLayout bt = new LinearLayout(this);
        bt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btlp.leftMargin = d(10);
        bt.addView(Ui.label(this, "GlobalEQ", 19, Glass.textColor, true));
        bt.addView(Ui.label(this, "v5.8 · " + t("全局音效接管", "Global audio effect"), 10.5f, Glass.subColor, false));
        brand.addView(bt, btlp);
        drawerPanel.addView(brand);

        LinearLayout navList = new LinearLayout(this);
        navList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        nlp.topMargin = d(14);
        drawerPanel.addView(navList, nlp);

        navRows.clear();
        navIcons.clear();
        navTitles.clear();
        navSubs.clear();
        for (int i = 0; i < PAGE_COUNT; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(d(12), d(11), d(10), d(11));
            row.setBackground(Glass.pill(this, false));
            NavIconView icon = new NavIconView(this, NAV_ICON[i]);
            row.addView(icon, new LinearLayout.LayoutParams(d(24), d(24)));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams txlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            txlp.leftMargin = d(12);
            TextView tt = Ui.label(this, NAV[i][0], 14.5f, Glass.chipText, true);
            TextView ts = Ui.label(this, NAV[i][2], 10f, Glass.dimColor, false);
            ts.setSingleLine(true);
            tx.addView(tt);
            tx.addView(ts);
            row.addView(tx, txlp);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = d(4);
            navList.addView(row, rlp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.tick(MainActivity.this);
                    selectPage(idx, true);
                    closeDrawer();
                }
            });
            navRows.add(row);
            navIcons.add(icon);
            navTitles.add(tt);
            navSubs.add(ts);
        }

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        TextView pref = Ui.button(this, t("更多设置 · 通知栏 / 悬浮球 / 语言", "More settings · notif / bubble / language"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                closeDrawer();
                startActivity(new Intent(MainActivity.this, PrefsActivity.class));
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        });
        foot.addView(pref, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView ver = Ui.label(this, "GlobalEQ v5.8 · 自研 C 音效库 + 控制端", 10f, Glass.dimColor, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, d(8), 0, 0);
        foot.addView(ver);
        drawerPanel.addView(foot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.leftMargin = d(10);
        drawerRoot.addView(drawerPanel, plp);
        rootFrame.addView(drawerRoot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private float swipeDownX, swipeDownY;
    private boolean edgeSwipe = false;

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (!drawerOpen) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && e.getX() < d(22)) {
                edgeSwipe = true;
                swipeDownX = e.getX();
                swipeDownY = e.getY();
            } else if (edgeSwipe && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = e.getX() - swipeDownX, dy = Math.abs(e.getY() - swipeDownY);
                if (dx > d(46) && dx > dy * 1.6f) {
                    edgeSwipe = false;
                    openDrawer();
                    return true;
                }
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                edgeSwipe = false;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        drawerPanel.setPadding(d(18), d(44), d(14), d(18));
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = getWindow().getDecorView().getRootWindowInsets() != null
                    ? getWindow().getDecorView().getRootWindowInsets().getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout())
                    : android.graphics.Insets.NONE;
            drawerPanel.setPadding(d(18) + bars.left, d(30) + bars.top, d(14), d(18) + bars.bottom);
        }
        drawerRoot.setVisibility(View.VISIBLE);
        drawerPanel.setTranslationX(-drawerPanel.getWidth() > 0 ? -drawerPanel.getWidth() : -d(320));
        drawerPanel.post(new Runnable() {
            @Override
            public void run() {
                drawerPanel.animate().translationX(0).setDuration(240).setInterpolator(new DecelerateInterpolator()).start();
            }
        });
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(220).start();
        refreshNav();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        drawerPanel.animate().translationX(-drawerPanel.getWidth()).setDuration(200).setInterpolator(new DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        drawerRoot.setVisibility(View.GONE);
                    }
                }).start();
        scrim.animate().alpha(0f).setDuration(180).start();
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (isSubPage(currentPage)) {
            selectPage(P_MORE, false);
            return;
        }
        if (currentPage != P_CONSOLE) {
            selectPage(P_CONSOLE, false);
            return;
        }
        super.onBackPressed();
    }

    private boolean isSubPage(int p) {
        return p == P_SPACE || p == P_SPEC || p == P_QUICK || p == P_TOOLS || p == P_LOOK;
    }

    private int tabIndexOf(int p) {
        if (p == P_CONSOLE) return 0;
        if (p == P_TONE) return 1;
        if (p == P_DYN) return 2;
        if (p == P_PRESET) return 3;
        return 4;
    }

    private void refreshNav() {
        int sel = tabIndexOf(currentPage);
        for (int i = 0; i < tabIcons.size(); i++) {
            boolean on = i == sel;
            tabIcons.get(i).setSel(on);
            tabLabels.get(i).setTextColor(on ? Glass.accent : Glass.dimColor);
            tabLabels.get(i).setTypeface(android.graphics.Typeface.create("sans-serif", on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
        }
        if (btnBack != null) btnBack.setVisibility(isSubPage(currentPage) ? View.VISIBLE : View.GONE);
    }

    private void selectPage(int idx, boolean animate) {
        if (idx < 0 || idx >= PAGE_COUNT) return;
        if (currentPage != idx || pageHost.getChildCount() == 0) {
            if (pages[idx] == null) pages[idx] = buildPage(idx);
            pageHost.removeAllViews();
            pageHost.addView(pages[idx], new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (cfgLoaded) syncUiFromCfg();
            refreshCustomChips();
            refreshABChips();
            refreshExclInfo();
        }
        currentPage = idx;
        lastPage = idx;
        headerTitle.setText(t(NAV[idx][0], NAV[idx][1]));
        boolean sub = isSubPage(idx);
        headerSub.setText(sub ? t("更多 · 点左上角返回", "More · tap top-left to go back") : t(NAV[idx][2], NAV[idx][1]));
        refreshNav();
        if (animate) {
            pageHost.setAlpha(0f);
            pageHost.setTranslationY(d(14));
            pageHost.animate().alpha(1f).translationY(0).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private View buildPage(int idx) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(d(16), d(6), d(16), d(28));
        switch (idx) {
            case P_CONSOLE:
                buildConsole(col);
                break;
            case P_TONE:
                buildTone(col);
                break;
            case P_SPACE:
                buildSpace(col);
                break;
            case P_DYN:
                buildDyn(col);
                break;
            case P_PRESET:
                buildPresets(col);
                break;
            case P_SPEC:
                buildSpec(col);
                break;
            case P_QUICK:
                buildQuick(col);
                break;
            case P_TOOLS:
                buildTools(col);
                break;
            case P_LOOK:
                buildLook(col);
                break;
            case P_MORE:
                buildMore(col);
                break;
        }
        sv.addView(col);
        return sv;
    }

    // ============================================================ shared builders
    /** 只保留右侧轻量的“重置本页”，不再重复页面大标题 */
    private LinearLayout sectionHeader(String title, String sub, final int resetSec) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(d(2), d(0), d(2), d(2));
        if (resetSec >= 0) {
            View spacer = new View(this);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            TextView rs = Ui.label(this, t("重置本页", "Reset page"), 11.5f, Glass.dimColor, false);
            rs.setPadding(d(10), d(6), d(4), d(6));
            rs.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.bump(MainActivity.this);
                    resetSection(resetSec);
                }
            });
            row.addView(rs);
        }
        return row;
    }

    /** 可折叠的“高级工具”卡片：默认收起，点标题展开；展开后的内容直接加在返回的 body 容器里 */
    private LinearLayout expandSection(LinearLayout col, int topMargin, String title, String summary) {
        LinearLayout head = Ui.card(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.label(this, title, 14.5f, Glass.textColor, true));
        TextView sm = Ui.label(this, summary, 11, Glass.dimColor, false);
        sm.setPadding(0, d(2), 0, 0);
        tx.addView(sm);
        head.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView arrow = Ui.label(this, "›", 22, Glass.dimColor, false);
        arrow.setPadding(d(8), 0, 0, 0);
        head.addView(arrow);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = d(topMargin);
        col.addView(head, hlp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        col.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(MainActivity.this);
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "⌄" : "›");
            }
        });
        return body;
    }

    /** 卡片内嵌的折叠行（不带独立卡片背景） */
    private LinearLayout expandBlock(LinearLayout parent, String title, String summary) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, d(12), 0, d(4));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.label(this, title, 13.5f, Glass.textColor, true));
        TextView sm = Ui.label(this, summary, 10.5f, Glass.dimColor, false);
        sm.setPadding(0, d(2), 0, 0);
        tx.addView(sm);
        head.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView arrow = Ui.label(this, "›", 20, Glass.dimColor, false);
        head.addView(arrow);
        parent.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        parent.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(MainActivity.this);
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "⌄" : "›");
            }
        });
        return body;
    }

    private HSlider sliderBlock(LinearLayout parent, String label, HSlider.Listener listener) {
        HSlider s = new HSlider(this);
        s.setListener(listener);
        TextView tv = Ui.label(this, "", 12, Glass.chipTextSel, true);
        parent.addView(s);
        parent.addView(tv);
        LinearLayout wrap = new LinearLayout(this);
        return s;
    }

    private LinearLayout sliderRow(String label, HSlider s, TextView tv) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.label(this, label, 13, Glass.textColor, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tv);
        box.addView(head);
        box.addView(s);
        return box;
    }

    private LinearLayout toggleRow(String title, String sub, ToggleView sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, d(2), 0, d(2));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams txlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txlp.rightMargin = d(10);
        tx.addView(Ui.label(this, title, 14.5f, Glass.textColor, true));
        if (sub != null && !sub.isEmpty()) {
            TextView st = Ui.label(this, sub, 11.5f, Glass.subColor, false);
            st.setLineSpacing(d(2), 1f);
            tx.addView(st);
        }
        row.addView(tx, txlp);
        row.addView(sw);
        return row;
    }

    private TextView chip(String text, boolean selected) {
        TextView c = Ui.label(this, text, 12, selected ? Glass.chipTextSel : Glass.chipText, true);
        c.setGravity(Gravity.CENTER);
        c.setPadding(d(4), d(10), d(4), d(10));
        c.setBackground(Glass.pill(this, selected));
        c.setClickable(true);
        return c;
    }

    private void setChipSel(TextView c, boolean selected) {
        c.setTextColor(selected ? Glass.chipTextSel : Glass.chipText);
        c.setBackground(Glass.pill(this, selected));
    }

    // ============================================================ v5 通用绑定器（用完即释放，不留一堆控件字段）
    private interface FRef { float get(); }
    private interface FSet { void set(float v); }
    private interface BRef { boolean get(); }
    private interface BSet { void set(boolean v); }
    private interface IRef { int get(); }
    private interface ISet { void set(int v); }

    private final List<Runnable> binders = new ArrayList<>();

    private void bind(Runnable r) {
        binders.add(r);
    }

    private void vHint(LinearLayout parent, String text) {
        TextView h = Ui.label(this, text, 11, Glass.dimColor, false);
        h.setLineSpacing(d(2), 1f);
        h.setPadding(0, d(2), 0, d(4));
        parent.addView(h);
    }

    /** 可折叠功能卡：整卡开启/关闭，打开后才展开参数，界面一眼干净 */
    private LinearLayout toggleCard(LinearLayout col, int topMargin, String title, String human,
                                    final BRef ref, final BSet set, final int resetSec) {
        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = d(topMargin);
        col.addView(card, lp);
        final ToggleView sw = new ToggleView(this);
        card.addView(toggleRow(title, human, sw));
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body);
        sw.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                pushUndo(cfg.copy());
                set.set(checked);
                body.setVisibility(checked ? View.VISIBLE : View.GONE);
                Ui.bump(MainActivity.this);
                scheduleApply(false);
            }
        });
        bind(new Runnable() {
            @Override
            public void run() {
                boolean on = ref.get();
                sw.setChecked(on);
                body.setVisibility(on ? View.VISIBLE : View.GONE);
            }
        });
        return body;
    }

    private HSlider vSlider(LinearLayout parent, String label, final FRef ref, final FSet set,
                            float min, float max, float step, float center, boolean centered,
                            final String suffix, final int dec) {
        final HSlider s = new HSlider(this);
        s.setRange(min, max, step);
        s.setCenter(center, centered);
        final TextView tv = Ui.label(this, "", 12, Glass.chipTextSel, true);
        s.setListener(new HSlider.Listener() {
            @Override
            public void onStart() {
                pendingBefore = cfg.copy();
            }

            @Override
            public void onValue(float v, boolean c, boolean tk) {
                set.set(v);
                tv.setText(fmt(v, suffix, dec));
                if (tk) Ui.tick(MainActivity.this);
                if (c) {
                    commitPending();
                    scheduleApply(false);
                }
            }
        });
        parent.addView(sliderRow(label, s, tv));
        bind(new Runnable() {
            @Override
            public void run() {
                float v = ref.get();
                s.setValue(v);
                tv.setText(fmt(v, suffix, dec));
            }
        });
        return s;
    }

    private void vChips(LinearLayout parent, String label, final String[] names, final IRef ref, final ISet set) {
        if (label != null && !label.isEmpty()) {
            TextView lt = Ui.label(this, label, 12.5f, Glass.textColor, true);
            lt.setPadding(0, d(6), 0, d(2));
            parent.addView(lt);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView c = chip(names[i], i == ref.get());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(5);
            row.addView(c, lp);
            chips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (suppress) return;
                    Ui.tick(MainActivity.this);
                    pushUndo(cfg.copy());
                    set.set(idx);
                    for (int k = 0; k < chips.size(); k++) setChipSel(chips.get(k), k == idx);
                    scheduleApply(false);
                }
            });
        }
        parent.addView(row);
        bind(new Runnable() {
            @Override
            public void run() {
                int sel = ref.get();
                for (int k = 0; k < chips.size(); k++) setChipSel(chips.get(k), k == sel);
            }
        });
    }

    // ============================================================ PAGE 0 调音台
    private void buildConsole(LinearLayout col) {
        col.addView(sectionHeader(t("实时调音台", "Live console"), t("拖动曲线或均衡柱 · 目标曲线对比", "Drag curve or bands · target overlay"), 0));

        // v5: 一键场景（不想研究参数时，直接点一个场景先用起来）
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = d(4);
        col.addView(quick, qlp);
        String[] qn = {t("CF 外放辨位", "CF Speaker"), t("游戏", "Game"), t("电影", "Cinema"), t("音乐", "Music")};
        final int[] qi = {Config.CF_IDX, 12, 11, 5};
        for (int i = 0; i < 4; i++) {
            final int idx = qi[i];
            TextView c = chip(qn[i], false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(6);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.tick(MainActivity.this);
                    onPresetClick(idx);
                    toast(t("已切换场景：", "Scene: ") + t(Config.PRESET_NAMES[idx], Config.PRESET_NAMES_EN[idx]));
                }
            });
            quick.addView(c, lp);
        }

        LinearLayout hero = Ui.card(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = d(4);
        col.addView(hero, hlp);

        swEnabled = new ToggleView(this);
        LinearLayout heroHead = toggleRow(t("全局音效接管", "Global effect"), t("长按可临时直通对比（松开恢复）", "Long-press to temporarily bypass"), swEnabled);
        hero.addView(heroHead);
        swEnabled.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                pushUndo(cfg.copy());
                cfg.enabled = checked;
                Ui.bump(MainActivity.this);
                scheduleApply(true);
            }
        });
        swEnabled.setOnHold(new ToggleView.OnHold() {
            private boolean prev = true;

            @Override
            public void onHoldStart() {
                prev = cfg.enabled;
                bypassing = true;
                Ui.strong(MainActivity.this);
                toast(t("临时直通（松开恢复）", "Temporary bypass (release to restore)"));
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Config tmp = cfg.copy();
                        tmp.enabled = false;
                        Engine.writeConfig(tmp.toText());
                    }
                }).start();
                if (curve != null) curve.setAlpha(0.35f);
            }

            @Override
            public void onHoldEnd() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Config tmp = cfg.copy();
                        tmp.enabled = prev;
                        Engine.writeConfig(tmp.toText());
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                bypassing = false;
                                if (curve != null) curve.setAlpha(1f);
                                refreshFromEngine(false);
                            }
                        });
                    }
                }).start();
            }
        });

        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d(188));
        crlp.topMargin = d(6);
        curve = new ResponseCurveView(this);
        hero.addView(curve, crlp);
        curve.setListener(new ResponseCurveView.Listener() {
            @Override
            public void onBandDrag(int index, float db, boolean committed) {
                cfg.bands[index] = db;
                if (eq != null) eq.setGains(cfg.bands);
                if (committed) {
                    scheduleApply(false);
                }
            }
        });
        meter = new MeterView(this);
        hero.addView(meter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d(56)));

        // 目标曲线校准（收进折叠行，平时不打扰主界面）
        LinearLayout targetBody = expandBlock(hero, t("参考曲线校准", "Target calibration"), t("选目标曲线，一键对齐或叠加对比", "Pick a target curve and align in one tap"));
        LinearLayout tl = new LinearLayout(this);
        tl.setOrientation(LinearLayout.VERTICAL);
        targetBody.addView(tl);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(6);
        tl.addView(row, rlp);
        String[] tnames = {t("关", "Off"), t("平直", "Flat"), t("哈曼耳机", "Harman"), t("外放补偿", "External"), t("自定义", "Custom")};
        targetChips.clear();
        for (int i = 0; i < 5; i++) {
            final int idx = i - 1;
            TextView c = chip(tnames[i], idx == targetIdx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(4);
            row.addView(c, lp);
            targetChips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.tick(MainActivity.this);
                    targetIdx = idx;
                    refreshTargetChips();
                    refreshCurveTarget();
                }
            });
        }
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = d(6);
        tl.addView(btns, blp);
        btns.addView(Ui.button(this, t("柔和对齐 (60%)", "Snap 60%"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                alignToTarget(0.6f);
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ap = Ui.button(this, t("直接套用目标", "Apply target"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                alignToTarget(1f);
            }
        });
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        al.leftMargin = d(6);
        btns.addView(ap, al);

        // 15 段均衡
        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = d(12);
        col.addView(card, clp);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.label(this, t("15 段均衡", "15-band EQ"), 14, Glass.textColor, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);
        eq = new EqView(this);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d(246));
        elp.topMargin = d(4);
        card.addView(eq, elp);
        eq.setListener(new EqView.Listener() {
            @Override
            public void onGainChanged(int index, float db, boolean committed) {
                cfg.bands[index] = db;
                if (curve != null) curve.setConfig(cfg);
                if (committed) {
                    commitPending();
                    scheduleApply(false);
                }
            }
        });
    }

    private void refreshTargetChips() {
        for (int i = 0; i < targetChips.size(); i++) {
            boolean sel = (i - 1) == targetIdx;
            targetChips.get(i).setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
            targetChips.get(i).setBackground(Glass.pill(this, sel));
        }
    }

    private float[] currentTarget() {
        if (targetIdx == 0) return new float[Config.BANDS];
        if (targetIdx == 1) return T_HARMAN.clone();
        if (targetIdx == 2) return T_EXTERNAL.clone();
        if (targetIdx == 3) {
            SharedPreferences sp = getSharedPreferences("globaleq_prefs", MODE_PRIVATE);
            String s = sp.getString("custom_target", "");
            if (!s.trim().isEmpty()) {
                String[] p = s.split(",");
                if (p.length >= Config.BANDS) {
                    float[] out = new float[Config.BANDS];
                    for (int i = 0; i < Config.BANDS; i++) {
                        try {
                            out[i] = Config.clamp(Float.parseFloat(p[i].trim()), -12f, 12f);
                        } catch (Exception ignore) {
                        }
                    }
                    return out;
                }
            }
            return T_HARMAN.clone();
        }
        return null;
    }

    private void refreshCurveTarget() {
        if (curve != null) curve.setTarget(currentTarget());
    }

    private void alignToTarget(float ratio) {
        float[] target = currentTarget();
        if (target == null) {
            toast(t("先选一条目标曲线", "Pick a target curve first"));
            return;
        }
        pushUndo(cfg.copy());
        for (int i = 0; i < Config.BANDS; i++) {
            cfg.bands[i] = Config.clamp(cfg.bands[i] + (target[i] - cfg.bands[i]) * ratio, -12f, 12f);
        }
        Ui.bump(this);
        if (eq != null) eq.setGainsAnimated(cfg.bands);
        refreshCurve();
        // 若目标非平直，同时把低/高架往目标风格靠一点
        if (targetIdx == 1 || targetIdx == 2) {
            cfg.lowShelf = Config.clamp(cfg.lowShelf + (targetIdx == 1 ? 3f : -4f) * ratio * 0.3f - cfg.lowShelf * 0, -18f, 18f);
        }
        syncSlidersOnly();
        scheduleApply(false);
        setStatus(t("已向目标曲线对齐", "Aligned to target"));
    }

    // ============================================================ PAGE 1 音色与声场
    private void buildTone(LinearLayout col) {
        col.addView(sectionHeader(t("音色工坊", "Tone Lab"), t("先调基础音色，再按需打开下面的小工具（关闭时参数自动收起）", "Basic tone first, then optional tools (parameters fold away when off)"), 1));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("均衡与音色", "Tone"), 14, Glass.textColor, true));

        sPre = new HSlider(this); sPre.setRange(-12f, 6f, 0.5f); sPre.setCenter(0f, true); sPre.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.preamp = v; tvPre.setText(fmt(v, " dB", 1)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvPre = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("前级增益", "Preamp"), sPre, tvPre), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sLow = new HSlider(this); sLow.setRange(-18f, 18f, 0.5f); sLow.setCenter(0f, true); sLow.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.lowShelf = v; tvLow.setText(fmt(v, " dB", 1)); refreshCurve(); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvLow = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("低音增强（120 Hz 低架）", "Bass shelf (120 Hz)"), sLow, tvLow), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sHigh = new HSlider(this); sHigh.setRange(-18f, 18f, 0.5f); sHigh.setCenter(0f, true); sHigh.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.highShelf = v; tvHigh.setText(fmt(v, " dB", 1)); refreshCurve(); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvHigh = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("高音增强（6 kHz 高架）", "Treble shelf (6 kHz)"), sHigh, tvHigh), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sVocal = new HSlider(this); sVocal.setRange(0f, 9f, 0.5f); sVocal.setCenter(0f, false); sVocal.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.vocal = v; tvVocal.setText(fmt(v, " dB", 1)); refreshCurve(); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvVocal = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("人声清晰度（2.8 kHz）", "Vocal clarity (2.8 kHz)"), sVocal, tvVocal), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        c2.addView(Ui.label(this, t("低频增强", "Sub & bass"), 15, Glass.textColor, true));

        sVbass = new HSlider(this); sVbass.setRange(0f, 10f, 0.5f); sVbass.setCenter(0f, false); sVbass.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.virtualBass = v; tvVbass.setText(fmt(v, "", 1) + " / 10"); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvVbass = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c2.addView(sliderRow(t("虚拟低音（谐波低音）", "Virtual bass (harmonics)"), sVbass, tvVbass), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vHint(c2, t("把 150 Hz 以下的低频「翻译」成耳机/小喇叭听得到的谐波，低音更饱满", "Turns <150 Hz bass into audible harmonics for headphones / small speakers"));

        LinearLayout advTone = expandSection(col, 12,
                t("高级音色工具", "Advanced tone tools"),
                t("4 段 PEQ · 谐波激励 · 空气感 · 瞬态整形（点开调整）", "4-band PEQ · exciter · air · transient — tap to open"));
        buildPeqCard(advTone);
        buildExcCard(advTone);
    }

    // —— 自由参数均衡 PEQ
    private void buildPeqCard(LinearLayout col) {
        final LinearLayout peqBody = toggleCard(col, 12, t("自由参数均衡（4 段 PEQ）", "Free parametric EQ (4 bands)"),
                t("精确雕刻某一段频率：比如单独把枪声刺耳的 2.5kHz 挖掉，或给脚步 1kHz 加一点", "Surgical EQ: notch harsh 2.5 kHz gunshot, lift 1 kHz footsteps"),
                new BRef() { public boolean get() { return cfg.peqOn; } },
                new BSet() { public void set(boolean v) { cfg.peqOn = v; } }, 1);
        final String[] peqTypes = {t("峰值", "Peak"), t("低架", "Low"), t("高架", "High"), t("陷波", "Notch")};
        for (int b = 0; b < 4; b++) {
            final int bi = b;
            if (b > 0) addDivider(peqBody);
            peqBody.addView(Ui.label(this, t("第 ", "Band ") + (b + 1) + t(" 段", ""), 13, Glass.textColor, true));
            vChips(peqBody, null, peqTypes, new IRef() { public int get() { return cfg.peqType[bi]; } }, new ISet() { public void set(int v) { cfg.peqType[bi] = v; } });
            final HSlider fs = new HSlider(this);
            fs.setRange(0f, 100f, 0.5f);
            fs.setCenter(50f, false);
            final TextView ftv = Ui.label(this, "", 12, Glass.chipTextSel, true);
            fs.setListener(new HSlider.Listener() {
                public void onStart() { pendingBefore = cfg.copy(); }
                public void onValue(float v, boolean cm, boolean tk) {
                    float hz = (float) (20.0 * Math.pow(1000.0, v / 100.0));
                    cfg.peqFreq[bi] = Math.round(hz);
                    ftv.setText(fmtHz(cfg.peqFreq[bi]));
                    if (tk) Ui.tick(MainActivity.this);
                    if (cm) { commitPending(); scheduleApply(false); }
                }
            });
            peqBody.addView(sliderRow(t("频率", "Frequency"), fs, ftv));
            bind(new Runnable() {
                public void run() {
                    float hz = Config.clamp(cfg.peqFreq[bi], 20f, 20000f);
                    fs.setValue((float) (100.0 * Math.log(hz / 20.0) / Math.log(1000.0)));
                    ftv.setText(fmtHz(cfg.peqFreq[bi]));
                }
            });
            vSlider(peqBody, t("Q 值（越小越宽，越大越窄越精准）", "Q (smaller = wider, larger = sharper)"),
                    new FRef() { public float get() { return cfg.peqQ[bi]; } },
                    new FSet() { public void set(float v) { cfg.peqQ[bi] = v; } },
                    0.3f, 8f, 0.1f, 1f, false, "", 1);
            vSlider(peqBody, t("增益", "Gain"),
                    new FRef() { public float get() { return cfg.peqGain[bi]; } },
                    new FSet() { public void set(float v) { cfg.peqGain[bi] = v; } },
                    -18f, 18f, 0.5f, 0f, true, " dB", 1);
        }
        vHint(peqBody, t("提示：只想削不想加，就用峰值 + 负增益；陷波用来干掉某个固定频率的啸叫", "Tip: Peak + negative gain cuts; Notch removes one fixed frequency"));
    }

    private void buildExcCard(LinearLayout col) {
        LinearLayout excBody = toggleCard(col, 12, t("谐波激励器", "Harmonic exciter"),
                t("给声音加一层泛音：人声和脚步更饱满有质感；偶次多一点偏暖，奇次多一点偏亮", "Adds warmth / presence harmonics. Even = warmer, odd = brighter"),
                new BRef() { public boolean get() { return cfg.excOn; } },
                new BSet() { public void set(boolean v) { cfg.excOn = v; } }, 1);
        vSlider(excBody, t("驱动量（加多少）", "Drive"),
                new FRef() { public float get() { return cfg.excDrive; } },
                new FSet() { public void set(float v) { cfg.excDrive = v; } },
                0f, 10f, 0.5f, 4f, false, "", 1);
        vSlider(excBody, t("偶次谐波比例（0% 偏亮 ←→ 100% 偏暖）", "Even order (0% bright / 100% warm)"),
                new FRef() { public float get() { return cfg.excEven * 100f; } },
                new FSet() { public void set(float v) { cfg.excEven = v / 100f; } },
                0f, 100f, 2f, 30f, false, "%", 0);
        vSlider(excBody, t("起始频率（低于它的声音不处理）", "Start frequency"),
                new FRef() { public float get() { return cfg.excFreq; } },
                new FSet() { public void set(float v) { cfg.excFreq = v; } },
                500f, 6000f, 100f, 2000f, false, " Hz", 0);
        vHint(excBody, t("建议驱动 3～5 起步：听感应该更立体，而不是更吵", "Try drive 3-5: richer, not louder"));

        LinearLayout airBody = toggleCard(col, 12, t("空气感（只提 9kHz 以上）", "Air (lift only above 9 kHz)"),
                t("只给超高频加一点点亮度，声音更通透不闷，又不像普通高音那样容易刺耳", "Lifts only the top octave: open and airy without harshness"),
                new BRef() { public boolean get() { return cfg.airOn; } },
                new BSet() { public void set(boolean v) { cfg.airOn = v; } }, 1);
        vSlider(airBody, t("强度", "Amount"),
                new FRef() { public float get() { return cfg.air; } },
                new FSet() { public void set(float v) { cfg.air = v; } },
                0f, 10f, 0.5f, 4f, false, "", 1);
        vHint(airBody, t("3～6 最自然；超过 7 齿音会变明显", "3-6 sounds natural; above 7 sibilance shows"));

        LinearLayout tsBody = toggleCard(col, 12, t("瞬态整形（起音 / 尾音）", "Transient shaper"),
                t("只管声音的开头和尾巴：增强起音让脚步、敲击更干脆先到；加尾音让声音更柔更绵长", "Shapes attack vs. tail: punchier footsteps or softer, longer decay"),
                new BRef() { public boolean get() { return cfg.tsOn; } },
                new BSet() { public void set(boolean v) { cfg.tsOn = v; } }, 1);
        vSlider(tsBody, t("起音（+ 更硬朗 / − 更柔和）", "Attack"),
                new FRef() { public float get() { return cfg.tsAttack; } },
                new FSet() { public void set(float v) { cfg.tsAttack = v; } },
                -12f, 12f, 0.5f, 0f, true, " dB", 1);
        vSlider(tsBody, t("尾音（+ 更绵长 / − 更干净）", "Sustain"),
                new FRef() { public float get() { return cfg.tsSustain; } },
                new FSet() { public void set(float v) { cfg.tsSustain = v; } },
                -12f, 12f, 0.5f, 0f, true, " dB", 1);
        vHint(tsBody, t("听脚步/枪声：起音 +3 左右更打耳，尾音 −2 左右更干净利落", "Try attack +3 and sustain -2 for crisp footsteps"));
    }

    private String fmtHz(float hz) {
        return hz >= 1000f ? String.format(Locale.US, "%.1f kHz", hz / 1000f) : Math.round(hz) + " Hz";
    }

    private void addDivider(LinearLayout parent) {
        View v = Ui.divider(this, d(8), d(8));
        if (v != null) parent.addView(v);
    }

    private String balText(float v) {
        int p = Math.round(v * 100);
        if (Math.abs(p) < 2) return t("居中", "Center");
        return p < 0 ? ("L " + (-p) + "%") : ("R " + p + "%");
    }

    private String fmt(float v, String unit, int dec) {
        return String.format(Locale.US, "%." + dec + "f", v) + unit;
    }

    // ============================================================ PAGE 2 声场与环绕
    private void buildSpace(LinearLayout col) {
        col.addView(sectionHeader(t("声场与环绕", "Spatial"), t("决定声音从哪儿来：宽度、环绕、人声居中、左右微调、混响空间", "Where sounds sit: width, surround, center, L/R trim, reverb"), 2));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("立体声与基础清理", "Stereo & cleanup"), 15, Glass.textColor, true));
        vHint(c1, t("宽度决定左右拉得多开；串音混合让耳机两边互相漏一点，久听不累", "Width spreads the sides; crossfeed blends L/R for comfortable listening"));

        sWidth = new HSlider(this); sWidth.setRange(0f, 2f, 0.05f); sWidth.setCenter(1f, false); sWidth.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.width = v; tvWidth.setText(fmt(v, "×", 2)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvWidth = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("立体声宽度", "Stereo width"), sWidth, tvWidth), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sCf = new HSlider(this); sCf.setRange(0f, 1f, 0.01f); sCf.setCenter(0f, false); sCf.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.crossfeed = v; tvCf.setText(Math.round(v * 100) + "%"); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvCf = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("串音混合（耳机更耐听）", "Crossfeed"), sCf, tvCf), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sBal = new HSlider(this); sBal.setRange(-1f, 1f, 0.02f); sBal.setCenter(0f, true); sBal.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.balance = v; tvBal.setText(balText(v)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvBal = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("左右声道平衡", "Left / right balance"), sBal, tvBal), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        sHp = new HSlider(this); sHp.setRange(0f, 300f, 10f); sHp.setCenter(0f, false); sHp.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.highpass = v; tvHp.setText(Math.round(v) + " Hz"); refreshCurve(); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvHp = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("低切（消除超低频轰鸣）", "High-pass (rumble filter)"), sHp, tvHp), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout cenBody = toggleCard(col, 12, t("中置增强（对话 / 脚步突出）", "Center / dialogue boost"),
                t("把左右声道正中间那块声音托出来：人声、脚步声、枪声主体更靠前，背景音自动退后", "Pulls the center image forward: voices and footsteps pop out of the mix"),
                new BRef() { public boolean get() { return cfg.centerOn; } },
                new BSet() { public void set(boolean v) { cfg.centerOn = v; } }, 2);
        vSlider(cenBody, t("强度", "Amount"),
                new FRef() { public float get() { return cfg.center; } },
                new FSet() { public void set(float v) { cfg.center = v; } },
                0f, 10f, 0.5f, 5f, false, "", 1);
        vHint(cenBody, t("只作用于 250Hz～5kHz 的中间声；太高会让中频发凸、声音像贴脸", "Works on 250 Hz-5 kHz center content; too high sounds boxy"));

        LinearLayout surBody = toggleCard(col, 12, t("虚拟环绕（耳机包围感）", "Virtual surround"),
                t("把左右声道互相延迟一点点再叠回去，耳机里更宽、更有方向感和包围感，听声辨位加分", "Cross-delays L/R slightly for width and directional cues in headphones"),
                new BRef() { public boolean get() { return cfg.surround > 0.05f; } },
                new BSet() { public void set(boolean v) { cfg.surround = v ? 5f : 0f; } }, 2);
        vSlider(surBody, t("环绕强度", "Strength"),
                new FRef() { public float get() { return cfg.surround; } },
                new FSet() { public void set(float v) { cfg.surround = v; } },
                0f, 10f, 0.5f, 5f, false, "", 1);
        vHint(surBody, t("建议 3～6：既有方向感，又不会糊掉定位", "3-6 adds width without smearing position"));

        buildReverbCard(col);
        buildMsCard(col);
        buildLrCard(col);
    }

    private void buildReverbCard(LinearLayout col) {
        LinearLayout cR = Ui.card(this);
        LinearLayout.LayoutParams lr2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lr2.topMargin = d(12);
        col.addView(cR, lr2);
        cR.addView(Ui.label(this, t("混响与空间感", "Reverb & space"), 15, Glass.textColor, true));
        vHint(cR, t("给干瘪的声音加一点环境：选空间类型 + 强度，还能调预延迟和低切避免发闷", "Adds environment: pick a space, then set mix, predelay and low-cut"));

        sReverb = new HSlider(this); sReverb.setRange(0f, 1f, 0.01f); sReverb.setCenter(0f, false); sReverb.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.reverb = v; tvReverb.setText(Math.round(v * 100) + "%"); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvReverb = Ui.label(this, "", 12, Glass.chipTextSel, true);
        cR.addView(sliderRow(t("混响强度（0 = 关闭）", "Reverb mix (0 = off)"), sReverb, tvReverb), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(cR);

        sRoom = new HSlider(this); sRoom.setRange(0f, 1f, 0.01f); sRoom.setCenter(0f, false); sRoom.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.room = v; tvRoom.setText(Math.round(v * 100) + "%"); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvRoom = Ui.label(this, "", 12, Glass.chipTextSel, true);
        cR.addView(sliderRow(t("混响空间大小（衰减时间）", "Room size (decay)"), sRoom, tvRoom), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        vChips(cR, t("空间类型", "Space type"), new String[]{t("房间", "Room"), t("大厅", "Hall"), t("教堂", "Church"), t("体育馆", "Stadium")},
                new IRef() { public int get() { return cfg.rvSpace; } },
                new ISet() { public void set(int v) { cfg.rvSpace = v; } });
        vSlider(cR, t("预延迟（先听到直达声，再进混响）", "Pre-delay"),
                new FRef() { public float get() { return cfg.rvPredelay; } },
                new FSet() { public void set(float v) { cfg.rvPredelay = v; } },
                0f, 80f, 1f, 0f, false, " ms", 0);
        vSlider(cR, t("混响低切（0 = 不切，防低频发浑）", "Reverb low-cut (0 = off)"),
                new FRef() { public float get() { return cfg.rvLowcut; } },
                new FSet() { public void set(float v) { cfg.rvLowcut = v; } },
                0f, 1000f, 10f, 0f, false, " Hz", 0);
    }

    private void buildMsCard(LinearLayout col) {
        LinearLayout msBody = toggleCard(col, 12, t("M/S 中侧独立处理", "Mid / Side processing"),
                t("把声音拆成中间和两边分别调：中间加厚，或两边拉宽/收窄，比单拉宽度更好控制", "Balance mid vs. side separately: thicken center, widen or tighten the sides"),
                new BRef() { public boolean get() { return cfg.msOn; } },
                new BSet() { public void set(boolean v) { cfg.msOn = v; } }, 2);
        vSlider(msBody, t("中间声道增益（0 = 不动）", "Mid gain"),
                new FRef() { public float get() { return cfg.msMid; } },
                new FSet() { public void set(float v) { cfg.msMid = v; } },
                -12f, 12f, 0.5f, 0f, true, " dB", 1);
        vSlider(msBody, t("两侧声道增益（0 = 不动）", "Side gain"),
                new FRef() { public float get() { return cfg.msSide; } },
                new FSet() { public void set(float v) { cfg.msSide = v; } },
                -12f, 12f, 0.5f, 0f, true, " dB", 1);
        vSlider(msBody, t("侧声道低切（0 = 不切）", "Side low-cut (0 = off)"),
                new FRef() { public float get() { return cfg.msSideHp; } },
                new FSet() { public void set(float v) { cfg.msSideHp = v; } },
                0f, 500f, 10f, 0f, false, " Hz", 0);
        vHint(msBody, t("侧声道低切把两边的低频清掉，低音会更集中在中间、不散", "Clears low end from the sides so bass stays centered and tight"));

        LinearLayout bmBody = toggleCard(col, 12, t("低音合单（Bass Mono）", "Bass mono maker"),
                t("把左右两边声道的低音并成一股：低音更集中有力、不飘，外放和耳机都管用", "Collapses stereo bass into mono: tighter, punchier, centered low end"),
                new BRef() { public boolean get() { return cfg.bassmonoOn; } },
                new BSet() { public void set(boolean v) { cfg.bassmonoOn = v; } }, 2);
        vSlider(bmBody, t("合单上限频率", "Mono below"),
                new FRef() { public float get() { return cfg.bassmonoHz; } },
                new FSet() { public void set(float v) { cfg.bassmonoHz = v; } },
                60f, 300f, 10f, 120f, false, " Hz", 0);
    }

    private void buildLrCard(LinearLayout col) {
        LinearLayout cLR = Ui.card(this);
        LinearLayout.LayoutParams lr3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lr3.topMargin = d(12);
        col.addView(cLR, lr3);
        cLR.addView(Ui.label(this, t("左右声道微调（修偏音）", "Left / right trim"), 15, Glass.textColor, true));
        vHint(cLR, t("感觉一边声音更大或更先到？单独给左/右加增益或毫秒级延时来校正", "One side louder or earlier? Trim gain or add a tiny delay per side"));

        vSlider(cLR, t("左声道增益（+ 左更响）", "Left gain"),
                new FRef() { public float get() { return cfg.lrGainL; } },
                new FSet() { public void set(float v) { cfg.lrGainL = v; } },
                -6f, 6f, 0.5f, 0f, true, " dB", 1);
        vSlider(cLR, t("右声道增益（+ 右更响）", "Right gain"),
                new FRef() { public float get() { return cfg.lrGainR; } },
                new FSet() { public void set(float v) { cfg.lrGainR = v; } },
                -6f, 6f, 0.5f, 0f, true, " dB", 1);
        vSlider(cLR, t("左声道延时（0 = 不延迟）", "Left delay"),
                new FRef() { public float get() { return cfg.lrDelayL; } },
                new FSet() { public void set(float v) { cfg.lrDelayL = v; } },
                0f, 5f, 0.05f, 0f, false, " ms", 2);
        vSlider(cLR, t("右声道延时（0 = 不延迟）", "Right delay"),
                new FRef() { public float get() { return cfg.lrDelayR; } },
                new FSet() { public void set(float v) { cfg.lrDelayR = v; } },
                0f, 5f, 0.05f, 0f, false, " ms", 2);
        vHint(cLR, t("小提示：延时超过 1ms 耳朵开始能感到先后；修声像通常 0.1～0.5ms 就够", "Above 1 ms you hear the shift; 0.1-0.5 ms usually fixes the image"));
    }

    // ============================================================ PAGE 3 动态处理
    private void buildDyn(LinearLayout col) {
        col.addView(sectionHeader(t("动态处理", "Dynamics"), t("管音量变化：防爆音、压枪声、提脚步、稳响度（关闭的项目参数自动收起）", "Keep levels in check: limiter, comp, gate, loudness"), 3));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);

        swLimiter = new ToggleView(this);
        c1.addView(toggleRow(t("限幅器", "Limiter"), t("防止大音量削波失真（长按主开关可临时直通 A/B）", "Prevents clipping"), swLimiter));
        sLimit = new HSlider(this); sLimit.setRange(-24f, 0f, 0.5f); sLimit.setCenter(0f, false); sLimit.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.limitDb = v; tvLimit.setText(fmt(v, " dB", 1)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvLimit = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("限幅阈值", "Limiter threshold"), sLimit, tvLimit), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        swComp = new ToggleView(this);
        c1.addView(toggleRow(t("动态压缩", "Compressor"), t("减小响度落差，听感更饱满", "Evens out dynamics"), swComp));
        sCompT = new HSlider(this); sCompT.setRange(-40f, 0f, 1f); sCompT.setCenter(0f, false); sCompT.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.compThresh = v; tvCompT.setText(fmt(v, " dB", 0)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvCompT = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("压缩阈值", "Threshold"), sCompT, tvCompT), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sCompR = new HSlider(this); sCompR.setRange(1f, 12f, 0.5f); sCompR.setCenter(0f, false); sCompR.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.compRatio = v; tvCompR.setText(fmt(v, ":1", 1)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvCompR = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("压缩比", "Ratio"), sCompR, tvCompR), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sCompA = new HSlider(this); sCompA.setRange(1f, 100f, 1f); sCompA.setCenter(0f, false); sCompA.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.compAttack = v; tvCompA.setText(fmt(v, " ms", 0)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvCompA = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("启动时间", "Attack"), sCompA, tvCompA), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sCompRl = new HSlider(this); sCompRl.setRange(20f, 1000f, 10f); sCompRl.setCenter(0f, false); sCompRl.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.compRelease = v; tvCompRl.setText(fmt(v, " ms", 0)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvCompRl = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("释放时间", "Release"), sCompRl, tvCompRl), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(c1);

        swAgc = new ToggleView(this);
        c1.addView(toggleRow(t("自动增益（AGC）", "Auto gain"), t("自动把整体音量稳定在目标附近", "Keeps loudness near target"), swAgc));
        sAgcT = new HSlider(this); sAgcT.setRange(-30f, -8f, 1f); sAgcT.setCenter(0f, false); sAgcT.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.agcTarget = v; tvAgcT.setText(fmt(v, " dB", 0)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvAgcT = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c1.addView(sliderRow(t("目标响度", "Target level"), sAgcT, tvAgcT), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout advDyn = expandSection(col, 12,
                t("高级动态", "Advanced dynamics"),
                t("动态 EQ · 预判限幅 · 三段压缩 · 噪声门 · LUFS · 扬声器保护", "Dynamic EQ · look-ahead · multiband · gate · LUFS · speaker guard"));

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        advDyn.addView(c2, l2);
        swDeq = new ToggleView(this);
        c2.addView(toggleRow(t("动态 EQ（低频 / 高频自动衰减）", "Dynamic EQ (low / high)"), t("低频或高频超过阈值时自动压下来，防轰头、防刺耳", "Downward dynamics on <150 Hz & >4 kHz"), swDeq));
        sDeqTh = new HSlider(this); sDeqTh.setRange(-40f, 0f, 1f); sDeqTh.setCenter(0f, false); sDeqTh.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.deqThresh = v; tvDeqTh.setText(fmt(v, " dB", 0)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvDeqTh = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c2.addView(sliderRow(t("触发阈值", "Threshold"), sDeqTh, tvDeqTh), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sDeqMax = new HSlider(this); sDeqMax.setRange(0f, 18f, 0.5f); sDeqMax.setCenter(0f, false); sDeqMax.setListener(new HSlider.Listener() {
            public void onStart() { pendingBefore = cfg.copy(); }
            public void onValue(float v, boolean c, boolean tk) { cfg.deqMax = v; tvDeqMax.setText(fmt(v, " dB", 1)); if (tk) Ui.tick(MainActivity.this); if (c) { commitPending(); scheduleApply(false); } }
        });
        tvDeqMax = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c2.addView(sliderRow(t("最大衰减量", "Max reduction"), sDeqMax, tvDeqMax), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildDynExtras(advDyn);
    }

    private void buildDynExtras(LinearLayout col) {
        LinearLayout laBody = toggleCard(col, 12, t("真峰值预判限幅（Look-ahead）", "Look-ahead true-peak limiter"),
                t("提前 2 毫秒看到即将冲顶的峰值，先手把它压下来：鼓点、枪声不炸耳，配合上面的限幅器一起用", "Sees peaks 2 ms early and catches them before they clip — works with the limiter above"),
                new BRef() { public boolean get() { return cfg.laOn; } },
                new BSet() { public void set(boolean v) { cfg.laOn = v; } }, 3);
        vSlider(laBody, t("释放速度（越小恢复越快）", "Release"),
                new FRef() { public float get() { return cfg.laRelease; } },
                new FSet() { public void set(float v) { cfg.laRelease = v; } },
                20f, 500f, 10f, 120f, false, " ms", 0);
        vSlider(laBody, t("软膝（越大越平滑；0 = 硬限幅）", "Soft knee (0 = hard)"),
                new FRef() { public float get() { return cfg.limitKnee; } },
                new FSet() { public void set(float v) { cfg.limitKnee = v; } },
                0f, 12f, 0.5f, 0f, false, " dB", 1);
        vHint(laBody, t("听感上就是：同样的响度，却不容易出现破音和毛刺", "Same loudness, far less crunch and distortion"));

        LinearLayout mbBody = toggleCard(col, 12, t("三段压缩（低 / 中 / 高分开管）", "3-band compressor"),
                t("把声音分成低音、人声/脚步、高频三段各自压：枪声低频不再轰头，脚步中频反而更清楚", "Compress low / mid / high separately: tight bass, clear midrange footsteps"),
                new BRef() { public boolean get() { return cfg.mbOn; } },
                new BSet() { public void set(boolean v) { cfg.mbOn = v; } }, 3);
        mbBody.addView(Ui.label(this, t("低音段（200 Hz 以下）", "Low (<200 Hz)"), 13, Glass.textColor, true));
        vSlider(mbBody, t("阈值", "Threshold"),
                new FRef() { public float get() { return cfg.mbLowThresh; } },
                new FSet() { public void set(float v) { cfg.mbLowThresh = v; } },
                -40f, 0f, 1f, -18f, false, " dB", 0);
        vSlider(mbBody, t("压缩比", "Ratio"),
                new FRef() { public float get() { return cfg.mbLowRatio; } },
                new FSet() { public void set(float v) { cfg.mbLowRatio = v; } },
                1f, 10f, 0.5f, 3f, false, ":1", 1);
        addDivider(mbBody);
        mbBody.addView(Ui.label(this, t("中音段（200 Hz～4 kHz）", "Mid (200 Hz-4 kHz)"), 13, Glass.textColor, true));
        vSlider(mbBody, t("阈值", "Threshold"),
                new FRef() { public float get() { return cfg.mbMidThresh; } },
                new FSet() { public void set(float v) { cfg.mbMidThresh = v; } },
                -40f, 0f, 1f, -18f, false, " dB", 0);
        vSlider(mbBody, t("压缩比", "Ratio"),
                new FRef() { public float get() { return cfg.mbMidRatio; } },
                new FSet() { public void set(float v) { cfg.mbMidRatio = v; } },
                1f, 10f, 0.5f, 3f, false, ":1", 1);
        addDivider(mbBody);
        mbBody.addView(Ui.label(this, t("高音段（4 kHz 以上）", "High (>4 kHz)"), 13, Glass.textColor, true));
        vSlider(mbBody, t("阈值", "Threshold"),
                new FRef() { public float get() { return cfg.mbHighThresh; } },
                new FSet() { public void set(float v) { cfg.mbHighThresh = v; } },
                -40f, 0f, 1f, -18f, false, " dB", 0);
        vSlider(mbBody, t("压缩比", "Ratio"),
                new FRef() { public float get() { return cfg.mbHighRatio; } },
                new FSet() { public void set(float v) { cfg.mbHighRatio = v; } },
                1f, 10f, 0.5f, 3f, false, ":1", 1);
        vHint(mbBody, t("频段划得越准、压缩比越高，声音越「平」；建议阈值左右差 2～3 dB 慢慢试", "Higher ratios flatten more; start with modest settings and adjust by ear"));

        LinearLayout gateBody = toggleCard(col, 12, t("噪声门（安静时自动收声）", "Noise gate / expander"),
                t("音量低于阈值时自动把底噪、电流声压下去；一有脚步或枪声立刻放开——适合安静环境听声辨位", "Turns down hiss when quiet, opens instantly on footsteps — great for quiet-room gaming"),
                new BRef() { public boolean get() { return cfg.gateOn; } },
                new BSet() { public void set(boolean v) { cfg.gateOn = v; } }, 3);
        vSlider(gateBody, t("触发阈值（低于它就收声）", "Threshold"),
                new FRef() { public float get() { return cfg.gateThresh; } },
                new FSet() { public void set(float v) { cfg.gateThresh = v; } },
                -70f, -20f, 1f, -50f, false, " dB", 0);
        vSlider(gateBody, t("衰减深度（收多少）", "Depth"),
                new FRef() { public float get() { return cfg.gateDepth; } },
                new FSet() { public void set(float v) { cfg.gateDepth = v; } },
                0f, 30f, 0.5f, 12f, false, " dB", 1);
        vSlider(gateBody, t("释放时间（放开后多久回收到安静电平）", "Release"),
                new FRef() { public float get() { return cfg.gateRelease; } },
                new FSet() { public void set(float v) { cfg.gateRelease = v; } },
                50f, 500f, 10f, 150f, false, " ms", 0);
        vHint(gateBody, t("阈值别设太高：太高会把很轻的脚步声也切掉；一般 -55～-45 dB 比较安全", "Keep threshold around -55 to -45 dB so quiet footsteps are not cut"));

        LinearLayout lufsBody = toggleCard(col, 12, t("LUFS 自适应响度", "LUFS auto loudness"),
                t("按实际测到的平均响度，自动把整体音量慢慢拉到你要的目标：切歌、切应用不用手动调音量", "Slowly matches measured loudness to your target: no more volume jumps between tracks / apps"),
                new BRef() { public boolean get() { return cfg.lufsOn; } },
                new BSet() { public void set(boolean v) { cfg.lufsOn = v; } }, 3);
        vSlider(lufsBody, t("目标响度（-16 约等于手机正常音量）", "Target loudness"),
                new FRef() { public float get() { return cfg.lufsTarget; } },
                new FSet() { public void set(float v) { cfg.lufsTarget = v; } },
                -30f, -8f, 0.5f, -16f, false, " LUFS", 1);
        vHint(lufsBody, t("和上面的自动增益（AGC）二选一即可：AGC 更简单，LUFS 更贴近人耳听感", "Pick this or AGC above: AGC is simpler, LUFS matches perceived loudness better"));

        LinearLayout spkBody = toggleCard(col, 12, t("扬声器保护（小喇叭防破音）", "Speaker protection"),
                t("外放时自动压住最容易让喇叭破音的低频，并稍微收一点虚拟低音：音量再大也不破音、不伤喇叭", "Limits the lows that overload small speakers and eases off virtual bass: louder without crunch"),
                new BRef() { public boolean get() { return cfg.spkProtect > 0.05f; } },
                new BSet() { public void set(boolean v) { cfg.spkProtect = v ? 6f : 0f; } }, 3);
        vSlider(spkBody, t("保护强度", "Strength"),
                new FRef() { public float get() { return cfg.spkProtect; } },
                new FSet() { public void set(float v) { cfg.spkProtect = v; } },
                0f, 10f, 0.5f, 6f, false, "", 1);
        vHint(spkBody, t("戴耳机时可以关掉；外放听歌、刷视频时打开最省心", "Turn off for headphones; keep on for speaker playback"));
    }

    // ============================================================ PAGE 3 预设库
    // ============================================================ PAGE 4 预设库 · 输出设备自适应
    private void buildOutAutoCard(final LinearLayout col) {
        final android.content.SharedPreferences osp = getSharedPreferences("globaleq_out", MODE_PRIVATE);
        LinearLayout cOut = Ui.card(this);
        LinearLayout.LayoutParams lo = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lo.topMargin = d(4);
        col.addView(cOut, lo);
        final ToggleView swOut = new ToggleView(this);
        cOut.addView(toggleRow(t("跟着设备自动换预设", "Auto-switch by output device"),
                t("插上耳机、连上蓝牙自动换成你指定的预设；拔掉回外放预设，不用每次手动切", "Applies your chosen preset when headphones / Bluetooth connect or disconnect"), swOut));
        final LinearLayout outBody = new LinearLayout(this);
        outBody.setOrientation(LinearLayout.VERTICAL);
        cOut.addView(outBody);
        final String[] keys = {"out_spk", "out_hp", "out_bt"};
        final String[] labels = {t("外放时用", "On speaker"), t("有线耳机时用", "On wired headphones"), t("蓝牙耳机时用", "On Bluetooth")};
        final TextView[] vals = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int oi = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, d(7), 0, d(7));
            row.addView(Ui.label(this, labels[i], 13, Glass.textColor, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView v = Ui.label(this, "", 12.5f, Glass.chipTextSel, true);
            v.setPadding(d(12), d(6), d(12), d(6));
            v.setBackground(Glass.pill(this, false));
            row.addView(v);
            vals[i] = v;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    Ui.tick(MainActivity.this);
                    chooseOutPreset(osp, keys[oi], labels[oi], vals[oi]);
                }
            });
            outBody.addView(row);
        }
        final Runnable outSync = new Runnable() {
            @Override
            public void run() {
                boolean on = osp.getBoolean("out_auto", false);
                swOut.setChecked(on);
                outBody.setVisibility(on ? View.VISIBLE : View.GONE);
                for (int i = 0; i < 3; i++) {
                    String pn = osp.getString(keys[i], "");
                    boolean set = pn != null && !pn.isEmpty();
                    vals[i].setText(set ? (Prefs.isEn(MainActivity.this) && Config.presetIndexByKey(pn) >= 0 ? Config.PRESET_NAMES_EN[Config.presetIndexByKey(pn)] : pn) : t("不切换", "No change"));
                    setChipSel(vals[i], set);
                }
            }
        };
        swOut.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                osp.edit().putBoolean("out_auto", checked).apply();
                outBody.setVisibility(checked ? View.VISIBLE : View.GONE);
                Ui.bump(MainActivity.this);
                toast(checked ? t("已开启：会按输出设备自动切换预设", "On: presets follow output device") : t("已关闭设备自适应", "Device auto-switch off"));
            }
        });
        outSync.run();
        bind(outSync);
    }

    private void chooseOutPreset(final android.content.SharedPreferences sp, final String key, String label, final TextView view) {
        final java.util.List<String> names = new ArrayList<>();
        final java.util.List<String> values = new ArrayList<>();
        names.add(t("不切换", "No change"));
        values.add("");
        for (int i = 0; i < Config.CUSTOM_IDX; i++) {
            names.add(t(Config.PRESET_NAMES[i], Config.PRESET_NAMES_EN[i]));
            values.add(Config.PRESET_NAMES[i]);
        }
        for (PresetStore.Slot s : PresetStore.list(this)) {
            names.add(t("槽位 · ", "Slot · ") + s.name);
            values.add(s.name);
        }
        new android.app.AlertDialog.Builder(this).setTitle(label)
                .setItems(names.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String val = values.get(which);
                        sp.edit().putString(key, val).apply();
                        boolean set = !val.isEmpty();
                        view.setText(set ? names.get(which) : t("不切换", "No change"));
                        setChipSel(view, set);
                    }
                }).show();
    }

    // ============================================================ PAGE 3 预设库
    private void buildPresets(LinearLayout col) {
        col.addView(sectionHeader(t("预设库", "Preset library"), t("18 组内置 + 命名槽位 + 二维码分享 + 备份", "Built-ins · slots · QR · backup"), -1));
        buildOutAutoCard(col);

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("内置预设", "Built-in presets"), 14, Glass.textColor, true));
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = d(8);
        c1.addView(grid, glp);
        String[] names = Prefs.isEn(this) ? Config.PRESET_NAMES_EN : Config.PRESET_NAMES;
        presetChips.clear();
        for (int row = 0; row < (Config.CUSTOM_IDX + 3) / 3; row++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row > 0) rlp.topMargin = d(8);
            int added = 0;
            for (int cc = 0; cc < 3; cc++) {
                final int idx = row * 3 + cc;
                if (idx > Config.CUSTOM_IDX) break;
                String nm = idx == Config.CUSTOM_IDX ? t("自定义", "Custom") : names[idx];
                TextView c = chip(nm, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (cc > 0) lp.leftMargin = d(8);
                r.addView(c, lp);
                presetChips.add(c);
                added++;
                final TextView fc = c;
                c.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.bump(MainActivity.this);
                        if (idx == Config.CUSTOM_IDX) {
                            activeSlot = null;
                            refreshPresetChips();
                            toast(t("当前为自定义曲线", "Custom curve"));
                            return;
                        }
                        onPresetClick(idx);
                    }
                });
            }
            // 最后一行不足 3 个时补占位，保持所有预设等宽
            for (int sp = added; sp < 3; sp++) {
                View ph = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.leftMargin = d(8);
                r.addView(ph, lp);
            }
            grid.addView(r, rlp);
        }

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        LinearLayout sh = new LinearLayout(this);
        sh.setOrientation(LinearLayout.HORIZONTAL);
        sh.setGravity(Gravity.CENTER_VERTICAL);
        sh.addView(Ui.label(this, t("我的槽位", "My slots"), 14, Glass.textColor, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvSlotHint = Ui.label(this, t("长按槽位删除", "Long-press to delete"), 10.5f, Glass.dimColor, false);
        sh.addView(tvSlotHint);
        c2.addView(sh);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrlp.topMargin = d(8);
        hsv.addView(customRow);
        c2.addView(hsv, hrlp);
        c2.addView(Ui.button(this, t("＋ 保存当前为命名槽位", "＋ Save current as named slot"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                askSaveSlot();
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout c3 = Ui.card(this);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l3.topMargin = d(12);
        col.addView(c3, l3);
        c3.addView(Ui.label(this, t("分享、导入与备份", "Share, import & backup"), 14, Glass.textColor, true));
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.topMargin = d(8);
        c3.addView(row1, r1lp);
        row1.addView(Ui.button(this, t("二维码分享", "QR share"), true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                showQrShare();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView textShare = Ui.button(this, t("文字分享码", "Text code"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                shareDialog();
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = d(8);
        row1.addView(textShare, lp2);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = d(8);
        c3.addView(row2, r2lp);
        row2.addView(Ui.button(this, t("剪贴板导入", "From clipboard"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                importFromClipboard();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView exp = Ui.button(this, t("导出文件", "Export file"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                exportConfigFile();
            }
        });
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp3.leftMargin = d(8);
        row2.addView(exp, lp3);
        TextView imp = Ui.button(this, t("导入文件", "Import file"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                pickFile(REQ_IMPORT);
            }
        });
        LinearLayout.LayoutParams lp4 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp4.leftMargin = d(8);
        row2.addView(imp, lp4);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r3lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3lp.topMargin = d(8);
        c3.addView(row3, r3lp);
        row3.addView(Ui.button(this, t("导出全部备份（含槽位）", "Export full backup"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                exportBackupFile();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView impb = Ui.button(this, t("恢复备份", "Restore backup"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                pickFile(REQ_BACKUP_IMPORT);
            }
        });
        LinearLayout.LayoutParams lp5 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp5.leftMargin = d(8);
        row3.addView(impb, lp5);

        // A/B 对比
        LinearLayout c4 = Ui.card(this);
        LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l4.topMargin = d(12);
        col.addView(c4, l4);
        c4.addView(Ui.label(this, t("A / B 快速对比", "A/B compare"), 14, Glass.textColor, true));
        LinearLayout abr = new LinearLayout(this);
        abr.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abl.topMargin = d(8);
        c4.addView(abr, abl);
        chipA = chip("A", true);
        chipB = chip("B", false);
        abr.addView(chipA, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams cbl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cbl.leftMargin = d(8);
        abr.addView(chipB, cbl);
        chipA.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadAB(0);
            }
        });
        chipB.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadAB(1);
            }
        });
        LinearLayout abbtn = new LinearLayout(this);
        abbtn.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams abbl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abbl.topMargin = d(8);
        c4.addView(abbtn, abbl);
        abbtn.addView(Ui.button(this, t("存入 A", "Store A"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAB(0);
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sb = Ui.button(this, t("存入 B", "Store B"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAB(1);
            }
        });
        LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbl.leftMargin = d(8);
        abbtn.addView(sb, sbl);
    }

    private void refreshPresetChips() {
        int match = activeSlot == null ? cfg.matchPreset() : -2;
        for (int i = 0; i < presetChips.size(); i++) {
            boolean sel = false;
            if (activeSlot == null) {
                if (match >= 0 && match < Config.CUSTOM_IDX) sel = (i == match);
                else if (i == Config.CUSTOM_IDX) sel = !isFlatBands();
            }
            presetChips.get(i).setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
            presetChips.get(i).setBackground(Glass.pill(this, sel));
        }
    }

    private boolean isFlatBands() {
        for (float b : cfg.bands) if (Math.abs(b) > 0.05f) return false;
        return Math.abs(cfg.preamp) < 0.05f && Math.abs(cfg.lowShelf) < 0.05f && Math.abs(cfg.highShelf) < 0.05f;
    }

    private void refreshCustomChips() {
        if (customRow == null) return;
        customRow.removeAllViews();
        customChips.clear();
        final List<PresetStore.Slot> slots = PresetStore.list(this);
        if (slots.isEmpty()) {
            TextView empty = Ui.label(this, t("还没有槽位，调好音后点下方保存", "No slots yet — save one below"), 11.5f, Glass.dimColor, false);
            empty.setPadding(d(6), d(8), d(6), d(8));
            customRow.addView(empty);
            return;
        }
        for (final PresetStore.Slot s : slots) {
            boolean sel = s.name.equals(activeSlot);
            TextView c = chip(s.name, sel);
            c.setPadding(d(14), d(10), d(14), d(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = d(8);
            customRow.addView(c, lp);
            customChips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.bump(MainActivity.this);
                    onSlotClick(s.name);
                }
            });
            c.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Ui.bump(MainActivity.this);
                    confirmDeleteSlot(s.name);
                    return true;
                }
            });
        }
    }

    // ============================================================ PAGE 4 频率分析
    private void buildSpec(LinearLayout col) {
        col.addView(sectionHeader(t("频率分析", "Analyzer"), t("实时 24 段频谱 · 响度 · 真峰值 · 动态范围", "24-band spectrum · loudness · true peak · DR"), -1));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("实时频谱", "Live spectrum"), 14, Glass.textColor, true));
        c1.addView(Ui.label(this, t("引擎每 100 ms 更新一次，随音乐动态起伏", "Updated every 100 ms while audio plays"), 10.5f, Glass.dimColor, false));
        spectrum = new SpectrumView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d(160));
        slp.topMargin = d(8);
        c1.addView(spectrum, slp);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = d(12);
        c1.addView(stats, stlp);
        stats.addView(statBox(t("响度 (LUFS)", "Loudness"), "—", 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statBox(t("真峰值", "True peak"), "—", 1), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statBox(t("动态范围", "Dynamic range"), "—", 2), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        c2.addView(Ui.label(this, t("怎么读这些数字", "How to read"), 14, Glass.textColor, true));
        TextView note = Ui.label(this, t("· LUFS：近似 K 加权的 400 ms 响度，-14 左右接近主流音乐，过低说明整体偏小。\n· 真峰值：含采样点间估算的最高电平，超过 0 dBFS 即为削波风险。\n· 动态范围：真峰值与响度之差，越大起伏越明显，越小越「压得平」。\n· 频谱需正在播放声音才有数据（静音时为 0）。",
                "· LUFS: approximate K-weighted 400 ms loudness.\n· True peak: inter-sample estimated peak; above 0 dBFS risks clipping.\n· Dynamic range: true peak minus loudness.\n· Spectrum is 0 when silent."), 11.5f, Glass.subColor, false);
        note.setLineSpacing(d(3), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = d(8);
        c2.addView(note, nlp);
    }

    private LinearLayout statBox(String label, String val, int which) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(d(4), d(10), d(4), d(10));
        box.setBackground(Glass.round(this, Glass.light ? 0x0F000000 : 0x14FFFFFF, 16));
        box.addView(Ui.label(this, label, 10.5f, Glass.dimColor, false));
        TextView tv = Ui.label(this, val, 15, Glass.chipTextSel, true);
        tv.setPadding(0, d(4), 0, 0);
        box.addView(tv);
        if (which == 0) tvLufs = tv;
        else if (which == 1) tvTp = tv;
        else tvDr = tv;
        return box;
    }

    // ============================================================ PAGE 5 自动化与快捷
    private void buildQuick(LinearLayout col) {
        col.addView(sectionHeader(t("自动化与快捷", "Automation & shortcuts"), t("场景规则 · 低延迟 · 磁贴 / 小组件 / 悬浮球", "Rules · low latency · tile / widget / bubble"), -1));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("场景自动化", "Scene automation"), 14, Glass.textColor, true));
        autoSummary = Ui.label(this, t("未开启 · 按时段 / 应用 / 耳机 / 充电自动切换预设", "Off · auto-switch by time / app / headphones / charging"), 12, Glass.subColor, false);
        autoSummary.setPadding(0, d(6), 0, d(8));
        c1.addView(autoSummary);
        c1.addView(Ui.button(this, t("打开自动化设置", "Open automation"), true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                startActivity(new Intent(MainActivity.this, AutoActivity.class));
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        swLowLat = new ToggleView(this);
        c2.addView(toggleRow(t("低延迟直通", "Low-latency bypass"), t("开启后暂停 GlobalEQ，声音走极速通路（延迟最低、但无音效）", "Pauses GlobalEQ to remove added latency"), swLowLat));
        swLowLat.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(final boolean checked) {
                if (suppress) return;
                Ui.bump(MainActivity.this);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Engine.setLowLatency(checked);
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                refreshFromEngine(false);
                            }
                        });
                    }
                }).start();
            }
        });

        LinearLayout c3 = Ui.card(this);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l3.topMargin = d(12);
        col.addView(c3, l3);
        c3.addView(Ui.label(this, t("快捷入口", "Quick access"), 14, Glass.textColor, true));
        TextView qn = Ui.label(this, t("· 通知栏磁贴：点按开关，长按弹出预设选择器\n· 桌面 2×2 小组件：曲线预览 + 一键开关\n· 悬浮球：单击 / 双击 / 长按动作可在「更多 → 更多设置」里自定义\n· 常驻通知：直接切换预设与开关",
                "· QS tile: tap toggles, long-press opens preset picker\n· 2×2 widget: curve preview + toggle\n· Bubble: tap / double / long actions in More → More settings\n· Ongoing notification: switch presets"), 11.5f, Glass.subColor, false);
        qn.setLineSpacing(d(3), 1f);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = d(8);
        c3.addView(qn, qlp);
    }

    // ============================================================ PAGE 6 工具与测试
    private void buildTools(LinearLayout col) {
        col.addView(sectionHeader(t("工具与测试", "Tools"), t("自检修复 · 听力保护 · 排除名单 · 声音测试", "Self-check · hearing · exclusions · test"), -1));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("系统工具", "System tools"), 14, Glass.textColor, true));
        c1.addView(Ui.button(this, t("一键自检与修复", "Self-check & repair"), true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                Intent it = new Intent(MainActivity.this, SelfCheckActivity.class);
                it.putExtra("cfg", cfg.toText());
                startActivity(it);
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = d(8);
        c1.addView(r2, r2lp);
        r2.addView(Ui.button(this, t("听力保护", "Hearing protection"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                startActivity(new Intent(MainActivity.this, HearingActivity.class));
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ex = Ui.button(this, t("每应用排除名单", "Per-app exclusions"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                showExclDialog();
            }
        });
        LinearLayout.LayoutParams exlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        exlp.leftMargin = d(8);
        r2.addView(ex, exlp);
        tvExclInfo = Ui.label(this, "", 10.5f, Glass.dimColor, false);
        tvExclInfo.setPadding(0, d(8), 0, 0);
        c1.addView(tvExclInfo);

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        c2.addView(Ui.label(this, t("声音测试", "Sound test"), 14, Glass.textColor, true));
        c2.addView(Ui.label(this, t("测试音会从外放播放，注意音量；测试结束请停止。", "Test tones play through the speaker — mind the volume."), 10.5f, Glass.dimColor, false));
        LinearLayout tr1 = new LinearLayout(this);
        tr1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tr1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tr1lp.topMargin = d(8);
        c2.addView(tr1, tr1lp);
        tr1.addView(Ui.button(this, t("左声道", "Left"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTest("left");
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView rgt = Ui.button(this, t("右声道", "Right"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTest("right");
            }
        });
        LinearLayout.LayoutParams rglp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rglp.leftMargin = d(8);
        tr1.addView(rgt, rglp);
        TextView ph = Ui.button(this, t("反相", "Phase"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTest("phase");
            }
        });
        LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        phlp.leftMargin = d(8);
        tr1.addView(ph, phlp);

        LinearLayout tr2 = new LinearLayout(this);
        tr2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tr2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tr2lp.topMargin = d(8);
        c2.addView(tr2, tr2lp);
        tr2.addView(Ui.button(this, t("扫频", "Sweep"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTest("sweep");
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView k1 = Ui.button(this, "1 kHz", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTest("1k");
            }
        });
        LinearLayout.LayoutParams k1lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        k1lp.leftMargin = d(8);
        tr2.addView(k1, k1lp);
        TextView stp = Ui.button(this, t("停止测试", "Stop"), true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                stopTest();
            }
        });
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stlp.leftMargin = d(8);
        tr2.addView(stp, stlp);

        LinearLayout c3 = Ui.card(this);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l3.topMargin = d(12);
        col.addView(c3, l3);
        c3.addView(Ui.label(this, t("配置信息", "Config info"), 14, Glass.textColor, true));
        TextView info = Ui.label(this, t("· 覆盖音频流：媒体 / 铃声 / 闹钟 / 通知 / 系统 / 通话\n· 运行配置：/data/vendor/audio/globaleq.conf\n· 电平与频谱：globaleq.meter / globaleq.spectrum\n· 低延迟直通会暂停音效；硬件直通 / offload 轨道不受影响",
                "· Streams: music / ring / alarm / notification / system / voice call\n· Config: /data/vendor/audio/globaleq.conf\n· Analyzer: globaleq.meter / globaleq.spectrum\n· Hardware offload tracks bypass effects"), 11.5f, Glass.subColor, false);
        info.setLineSpacing(d(3), 1f);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = d(8);
        c3.addView(info, ilp);
        refreshExclInfo();
    }

    private void refreshExclInfo() {
        if (tvExclInfo == null) return;
        String s = Prefs.excludedApps(this);
        int n = s.trim().isEmpty() ? 0 : s.split("[,\\n;]+").length;
        tvExclInfo.setText(n == 0 ? t("未设置排除应用：所有应用都启用 GlobalEQ", "No excluded apps: GlobalEQ applies everywhere")
                : t("已排除 " + n + " 个应用：进入这些应用时自动临时直通", n + " app(s) excluded — auto bypass inside them"));
    }

    private void showExclDialog() {
        final PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        final List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        Collections.sort(apps, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });
        final List<String> pkgs = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (ResolveInfo ri : apps) {
            String p = ri.activityInfo.packageName;
            if (p.equals(getPackageName()) || pkgs.contains(p)) continue;
            pkgs.add(p);
            labels.add(ri.loadLabel(pm).toString());
        }
        String cur = Prefs.excludedApps(this);
        final boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) {
            checked[i] = ("," + cur + ",").contains("," + pkgs.get(i) + ",");
        }
        new AlertDialog.Builder(this)
                .setTitle(t("选择要排除的应用（进入时暂停音效）", "Exclude apps (bypass while open)"))
                .setMultiChoiceItems(labels.toArray(new CharSequence[0]), checked, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which, boolean isChecked) {
                        checked[which] = isChecked;
                    }
                })
                .setPositiveButton(t("保存", "Save"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < pkgs.size(); i++) {
                            if (checked[i]) {
                                if (sb.length() > 0) sb.append(',');
                                sb.append(pkgs.get(i));
                            }
                        }
                        Prefs.setExcludedApps(MainActivity.this, sb.toString());
                        EqService.sync(MainActivity.this);
                        refreshExclInfo();
                        toast(t("排除名单已保存", "Exclusion list saved"));
                    }
                })
                .setNegativeButton(t("取消", "Cancel"), null)
                .show();
    }

    // ============================================================ PAGE 7 外观与触感
    private void buildLook(LinearLayout col) {
        col.addView(sectionHeader(t("外观与触感", "Look & feel"), t("主题 · 材质通透度 · 触感纹理 · 极光动效", "Theme · glass · haptics · aurora"), 7));

        LinearLayout c1 = Ui.card(this);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = d(4);
        col.addView(c1, l1);
        c1.addView(Ui.label(this, t("主题", "Theme"), 14, Glass.textColor, true));
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = d(8);
        c1.addView(themeRow, trlp);
        String[] tn = {t("深色", "Dark"), t("浅色", "Light"), t("纯黑", "OLED"), t("随时间", "Auto")};
        themeChips.clear();
        for (int i = 0; i < 4; i++) {
            final int mode = i;
            TextView c = chip(tn[i], Prefs.theme(this) == mode);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(5);
            themeRow.addView(c, lp);
            themeChips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.bump(MainActivity.this);
                    Prefs.setTheme(MainActivity.this, mode);
                    lastPage = P_LOOK;
                    recreate();
                }
            });
        }

        LinearLayout c2 = Ui.card(this);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = d(12);
        col.addView(c2, l2);
        c2.addView(Ui.label(this, t("界面与动效", "Interface & motion"), 14, Glass.textColor, true));
        swWpAccent = new ToggleView(this);
        c2.addView(toggleRow(t("跟随壁纸取色", "Wallpaper tint"), t("背景带上一点壁纸色调，主色保持统一", "Tint the background faintly from wallpaper"), swWpAccent));
        LinearLayout.LayoutParams wplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swWpAccent.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(MainActivity.this);
                Prefs.setWallpaperAccent(MainActivity.this, checked);
                lastPage = P_LOOK;
                recreate();
            }
        });
        View wpDiv = Ui.divider(this, d(8), d(4));
        if (wpDiv != null) c2.addView(wpDiv);
        sGlass = new HSlider(this);
        sGlass.setRange(0.3f, 1.6f, 0.05f);
        sGlass.setCenter(1f, false);
        sGlass.setListener(new HSlider.Listener() {
            public void onValue(float v, boolean c, boolean tk) {
                tvGlass.setText(Math.round(v * 100) + "%");
                if (tk) Ui.tick(MainActivity.this);
                if (c) {
                    Prefs.setGlass(MainActivity.this, v);
                    lastPage = P_LOOK;
                    recreate();
                }
            }
        });
        tvGlass = Ui.label(this, "", 12, Glass.chipTextSel, true);
        c2.addView(sliderRow(t("界面对比度", "Contrast"), sGlass, tvGlass), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View div = Ui.divider(this, d(8), d(4));
        if (div != null) c2.addView(div);
        swAurora = new ToggleView(this);
        c2.addView(toggleRow(t("流动极光背景", "Animated aurora"), t("背景柔光缓慢流动；关闭更省电", "Slow flowing glow; turn off to save battery"), swAurora));
        swAurora.setOnChanged(new ToggleView.OnChanged() {
            @Override
            public void onChanged(boolean checked) {
                if (suppress) return;
                Ui.bump(MainActivity.this);
                Prefs.setAuroraMotion(MainActivity.this, checked);
                lastPage = P_LOOK;
                recreate();
            }
        });

        LinearLayout c3 = Ui.card(this);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l3.topMargin = d(12);
        col.addView(c3, l3);
        c3.addView(Ui.label(this, t("触感反馈", "Haptic feedback"), 14, Glass.textColor, true));
        c3.addView(Ui.label(this, t("强度", "Strength"), 11.5f, Glass.subColor, false));
        LinearLayout lvRow = new LinearLayout(this);
        lvRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lvrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lvrlp.topMargin = d(6);
        c3.addView(lvRow, lvrlp);
        String[] lv = {t("轻柔", "Soft"), t("标准", "Normal"), t("强劲", "Strong")};
        hapticLevelChips.clear();
        for (int i = 0; i < 3; i++) {
            final int val = i;
            TextView c = chip(lv[i], Prefs.haptic(this) == val);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(6);
            lvRow.addView(c, lp);
            hapticLevelChips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setHaptic(MainActivity.this, val);
                    Ui.bump(MainActivity.this);
                    refreshHapticChips();
                }
            });
        }
        TextView l2t = Ui.label(this, t("纹理", "Texture"), 11.5f, Glass.subColor, false);
        l2t.setPadding(0, d(12), 0, 0);
        c3.addView(l2t);
        LinearLayout stRow = new LinearLayout(this);
        stRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams strlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        strlp.topMargin = d(6);
        c3.addView(stRow, strlp);
        String[] st = {t("清脆", "Crisp"), t("沉稳", "Deep"), t("绵密", "Silky")};
        hapticStyleChips.clear();
        for (int i = 0; i < 3; i++) {
            final int val = i;
            TextView c = chip(st[i], Prefs.hapticStyle(this) == val);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = d(6);
            stRow.addView(c, lp);
            hapticStyleChips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setHapticStyle(MainActivity.this, val);
                    Ui.strong(MainActivity.this);
                    refreshHapticChips();
                }
            });
        }
        TextView tryBtn = Ui.button(this, t("试一下当前触感", "Feel current texture"), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
            }
        });
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.topMargin = d(10);
        c3.addView(tryBtn, tblp);

        if (sGlass != null) sGlass.setValue(Prefs.glass(this));
        if (tvGlass != null) tvGlass.setText(Math.round(Prefs.glass(this) * 100) + "%");
        if (swAurora != null) {
            suppress = true;
            swAurora.setChecked(Prefs.auroraMotion(this));
            if (swWpAccent != null) swWpAccent.setChecked(Prefs.wallpaperAccent(this));
            suppress = false;
        }
    }

    private void buildMore(LinearLayout col) {
        TextView tip = Ui.label(this, t("扩展功能都收在这里，点进去就能调，左上角返回。", "Extensions live here — tap to open, top-left to go back."), 12, Glass.dimColor, false);
        tip.setPadding(d(4), d(6), d(4), d(12));
        col.addView(tip);

        addMoreGroup(col, t("声音与空间", "Sound & space"), 0);
        addMoreRow(col, 8, "声场与环绕", t("中置增强、虚拟环绕、混响空间、左右平衡与延时", "Center, surround, reverb, L/R balance & delay"), P_SPACE);
        addMoreRow(col, 4, "频率分析", t("实时频谱、响度 LUFS、真峰值、动态范围", "Live spectrum, LUFS, true peak, dynamic range"), P_SPEC);

        addMoreGroup(col, t("效率", "Efficiency"), 14);
        addMoreRow(col, 5, "自动化与快捷", t("按场景自动切预设、低延迟直通、快捷入口", "Scene rules, low-latency bypass, shortcuts"), P_QUICK);
        addMoreRow(col, 6, "工具与测试", t("一键自检、听力保护、排除名单、声音测试", "Self-check, hearing protection, exclude list, test tones"), P_TOOLS);

        addMoreGroup(col, t("个性化", "Personalize"), 14);
        addMoreRow(col, 7, "外观与触感", t("主题、背景动效、触感强度与纹理", "Theme, motion, haptic strength & texture"), P_LOOK);
        addMoreRow(col, 0, "更多设置", t("通知栏磁贴、悬浮球手势、语言、关于", "Notification tile, bubble gestures, language, about"), -1);

        addMoreGroup(col, t("维护", "Maintenance"), 14);
        addMoreReset(col);
    }

    private void addMoreGroup(LinearLayout col, String text, int top) {
        TextView g = Ui.label(this, text, 11.5f, Glass.dimColor, true);
        g.setPadding(d(6), d(top), 0, d(6));
        col.addView(g);
    }

    private void addMoreRow(LinearLayout col, int iconKind, String title, String summary, final int page) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Glass.card(this));
        row.setPadding(d(16), d(14), d(14), d(14));
        NavIconView icon = new NavIconView(this, iconKind < 0 ? 5 : (page == P_SPACE ? 8 : page == P_SPEC ? 4 : page == P_QUICK ? 5 : page == P_TOOLS ? 6 : page == P_LOOK ? 7 : 9));
        row.addView(icon, new LinearLayout.LayoutParams(d(23), d(23)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = d(13);
        tx.addView(Ui.label(this, title, 15, Glass.textColor, true));
        TextView sm = Ui.label(this, summary, 11.5f, Glass.dimColor, false);
        sm.setPadding(0, d(2), 0, 0);
        tx.addView(sm);
        row.addView(tx, tlp);
        row.addView(Ui.label(this, "›", 22, Glass.dimColor, false));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(8);
        col.addView(row, rlp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.tick(MainActivity.this);
                if (page >= 0) {
                    selectPage(page, false);
                } else {
                    startActivity(new Intent(MainActivity.this, PrefsActivity.class));
                }
            }
        });
    }

    private void addMoreReset(LinearLayout col) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Glass.card(this));
        row.setPadding(d(16), d(14), d(14), d(14));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tx.addView(Ui.label(this, t("恢复全部默认", "Reset everything"), 15, Glass.textColor, true));
        TextView sm = Ui.label(this, t("所有音效参数回到出厂默认（可撤销）", "All audio settings back to factory default (undoable)"), 11.5f, Glass.dimColor, false);
        sm.setPadding(0, d(2), 0, 0);
        tx.addView(sm);
        row.addView(tx, tlp);
        row.addView(Ui.label(this, "›", 22, Glass.dimColor, false));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = d(8);
        col.addView(row, rlp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.bump(MainActivity.this);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(t("恢复全部默认？", "Reset everything?"))
                        .setMessage(t("会清掉当前所有调音并回到出厂设置，之后可以点左上角撤销。", "All current tuning will be cleared. You can undo afterwards."))
                        .setNegativeButton(t("取消", "Cancel"), null)
                        .setPositiveButton(t("恢复", "Reset"), new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface di, int which) {
                                resetAll();
                            }
                        }).show();
            }
        });
    }

    private void refreshHapticChips() {
        for (int i = 0; i < hapticLevelChips.size(); i++) {
            boolean sel = Prefs.haptic(this) == i;
            hapticLevelChips.get(i).setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
            hapticLevelChips.get(i).setBackground(Glass.pill(this, sel));
        }
        for (int i = 0; i < hapticStyleChips.size(); i++) {
            boolean sel = Prefs.hapticStyle(this) == i;
            hapticStyleChips.get(i).setTextColor(sel ? Glass.chipTextSel : Glass.chipText);
            hapticStyleChips.get(i).setBackground(Glass.pill(this, sel));
        }
    }

    // ============================================================ reset / undo
    private void showResetMenu() {
        String[] items = {
                t("仅重置当前分区（" + t(NAV[currentPage][0], NAV[currentPage][1]) + "）", "Reset current section (" + NAV[currentPage][1] + ")"),
                t("全局重置（全部恢复默认并开启）", "Global reset (everything back to default)"),
                t("取消", "Cancel")
        };
        new AlertDialog.Builder(this).setTitle(t("重置选项", "Reset options"))
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        if (which == 0) resetSection(currentPage);
                        else if (which == 1) resetAll();
                    }
                }).show();
    }

    private void resetSection(int sec) {
        if (sec >= 0 && sec <= 3) {
            pushUndo(cfg.copy());
            cfg.resetSection(sec);
            activeSlot = null;
            syncUiFromCfg();
            scheduleApply(true);
            setStatus(t("已重置当前分区", "Section reset"));
            return;
        }
        if (sec == 7 || sec == P_LOOK) {
            Prefs.setTheme(this, 0);
            Prefs.setGlass(this, 1f);
            Prefs.setHaptic(this, 1);
            Prefs.setHapticStyle(this, 1);
            Prefs.setAuroraMotion(this, true);
            lastPage = P_LOOK;
            toast(t("外观已恢复默认", "Appearance reset"));
            recreate();
            return;
        }
        if (sec == P_PRESET) {
            pushUndo(cfg.copy());
            cfg.bands = Config.fromPreset(0).bands.clone();
            syncUiFromCfg();
            scheduleApply(true);
            setStatus(t("已恢复平直", "Flat restored"));
            return;
        }
        toast(t("本页没有可重置的配置", "Nothing to reset on this page"));
    }

    private void resetAll() {
        pushUndo(cfg.copy());
        cfg.resetAll();
        activeSlot = null;
        syncUiFromCfg();
        scheduleApply(true);
        Ui.strong(this);
        setStatus(t("已全局重置", "Global reset done"));
    }

    private void pushUndo(Config snapshot) {
        if (snapshot == null) return;
        undoStack.add(snapshot);
        while (undoStack.size() > 20) undoStack.remove(0);
        redoStack.clear();
        refreshUndoButtons();
    }

    private void commitPending() {
        if (pendingBefore != null) {
            pushUndo(pendingBefore);
            pendingBefore = null;
        }
    }

    private void refreshUndoButtons() {
        if (btnUndo == null || btnRedo == null) return;
        btnUndo.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        btnRedo.setAlpha(redoStack.isEmpty() ? 0.35f : 1f);
    }

    private void doUndo() {
        if (undoStack.isEmpty()) {
            toast(t("没有可撤销的操作", "Nothing to undo"));
            return;
        }
        redoStack.add(cfg.copy());
        Config prev = undoStack.remove(undoStack.size() - 1);
        cfg = prev.copy();
        activeSlot = null;
        Ui.tick(this);
        syncUiFromCfg();
        scheduleApply(true);
        setStatus(t("已撤销", "Undone"));
        refreshUndoButtons();
    }

    private void doRedo() {
        if (redoStack.isEmpty()) {
            toast(t("没有可重做的操作", "Nothing to redo"));
            return;
        }
        undoStack.add(cfg.copy());
        Config next = redoStack.remove(redoStack.size() - 1);
        cfg = next.copy();
        activeSlot = null;
        Ui.tick(this);
        syncUiFromCfg();
        scheduleApply(true);
        setStatus(t("已重做", "Redone"));
        refreshUndoButtons();
    }

    // ============================================================ preset / slot / share / backup
    private void onPresetClick(int idx) {
        pushUndo(cfg.copy());
        activeSlot = null;
        Config p = Config.fromPreset(idx);
        Config keep = cfg.copy();
        cfg.copyFrom(p);
        // 保留用户的输出保护与 v4 扩展字段？内置预设只改音色相关，保持 limiter/enabled 等原值
        cfg.enabled = keep.enabled;
        cfg.limiter = keep.limiter;
        cfg.limitDb = keep.limitDb;
        cfg.comp = p.comp;
        cfg.agc = keep.agc;
        cfg.agcTarget = keep.agcTarget;
        cfg.balance = keep.balance;
        cfg.crossfeed = keep.crossfeed;
        cfg.highpass = p.highpass;
        cfg.virtualBass = keep.virtualBass;
        cfg.deq = p.deq;
        cfg.deqThresh = p.deqThresh;
        cfg.deqMax = p.deqMax;
        cfg.reverb = keep.reverb;
        cfg.room = keep.room;
        // v5 高级音色/声场/动态工具属于用户自己的全局设置，切预设时保留，不跟着内置预设被重置
        cfg.peqOn = keep.peqOn; cfg.peqType = keep.peqType.clone(); cfg.peqFreq = keep.peqFreq.clone(); cfg.peqQ = keep.peqQ.clone(); cfg.peqGain = keep.peqGain.clone();
        cfg.excOn = keep.excOn; cfg.excDrive = keep.excDrive; cfg.excEven = keep.excEven; cfg.excFreq = keep.excFreq;
        cfg.airOn = keep.airOn; cfg.air = keep.air;
        cfg.tsOn = keep.tsOn; cfg.tsAttack = keep.tsAttack; cfg.tsSustain = keep.tsSustain;
        cfg.mbOn = keep.mbOn; cfg.mbLowThresh = keep.mbLowThresh; cfg.mbLowRatio = keep.mbLowRatio;
        cfg.mbMidThresh = keep.mbMidThresh; cfg.mbMidRatio = keep.mbMidRatio; cfg.mbHighThresh = keep.mbHighThresh; cfg.mbHighRatio = keep.mbHighRatio;
        cfg.gateOn = keep.gateOn; cfg.gateThresh = keep.gateThresh; cfg.gateDepth = keep.gateDepth; cfg.gateRelease = keep.gateRelease;
        cfg.lufsOn = keep.lufsOn; cfg.lufsTarget = keep.lufsTarget;
        cfg.laOn = keep.laOn; cfg.laRelease = keep.laRelease; cfg.limitKnee = keep.limitKnee;
        cfg.centerOn = keep.centerOn; cfg.center = keep.center;
        cfg.msOn = keep.msOn; cfg.msMid = keep.msMid; cfg.msSide = keep.msSide; cfg.msSideHp = keep.msSideHp;
        cfg.bassmonoOn = keep.bassmonoOn; cfg.bassmonoHz = keep.bassmonoHz;
        cfg.surround = keep.surround;
        cfg.rvSpace = keep.rvSpace; cfg.rvPredelay = keep.rvPredelay; cfg.rvLowcut = keep.rvLowcut;
        cfg.lrGainL = keep.lrGainL; cfg.lrGainR = keep.lrGainR; cfg.lrDelayL = keep.lrDelayL; cfg.lrDelayR = keep.lrDelayR;
        cfg.spkProtect = keep.spkProtect;
        if (idx == Config.CF_IDX || idx == Config.HARMAN_IDX || idx == Config.IMM_IDX) {
            // CF 外放听声辨位与游戏沉浸式必须按预设本体重置：不能被上一个预设继承的虚拟低音/混响/环绕/PEQ/激励/空气感/瞬态等污染，
            // 仅保留用户的总开关、限幅器、限幅阈值与扬声器保护。
            cfg.copyFrom(p);
            cfg.enabled = keep.enabled;
            cfg.limiter = keep.limiter;
            cfg.limitDb = keep.limitDb;
            cfg.spkProtect = keep.spkProtect;
        }
        syncUiFromCfg();
        scheduleApply(true);
        Ui.strong(this);
        setStatus(t("已应用预设", "Preset applied"));
    }

    private void onSlotClick(String name) {
        PresetStore.Slot s = PresetStore.find(this, name);
        if (s == null || s.cfg == null) return;
        Config c = s.cfg.copy();
        pushUndo(cfg.copy());
        activeSlot = name;
        cfg = c.copy();
        syncUiFromCfg();
        scheduleApply(true);
        Ui.strong(this);
        setStatus(t("已应用槽位 ", "Slot applied: ") + name);
    }

    private void askSaveSlot() {
        final EditText et = new EditText(this);
        et.setHint(t("槽位名称（例如：通勤、游戏）", "Slot name"));
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setTextColor(Glass.textColor);
        et.setHintTextColor(Glass.dimColor);
        int pad = d(18);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, d(8), pad, 0);
        wrap.addView(et);
        new AlertDialog.Builder(this).setTitle(t("保存到命名槽位", "Save to named slot"))
                .setView(wrap)
                .setPositiveButton(t("保存", "Save"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        String nm = et.getText().toString().trim();
                        if (nm.isEmpty()) nm = "Slot " + (PresetStore.list(MainActivity.this).size() + 1);
                        PresetStore.put(MainActivity.this, nm, cfg.copy());
                        activeSlot = nm;
                        refreshCustomChips();
                        refreshPresetChips();
                        toast(t("已保存槽位：", "Saved slot: ") + nm);
                    }
                })
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private void confirmDeleteSlot(final String name) {
        new AlertDialog.Builder(this).setTitle(t("删除槽位", "Delete slot"))
                .setMessage(t("确定删除「", "Delete \"") + name + t("」？", "\"?"))
                .setPositiveButton(t("删除", "Delete"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        PresetStore.remove(MainActivity.this, name);
                        if (name.equals(activeSlot)) activeSlot = null;
                        refreshCustomChips();
                        toast(t("已删除", "Deleted"));
                    }
                })
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private void shareDialog() {
        final String code = cfg.compactShareCode();
        final String text = cfg.shareCode();
        EditText et = new EditText(this);
        et.setText(text);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        et.setTextColor(Glass.textColor);
        et.setKeyListener(null);
        int pad = d(16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, d(8), pad, 0);
        wrap.addView(et);
        new AlertDialog.Builder(this).setTitle(t("预设分享码", "Preset share code"))
                .setView(wrap)
                .setPositiveButton(t("复制", "Copy"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("GlobalEQ", text));
                        toast(t("已复制到剪贴板", "Copied"));
                    }
                })
                .setNegativeButton(t("关闭", "Close"), null)
                .setNeutralButton(t("二维码", "QR"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        showQrDialog(code);
                    }
                }).show();
    }

    private void showQrShare() {
        showQrDialog(cfg.compactShareCode());
    }

    private void showQrDialog(final String code) {
        int px = (int) (getResources().getDisplayMetrics().density * 240);
        Bitmap bmp = QrCode.render(code, px, 0xFF0B1020, 0xFFFFFFFF);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(d(18), d(14), d(18), d(6));
        if (bmp == null) {
            box.addView(Ui.label(this, t("分享码过长，无法生成二维码", "Code too long for QR"), 13, Glass.textColor, false));
        } else {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setBackground(Glass.round(this, 0xFFFFFFFF, 16));
            iv.setPadding(d(10), d(10), d(10), d(10));
            box.addView(iv, new LinearLayout.LayoutParams(px + d(20), px + d(20)));
        }
        TextView note = Ui.label(this, t("另一台设备扫码即可识别 GlobalEQ 预设（对齐 0.5 dB 步进），也可右上角复制完整文字码。", "Scan on another device to import this preset."), 10.5f, Glass.dimColor, false);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = d(8);
        box.addView(note, nlp);
        new AlertDialog.Builder(this).setTitle(t("扫码分享预设", "Share preset via QR"))
                .setView(box)
                .setPositiveButton(t("复制分享码", "Copy code"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int which) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("GlobalEQ", code));
                        toast(t("已复制", "Copied"));
                    }
                })
                .setNegativeButton(t("关闭", "Close"), null).show();
    }

    private void importFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) {
            toast(t("剪贴板为空", "Clipboard is empty"));
            return;
        }
        CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        String s = cs == null ? "" : cs.toString();
        if (s.contains("GLOBALBACKUP4")) {
            Object[] res = PresetStore.importAll(this, s);
            if (res == null) {
                toast(t("备份格式无效", "Invalid backup"));
                return;
            }
            Config c = (Config) res[0];
            if (c != null) {
                pushUndo(cfg.copy());
                cfg = c.copy();
                syncUiFromCfg();
                scheduleApply(true);
            }
            refreshCustomChips();
            toast(t("已恢复备份，槽位 ", "Backup restored, slots: ") + res[1]);
            return;
        }
        Config c = Config.fromShareCode(s);
        if (c == null) c = Config.parse(s);
        if (c == null) {
            toast(t("无法识别分享码", "Unrecognized code"));
            return;
        }
        applyLoadedConfig(c, t("已导入配置", "Config imported"));
    }

    private void applyLoadedConfig(Config c, String msg) {
        pushUndo(cfg.copy());
        cfg = c.copy();
        activeSlot = null;
        syncUiFromCfg();
        scheduleApply(true);
        Ui.strong(this);
        setStatus(msg);
    }

    private void pickFile(int req) {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("text/*");
        it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/*", "application/octet-stream"});
        try {
            startActivityForResult(it, req);
        } catch (Throwable e) {
            toast(t("没有可用的文件选择器", "No file picker available"));
        }
    }

    private String readUriText(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            byte[] b = new byte[65536];
            int n;
            StringBuilder sb = new StringBuilder();
            while ((n = in.read(b)) > 0) sb.append(new String(b, 0, n, "UTF-8"));
            in.close();
            return sb.toString();
        } catch (Throwable e) {
            return null;
        }
    }

    private void exportToDownload(String name, String text) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("insert failed");
                OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(text.getBytes("UTF-8"));
                os.close();
            } else {
                java.io.File f = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), name);
                java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                fo.write(text.getBytes("UTF-8"));
                fo.close();
            }
            toast(t("已导出到 Download/", "Exported to Download/") + name);
        } catch (Throwable e) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("GlobalEQ", text));
            toast(t("写文件失败，已复制到剪贴板", "Write failed — copied to clipboard"));
        }
    }

    private void exportConfigFile() {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        exportToDownload("GlobalEQ-" + ts + ".txt", cfg.toText());
    }

    private void exportBackupFile() {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        exportToDownload("GlobalEQ-Backup-" + ts + ".txt", PresetStore.exportAll(this, cfg));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        String text = readUriText(data.getData());
        if (text == null) {
            toast(t("读取失败", "Read failed"));
            return;
        }
        if (req == REQ_BACKUP_IMPORT || text.contains("GLOBALBACKUP4")) {
            Object[] r = PresetStore.importAll(this, text);
            if (r == null) {
                toast(t("不是有效的备份文件", "Not a valid backup file"));
                return;
            }
            Config c = (Config) r[0];
            if (c != null) {
                pushUndo(cfg.copy());
                cfg = c.copy();
                activeSlot = null;
                syncUiFromCfg();
                scheduleApply(true);
            }
            refreshCustomChips();
            toast(t("已恢复备份，共 " + r[1] + " 个槽位", "Backup restored, " + r[1] + " slot(s)"));
        } else {
            Config c = Config.fromShareCode(text);
            if (c == null) c = Config.parse(text);
            if (c == null) {
                toast(t("文件内容不是有效配置", "Invalid config file"));
                return;
            }
            applyLoadedConfig(c, t("已从文件导入", "Imported from file"));
        }
    }

    // A/B
    private SharedPreferences abSp() {
        return getSharedPreferences("globaleq_ab", MODE_PRIVATE);
    }

    private void saveAB(int which) {
        String key = which == 0 ? "A" : "B";
        abSp().edit().putString(key, cfg.toText()).apply();
        abSelA = which;
        refreshABChips();
        toast(t("已存入 ", "Stored ") + key);
    }

    private void loadAB(int which) {
        String key = which == 0 ? "A" : "B";
        String s = abSp().getString(key, null);
        if (s == null) {
            toast(t("请先存入 ", "Store ") + key);
            return;
        }
        Config c = Config.parse(s);
        if (c == null) return;
        pushUndo(cfg.copy());
        cfg = c.copy();
        abSelA = which;
        activeSlot = null;
        syncUiFromCfg();
        scheduleApply(true);
        Ui.bump(this);
        setStatus(t("已切换到 ", "Switched to ") + key);
        refreshABChips();
    }

    private void refreshABChips() {
        if (chipA == null || chipB == null) return;
        chipA.setTextColor(abSelA == 0 ? Glass.chipTextSel : Glass.chipText);
        chipA.setBackground(Glass.pill(this, abSelA == 0));
        chipB.setTextColor(abSelA == 1 ? Glass.chipTextSel : Glass.chipText);
        chipB.setBackground(Glass.pill(this, abSelA == 1));
    }

    // 声音测试
    private void startTest(String which) {
        Ui.tick(this);
        final Context app = getApplicationContext();
        final int kind = which.equals("left") ? SoundTest.LEFT : which.equals("right") ? SoundTest.RIGHT
                : which.equals("phase") ? SoundTest.PHASE : which.equals("sweep") ? SoundTest.SWEEP : SoundTest.TONE;
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean running = SoundTest.isPlaying();
                SoundTest.play(app, kind);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(running ? t("已切换测试音", "Test tone switched")
                                : t("测试音播放中，完成后点「停止测试」", "Test tone playing — tap Stop when done"));
                    }
                });
            }
        }).start();
    }

    private void stopTest() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                SoundTest.stop();
            }
        }).start();
        toast(t("已停止", "Stopped"));
    }

    // ============================================================ engine sync
    private void setStatus(String s) {
        if (headerSub != null) headerSub.setText(s);
    }

    private void scheduleApply(boolean showToast) {
        if (applyInFlight) {
            applyAgain = true;
            return;
        }
        applyInFlight = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    Config snapshot = cfg.copy();
                    ok = Engine.applyConfig(getApplicationContext(), snapshot);
                } catch (Throwable ignore) {
                }
                final boolean fok = ok;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        applyInFlight = false;
                        if (applyAgain) {
                            applyAgain = false;
                            scheduleApply(false);
                            return;
                        }
                        setStatus(fok ? t("● 已生效 · 全局音效运行中", "● Applied — GlobalEQ active")
                                : t("● 应用失败：引擎未连接（点状态栏重试）", "● Apply failed: engine not connected (tap status)"));
                        if (cfgLoaded && fok) {
                            // 应用成功后记住“上次配置”，供下次快速回填
                            Prefs.setLastApplied(MainActivity.this, cfg.toText());
                        }
                    }
                });
            }
        }).start();
    }

    // 兼容旧引用：无提示参数
    private void scheduleApply(final boolean showToast, boolean legacy) {
        scheduleApply(showToast);
    }

    private void refreshFromEngine(boolean manual) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String curText = Engine.readConfig();
                final boolean conn = curText != null;
                final boolean low = Engine.isLowLatency();
                final Config remote = curText != null ? Config.parse(curText) : null;
                final boolean ok = remote != null && remote.enabled;
                final boolean autoOn = AutoRules.enabled(MainActivity.this);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (bypassing) {
                            bypassing = false;
                            return;
                        }
                        connected = conn;
                        if (remote != null) {
                            if (!cfgLoaded) {
                                String lastT = Prefs.getLastApplied(MainActivity.this);
                                Config local = lastT != null ? Config.parse(lastT) : null;
                                cfg = local != null ? local.copy() : remote.copy();
                                cfgLoaded = true;
                            } else {
                                // 外部修改（通知栏/磁贴/自动化）时以引擎为准
                                if (!applyInFlight) {
                                    cfg = remote.copy();
                                }
                            }
                        }
                        suppress = true;
                        if (swLowLat != null) swLowLat.setChecked(low);
                        suppress = false;
                        if (autoSummary != null) {
                            autoSummary.setText(autoOn ? t("● 运行中 · 按时段 / 应用 / 耳机 / 充电自动切换", "● Running — auto-switching by context")
                                    : t("未开启 · 按时段 / 应用 / 耳机 / 充电自动切换预设", "Off · auto-switch by context"));
                            autoSummary.setTextColor(autoOn ? Glass.chipTextSel : Glass.subColor);
                        }
                        if (headerSub != null && !applyInFlight) {
                            setStatus((conn ? (ok ? t("● 已连接 · 全局音效运行中", "● Connected — GlobalEQ active") : t("● 已连接 · 音效已关闭（直通）", "● Connected — bypassed"))
                                    : t("● 未连接引擎（点此重试）", "● Engine not connected (tap to retry)")));
                            headerSub.setTextColor(conn ? (ok ? Glass.chipTextSel : 0xFFFFB36B) : 0xFF9AA4C4);
                        }
                        if (cfgLoaded) {
                            syncUiFromCfg();
                        }
                        refreshPresetChips();
                        refreshCustomChips();
                        refreshABChips();
                        refreshExclInfo();
                    }
                });
            }
        }).start();
    }

    // ============================================================ UI <-> config sync
    private void refreshCurve() {
        if (curve != null && cfgLoaded) {
            curve.setConfig(cfg);
            curve.setTarget(currentTarget());
        }
    }

    private void syncSlidersOnly() {
        // 只更新数值显示与曲线，不触发回调
        if (tvPre != null) tvPre.setText(fmt(cfg.preamp, " dB", 1));
        if (tvLow != null) tvLow.setText(fmt(cfg.lowShelf, " dB", 1));
        if (tvHigh != null) tvHigh.setText(fmt(cfg.highShelf, " dB", 1));
        if (tvVocal != null) tvVocal.setText(fmt(cfg.vocal, " dB", 1));
        if (tvVbass != null) tvVbass.setText(fmt(cfg.virtualBass, "", 1) + " / 10");
        if (tvReverb != null) tvReverb.setText(Math.round(cfg.reverb * 100) + "%");
        if (tvRoom != null) tvRoom.setText(Math.round(cfg.room * 100) + "%");
        if (tvBal != null) tvBal.setText(balText(cfg.balance));
        if (tvWidth != null) tvWidth.setText(fmt(cfg.width, "×", 2));
        if (tvCf != null) tvCf.setText(Math.round(cfg.crossfeed * 100) + "%");
        if (tvHp != null) tvHp.setText(Math.round(cfg.highpass) + " Hz");
        refreshCurve();
    }

    private void syncUiFromCfg() {
        if (!cfgLoaded) return;
        suppress = true;
        if (swEnabled != null) swEnabled.setChecked(cfg.enabled);
        if (swLimiter != null) swLimiter.setChecked(cfg.limiter);
        if (swComp != null) swComp.setChecked(cfg.comp);
        if (swAgc != null) swAgc.setChecked(cfg.agc);
        if (swDeq != null) swDeq.setChecked(cfg.deq);

        if (sPre != null) {
            sPre.setValue(cfg.preamp); tvPre.setText(fmt(cfg.preamp, " dB", 1));
            sLow.setValue(cfg.lowShelf); tvLow.setText(fmt(cfg.lowShelf, " dB", 1));
            sHigh.setValue(cfg.highShelf); tvHigh.setText(fmt(cfg.highShelf, " dB", 1));
            sVocal.setValue(cfg.vocal); tvVocal.setText(fmt(cfg.vocal, " dB", 1));
        }
        if (sVbass != null) { sVbass.setValue(cfg.virtualBass); tvVbass.setText(fmt(cfg.virtualBass, "", 1) + " / 10"); }
        if (sReverb != null) { sReverb.setValue(cfg.reverb); tvReverb.setText(Math.round(cfg.reverb * 100) + "%"); }
        if (sRoom != null) { sRoom.setValue(cfg.room); tvRoom.setText(Math.round(cfg.room * 100) + "%"); }
        if (sWidth != null) {
            sWidth.setValue(cfg.width); tvWidth.setText(fmt(cfg.width, "×", 2));
            sCf.setValue(cfg.crossfeed); tvCf.setText(Math.round(cfg.crossfeed * 100) + "%");
            sBal.setValue(cfg.balance); tvBal.setText(balText(cfg.balance));
            sHp.setValue(cfg.highpass); tvHp.setText(Math.round(cfg.highpass) + " Hz");
        }
        if (sLimit != null) {
            sLimit.setValue(cfg.limitDb); tvLimit.setText(fmt(cfg.limitDb, " dB", 1));
            sCompT.setValue(cfg.compThresh); tvCompT.setText(fmt(cfg.compThresh, " dB", 0));
            sCompR.setValue(cfg.compRatio); tvCompR.setText(fmt(cfg.compRatio, ":1", 1));
            sCompA.setValue(cfg.compAttack); tvCompA.setText(fmt(cfg.compAttack, " ms", 0));
            sCompRl.setValue(cfg.compRelease); tvCompRl.setText(fmt(cfg.compRelease, " ms", 0));
            sAgcT.setValue(cfg.agcTarget); tvAgcT.setText(fmt(cfg.agcTarget, " dB", 0));
            sDeqTh.setValue(cfg.deqThresh); tvDeqTh.setText(fmt(cfg.deqThresh, " dB", 0));
            sDeqMax.setValue(cfg.deqMax); tvDeqMax.setText(fmt(cfg.deqMax, " dB", 1));
        }
        if (eq != null) eq.setGains(cfg.bands);
        refreshCurve();
        refreshCurveTarget();
        // v5: 折叠卡片与通用滑杆/开关全部按 cfg 回填
        for (int i = 0; i < binders.size(); i++) binders.get(i).run();
        suppress = false;
        refreshPresetChips();
    }

    // ============================================================ custom views
    /** 三横线菜单图标 */
    static class HamburgerView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        HamburgerView(Context c) {
            super(c);
            p.setColor(Glass.textColor);
            p.setStrokeWidth(Glass.dp(c, 2.0f));
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float len = w * 0.38f;
            float gap = h * 0.11f;
            canvas.drawLine(cx - len, cy - gap, cx + len, cy - gap, p);
            canvas.drawLine(cx - len, cy, cx + len * 0.72f, cy, p);
            canvas.drawLine(cx - len, cy + gap, cx + len, cy + gap, p);
        }
    }

    /** 抽屉导航图标（8 种简笔图标） */
    static class NavIconView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int kind;
        private boolean sel;

        NavIconView(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Glass.dp(c, 1.8f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Glass.dimColor);
        }

        void setSel(boolean s) {
            sel = s;
            p.setColor(s ? Glass.accent : Glass.dimColor);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float x = w / 2f, y = h / 2f;
            float r = w * 0.36f;
            path.reset();
            switch (kind) {
                case 0: // sliders
                    for (int i = -1; i <= 1; i++) {
                        float yy = y + i * r * 0.72f;
                        canvas.drawLine(x - r, yy, x + r, yy, p);
                        canvas.drawCircle(x + (i == 0 ? -r * 0.25f : (i < 0 ? r * 0.35f : r * 0.1f)), yy, r * 0.17f, p);
                    }
                    break;
                case 1: // wave
                    path.moveTo(x - r, y);
                    path.cubicTo(x - r * 0.5f, y - r, x - r * 0.1f, y - r, x, y);
                    path.cubicTo(x + r * 0.1f, y + r, x + r * 0.5f, y + r, x + r, y);
                    canvas.drawPath(path, p);
                    canvas.drawLine(x - r, y + r * 0.6f, x + r, y + r * 0.6f, p);
                    break;
                case 2: // dynamics bars
                    canvas.drawLine(x - r, y, x + r, y, p);
                    canvas.drawLine(x - r, y - r * 0.8f, x - r, y + r * 0.8f, p);
                    canvas.drawLine(x + r, y - r * 0.8f, x + r, y + r * 0.8f, p);
                    path.moveTo(x - r, y - r * 0.6f);
                    path.lineTo(x - r * 0.25f, y - r * 0.6f);
                    path.lineTo(x, y);
                    path.lineTo(x + r * 0.6f, y + r * 0.4f);
                    path.lineTo(x + r, y + r * 0.4f);
                    canvas.drawPath(path, p);
                    break;
                case 3: // grid
                    for (int i = -1; i <= 1; i++) {
                        for (int j = -1; j <= 1; j++) {
                            canvas.drawRoundRect(x + i * r * 0.72f - r * 0.26f, y + j * r * 0.72f - r * 0.26f,
                                    x + i * r * 0.72f + r * 0.26f, y + j * r * 0.72f + r * 0.26f, r * 0.1f, r * 0.1f, p);
                        }
                    }
                    break;
                case 4: // spectrum bars
                    float[] hh = {0.35f, 0.7f, 1.0f, 0.6f, 0.85f, 0.4f};
                    for (int i = 0; i < hh.length; i++) {
                        float bx = x - r + i * (2 * r / (hh.length - 1));
                        canvas.drawLine(bx, y + r * 0.8f, bx, y + r * 0.8f - r * 1.6f * hh[i], p);
                    }
                    break;
                case 5: // bolt
                    path.moveTo(x + r * 0.1f, y - r);
                    path.lineTo(x - r * 0.5f, y + r * 0.1f);
                    path.lineTo(x, y + r * 0.1f);
                    path.lineTo(x - r * 0.1f, y + r);
                    path.lineTo(x + r * 0.55f, y - r * 0.15f);
                    path.lineTo(x, y - r * 0.15f);
                    path.close();
                    canvas.drawPath(path, p);
                    break;
                case 6: // wrench/tools: circle + handle
                    canvas.drawCircle(x - r * 0.35f, y + r * 0.35f, r * 0.45f, p);
                    canvas.drawLine(x - r * 0.05f, y + r * 0.05f, x + r * 0.85f, y - r * 0.85f, p);
                    break;
                case 8: { // surround: center dot + two arcs
                    android.graphics.RectF rf = new android.graphics.RectF();
                    canvas.drawCircle(x, y, r * 0.2f, p);
                    rf.set(x - r * 0.62f, y - r * 0.62f, x + r * 0.62f, y + r * 0.62f);
                    canvas.drawArc(rf, -35f, 70f, false, p);
                    canvas.drawArc(rf, 145f, 70f, false, p);
                    rf.set(x - r, y - r, x + r, y + r);
                    canvas.drawArc(rf, -28f, 56f, false, p);
                    canvas.drawArc(rf, 152f, 56f, false, p);
                    break;
                }
                case 9: // more: three dots
                    p.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(x - r * 0.72f, y, r * 0.2f, p);
                    canvas.drawCircle(x, y, r * 0.2f, p);
                    canvas.drawCircle(x + r * 0.72f, y, r * 0.2f, p);
                    p.setStyle(Paint.Style.STROKE);
                    break;
                default: // palette / look: circle + dots
                    canvas.drawCircle(x, y, r * 0.9f, p);
                    canvas.drawCircle(x - r * 0.3f, y - r * 0.15f, r * 0.13f, p);
                    canvas.drawCircle(x + r * 0.25f, y - r * 0.3f, r * 0.13f, p);
                    canvas.drawCircle(x + r * 0.35f, y + r * 0.2f, r * 0.13f, p);
                    break;
            }
        }
    }
}

