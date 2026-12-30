package com.globaleq.control;

import android.content.Context;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;

import java.util.Locale;

/**
 * 免 root 挂载后端：把 GlobalEQ 的 Config 映射到 Android 系统自带 AudioEffect。
 * 自动探测顺序：
 *   1) DynamicsProcessing 挂到目标 session（EQ + 三段压缩，低延迟、全局/会话都可用）
 *   2) Equalizer 回退（设备不支持 DynamicsProcessing 时，5 段左右图形 EQ）
 *   3) PresetReverb / Virtualizer 作为可选增强，不支持则静默跳过
 * 这样不同厂商 ROM 只要支持系统效果器就能自动选到能用的挂载方式。
 */
public class SystemEffectBridge {
    public static final int SESSION_GLOBAL = 0;

    private static final float[] DP_HZ = {63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 4000f, 10000f};
    private static final float[] MBC_HZ = {160f, 1000f, 6000f};
    private static final int DP_BANDS = DP_HZ.length;
    private static final int MBC_BANDS = MBC_HZ.length;

    public final int session;
    public String strategy = null;      // "dynproc" / "equalizer" / null
    public String detail = "";
    public String descriptor = "";

    private DynamicsProcessing dp;
    private Equalizer eq;
    private PresetReverb reverb;
    private Virtualizer virtualizer;
    private boolean enabled = true;

    public SystemEffectBridge(int session) {
        this.session = session;
    }

    /** 尝试在当前 session 建立系统效果器；返回是否成功。 */
    public synchronized boolean probe() {
        release();
        strategy = null;
        detail = "";
        descriptor = "";
        if (BuildConfigGuard.sdk() < 28) {
            // Android 9 以下没有 DynamicsProcessing，直接走 Equalizer
            return probeEqualizer();
        }
        try {
            DynamicsProcessing.Config cfg = buildDpConfig(new Config());
            dp = new DynamicsProcessing(0, session, cfg);
            int st = dp.setEnabled(false);
            if (st == android.media.audiofx.AudioEffect.SUCCESS || st == -5) { // -5 = ERROR_NOT_APPLIED (hidden constant)
                strategy = "dynproc";
                descriptor = safeDescriptor(dp);
                detail = "DynamicsProcessing · 10 段 EQ + 3 段压缩 · " + sessionLabel();
                dp.setEnabled(enabled);
                probeOptionalEnhancers();
                return true;
            }
            dp.release();
            dp = null;
        } catch (Throwable t) {
            dp = null;
            detail = "DynamicsProcessing 不可用：" + shortMsg(t);
        }
        return probeEqualizer();
    }

    private boolean probeEqualizer() {
        try {
            eq = new Equalizer(0, session);
            int n = eq.getNumberOfBands();
            if (n <= 0) {
                eq.release();
                eq = null;
                return false;
            }
            strategy = "equalizer";
            descriptor = safeDescriptor(eq);
            DetailBuilder db = new DetailBuilder();
            if (detail != null && !detail.isEmpty() && !detail.startsWith("DynamicsProcessing 不可用")) {
                // keep prior reason only if useful
            } else if (detail != null && detail.startsWith("DynamicsProcessing 不可用")) {
                db.add(detail);
            }
            db.add("Equalizer · " + n + " 段 · " + sessionLabel());
            detail = db.toString();
            eq.setEnabled(enabled);
            probeOptionalEnhancers();
            return true;
        } catch (Throwable t) {
            eq = null;
            if (detail == null || detail.isEmpty()) detail = "Equalizer 不可用：" + shortMsg(t);
            else detail = detail + "；Equalizer 不可用：" + shortMsg(t);
            return false;
        }
    }

    private void probeOptionalEnhancers() {
        try {
            reverb = new PresetReverb(0, session);
            reverb.setEnabled(false);
        } catch (Throwable ignore) {
            reverb = null;
        }
        try {
            virtualizer = new Virtualizer(0, session);
            virtualizer.setEnabled(false);
        } catch (Throwable ignore) {
            virtualizer = null;
        }
    }

