package com.globaleq.control;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageStatsManager;
import android.app.WallpaperManager;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.List;

/**
 * 前台服务：通知栏常驻控制 + 场景自动化引擎 + 悬浮球
 */
public class EqService extends Service {
    public static final String ACTION_START = "com.globaleq.svc.START";
    public static final String ACTION_POKE = "com.globaleq.svc.POKE";
    public static final String ACTION_STOP = "com.globaleq.svc.STOP";
    private static final String CHANNEL = "globaleq_svc";
    private static final int NID = 4201;

    private Handler main;
    private Thread loop;
    private volatile boolean running;

    // automation state
    private String lastTriggerKey = null;
    private String baseConfigText = null;
    private String vgAppliedText = null;
    private boolean vgActive = false;
    private boolean gameLowLatActive = false;
    private String lastNotifText = "";
    private long lastCfgRead = 0;
    private String cachedCfgText = null;
    // v4: per-app exclusion
    private boolean exclActive = false;
    private String exclBaseText = null;

    // bubble
    private WindowManager wm;
    private LinearLayout bubbleRoot;
    private LinearLayout bubblePanel;
    private WindowManager.LayoutParams bLp;

    // ------------------------------------------------------------ static api
    public static boolean needed(Context c) {
        return Prefs.notif(c) || Prefs.bubble(c) || AutoRules.enabled(c)
                || !Prefs.excludedApps(c).trim().isEmpty() || Prefs.hearingOn(c);
    }

    public static void sync(Context c) {
        try {
            if (needed(c)) {
                Intent i = new Intent(c, EqService.class).setAction(ACTION_START);
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
                else c.startService(i);
            } else {
                c.stopService(new Intent(c, EqService.class));
            }
        } catch (Throwable ignore) {
        }
    }

    /** 状态变化后刷新通知 / 自动化；服务未运行则忽略 */
    public static void poke(Context c) {
        try {
            if (needed(c)) c.startService(new Intent(c, EqService.class).setAction(ACTION_POKE));
        } catch (Throwable ignore) {
        }
    }

