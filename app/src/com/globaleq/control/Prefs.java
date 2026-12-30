package com.globaleq.control;

import android.content.Context;
import android.content.SharedPreferences;

/** App 外观 / 触感 / 语言 / 服务开关等偏好 */
public class Prefs {
    private static final String P = "globaleq_prefs";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(P, Context.MODE_PRIVATE);
    }

    public static String lang(Context c) {
        return sp(c).getString("lang", "zh");
    }

    public static void setLang(Context c, String v) {
        sp(c).edit().putString("lang", v).apply();
    }

    public static boolean isEn(Context c) {
        return "en".equals(lang(c));
    }

    public static String t(Context c, String zh, String en) {
        return isEn(c) ? en : zh;
    }

    /** 0 = 深色柔光玻璃, 1 = 浅色柔光玻璃 */
    public static int theme(Context c) {
        return sp(c).getInt("theme", 0);
    }

    public static void setTheme(Context c, int v) {
        sp(c).edit().putInt("theme", v).apply();
    }

    /** 玻璃材质强度 0.4 .. 1.4（1 = 默认） */
    public static float glass(Context c) {
        return sp(c).getFloat("glass", 1f);
    }

    public static void setGlass(Context c, float v) {
        sp(c).edit().putFloat("glass", v).apply();
    }

    /** 触感强度 0 轻 / 1 标准 / 2 强 */
    public static int haptic(Context c) {
        return sp(c).getInt("haptic", 1);
    }

    public static void setHaptic(Context c, int v) {
        sp(c).edit().putInt("haptic", v).apply();
    }

    /** 跟随壁纸取色 */
    public static boolean wallpaperAccent(Context c) {
        return sp(c).getBoolean("wp_accent", false);
    }

    public static void setWallpaperAccent(Context c, boolean v) {
        sp(c).edit().putBoolean("wp_accent", v).apply();
    }

    /** 悬浮球 */
    public static boolean bubble(Context c) {
        return sp(c).getBoolean("bubble", false);
    }

    public static void setBubble(Context c, boolean v) {
        sp(c).edit().putBoolean("bubble", v).apply();
    }

    /** 通知栏常驻控制 */
    public static boolean notif(Context c) {
        return sp(c).getBoolean("notif", false);
    }

    public static void setNotif(Context c, boolean v) {
        sp(c).edit().putBoolean("notif", v).apply();
    }

    /** 触感纹理风格 0 清脆 / 1 沉稳 / 2 绵密 */
    public static int hapticStyle(Context c) {
        return sp(c).getInt("haptic_style", 1);
    }

    public static void setHapticStyle(Context c, int v) {
        sp(c).edit().putInt("haptic_style", v).apply();
    }

    /** 悬浮球手势动作：0 开关 / 1 下一预设 / 2 低延迟 */
    public static int bubbleTap(Context c) {
        return sp(c).getInt("bubble_tap", 0);
    }

    public static int bubbleDouble(Context c) {
        return sp(c).getInt("bubble_double", 1);
    }

    public static int bubbleLong(Context c) {
        return sp(c).getInt("bubble_long", 2);
    }

    public static void setBubbleGesture(Context c, int which, int action) {
        String k = which == 0 ? "bubble_tap" : (which == 1 ? "bubble_double" : "bubble_long");
        sp(c).edit().putInt(k, action).apply();
    }

    /** 每应用排除名单（逗号分隔包名） */
    public static String excludedApps(Context c) {
        return sp(c).getString("excl_apps", "");
    }

    public static void setExcludedApps(Context c, String v) {
        sp(c).edit().putString("excl_apps", v == null ? "" : v).apply();
    }

    /** 听力保护 */
    public static boolean hearingOn(Context c) {
        return sp(c).getBoolean("hearing_on", false);
    }

    public static void setHearingOn(Context c, boolean v) {
        sp(c).edit().putBoolean("hearing_on", v).apply();
    }

    public static int hearingCap(Context c) {
        return sp(c).getInt("hearing_cap", 0);
    }

    public static void setHearingCap(Context c, int v) {
        sp(c).edit().putInt("hearing_cap", v).apply();
    }

    /** 极光流动动画开关 */
    public static boolean auroraMotion(Context c) {
        return sp(c).getBoolean("aurora_motion", true);
    }

    public static void setAuroraMotion(Context c, boolean v) {
        sp(c).edit().putBoolean("aurora_motion", v).apply();
    }

    /** 最近一次成功应用的配置文本（用于下次打开界面快速回填） */
    public static String getLastApplied(Context c) {
        return sp(c).getString("last_applied", null);
    }

    public static void setLastApplied(Context c, String text) {
        if (text == null) return;
        sp(c).edit().putString("last_applied", text).apply();
    }
}