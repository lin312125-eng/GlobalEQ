package com.globaleq.control;

import android.content.Context;
import android.os.Bundle;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 引擎配置读写（供 App / 磁贴 / 小组件 / 广播接收器 / 自动化服务共用） */
public class Engine {
    public static final String CONF = "/data/vendor/audio/globaleq.conf";
    public static final String METER = "/data/vendor/audio/globaleq.meter";
    public static final String SPECTRUM = "/data/vendor/audio/globaleq.spectrum";

    public static final String ACTION_SET = "com.globaleq.control.SET";
    public static final String ACTION_TOGGLE = "com.globaleq.control.TOGGLE";
    public static final String ACTION_PRESET = "com.globaleq.control.PRESET";
    public static final String ACTION_NEXT = "com.globaleq.control.NEXT";
    public static final String ACTION_QUERY = "com.globaleq.control.QUERY";
    public static final String ACTION_WIDGET_TOGGLE = "com.globaleq.control.WIDGET_TOGGLE";
    public static final String ACTION_LOWLATENCY = "com.globaleq.control.LOWLATENCY";

    public static final String MODE_FILE = "/data/vendor/audio/globaleq.mode";
    private static final String MODE_SCRIPT = "/data/adb/modules/globaleq/mode.sh";

    /** 低延迟模式：把 GlobalEQ 从系统音效链摘除（原厂音效直通），切回快车道 */
    public static boolean isLowLatency() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "cat " + MODE_FILE});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[64];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            p.waitFor();
            return new String(bo.toByteArray(), "UTF-8").trim().equals("low");
        } catch (Exception e) {
            return false;
        }
    }

    /** 切换低延迟模式（会重启 audioserver，声音短暂中断约 1 秒） */
    public static boolean setLowLatency(boolean low) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-M", "-c", "sh " + MODE_SCRIPT + (low ? " low" : " normal")});
            InputStream in = p.getInputStream();
            byte[] b = new byte[256];
            while (in.read(b) > 0) { /* drain */ }
            in.close();
            InputStream err = p.getErrorStream();
            while (err.read(b) > 0) { /* drain */ }
            err.close();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean toggleLowLatency() {
        return setLowLatency(!isLowLatency());
    }

    public static boolean truthy(Object o) {
        if (o == null) return true;
        if (o instanceof Boolean) return (Boolean) o;
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return true;
        if (s.equals("0") || s.equalsIgnoreCase("false") || s.equalsIgnoreCase("off")) return false;
        return true;
    }

    public static String readConfig() {
        BackendManager bm = BackendManager.peek();
        if (bm != null && bm.isMountedNonRoot()) {
            return bm.readLocalConfig();
        }
        String rootCfg = readRootConfig();
        if (rootCfg == null && bm != null && !bm.isReady()) return bm.readLocalConfig();
        return rootCfg;
    }

    /** 只读 Root 自研引擎的配置文件（供挂载检测/切换时作种子） */
    public static String readRootConfig() {
        try {
            File f = new File(CONF);
            if (f.exists()) {
                byte[] buf = new byte[(int) Math.min(f.length(), 8192)];
                FileInputStream in = new FileInputStream(f);
                int n = in.read(buf);
                in.close();
                if (n > 0) return new String(buf, 0, n, "UTF-8");
            }
        } catch (Exception ignore) {
        }
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "cat " + CONF});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[1024];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            p.waitFor();
            String s = new String(bo.toByteArray(), "UTF-8");
            return s.trim().isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    public static Config readConfigObj() {
        return Config.parse(readConfig());
    }

    public static boolean writeConfig(String text) {
        BackendManager bm = BackendManager.peek();
        if (bm != null && bm.isMountedNonRoot()) {
            return bm.writeLocalConfig(text);
        }
        boolean ok = writeRootConfig(text);
        if (!ok && bm != null && !bm.isReady()) return bm.writeLocalConfig(text);
        return ok;
    }

    /** 只写 Root 自研引擎的配置文件 */
    public static boolean writeRootConfig(String text) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "cat > " + CONF});
            OutputStream os = p.getOutputStream();
            os.write(text.getBytes("UTF-8"));
            os.flush();
            os.close();
            return p.waitFor() == 0;
        } catch (Exception e) {
            if (p != null) p.destroy();
            return false;
        }
    }

    public static boolean applyConfig(Context c, Config cfg) {
        boolean ok = writeConfig(cfg.toText());
        if (ok) notifyWidgets(c);
        return ok;
    }

    /** 应用一组参数（部分字段可缺省） */
    public static boolean applySet(Context c, Bundle extras) {
        String cur = readConfig();
        Config cfg = Config.parse(cur);
        if (extras != null) {
            if (extras.containsKey("enabled")) cfg.enabled = truthy(extras.get("enabled"));
            if (extras.containsKey("limiter")) cfg.limiter = truthy(extras.get("limiter"));
            if (extras.containsKey("preamp")) cfg.preamp = Config.clamp(num(extras.get("preamp"), cfg.preamp), -12f, 6f);
            if (extras.containsKey("low_shelf")) cfg.lowShelf = Config.clamp(num(extras.get("low_shelf"), cfg.lowShelf), -18f, 18f);
            if (extras.containsKey("high_shelf")) cfg.highShelf = Config.clamp(num(extras.get("high_shelf"), cfg.highShelf), -18f, 18f);
            if (extras.containsKey("balance")) cfg.balance = Config.clamp(num(extras.get("balance"), cfg.balance), -1f, 1f);
            if (extras.containsKey("limit_db")) cfg.limitDb = Config.clamp(num(extras.get("limit_db"), cfg.limitDb), -24f, 0f);
            if (extras.containsKey("comp")) cfg.comp = truthy(extras.get("comp"));
            if (extras.containsKey("comp_thresh")) cfg.compThresh = Config.clamp(num(extras.get("comp_thresh"), cfg.compThresh), -40f, 0f);
            if (extras.containsKey("comp_ratio")) cfg.compRatio = Config.clamp(num(extras.get("comp_ratio"), cfg.compRatio), 1f, 20f);
            if (extras.containsKey("comp_attack")) cfg.compAttack = Config.clamp(num(extras.get("comp_attack"), cfg.compAttack), 1f, 100f);
            if (extras.containsKey("comp_release")) cfg.compRelease = Config.clamp(num(extras.get("comp_release"), cfg.compRelease), 20f, 1000f);
            if (extras.containsKey("width")) cfg.width = Config.clamp(num(extras.get("width"), cfg.width), 0f, 2f);
            if (extras.containsKey("crossfeed")) cfg.crossfeed = Config.clamp(num(extras.get("crossfeed"), cfg.crossfeed), 0f, 1f);
            if (extras.containsKey("highpass")) cfg.highpass = Config.clamp(num(extras.get("highpass"), cfg.highpass), 0f, 300f);
            if (extras.containsKey("agc")) cfg.agc = truthy(extras.get("agc"));
            if (extras.containsKey("agc_target")) cfg.agcTarget = Config.clamp(num(extras.get("agc_target"), cfg.agcTarget), -30f, -8f);
            if (extras.containsKey("vocal")) cfg.vocal = Config.clamp(num(extras.get("vocal"), cfg.vocal), 0f, 9f);
            if (extras.containsKey("virtual_bass")) cfg.virtualBass = Config.clamp(num(extras.get("virtual_bass"), cfg.virtualBass), 0f, 10f);
            if (extras.containsKey("deq")) cfg.deq = truthy(extras.get("deq"));
            if (extras.containsKey("deq_thresh")) cfg.deqThresh = Config.clamp(num(extras.get("deq_thresh"), cfg.deqThresh), -40f, 0f);
            if (extras.containsKey("deq_max")) cfg.deqMax = Config.clamp(num(extras.get("deq_max"), cfg.deqMax), 0f, 18f);
            if (extras.containsKey("reverb")) cfg.reverb = Config.clamp(num(extras.get("reverb"), cfg.reverb), 0f, 1f);
            if (extras.containsKey("room")) cfg.room = Config.clamp(num(extras.get("room"), cfg.room), 0f, 1f);
            for (int i = 0; i < Config.BANDS; i++) {
                if (extras.containsKey("band" + i)) {
                    cfg.bands[i] = Config.clamp(num(extras.get("band" + i), cfg.bands[i]), -24f, 24f);
                }
            }
        }
        boolean ok = writeConfig(cfg.toText());
        if (ok) notifyWidgets(c);
        return ok;
    }

    public static boolean toggle(Context c) {
        Config cfg = Config.parse(readConfig());
        cfg.enabled = !cfg.enabled;
        boolean ok = writeConfig(cfg.toText());
        if (ok) notifyWidgets(c);
        return ok;
    }

    /** 按名称（中文/英文内置预设名，或自定义槽位名）应用预设 */
    public static boolean applyPreset(Context c, String name) {
        if (name == null) return false;
        int idx = Config.presetIndexByKey(name);
        Config cfg = idx >= 0 ? Config.fromPreset(idx) : null;
        if (cfg == null) {
            PresetStore.Slot s = PresetStore.find(c, name);
            if (s != null) cfg = s.cfg.copy();
        }
        if (cfg == null) return false;
        boolean ok = writeConfig(cfg.toText());
        if (ok) notifyWidgets(c);
        return ok;
    }

    /** 按索引应用内置预设（0..16） */
    public static boolean applyPresetIndex(Context c, int idx) {
        if (idx < 0 || idx >= Config.CUSTOM_IDX) return false;
        Config cfg = Config.fromPreset(idx);
        if (cfg == null) return false;
        boolean ok = writeConfig(cfg.toText());
        if (ok) notifyWidgets(c);
        return ok;
    }

    /** 循环切到下一个内置预设，返回预设索引（失败 -1） */
    public static int nextPreset(Context c) {
        Config cur = readConfigObj();
        int match = cur.matchPreset();
        int next = (match >= 0 && match < Config.CUSTOM_IDX - 1) ? match + 1 : 0;
        // 若当前不是内置预设（自定义），从 0 平直开始
        if (match == Config.CUSTOM_IDX) next = 0;
        Config p = Config.fromPreset(next);
        if (p == null) return -1;
        p.enabled = cur.enabled;
        p.limiter = cur.limiter;
        p.limitDb = cur.limitDb;
        p.balance = cur.balance;
        boolean ok = writeConfig(p.toText());
        if (ok) notifyWidgets(c);
        return ok ? next : -1;
    }

    private static float num(Object o, float def) {
        try {
            if (o instanceof Number) return ((Number) o).floatValue();
            return Float.parseFloat(String.valueOf(o).trim());
        } catch (Exception e) {
            return def;
        }
    }

    public static void notifyWidgets(Context c) {
        try {
            EqWidget.updateAll(c);
        } catch (Throwable ignore) {
        }
        try {
            EqTileService.requestRefresh(c);
        } catch (Throwable ignore) {
        }
    }
}