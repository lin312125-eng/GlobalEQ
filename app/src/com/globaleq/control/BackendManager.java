package com.globaleq.control;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 三层挂载检测与自动路由：
 *   1) 普通免 root：Android 系统 AudioEffect（优先全局 session 0；不支持则回退到播放器会话）
 *   2) Shizuku：检测 Shizuku 服务/授权，会话增强挂载
 *   3) Root：自研 C 引擎（KernelSU/Magisk 模块 + HAL IEffect）
 * 自动检测每台手机能用的挂载点，不写死机型/配置文件路径。
 */
public class BackendManager {
    public static final int MODE_AUTO = 0;
    public static final int MODE_NORMAL = 1;
    public static final int MODE_SHIZUKU = 2;
    public static final int MODE_ROOT = 3;

    public static final int TIER_NONE = -1;
    public static final int TIER_NORMAL = 1;
    public static final int TIER_SHIZUKU = 2;
    public static final int TIER_ROOT = 3;

    private static final String P = "globaleq_backend";
    private static final String KEY_MODE = "mode";
    private static final String KEY_CFG = "local_cfg";

    private static BackendManager instance;

    private final Context ctx;
    private final SharedPreferences sp;
    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean ready = false;
    private boolean detecting = false;
    private int activeTier = TIER_NONE;
    private String activeStrategy = "";
    private String activeDetail = "";

    public static class TierProbe {
        public int tier;
        public boolean available;
        public boolean usable;
        public String strategy = "";
        public String detail = "";
    }

    private TierProbe normal = new TierProbe();
    private TierProbe shizuku = new TierProbe();
    private TierProbe root = new TierProbe();

    private SystemEffectBridge globalBridge;
    private final Map<Integer, SystemEffectBridge> sessionBridges = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private BroadcastReceiver sessionReceiver;

    private BackendManager(Context c) {
        this.ctx = c.getApplicationContext();
        this.sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
    }

    public static synchronized BackendManager get(Context c) {
        if (instance == null) {
            Context app = c == null ? GlobalEqApp.ctx() : c.getApplicationContext();
            if (app == null) return null;
            instance = new BackendManager(app);
        }
        return instance;
    }

    public static synchronized BackendManager peek() {
        return instance;
    }

    public void start() {
        registerSessionReceiver();
        detectAsync(null);
    }

    public boolean isReady() { return ready; }
    public boolean isMountedNonRoot() { return ready && activeTier != TIER_NONE && activeTier != TIER_ROOT; }

    public int activeTier() { return activeTier; }
    public String activeStrategy() { return activeStrategy; }
    public String activeDetail() { return activeDetail; }
    public int preferredMode() { return sp.getInt(KEY_MODE, MODE_AUTO); }
    public TierProbe probe(int tier) {
        if (tier == TIER_NORMAL) return normal;
        if (tier == TIER_SHIZUKU) return shizuku;
        return root;
    }