    // --------------------------------------------------------------- lifecycle
    @Override
    public void onCreate() {
        super.onCreate();
        main = new Handler(Looper.getMainLooper());
        createChannel();
        startForeground(NID, buildNotification());
        running = true;
        loop = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    try {
                        automationTick();
                    } catch (Throwable ignore) {
                    }
                    try {
                        refreshNotification(false);
                    } catch (Throwable ignore) {
                    }
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
        }, "GlobalEQ-Auto");
        loop.setDaemon(true);
        loop.start();
        syncBubble();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_POKE.equals(action)) {
            refreshNotification(true);
        }
        syncBubble();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (loop != null) loop.interrupt();
        removeBubble();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------ notification
    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                Prefs.t(this, "GlobalEQ 音效控制", "GlobalEQ Controls"), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.enableLights(false);
        ch.enableVibration(false);
        ch.setSound(null, null);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private PendingIntent pi(int req, Intent i) {
        return PendingIntent.getBroadcast(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Intent recv(String action) {
        return new Intent(this, ControlReceiver.class).setAction(action);
    }

    private Notification buildNotification() {
        Config cfg = readCfgCached(true);
        int m = cfg.matchPreset();
        String presetZh = Config.PRESET_NAMES[m];
        String presetEn = Config.PRESET_NAMES_EN[m];
        String preset = Prefs.t(this, presetZh, presetEn);
        boolean low = Engine.isLowLatency();
        String title;
        String text;
        if (low) {
            title = "GlobalEQ · " + Prefs.t(this, "低延迟模式", "Low latency");
            text = Prefs.t(this, "GlobalEQ 暂停处理 · 点击打开面板", "GlobalEQ paused · tap to open");
        } else if (!cfg.enabled) {
            title = "GlobalEQ · " + Prefs.t(this, "已关闭", "Off");
            text = Prefs.t(this, "音频直通输出", "Audio passthrough");
        } else {
            title = "GlobalEQ · " + preset;
            text = Prefs.t(this, "已开启", "Active")
                    + (cfg.comp ? " · " + Prefs.t(this, "压缩器", "Comp") : "")
                    + (cfg.agc ? " · " + Prefs.t(this, "响度归一", "AGC") : "")
                    + (Math.abs(cfg.width - 1f) > 0.01f ? String.format(java.util.Locale.US, " · W%d%%", Math.round(cfg.width * 100)) : "");
        }
        lastNotifText = title + "|" + text;
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_tile)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, Prefs.t(this, "开关", "Toggle"), pi(1, recv(Engine.ACTION_TOGGLE))).build())
                .addAction(new Notification.Action.Builder(null, Prefs.t(this, "下一预设", "Next"), pi(2, recv(Engine.ACTION_NEXT))).build())
                .addAction(new Notification.Action.Builder(null, Prefs.t(this, "低延迟", "Low-lat"), pi(3, recv(Engine.ACTION_LOWLATENCY))).build());
        return b.build();
    }

    private void refreshNotification(boolean force) {
        if (!Prefs.notif(this) && !AutoRules.enabled(this) && !Prefs.bubble(this)) return;
        Notification n = buildNotification();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NID, n);
    }

    private Config readCfgCached(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (force || cachedCfgText == null || now - lastCfgRead > 1200) {
            String t = Engine.readConfig();
            if (t != null) cachedCfgText = t;
            lastCfgRead = now;
        }
        return Config.parse(cachedCfgText);
    }

    // ------------------------------------------------------------ automation
    private boolean usageGranted() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= 29) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName());
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    private String foregroundPkg() {
        try {
            UsageStatsManager usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            if (usm == null) return null;
            long now = System.currentTimeMillis();
            List<android.app.usage.UsageStats> list = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60000, now);
            if (list == null || list.isEmpty()) return null;
            android.app.usage.UsageStats best = null;
            for (android.app.usage.UsageStats s : list) {
                if (best == null || s.getLastTimeUsed() > best.getLastTimeUsed()) best = s;
            }
            if (best == null || now - best.getLastTimeUsed() > 30000) return null;
            return best.getPackageName();
        } catch (Throwable t) {
            return null;
        }
    }

    private String matchedDevice(List<AutoRules.Rule> rules) {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return null;
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : devs) {
                int t = d.getType();
                boolean head = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLE_SPEAKER;
                if (!head) continue;
                CharSequence pn = d.getProductName();
                String name = pn == null ? "" : pn.toString();
                if (name.isEmpty()) continue;
                for (AutoRules.Rule r : rules) {
                    if (!AutoRules.K_DEVICE.equals(r.kind)) continue;
                    if (!r.match.isEmpty() && name.toLowerCase().contains(r.match.toLowerCase())) {
                        return name + "|" + r.target;
                    }
                }
            }
        } catch (Throwable ignore) {
        }
        return null;
    }

    private boolean isCharging() {
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent b = registerReceiver(null, f);
            if (b == null) return false;
            int s = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean inNightWindow() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int s = AutoRules.nightStart(this), e = AutoRules.nightEnd(this);
        if (s == e) return false;
        if (s < e) return h >= s && h < e;
        return h >= s || h < e;
    }

    // ---- v5: 输出设备自适应
    private int lastOutKind = -2;

    private boolean outAutoEnabled() {
        try {
            return getSharedPreferences("globaleq_out", MODE_PRIVATE).getBoolean("out_auto", false);
        } catch (Throwable t) {
            return false;
        }
    }

    private int detectOutKind() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return 1;
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            boolean bt = false, wired = false;
            for (AudioDeviceInfo d : devs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                    bt = true;
                } else if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                    wired = true;
                }
            }
            if (bt) return 3;
            if (wired) return 2;
        } catch (Throwable ignore) {
        }
        return 1;
    }

    private void outAutoTick() {
        int kind = detectOutKind();
        try {
            android.content.SharedPreferences sp = getSharedPreferences("globaleq_out", MODE_PRIVATE);
            if (lastOutKind == -2) {
                lastOutKind = sp.getInt("out_last", -2);
            }
            if (kind == lastOutKind) return;
            lastOutKind = kind;
            sp.edit().putInt("out_last", kind).apply();
            String key = kind == 3 ? "out_bt" : (kind == 2 ? "out_hp" : "out_spk");
            String target = sp.getString(key, "");
            if (target == null || target.trim().isEmpty()) return;
            if (Engine.applyPreset(this, target.trim())) lastCfgRead = 0;
        } catch (Throwable ignore) {
        }
    }

    private void automationTick() {
        boolean auto = AutoRules.enabled(this);
        List<AutoRules.Rule> rules = AutoRules.rules(this);
        String excl = Prefs.excludedApps(this);
        boolean hasExcl = excl != null && !excl.trim().isEmpty();
        String fg = ((auto || hasExcl) && usageGranted()) ? foregroundPkg() : null;

        // ---- v5: 输出设备自适应（外放 / 有线耳机 / 蓝牙 自动套用对应预设）
        if (outAutoEnabled()) outAutoTick();

        // ---- v4: 每应用排除名单（进入名单应用时临时直通，离开恢复）
        if (hasExcl) {
            boolean excluded = false;
            if (fg != null) {
                for (String p : excl.split("[,\\n;]+")) {
                    if (p.trim().equals(fg)) {
                        excluded = true;
                        break;
                    }
                }
            }
            if (excluded && !exclActive) {
                String cur = Engine.readConfig();
                if (cur != null) {
                    Config cc = Config.parse(cur);
                    if (cc.enabled) {
                        exclBaseText = cur;
                        cc.enabled = false;
                        if (Engine.writeConfig(cc.toText())) {
                            exclActive = true;
                            lastCfgRead = 0;
                        }
                    }
                }
            } else if (!excluded && exclActive) {
                if (exclBaseText != null) Engine.writeConfig(exclBaseText);
                exclBaseText = null;
                exclActive = false;
                lastCfgRead = 0;
            }
        } else if (exclActive) {
            if (exclBaseText != null) Engine.writeConfig(exclBaseText);
            exclBaseText = null;
            exclActive = false;
            lastCfgRead = 0;
        }

        // ---- v4: 听力保护
        if (Prefs.hearingOn(this)) hearingTick();

        // ---- 游戏自动低延迟
        boolean wantGameLL = false;
        if (auto && AutoRules.gameLowLat(this) && fg != null) {
            wantGameLL = AutoRules.games(this).contains(fg);
        }
        if (wantGameLL != gameLowLatActive) {
            if (Engine.setLowLatency(wantGameLL)) {
                gameLowLatActive = wantGameLL;
                lastCfgRead = 0;
            }
        }

        // ---- 预设自动切换（优先级：分应用 > 设备 > 充电 > Wi-Fi > 夜间）
        String key = null, target = null;
        if (auto) {
            if (fg != null) {
                AutoRules.Rule r = AutoRules.findRule(this, AutoRules.K_APP, fg);
                if (r != null) {
                    key = "app:" + fg;
                    target = r.target;
                }
            }
            if (key == null) {
                String dev = matchedDevice(rules);
                if (dev != null) {
                    int bar = dev.indexOf('|');
                    key = "device:" + dev.substring(0, bar);
                    target = dev.substring(bar + 1);
                }
            }
            if (key == null) {
                AutoRules.Rule r = AutoRules.findRule(this, AutoRules.K_CHARGE, "1");
                if (r != null && isCharging()) {
                    key = "charge";
                    target = r.target;
                }
            }
            if (key == null) {
                AutoRules.Rule r = AutoRules.findRule(this, AutoRules.K_WIFI, "1");
                if (r != null && isWifi()) {
                    key = "wifi";
                    target = r.target;
                }
            }
            if (key == null && AutoRules.nightOn(this) && inNightWindow()) {
                key = "night";
                target = AutoRules.nightTarget(this);
            }
        }

        if (key == null && lastTriggerKey != null) {
            // 撤销自动切换，恢复基础配置
            if (baseConfigText != null) {
                Engine.writeConfig(baseConfigText);
                baseConfigText = null;
                lastCfgRead = 0;
            }
            lastTriggerKey = null;
        } else if (key != null && !key.equals(lastTriggerKey)) {
            String cur = Engine.readConfig();
            if (baseConfigText == null && cur != null) baseConfigText = cur;
            if (target != null && Engine.applyPreset(this, target)) {
                lastTriggerKey = key;
                lastCfgRead = 0;
            } else if (target != null && Config.presetIndexByKey(target) < 0) {
                // 目标槽位不存在：不切换，避免死循环
                lastTriggerKey = key;
            }
        }

        // ---- 音量联动保护
        if (auto && AutoRules.volGuard(this)) {
            try {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                    int pct = max > 0 ? cur * 100 / max : 0;
                    int th = AutoRules.volPct(this);
                    float red = AutoRules.volDb(this);
                    if (pct > th && !vgActive) {
                        Config c = readCfgCached(true);
                        if (c.preamp > -12f + 0.01f) {
                            c.preamp = Config.clamp(c.preamp - red, -12f, 6f);
                            c.limiter = true;
                            String nt = c.toText();
                            if (Engine.writeConfig(nt)) {
                                vgAppliedText = nt;
                                vgActive = true;
                                lastCfgRead = 0;
                            }
                        }
                    } else if (vgActive && pct <= th - 2) {
                        String curText = Engine.readConfig();
                        if (curText != null && curText.equals(vgAppliedText)) {
                            Config c = Config.parse(curText);
                            c.preamp = Config.clamp(c.preamp + red, -12f, 6f);
                            Engine.writeConfig(c.toText());
                        }
                        vgActive = false;
                        vgAppliedText = null;
                        lastCfgRead = 0;
                    }
                }
            } catch (Throwable ignore) {
            }
        } else if (vgActive) {
            // 关闭保护时恢复
            String curText = Engine.readConfig();
            if (curText != null && curText.equals(vgAppliedText)) {
                Config c = Config.parse(curText);
                c.preamp = Config.clamp(c.preamp + AutoRules.volDb(this), -12f, 6f);
                Engine.writeConfig(c.toText());
            }
            vgActive = false;
            vgAppliedText = null;
            lastCfgRead = 0;
        }
    }

    // ------------------------------------------------------------ hearing protection
    private boolean headphoneConnected(AudioManager am) {
        try {
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : devs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                    return true;
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    private void hearingTick() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) return;
            int pct = cur * 100 / max;
            boolean head = headphoneConnected(am);
            boolean playing = am.isMusicActive();
            String day = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
            android.content.SharedPreferences sp = getSharedPreferences("globaleq_hearing", MODE_PRIVATE);
            android.content.SharedPreferences.Editor e = sp.edit();
            int peak = sp.getInt("peak_" + day, 0);
            if (pct > peak) e.putInt("peak_" + day, pct);
            int cap = Prefs.hearingCap(this);
            if (cap > 0 && pct > cap) {
                int lim = (int) Math.floor(max * cap / 100.0);
                if (lim < 1) lim = 1;
                if (cur > lim) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, lim, 0);
                    cur = lim;
                    pct = cur * 100 / max;
                    if (pct > peak) e.putInt("peak_" + day, pct);
                }
            }
            if (head && playing) {
                double factor = Math.pow(pct / 100.0, 2.0);
                float dose = sp.getFloat("dose_" + day, 0f) + (float) (factor * 2.0 / (8.0 * 3600.0) * 100.0);
                e.putFloat("dose_" + day, dose);
                if (pct >= 80) {
                    int exp = sp.getInt("exp_" + day, 0) + 2;
                    e.putInt("exp_" + day, exp);
                    if (exp >= 900 && exp % 900 == 0) notifyLoud();
                }
            }
            e.apply();
        } catch (Throwable ignore) {
        }
    }

    private void notifyLoud() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent open = new Intent(this, HearingActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(this, 9, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.ic_tile)
                    .setContentTitle(Prefs.t(this, "音量偏高，注意保护听力", "Volume is high — protect your hearing"))
                    .setContentText(Prefs.t(this, "已连续大音量收听较长时间，建议调低音量或休息一下", "You've listened loudly for a while — lower the volume or take a break"))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(4202, b.build());
        } catch (Throwable ignore) {
        }
    }

    // ------------------------------------------------------------ bubble
    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void syncBubble() {
        if (Prefs.bubble(this) && Settings.canDrawOverlays(this)) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    addBubble();
                }
            });
        } else {
            main.post(new Runnable() {
                @Override
                public void run() {
                    removeBubble();
                }
            });
        }
    }

    private void addBubble() {
        if (bubbleRoot != null) return;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm == null) return;
        bubbleRoot = new LinearLayout(this);
        bubbleRoot.setOrientation(LinearLayout.HORIZONTAL);
        bubbleRoot.setGravity(Gravity.CENTER_VERTICAL);

        bubblePanel = new LinearLayout(this);
        bubblePanel.setOrientation(LinearLayout.HORIZONTAL);
        bubblePanel.setVisibility(View.GONE);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Glass.light ? 0xE6FFFFFF : 0xCC101624);
        pbg.setCornerRadius(dp(20));
        pbg.setStroke(dp(1), 0x55FFFFFF);
        bubblePanel.setBackground(pbg);
        bubblePanel.setPadding(dp(6), dp(4), dp(6), dp(4));
        bubblePanel.addView(bubbleButton(Prefs.t(this, "开关", "On/Off"), new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Engine.toggle(getApplicationContext());
                        lastCfgRead = 0;
                        refreshNotification(true);
                    }
                }).start();
            }
        }));
        bubblePanel.addView(bubbleButton(Prefs.t(this, "下一", "Next"), new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Engine.nextPreset(getApplicationContext());
                        lastCfgRead = 0;
                        refreshNotification(true);
                    }
                }).start();
            }
        }));
        bubblePanel.addView(bubbleButton(Prefs.t(this, "低延迟", "Low-lat"), new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Engine.toggleLowLatency();
                        lastCfgRead = 0;
                        refreshNotification(true);
                    }
                }).start();
            }
        }));

        BubbleView ball = new BubbleView();
        ball.setHost(new BubbleHost() {
            @Override
            public void onTap() {
                runBubbleAction(Prefs.bubbleTap(EqService.this));
            }

            @Override
            public void onDoubleTap() {
                runBubbleAction(Prefs.bubbleDouble(EqService.this));
            }

            @Override
            public void onLongPress() {
                runBubbleAction(Prefs.bubbleLong(EqService.this));
            }

            @Override
            public void onDrag(float dx, float dy) {
                if (bLp == null || wm == null || bubbleRoot == null) return;
                bLp.x += (int) dx;
                bLp.y += (int) dy;
                try {
                    wm.updateViewLayout(bubbleRoot, bLp);
                } catch (Throwable ignore) {
                }
            }
        });
        bubbleRoot.addView(ball, new LinearLayout.LayoutParams(dp(52), dp(52)));
        bubbleRoot.addView(bubblePanel);

        bLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bLp.gravity = Gravity.TOP | Gravity.START;
        bLp.x = dp(10);
        bLp.y = getResources().getDisplayMetrics().heightPixels / 2;
        try {
            wm.addView(bubbleRoot, bLp);
        } catch (Throwable t) {
            bubbleRoot = null;
        }
    }

    private TextView bubbleButton(String text, final Runnable r) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTextColor(Glass.light ? 0xFF16203A : 0xFFF4F7FF);
        tv.setPadding(dp(9), dp(6), dp(9), dp(6));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.run();
            }
        });
        return tv;
    }

    private void removeBubble() {
        if (bubbleRoot != null && wm != null) {
            try {
                wm.removeView(bubbleRoot);
            } catch (Throwable ignore) {
            }
        }
        bubbleRoot = null;
        bubblePanel = null;
        bLp = null;
    }

    private void runBubbleAction(final int action) {
        main.post(new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (action == 1) Engine.nextPreset(getApplicationContext());
                            else if (action == 2) Engine.toggleLowLatency();
                            else Engine.toggle(getApplicationContext());
                        } catch (Throwable ignore) {
                        }
                        lastCfgRead = 0;
                        Ui.haptic(EqService.this, 12, 140);
                        refreshNotification(true);
                    }
                }).start();
            }
        });
    }

    /** 悬浮球 */
    interface BubbleHost {
        void onTap();

        void onDoubleTap();

        void onLongPress();

        void onDrag(float dx, float dy);
    }

    class BubbleView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private BubbleHost host;
        private float downX, downY, lastX, lastY;
        private boolean moved;
        private final int slop;
        private long lastTapTime;
        private final Runnable pendingSingle = new Runnable() {
            @Override
            public void run() {
                if (host != null) host.onTap();
            }
        };

        BubbleView() {
            super(EqService.this);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(1.5f));
            stroke.setColor(0x66FFFFFF);
            txt.setColor(Color.WHITE);
            txt.setTextSize(dp(15));
            txt.setFakeBoldText(true);
            txt.setTextAlign(Paint.Align.CENTER);
            slop = ViewConfiguration.get(EqService.this).getScaledTouchSlop();
        }

        void setHost(BubbleHost h) {
            host = h;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - dp(2);
            fill.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{Glass.accent, Glass.accent2, Glass.accent3}, null, Shader.TileMode.CLAMP));
            fill.setAlpha(235);
            canvas.drawCircle(cx, cy, r, fill);
            canvas.drawCircle(cx, cy, r, stroke);
            Paint.FontMetrics fm = txt.getFontMetrics();
            canvas.drawText("EQ", cx, cy - (fm.ascent + fm.descent) / 2f, txt);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getRawX();
                    downY = lastY = e.getRawY();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float rx = e.getRawX(), ry = e.getRawY();
                    if (!moved && (Math.abs(rx - downX) > slop || Math.abs(ry - downY) > slop)) moved = true;
                    if (moved && host != null) host.onDrag(rx - lastX, ry - lastY);
                    lastX = rx;
                    lastY = ry;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!moved && host != null) {
                        long held = e.getEventTime() - e.getDownTime();
                        long now = System.currentTimeMillis();
                        if (held > 420) {
                            main.removeCallbacks(pendingSingle);
                            lastTapTime = 0;
                            host.onLongPress();
                        } else if (now - lastTapTime < 300) {
                            main.removeCallbacks(pendingSingle);
                            lastTapTime = 0;
                            host.onDoubleTap();
                        } else {
                            lastTapTime = now;
                            main.removeCallbacks(pendingSingle);
                            main.postDelayed(pendingSingle, 260);
                        }
                    }
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }
}