package com.globaleq.control;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;

/** 柔光玻璃视觉工具：极光背景、磨砂玻璃卡片、胶囊、渐变按钮（支持深/浅主题与壁纸取色） */
public class Glass {
    public static boolean light = false;
    public static boolean oled = false;
    public static int themeMode = 0;
    public static float mul = 1f; // 玻璃通透度系数
    public static int accent = 0xFF2F66F0;
    public static int accent2 = 0xFF4F7BF7;
    public static int accent3 = 0xFF6E8FFF;
    public static int bgA = 0xFFDCE6FF, bgB = 0xFFE7ECF6, bgC = 0xFFD6E4FF;
    public static int textColor = 0xFFF2F4F8;
    public static int subColor = 0xFFA0A9B8;
    public static int dimColor = 0xFF7C8698;
    public static int onAccent = 0xFFFFFFFF;
    public static int chipText = 0xFFC7CEDB;
    public static int chipTextSel = 0xFFB9CBFF;
    public static int fieldBg = 0x14FFFFFF;

    public static void configure(Context c) {
        themeMode = Prefs.theme(c);
        light = themeMode == 1;
        oled = themeMode == 2;
        mul = Config.clamp(Prefs.glass(c), 0.3f, 1.6f);
        /* 单一、克制的强调色；不再做彩虹渐变，界面更干净 */
        accent = 0xFF2F66F0;
        accent2 = 0xFF4F7BF7;
        accent3 = 0xFF6E8FFF;
        bgA = 0xFFDCE6FF; bgB = 0xFFE7ECF6; bgC = 0xFFD6E4FF;
        boolean dynamic = themeMode == 3;
        if (dynamic) {
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            if (hour >= 5 && hour < 11) {          /* 清晨：暖橙 */
                accent = 0xFFD97A3F; accent2 = 0xFFE28F56; accent3 = 0xFFE9A36E;
                bgA = 0xFFFFE6D6; bgB = 0xFFF6EDE4; bgC = 0xFFFFDCC8;
            } else if (hour >= 11 && hour < 17) {  /* 白天：蓝 */
                accent = 0xFF2F66F0; accent2 = 0xFF4F7BF7; accent3 = 0xFF6E8FFF;
            } else if (hour >= 17 && hour < 21) {  /* 傍晚：靛紫 */
                accent = 0xFF5B55E0; accent2 = 0xFF746BF2; accent3 = 0xFF8E88FF;
                bgA = 0xFFE3E2FF; bgB = 0xFFE8EAF6; bgC = 0xFFD9DCFF;
            } else {                               /* 夜晚：靛蓝 */
                accent = 0xFF3F5CD6; accent2 = 0xFF5874E8; accent3 = 0xFF7088F5;
                bgA = 0xFFD8E2FF; bgB = 0xFFE2E8F8; bgC = 0xFFD0DCFF;
            }
        }
        /* 跟随壁纸取色：只让背景极光带上一点壁纸色温，主色保持一致，避免脏渐变 */
        if (Prefs.wallpaperAccent(c)) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(c);
                android.app.WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (wc != null) {
                    Object pc = wc.getClass().getMethod("getPrimaryColor").invoke(wc);
                    int p;
                    if (pc instanceof Integer) {
                        p = (Integer) pc;
                    } else {
                        p = (Integer) pc.getClass().getMethod("toArgb").invoke(pc);
                    }
                    float[] hsv = new float[3];
                    Color.colorToHSV(p, hsv);
                    float h = hsv[0];
                    bgA = Color.HSVToColor(new float[]{h, 0.11f, 0.975f});
                    bgB = Color.HSVToColor(new float[]{(h + 36f) % 360f, 0.06f, 0.98f});
                    bgC = Color.HSVToColor(new float[]{(h + 72f) % 360f, 0.09f, 0.97f});
                }
            } catch (Throwable ignore) {
            }
        }
        if (light) {
            textColor = 0xFF141821;
            subColor = 0xFF5F6B7E;
            dimColor = 0xFF8A93A3;
            onAccent = 0xFFFFFFFF;
            chipText = 0xFF3A4456;
            chipTextSel = blend(accent, 0xFF000000, 0.24f);
            fieldBg = 0xFFF2F4F8;
        } else {
            textColor = 0xFFF2F4F8;
            subColor = 0xFFA0A9B8;
            dimColor = 0xFF7C8698;
            onAccent = 0xFFFFFFFF;
            chipText = 0xFFC7CEDB;
            chipTextSel = blend(accent, 0xFFFFFFFF, 0.55f);
            fieldBg = 0x14FFFFFF;
        }
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static int withAlpha(int color, float a) {
        int al = Math.round(255 * Config.clamp(a, 0f, 1f));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** 简洁卡片：纯白/深灰底 + 1px 细描边，去掉彩色渐变和多余高光 */
    public static LayerDrawable card(Context c) {
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(dp(c, 20));
        if (light) {
            fill.setColor(0xFFFDFDFE);
            fill.setStroke(Math.max(1, dp(c, 1)), 0xFFE7EAF0);
            if (mul >= 1.35f) { fill.setColor(0xFFFFFFFF); fill.setStroke(Math.max(1, dp(c, 1)), 0xFFDDE2EB); }
        } else if (oled) {
            fill.setColor(0xFF0F1014);
            fill.setStroke(Math.max(1, dp(c, 1)), 0xFF1E2027);
        } else {
            fill.setColor(0xFF181C25);
            fill.setStroke(Math.max(1, dp(c, 1)), 0xFF242A36);
        }
        GradientDrawable sheen = new GradientDrawable();
        sheen.setCornerRadius(dp(c, 20));
        sheen.setColor(0x00000000);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{fill, sheen});
        return ld;
    }

    /** 胶囊（状态 / chip）：未选中是白底细描边，选中是淡蓝底 + 蓝字 */
    public static GradientDrawable pill(Context c, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 21));
        if (selected) {
            g.setColor(light ? 0xFFE9F0FF : 0xFF1E2B52);
            g.setStroke(Math.max(1, dp(c, 1)), light ? 0x55365FF0 : 0x88688CFF);
        } else {
            g.setColor(light ? 0xFFFFFFFF : 0xFF1B202B);
            g.setStroke(Math.max(1, dp(c, 1)), light ? 0xFFE4E8EF : 0xFF2A3140);
        }
        return g;
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bg - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** 主按钮：干净的实色蓝，不再彩虹渐变 */
    public static GradientDrawable accent(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{accent, accent2});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** 次按钮：浅底 + 细描边 */
    public static GradientDrawable ghost(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(light ? 0xFFFFFFFF : 0xFF1B202B);
        g.setStroke(Math.max(1, dp(c, 1)), light ? 0xFFE1E6EE : 0xFF2B3342);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static Drawable aurora(Context c) {
        return new AuroraDrawable(light, accent, accent2, accent3);
    }

    /** 极光背景：底色 + 多团柔光色彩 */
    static class AuroraDrawable extends Drawable {
        private final Paint base = new Paint();
        private final Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint veil = new Paint();
        private final boolean light;
        private final boolean oledBg;
        private final int a, a2, a3;

        AuroraDrawable(boolean light, int a, int a2, int a3) {
            this.light = light;
            this.oledBg = oled;
            this.a = a;
            this.a2 = a2;
            this.a3 = a3;
            base.setColor(light ? 0xFFEEF2FB : (oledBg ? 0xFF000000 : 0xFF060912));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            canvas.drawRect(b, base);

            if (light) {
                drawBlob(canvas, w * 0.12f, h * 0.04f, w * 0.95f, withAlpha(a, 0.30f));
                drawBlob(canvas, w * 0.95f, h * 0.22f, w * 0.90f, withAlpha(a2, 0.26f));
                drawBlob(canvas, w * 0.10f, h * 0.58f, w * 0.85f, withAlpha(a3, 0.18f));
                drawBlob(canvas, w * 0.88f, h * 0.86f, w * 0.95f, withAlpha(a2, 0.26f));
                drawBlob(canvas, w * 0.42f, h * 0.36f, w * 0.55f, withAlpha(a, 0.14f));
                veil.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{0x22FFFFFF, 0x00000000, 0x00000000, 0x33000000}, null, Shader.TileMode.CLAMP));
            } else {
                float k = oledBg ? 0.35f : 1f;
                drawBlob(canvas, w * 0.12f, h * 0.04f, w * 0.95f, withAlpha(a, 0.34f * k));
                drawBlob(canvas, w * 0.95f, h * 0.22f, w * 0.90f, withAlpha(a2, 0.32f * k));
                drawBlob(canvas, w * 0.10f, h * 0.58f, w * 0.85f, withAlpha(a3, 0.26f * k));
                drawBlob(canvas, w * 0.88f, h * 0.86f, w * 0.95f, withAlpha(a2, 0.30f * k));
                drawBlob(canvas, w * 0.42f, h * 0.36f, w * 0.55f, withAlpha(a, 0.18f * k));
                veil.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{0x66000000, 0x00000000, 0x00000000, 0x88000000}, null, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(b, veil);
        }

        private void drawBlob(Canvas canvas, float cx, float cy, float radius, int color) {
            int inner = (color & 0x00FFFFFF) | (((color >>> 24) & 255) << 24);
            int outer = color & 0x00FFFFFF;
            blob.setShader(new RadialGradient(cx, cy, Math.max(1f, radius),
                    new int[]{inner, outer}, null, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, blob);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}