    public void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) listeners.add(r);
    }

    public void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private void notifyListeners() {
        main.post(new Runnable() {
            @Override public void run() {
                for (Runnable r : listeners) {
                    try { r.run(); } catch (Throwable ignore) {}
                }
            }
        });
    }

    public void setMode(int mode) {
        sp.edit().putInt(KEY_MODE, mode).apply();
        detectAsync(null);
    }

    public void detectAsync(final Runnable done) {
        if (detecting) {
            if (done != null) main.postDelayed(done, 400);
            return;
        }
        detecting = true;
        new Thread(new Runnable() {
            @Override public void run() {
                detectNow();
                detecting = false;
                notifyListeners();
                if (done != null) main.post(done);
            }
        }, "GlobalEQ-BackendDetect").start();
    }

    public void detectNow() {
        String savedCfg = readLocalConfigRaw();

        // --- 1. 探测 Root 层：su + 模块 + 自研引擎配置/注册点 ---
        TierProbe r = new TierProbe();
        r.tier = TIER_ROOT;
        String id = su("id");
        boolean hasRoot = id != null && id.contains("uid=0");
        String mod = hasRoot ? su("ls /data/adb/modules/globaleq/module.prop 2>&1") : null;
        boolean modOk = mod != null && mod.contains("module.prop");
        String confHead = hasRoot ? su("head -n 1 " + Engine.CONF + " 2>&1") : null;
        boolean confOk = confHead != null && !confHead.contains("No such") && !confHead.contains("Permission denied");
        String reg = hasRoot ? su("for f in $(find /vendor/etc /system/etc -maxdepth 5 \\( -name 'audio_effects*.xml' -o -name 'audio_effects*.conf' \\) 2>/dev/null); do grep -q globaleq \"$f\" 2>/dev/null && echo \"$f\"; done 2>/dev/null") : null;
        boolean regOk = reg != null && reg.trim().length() > 0;
        String meter = hasRoot ? su("ls /data/vendor/audio/globaleq.meter 2>&1") : null;
        boolean meterOk = meter != null && meter.contains("globaleq.meter");
        r.available = hasRoot;
        r.usable = hasRoot && confOk;
        StringBuilder rd = new StringBuilder();
        if (!hasRoot) {
            rd.append("未获得 root（su 不可用）");
        } else {
            rd.append("su 已授权");
            rd.append(modOk ? " · KernelSU 模块已装" : " · 模块缺失");
            rd.append(confOk ? " · 引擎配置可读" : " · 引擎配置缺失");
            rd.append(regOk ? " · 已注册到 " + firstLine(reg) : " · audio_effects 未注册");
            rd.append(meterOk ? " · 引擎运行中" : " · 暂未见电平记录");
        }
        r.detail = rd.toString();
        r.strategy = !hasRoot ? "none" : (confOk ? (regOk ? "hal_ieffect" : "module_only") : "root_no_engine");
        root = r;

        // --- 2. 探测 Shizuku 层 ---
        TierProbe s = new TierProbe();
        s.tier = TIER_SHIZUKU;
        boolean installed = false;
        try {
            installed = ctx.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0) != null;
        } catch (Throwable ignore) {}
        boolean alive = false;
        boolean granted = false;
        int shizukuUid = -1;
        try {
            alive = rikka.shizuku.Shizuku.pingBinder();
            if (alive) {
                shizukuUid = rikka.shizuku.Shizuku.getUid();
                granted = rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            }
        } catch (Throwable ignore) {}
        s.available = alive && granted;
        s.usable = s.available;
        s.strategy = s.available ? "shizuku_system_effect" : (alive ? "shizuku_no_permission" : "none");
        StringBuilder sd = new StringBuilder();
        if (alive) {
            sd.append("服务在线 (uid ").append(shizukuUid).append(")");
            sd.append(granted ? " · 已授权" : " · 未授权，点选后到 Shizuku 允许");
        } else {
            sd.append(installed ? "Shizuku 已安装但服务未启动" : "未检测到 Shizuku 服务");
        }
        s.detail = sd.toString();
        shizuku = s;

        // --- 3. 探测普通层：先释放旧挂载，再试全局 session 0 ---
        releaseSystemBridges();
        TierProbe n = new TierProbe();
        n.tier = TIER_NORMAL;
        SystemEffectBridge g = new SystemEffectBridge(SystemEffectBridge.SESSION_GLOBAL);
        boolean globalOk = g.probe();
        if (globalOk) {
            globalBridge = g;
            n.available = true;
            n.usable = true;
            n.strategy = "session0_" + g.strategy;
            n.detail = g.detail + (g.descriptor.isEmpty() ? "" : " · " + g.descriptor);
        } else {
            g.release();
            globalBridge = null;
            // session 0 被 ROM 禁用时，仍可走播放器会话广播挂载
            n.available = true;
            n.usable = true;
            n.strategy = "session_broadcast";
            n.detail = "session 0 不可挂 · 已切换为播放器会话监听（支持音频效果控制的 App 生效）";
        }
        normal = n;

        // --- 4. 按模式选路 ---
        int pref = preferredMode();
        int chosen;
        if (pref == MODE_NORMAL) {
            chosen = TIER_NORMAL;
        } else if (pref == MODE_SHIZUKU) {
            chosen = shizuku.available ? TIER_SHIZUKU : TIER_NORMAL;
        } else if (pref == MODE_ROOT) {
            chosen = root.usable ? TIER_ROOT : TIER_NORMAL;
        } else {
            // 自动：优先 Root 完整引擎；没有则 Shizuku；再没有则普通全局
            chosen = root.usable ? TIER_ROOT : (shizuku.available ? TIER_SHIZUKU : TIER_NORMAL);
        }
        activeTier = chosen;
        if (chosen == TIER_ROOT) {
            releaseSystemBridges();
            restoreRootEngineIfSuspended();
            root = r;
            activeStrategy = root.strategy;
            activeDetail = root.detail;
        } else {
            // 显式选择普通/Shizuku 时，若 Root 自研引擎已加载，先暂停它，避免两套音效叠加
            if (root.usable) suspendRootEngine();
            if (chosen == TIER_SHIZUKU && !shizuku.available) {
                activeStrategy = n.strategy;
                activeDetail = "Shizuku 未授权，已回退：" + n.detail;
            } else {
                activeStrategy = n.strategy;
                activeDetail = (chosen == TIER_SHIZUKU ? "Shizuku 通道 · " : "") + n.detail;
            }
            // 普通/Shizuku 共用系统效果器挂载；恢复已保存的配置
            String cfgText = savedCfg;
            if (cfgText == null || cfgText.trim().isEmpty()) {
                String rootCfg = Engine.readRootConfig();
                cfgText = (rootCfg != null && !rootCfg.trim().isEmpty()) ? rootCfg : new Config().toText();
            }
            Prefs.setLastApplied(ctx, cfgText);
            if (globalBridge != null) {
                globalBridge.apply(Config.parse(cfgText));
            }
        }
        ready = true;
    }

    private void suspendRootEngine() {
        try {
            String backup = sp.getString("root_cfg_backup", null);
            if (backup == null) {
                String cur = Engine.readRootConfig();
                if (cur == null || cur.trim().isEmpty()) return;
                sp.edit().putString("root_cfg_backup", cur).apply();
                backup = cur;
            }
            String off = backup.replaceAll("(?m)^enabled=1\\s*$", "enabled=0");
            Engine.writeRootConfig(off);
        } catch (Throwable ignore) {
        }
    }

    private void restoreRootEngineIfSuspended() {
        try {
            String backup = sp.getString("root_cfg_backup", null);
            if (backup != null && !backup.trim().isEmpty()) {
                Engine.writeRootConfig(backup);
                sp.edit().remove("root_cfg_backup").apply();
            }
        } catch (Throwable ignore) {
        }
    }

    public void requestShizukuPermission() {
        try {
            rikka.shizuku.Shizuku.requestPermission(0);
        } catch (Throwable ignore) {
        }
    }

    private synchronized void releaseSystemBridges() {
        if (globalBridge != null) {
            try { globalBridge.release(); } catch (Throwable ignore) {}
            globalBridge = null;
        }
        for (Map.Entry<Integer, SystemEffectBridge> e : sessionBridges.entrySet()) {
            try { e.getValue().release(); } catch (Throwable ignore) {}
        }
        sessionBridges.clear();
    }

    private void registerSessionReceiver() {
        if (sessionReceiver != null) return;
        sessionReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                int sid = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
                String action = intent.getAction();
                if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(action)) {
                    attachSession(sid);
                } else if (AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION.equals(action)) {
                    detachSession(sid);
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(sessionReceiver, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(sessionReceiver, f);
            }
        } catch (Throwable ignore) {
            sessionReceiver = null;
        }
    }

    private synchronized void attachSession(int sessionId) {
        if (sessionId <= 0 || !isMountedNonRoot()) return;
        if (sessionBridges.containsKey(sessionId)) return;
        SystemEffectBridge b = new SystemEffectBridge(sessionId);
        if (b.probe()) {
            b.apply(Config.parse(readLocalConfig()));
            sessionBridges.put(sessionId, b);
        } else {
            b.release();
        }
    }

    private synchronized void detachSession(int sessionId) {
        SystemEffectBridge b = sessionBridges.remove(sessionId);
        if (b != null) {
            try { b.release(); } catch (Throwable ignore) {}
        }
    }

    // ---------- 配置读写（供 Engine 路由） ----------
    private String readLocalConfigRaw() {
        return sp.getString(KEY_CFG, null);
    }

    public String readLocalConfig() {
        String t = readLocalConfigRaw();
        if (t == null || t.trim().isEmpty()) {
            t = Prefs.getLastApplied(ctx);
            if (t == null || t.trim().isEmpty()) t = new Config().toText();
        }
        return t;
    }

    public boolean writeLocalConfig(String text) {
        if (text == null) return false;
        sp.edit().putString(KEY_CFG, text).apply();
        Prefs.setLastApplied(ctx, text);
        Config c = Config.parse(text);
        boolean ok = false;
        synchronized (this) {
            if (globalBridge != null) ok |= globalBridge.apply(c);
            for (SystemEffectBridge b : sessionBridges.values()) {
                ok |= b.apply(c);
            }
        }
        // session0 不可用时先返回 true，等播放器会话打开后自动套用配置
        return ok || globalBridge == null;
    }

    /** 供自检页展示当前挂载详情（同步探测后的快照） */
    public List<TierProbe> allProbes() {
        List<TierProbe> l = new ArrayList<>();
        l.add(normal);
        l.add(shizuku);
        l.add(root);
        return l;
    }

    public static String modeName(int mode) {
        switch (mode) {
            case MODE_NORMAL: return "普通";
            case MODE_SHIZUKU: return "Shizuku";
            case MODE_ROOT: return "Root";
            default: return "自动";
        }
    }

    public static String tierName(int tier) {
        switch (tier) {
            case TIER_NORMAL: return "普通（免 root / 免 Shizuku）";
            case TIER_SHIZUKU: return "Shizuku 增强";
            case TIER_ROOT: return "Root 自研引擎";
            default: return "未挂载";
        }
    }

    public static String normalize(int tier) {
        return String.valueOf(tier);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        String[] a = s.trim().split("\\r?\\n");
        return a.length == 0 ? "" : a[0].trim();
    }

    private static String su(String cmd) {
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
