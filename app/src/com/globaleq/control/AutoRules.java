package com.globaleq.control;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 场景自动化规则存储 */
public class AutoRules {
    public static final String K_APP = "app";
    public static final String K_DEVICE = "device";
    public static final String K_CHARGE = "charge";
    public static final String K_WIFI = "wifi";

    public static class Rule {
        public String kind;
        public String match;
        public String target;

        public Rule() {
        }

        public Rule(String kind, String match, String target) {
            this.kind = kind;
            this.match = match;
            this.target = target;
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("globaleq_auto", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return sp(c).getBoolean("auto_on", false);
    }

    public static void setEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean("auto_on", v).apply();
    }

    public static List<Rule> rules(Context c) {
        List<Rule> out = new ArrayList<>();
        String raw = sp(c).getString("rules", "");
        if (raw == null) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 3) continue;
            out.add(new Rule(p[0], p[1], p[2]));
        }
        return out;
    }

    public static void saveRules(Context c, List<Rule> rules) {
        StringBuilder sb = new StringBuilder();
        for (Rule r : rules) {
            sb.append(r.kind).append('|').append(r.match.replace("|", " ")).append('|')
                    .append(r.target.replace("|", " ")).append('\n');
        }
        sp(c).edit().putString("rules", sb.toString()).apply();
    }

    public static void addRule(Context c, Rule r) {
        List<Rule> list = rules(c);
        for (Rule o : list) {
            if (o.kind.equals(r.kind) && o.match.equals(r.match)) {
                o.target = r.target;
                saveRules(c, list);
                return;
            }
        }
        list.add(r);
        saveRules(c, list);
    }

    public static void removeRule(Context c, int idx) {
        List<Rule> list = rules(c);
        if (idx >= 0 && idx < list.size()) {
            list.remove(idx);
            saveRules(c, list);
        }
    }

    public static Rule findRule(Context c, String kind, String match) {
        for (Rule r : rules(c)) {
            if (r.kind.equals(kind) && r.match.equals(match)) return r;
        }
        return null;
    }

    // ---- 夜间时段 ----
    public static boolean nightOn(Context c) {
        return sp(c).getBoolean("night_on", false);
    }

    public static void setNightOn(Context c, boolean v) {
        sp(c).edit().putBoolean("night_on", v).apply();
    }

    public static int nightStart(Context c) {
        return sp(c).getInt("night_start", 23);
    }

    public static int nightEnd(Context c) {
        return sp(c).getInt("night_end", 7);
    }

    public static String nightTarget(Context c) {
        return sp(c).getString("night_target", "夜间");
    }

    public static void setNight(Context c, boolean on, int start, int end, String target) {
        sp(c).edit().putBoolean("night_on", on).putInt("night_start", start).putInt("night_end", end)
                .putString("night_target", target).apply();
    }

    // ---- 游戏自动低延迟 ----
    public static boolean gameLowLat(Context c) {
        return sp(c).getBoolean("game_ll", false);
    }

    public static void setGameLowLat(Context c, boolean v) {
        sp(c).edit().putBoolean("game_ll", v).apply();
    }

    public static List<String> games(Context c) {
        List<String> out = new ArrayList<>();
        String raw = sp(c).getString("games", "");
        if (raw == null) return out;
        for (String s : raw.split("\n")) {
            if (!s.trim().isEmpty()) out.add(s.trim());
        }
        return out;
    }

    public static void addGame(Context c, String pkg) {
        List<String> g = games(c);
        if (!g.contains(pkg)) g.add(pkg);
        sp(c).edit().putString("games", join(g)).apply();
    }

    public static void removeGame(Context c, int idx) {
        List<String> g = games(c);
        if (idx >= 0 && idx < g.size()) g.remove(idx);
        sp(c).edit().putString("games", join(g)).apply();
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) sb.append(s).append('\n');
        return sb.toString();
    }

    // ---- 音量联动保护 ----
    public static boolean volGuard(Context c) {
        return sp(c).getBoolean("vg_on", false);
    }

    public static void setVolGuard(Context c, boolean v) {
        sp(c).edit().putBoolean("vg_on", v).apply();
    }

    public static int volPct(Context c) {
        return sp(c).getInt("vg_pct", 80);
    }

    public static float volDb(Context c) {
        return sp(c).getFloat("vg_db", 3f);
    }

    public static void setVolParams(Context c, int pct, float db) {
        sp(c).edit().putInt("vg_pct", pct).putFloat("vg_db", db).apply();
    }
}