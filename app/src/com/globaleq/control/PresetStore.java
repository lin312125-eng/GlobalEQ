package com.globaleq.control;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.util.ArrayList;
import java.util.List;

/** 自定义预设槽位存储（App 私有 SharedPreferences，无需 root）。v3：存完整 Config 文本 */
public class PresetStore {
    private static final String PREF = "globaleq_presets";
    private static final String KEY = "slots";

    public static class Slot {
        public String name;
        public Config cfg;
    }

    public static List<Slot> list(Context c) {
        List<Slot> out = new ArrayList<>();
        String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            if (line.trim().isEmpty()) continue;
            int bar = line.indexOf('|');
            if (bar > 0) {
                try {
                    Slot s = new Slot();
                    s.name = line.substring(0, bar);
                    byte[] data = Base64.decode(line.substring(bar + 1),
                            Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                    s.cfg = Config.parse(new String(data, "UTF-8"));
                    out.add(s);
                } catch (Exception ignore) {
                }
                continue;
            }
            // 旧版 v2 CSV：name,en,lim,limit,pre,low,high,bal,band0..9
            String[] p = line.split(",", -1);
            if (p.length < 18) continue;
            try {
                Slot s = new Slot();
                s.name = p[0];
                Config g = new Config();
                g.enabled = p[1].equals("1");
                g.limiter = p[2].equals("1");
                g.limitDb = Float.parseFloat(p[3]);
                g.preamp = Float.parseFloat(p[4]);
                g.lowShelf = Float.parseFloat(p[5]);
                g.highShelf = Float.parseFloat(p[6]);
                g.balance = Float.parseFloat(p[7]);
                for (int i = 0; i < 10; i++) g.bands[i] = Float.parseFloat(p[8 + i]);
                s.cfg = g;
                out.add(s);
            } catch (Exception ignore) {
            }
        }
        return out;
    }

    private static void write(Context c, List<Slot> slots) {
        StringBuilder sb = new StringBuilder();
        try {
            for (Slot s : slots) {
                sb.append(s.name.replace("|", " ").replace(",", " ").replace("\n", " ")).append('|');
                sb.append(Base64.encodeToString(s.cfg.toText().getBytes("UTF-8"),
                        Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
                sb.append('\n');
            }
        } catch (Exception ex) {
            return;
        }
        SharedPreferences.Editor e = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
        e.putString(KEY, sb.toString());
        e.apply();
    }

    public static void put(Context c, String name, Config cfg) {
        List<Slot> slots = list(c);
        boolean replaced = false;
        for (Slot s : slots) {
            if (s.name.equals(name)) {
                s.cfg = cfg.copy();
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            Slot s = new Slot();
            s.name = name;
            s.cfg = cfg.copy();
            slots.add(s);
        }
        write(c, slots);
    }

    public static void remove(Context c, String name) {
        List<Slot> slots = list(c);
        List<Slot> keep = new ArrayList<>();
        for (Slot s : slots) if (!s.name.equals(name)) keep.add(s);
        write(c, keep);
    }

    public static Slot find(Context c, String name) {
        if (name == null) return null;
        for (Slot s : list(c)) if (s.name.equals(name)) return s;
        return null;
    }

    /** 原始槽位数据（用于整体备份） */
    public static String raw(Context c) {
        String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "");
        return raw == null ? "" : raw;
    }

    /** 用备份内容整体替换槽位；返回恢复的槽位数 */
    public static int restoreRaw(Context c, String raw) {
        if (raw == null) raw = "";
        SharedPreferences.Editor e = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
        e.putString(KEY, raw);
        e.apply();
        return list(c).size();
    }

    /** 导出全部：当前配置 + 所有槽位，纯文本备份 */
    public static String exportAll(Context c, Config cur) {
        String rawSlots;
        try {
            rawSlots = new String(Base64.encodeToString(raw(c).getBytes("UTF-8"),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING).getBytes("UTF-8"), "UTF-8");
        } catch (Exception e) {
            rawSlots = "";
        }
        return "GLOBALBACKUP4\n[CONFIG]\n" + cur.toText() + "[SLOTS]\n" + rawSlots + "\n[END]\n";
    }

    /** 从整体备份恢复：返回 {Config 或 null, 槽位数} */
    public static Object[] importAll(Context c, String text) {
        if (text == null || !text.contains("[CONFIG]")) return null;
        String cfgPart = "";
        String slotsPart = "";
        int ci = text.indexOf("[CONFIG]");
        int si = text.indexOf("[SLOTS]");
        int ei = text.indexOf("[END]");
        if (ci >= 0 && si > ci) cfgPart = text.substring(ci + 8, si).trim();
        if (si >= 0) slotsPart = text.substring(si + 7, ei > si ? ei : text.length()).trim();
        Config cfg = null;
        if (cfgPart.contains("=")) cfg = Config.parse(cfgPart);
        int n = 0;
        if (!slotsPart.isEmpty()) {
            try {
                byte[] dec = Base64.decode(slotsPart, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                n = restoreRaw(c, new String(dec, "UTF-8"));
            } catch (Exception ignore) {
            }
        }
        return new Object[]{cfg, n};
    }
}