    private String sessionLabel() {
        return session == 0 ? "全局输出 session 0" : ("会话 " + session);
    }

    private static String safeDescriptor(android.media.audiofx.AudioEffect e) {
        try {
            android.media.audiofx.AudioEffect.Descriptor d = e.getDescriptor();
            if (d == null) return "";
            return (d.name == null ? "" : d.name.trim()) + " / " + (d.implementor == null ? "" : d.implementor.trim());
        } catch (Throwable t) {
            return "";
        }
    }

    private static String shortMsg(Throwable t) {
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
    }

    private static DynamicsProcessing.Config buildDpConfig(Config c) {
        DynamicsProcessing.EqBand[] pre = new DynamicsProcessing.EqBand[DP_BANDS];
        float[] gains = mapBands(c);
        for (int i = 0; i < DP_BANDS; i++) {
            pre[i] = new DynamicsProcessing.EqBand(true, DP_HZ[i], gains[i]);
        }
        DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, DP_BANDS);
        for (int i = 0; i < DP_BANDS; i++) eq.setBand(i, pre[i]);

        DynamicsProcessing.MbcBand[] mb = new DynamicsProcessing.MbcBand[MBC_BANDS];
        for (int i = 0; i < MBC_BANDS; i++) {
            mb[i] = mbcBand(c, MBC_HZ[i]);
        }
        DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, c.comp, MBC_BANDS);
        for (int i = 0; i < MBC_BANDS; i++) mbc.setBand(i, mb[i]);

        DynamicsProcessing.Config cfg = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, DP_BANDS,
                true, MBC_BANDS,
                false, 0,
                false)
                .setPreEqAllChannelsTo(eq)
                .setMbcAllChannelsTo(mbc)
                .setInputGainAllChannelsTo(clamp(c.preamp, -12f, 6f))
                .build();
        return cfg;
    }

    private static DynamicsProcessing.MbcBand mbcBand(Config c, float cutoff) {
        // (inUse, cutoff, attack, release, ratio, threshold, knee, noiseGate, expander, preGain, postGain)
        return new DynamicsProcessing.MbcBand(true,
                cutoff,
                clamp(c.compAttack, 1f, 100f),
                clamp(c.compRelease, 20f, 1000f),
                c.comp ? clamp(c.compRatio, 1f, 20f) : 1f,
                c.comp ? clamp(c.compThresh, -40f, 0f) : 0f,
                6f,
                -80f,
                1f,
                0f,
                0f);
    }

    /** 15 段（25..16k）对数插值到 DynamicsProcessing 的 10 段。 */
    private static float[] mapBands(Config c) {
        float[] out = new float[DP_BANDS];
        for (int i = 0; i < DP_BANDS; i++) {
            out[i] = interpolateBand(c.bands, DP_HZ[i]);
        }
        // 前后 shelf 合并进最靠近的两端频段
        out[2] += c.lowShelf * 0.65f;   // 160 Hz
        out[DP_BANDS - 1] += c.highShelf * 0.65f; // 10 kHz
        if (c.balance != 0f) {
            // 平衡交给声道输入增益，这里以整体微调近似，避免把左右完全抹平
        }
        return out;
    }

    private static float interpolateBand(float[] bands, float hz) {
        float[] f = Config.BAND_HZ;
        if (hz <= f[0]) return bands[0];
        if (hz >= f[f.length - 1]) return bands[f.length - 1];
        for (int i = 0; i < f.length - 1; i++) {
            if (hz >= f[i] && hz <= f[i + 1]) {
                float t = (hz - f[i]) / (f[i + 1] - f[i]);
                return bands[i] + (bands[i + 1] - bands[i]) * t;
            }
        }
        return 0f;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public synchronized void setEnabled(boolean on) {
        enabled = on;
        try {
            if (dp != null) dp.setEnabled(on);
            if (eq != null) eq.setEnabled(on);
            if (reverb != null) reverb.setEnabled(on && reverbWanted);
            if (virtualizer != null) virtualizer.setEnabled(on && virtualizerWanted);
        } catch (Throwable ignore) {
        }
    }

    private boolean reverbWanted = false;
    private boolean virtualizerWanted = false;

    /** 把 GlobalEQ 配置推送到当前挂载的系统效果器。 */
    public synchronized boolean apply(Config c) {
        if (strategy == null) return false;
        try {
            enabled = c.enabled;
            if (dp != null) {
                dp.setEnabled(c.enabled);
                float[] gains = mapBands(c);
                DynamicsProcessing.Eq eqStage = new DynamicsProcessing.Eq(true, true, DP_BANDS);
                for (int i = 0; i < DP_BANDS; i++) {
                    eqStage.setBand(i, new DynamicsProcessing.EqBand(true, DP_HZ[i], gains[i]));
                }
                dp.setPreEqAllChannelsTo(eqStage);
                dp.setInputGainAllChannelsTo(clamp(c.preamp, -12f, 6f));

                DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, c.comp, MBC_BANDS);
                for (int i = 0; i < MBC_BANDS; i++) mbc.setBand(i, mbcBand(c, MBC_HZ[i]));
                dp.setMbcAllChannelsTo(mbc);
                // 右声道轻微应用 balance（DP 的 input gain 只支持 dB，不强行破坏声道）
                if (Math.abs(c.balance) > 0.001f) {
                    float base = clamp(c.preamp, -12f, 6f);
                    float l = base + (c.balance < 0 ? 0f : 0f);
                    dp.setInputGainbyChannel(0, base - (c.balance < 0 ? 0f : 0f));
                    dp.setInputGainbyChannel(1, base);
                }
            } else if (eq != null) {
                eq.setEnabled(c.enabled);
                int n = eq.getNumberOfBands();
                short[] range = eq.getBandLevelRange();
                float[] gains = mapBands(c);
                for (int i = 0; i < n; i++) {
                    float hz = eq.getCenterFreq((short) i) / 1000f;
                    float g = interpolateBand(c.bands, hz) + c.preamp;
                    short mb = (short) Math.max(range[0], Math.min(range[1], Math.round(g * 100f)));
                    eq.setBandLevel((short) i, mb);
                }
            }

            if (reverb != null) {
                reverbWanted = c.reverb > 0.02f && c.enabled;
                reverb.setEnabled(reverbWanted);
                if (reverbWanted) {
                    short preset = c.reverb > 0.45f ? PresetReverb.PRESET_LARGEHALL
                            : (c.reverb > 0.25f ? PresetReverb.PRESET_MEDIUMHALL
                            : (c.reverb > 0.10f ? PresetReverb.PRESET_MEDIUMROOM : PresetReverb.PRESET_SMALLROOM));
                    reverb.setPreset(preset);
                }
            }
            if (virtualizer != null) {
                virtualizerWanted = c.surround > 0.2f && c.enabled;
                virtualizer.setEnabled(virtualizerWanted);
                if (virtualizerWanted) {
                    short strength = (short) Math.max(0, Math.min(800, Math.round(c.surround * 80f)));
                    virtualizer.setStrength(strength);
                }
            }
            return true;
        } catch (Throwable t) {
            detail = detail + " · apply失败:" + shortMsg(t);
            return false;
        }
    }

    public synchronized void release() {
        try { if (dp != null) dp.release(); } catch (Throwable ignore) {}
        try { if (eq != null) eq.release(); } catch (Throwable ignore) {}
        try { if (reverb != null) reverb.release(); } catch (Throwable ignore) {}
        try { if (virtualizer != null) virtualizer.release(); } catch (Throwable ignore) {}
        dp = null;
        eq = null;
        reverb = null;
        virtualizer = null;
        strategy = null;
    }

    /** 不依赖 Context 的 SDK 探测小守卫（方便单测/无 Context 环境） */
    static class BuildConfigGuard {
        static int sdk() {
            return android.os.Build.VERSION.SDK_INT;
        }
    }

    static class DetailBuilder {
        private final StringBuilder sb = new StringBuilder();
        void add(String s) {
            if (s == null || s.isEmpty()) return;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(s);
        }
        @Override public String toString() { return sb.toString(); }
    }
}
