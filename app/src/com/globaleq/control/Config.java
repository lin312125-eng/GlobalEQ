package com.globaleq.control;

import android.util.Base64;

import java.io.UnsupportedEncodingException;
import java.util.Locale;

/** 全局音效配置模型，与 /data/vendor/audio/globaleq.conf 一一对应（v3） */
public class Config {
    public static final int BANDS = 15;
    public static final float[] BAND_HZ = {25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f,
            1600f, 2500f, 4000f, 6300f, 10000f, 16000f};

    public boolean enabled = true;
    public boolean limiter = true;
    public float limitDb = -0.9f;
    public float preamp = 0f;
    public float lowShelf = 0f;
    public float highShelf = 0f;
    public float balance = 0f;
    public float[] bands = new float[BANDS];
    // v3 动态 / 声场 / 人声
    public boolean comp = false;
    public float compThresh = -18f;
    public float compRatio = 3f;
    public float compAttack = 10f;
    public float compRelease = 150f;
    public float width = 1.0f;
    public float crossfeed = 0f;
    public float highpass = 0f;
    public boolean agc = false;
    public float agcTarget = -16f;
    public float vocal = 0f;
    // v4
    public float virtualBass = 0f;
    public boolean deq = false;
    public float deqThresh = -18f;
    public float deqMax = 6f;
    public float reverb = 0f;
    public float room = 0.5f;
    // v5 音效算法扩展（16 项）
    public boolean peqOn = false;
    public int[] peqType = {0, 0, 0, 0};             // 0 peaking 1 low shelf 2 high shelf 3 notch
    public float[] peqFreq = {100f, 800f, 3000f, 9000f};
    public float[] peqQ = {1f, 1f, 1f, 1f};
    public float[] peqGain = {0f, 0f, 0f, 0f};
    public boolean excOn = false;
    public float excDrive = 4f;
    public float excEven = 0.3f;
    public float excFreq = 2000f;
    public boolean airOn = false;
    public float air = 4f;
    public boolean tsOn = false;
    public float tsAttack = 0f;
    public float tsSustain = 0f;
    public boolean mbOn = false;
    public float mbLowThresh = -18f, mbLowRatio = 3f;
    public float mbMidThresh = -18f, mbMidRatio = 3f;
    public float mbHighThresh = -18f, mbHighRatio = 3f;
    public boolean gateOn = false;
    public float gateThresh = -50f, gateDepth = 12f, gateRelease = 150f;
    public boolean lufsOn = false;
    public float lufsTarget = -16f;
    public boolean laOn = false;
    public float laRelease = 120f, limitKnee = 0f;
    public boolean centerOn = false;
    public float center = 5f;
    public boolean msOn = false;
    public float msMid = 0f, msSide = 0f, msSideHp = 0f;
    public boolean bassmonoOn = false;
    public float bassmonoHz = 120f;
    public float surround = 0f;
    public int rvSpace = 1;                           // 0 房间 1 大厅 2 教堂 3 体育馆
    public float rvPredelay = 0f, rvLowcut = 0f;
    public float lrGainL = 0f, lrGainR = 0f, lrDelayL = 0f, lrDelayR = 0f;
    public float spkProtect = 0f;

    /** 全局恢复默认（保留 enabled 不变？全局重置=全部默认并重新启用） */
    public void resetAll() {
        Config d = new Config();
        copyFrom(d);
    }

    /** 分区重置：0 均衡 1 音色与声场 2 动态处理 3 其他 */
    public void resetSection(int sec) {
        Config d = new Config();
        if (sec == 0) {
            preamp = d.preamp;
            bands = new float[BANDS];
            peqOn = d.peqOn;
            peqType = d.peqType.clone();
            peqFreq = d.peqFreq.clone();
            peqQ = d.peqQ.clone();
            peqGain = d.peqGain.clone();
        } else if (sec == 1) {
            preamp = d.preamp;
            lowShelf = d.lowShelf;
            highShelf = d.highShelf;
            balance = d.balance;
            width = d.width;
            crossfeed = d.crossfeed;
            highpass = d.highpass;
            vocal = d.vocal;
            virtualBass = d.virtualBass;
            reverb = d.reverb;
            room = d.room;
            excOn = d.excOn; excDrive = d.excDrive; excEven = d.excEven; excFreq = d.excFreq;
            airOn = d.airOn; air = d.air;
            tsOn = d.tsOn; tsAttack = d.tsAttack; tsSustain = d.tsSustain;
        } else if (sec == 2) {
            balance = d.balance;
            width = d.width;
            crossfeed = d.crossfeed;
            reverb = d.reverb;
            room = d.room;
            rvSpace = d.rvSpace; rvPredelay = d.rvPredelay; rvLowcut = d.rvLowcut;
            centerOn = d.centerOn; center = d.center;
            msOn = d.msOn; msMid = d.msMid; msSide = d.msSide; msSideHp = d.msSideHp;
            bassmonoOn = d.bassmonoOn; bassmonoHz = d.bassmonoHz;
            surround = d.surround;
            lrGainL = d.lrGainL; lrGainR = d.lrGainR; lrDelayL = d.lrDelayL; lrDelayR = d.lrDelayR;
        } else if (sec == 3) {
            limiter = d.limiter;
            limitDb = d.limitDb;
            comp = d.comp;
            compThresh = d.compThresh;
            compRatio = d.compRatio;
            compAttack = d.compAttack;
            compRelease = d.compRelease;
            agc = d.agc;
            agcTarget = d.agcTarget;
            deq = d.deq;
            deqThresh = d.deqThresh;
            deqMax = d.deqMax;
            mbOn = d.mbOn;
            mbLowThresh = d.mbLowThresh; mbLowRatio = d.mbLowRatio;
            mbMidThresh = d.mbMidThresh; mbMidRatio = d.mbMidRatio;
            mbHighThresh = d.mbHighThresh; mbHighRatio = d.mbHighRatio;
            gateOn = d.gateOn; gateThresh = d.gateThresh; gateDepth = d.gateDepth; gateRelease = d.gateRelease;
            lufsOn = d.lufsOn; lufsTarget = d.lufsTarget;
            laOn = d.laOn; laRelease = d.laRelease; limitKnee = d.limitKnee;
            spkProtect = d.spkProtect;
        }
    }

    public static final String[] PRESET_NAMES = {"平直", "低音", "人声", "摇滚", "夜间", "流行", "古典",
            "电子", "爵士", "嘻哈", "播客", "电影", "游戏", "小喇叭", "明亮", "温暖", "原声", "CF听声辨位·外放", "手机哈曼卡顿", "游戏沉浸式", "自定义"};
    public static final String[] PRESET_NAMES_EN = {"Flat", "Bass", "Vocal", "Rock", "Night", "Pop",
            "Classical", "Electronic", "Jazz", "Hip-Hop", "Podcast", "Cinema", "Game", "Speaker",
            "Bright", "Warm", "Acoustic", "CF Footsteps (Speaker)", "Phone Harman", "Game Immersive", "Custom"};
    public static final int CF_IDX = 17;
    public static final int HARMAN_IDX = 18;
    public static final int IMM_IDX = 19;
    public static final int CUSTOM_IDX = 20;

    // 频点: 25 40 63 100 160 250 400 630 1k 1.6k 2.5k 4k 6.3k 10k 16k
    public static final float[][] PRESET_BANDS = {
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},                  // 平直
            {6, 7, 6, 4, 2, 0, -1, -1, 0, 0, 0, 0, 1, 2, 2},               // 低音
            {-5, -4, -3, -1, 1, 3, 4, 5, 4, 3, 2, 1, 0, 0, -1},            // 人声
            {4, 4, 3, 1, -1, -1, 0, 1, 2, 3, 4, 4, 4, 3, 3},               // 摇滚
            {-4, -3, -2, -1, 0, 1, 2, 2, 2, 2, 1, 0, -1, -2, -3},          // 夜间
            {2, 3, 3, 2, 1, 0, 0, 1, 2, 3, 3, 3, 2, 2, 1},                 // 流行
            {3, 2, 1, 0, -1, -1, 0, 1, 1, 1, 2, 2, 2, 2, 1},               // 古典
            {6, 6, 5, 3, 1, 0, -1, 0, 1, 2, 3, 3, 4, 3, 2},                // 电子
            {2, 2, 1, 1, 0, 0, 1, 1, 1, 1, 2, 2, 1, 1, 0},                 // 爵士
            {7, 7, 6, 4, 1, 0, -1, -1, 0, 1, 2, 2, 2, 1, 0},               // 嘻哈
            {-6, -5, -3, -1, 1, 3, 5, 5, 4, 3, 2, 1, 0, -1, -2},           // 播客
            {5, 5, 4, 2, 0, 0, 0, 1, 2, 3, 3, 2, 2, 2, 1},                 // 电影
            {3, 3, 2, 1, 0, 0, 1, 2, 3, 4, 4, 4, 3, 2, 1},                 // 游戏
            {-10, -7, -4, 0, 2, 3, 2, 1, 1, 2, 3, 3, 2, 0, -2},            // 小喇叭
            {0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 3, 4, 4, 4, 4},                 // 明亮
            {3, 3, 2, 2, 1, 0, 0, 0, -1, -1, -1, -2, -2, -3, -3},          // 温暖
            {1, 1, 1, 0, 0, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1},                 // 原声
            {0f, 0f, 0f, 0f, -2f, -6f, 3f, 5f, 6.5f, 6.5f, 5.5f, 3f, 0f, -3.5f, -4.5f}, // CF听声辨位·外放：实测 f10 189–230Hz；避开满音量系统动态低音补偿，压 160/250 枪声闷响，抬 400–2.5k 脚步，削 10k+ 枪声爆点
            {-12f, -9f, -2.5f, 1.5f, 3.5f, 4f, 1.5f, 0.5f, -1f, 0f, 1.5f, 1.5f, 0.5f, 2f, 1.5f}, // 手机哈曼卡顿：K70 Pro 外放校准版（虚拟低音 8 + PEQ + 激励/空气感/瞬态）
            {-4f, -3f, 0f, 0f, 2f, 3.5f, 1.5f, 0.5f, 0f, 1f, 2f, 2f, 2f, 2.5f, 2f}, // 游戏沉浸式：低频垫底、中高频通透，配合洞穴混响/环绕
            null
    };
    public static final float[] PRESET_PREAMP = {0f, -2f, -1f, -2f, 0f, -1.5f, -1f, -2f, -1f, -2.5f,
            -1f, -2f, -2f, 0f, -1.5f, -1f, -1f, -7f, -5.5f, -4.5f, 0f};
    public static final float[] PRESET_LOW = {0f, 4f, 0f, 3f, 0f, 1f, 1f, 3f, 1f, 4f, 0f, 3f, 1f, -4f,
            0f, 2f, 0f, 0f, 2.5f, 2f, 0f};
    public static final float[] PRESET_HIGH = {0f, 0f, 0f, 2f, -1f, 1f, 0f, 1f, 0f, 0f, 0f, 1f, 1f, -2f,
            3f, -2f, 0f, -1f, 1.0f, 1.5f, 0f};
    public static final float[] PRESET_WIDTH = {1f, 1f, 1f, 1.1f, 1f, 1.05f, 1f, 1.15f, 1f, 1f, 1f, 1.25f,
            1.15f, 1f, 1f, 1f, 1f, 1f, 1.08f, 1.15f, 1f};
    public static final boolean[] PRESET_COMP = {false, false, false, true, false, false, false, false,
            false, false, true, true, false, true, false, false, false, true, true, true, false};

    public Config copy() {
        Config c = new Config();
        c.enabled = enabled;
        c.limiter = limiter;
        c.limitDb = limitDb;
        c.preamp = preamp;
        c.lowShelf = lowShelf;
        c.highShelf = highShelf;
        c.balance = balance;
        c.bands = bands.clone();
        c.comp = comp;
        c.compThresh = compThresh;
        c.compRatio = compRatio;
        c.compAttack = compAttack;
        c.compRelease = compRelease;
        c.width = width;
        c.crossfeed = crossfeed;
        c.highpass = highpass;
        c.agc = agc;
        c.agcTarget = agcTarget;
        c.vocal = vocal;
        c.virtualBass = virtualBass;
        c.deq = deq;
        c.deqThresh = deqThresh;
        c.deqMax = deqMax;
        c.reverb = reverb;
        c.room = room;
        c.peqOn = peqOn;
        c.peqType = peqType.clone();
        c.peqFreq = peqFreq.clone();
        c.peqQ = peqQ.clone();
        c.peqGain = peqGain.clone();
        c.excOn = excOn; c.excDrive = excDrive; c.excEven = excEven; c.excFreq = excFreq;
        c.airOn = airOn; c.air = air;
        c.tsOn = tsOn; c.tsAttack = tsAttack; c.tsSustain = tsSustain;
        c.mbOn = mbOn;
        c.mbLowThresh = mbLowThresh; c.mbLowRatio = mbLowRatio;
        c.mbMidThresh = mbMidThresh; c.mbMidRatio = mbMidRatio;
        c.mbHighThresh = mbHighThresh; c.mbHighRatio = mbHighRatio;
        c.gateOn = gateOn; c.gateThresh = gateThresh; c.gateDepth = gateDepth; c.gateRelease = gateRelease;
        c.lufsOn = lufsOn; c.lufsTarget = lufsTarget;
        c.laOn = laOn; c.laRelease = laRelease; c.limitKnee = limitKnee;
        c.centerOn = centerOn; c.center = center;
        c.msOn = msOn; c.msMid = msMid; c.msSide = msSide; c.msSideHp = msSideHp;
        c.bassmonoOn = bassmonoOn; c.bassmonoHz = bassmonoHz;
        c.surround = surround;
        c.rvSpace = rvSpace; c.rvPredelay = rvPredelay; c.rvLowcut = rvLowcut;
        c.lrGainL = lrGainL; c.lrGainR = lrGainR; c.lrDelayL = lrDelayL; c.lrDelayR = lrDelayR;
        c.spkProtect = spkProtect;
        return c;
    }

    public void copyFrom(Config c) {
        enabled = c.enabled;
        limiter = c.limiter;
        limitDb = c.limitDb;
        preamp = c.preamp;
        lowShelf = c.lowShelf;
        highShelf = c.highShelf;
        balance = c.balance;
        bands = c.bands.clone();
        comp = c.comp;
        compThresh = c.compThresh;
        compRatio = c.compRatio;
        compAttack = c.compAttack;
        compRelease = c.compRelease;
        width = c.width;
        crossfeed = c.crossfeed;
        highpass = c.highpass;
        agc = c.agc;
        agcTarget = c.agcTarget;
        vocal = c.vocal;
        virtualBass = c.virtualBass;
        deq = c.deq;
        deqThresh = c.deqThresh;
        deqMax = c.deqMax;
        reverb = c.reverb;
        room = c.room;
        peqOn = c.peqOn;
        peqType = c.peqType.clone();
        peqFreq = c.peqFreq.clone();
        peqQ = c.peqQ.clone();
        peqGain = c.peqGain.clone();
        excOn = c.excOn; excDrive = c.excDrive; excEven = c.excEven; excFreq = c.excFreq;
        airOn = c.airOn; air = c.air;
        tsOn = c.tsOn; tsAttack = c.tsAttack; tsSustain = c.tsSustain;
        mbOn = c.mbOn;
        mbLowThresh = c.mbLowThresh; mbLowRatio = c.mbLowRatio;
        mbMidThresh = c.mbMidThresh; mbMidRatio = c.mbMidRatio;
        mbHighThresh = c.mbHighThresh; mbHighRatio = c.mbHighRatio;
        gateOn = c.gateOn; gateThresh = c.gateThresh; gateDepth = c.gateDepth; gateRelease = c.gateRelease;
        lufsOn = c.lufsOn; lufsTarget = c.lufsTarget;
        laOn = c.laOn; laRelease = c.laRelease; limitKnee = c.limitKnee;
        centerOn = c.centerOn; center = c.center;
        msOn = c.msOn; msMid = c.msMid; msSide = c.msSide; msSideHp = c.msSideHp;
        bassmonoOn = c.bassmonoOn; bassmonoHz = c.bassmonoHz;
        surround = c.surround;
        rvSpace = c.rvSpace; rvPredelay = c.rvPredelay; rvLowcut = c.rvLowcut;
        lrGainL = c.lrGainL; lrGainR = c.lrGainR; lrDelayL = c.lrDelayL; lrDelayR = c.lrDelayR;
        spkProtect = c.spkProtect;
    }

    public static Config fromPreset(int idx) {
        if (idx < 0 || idx >= PRESET_BANDS.length || PRESET_BANDS[idx] == null) return null;
        Config c = new Config();
        c.enabled = true;
        c.limiter = true;
        c.limitDb = -0.9f;
        c.preamp = PRESET_PREAMP[idx];
        c.lowShelf = PRESET_LOW[idx];
        c.highShelf = PRESET_HIGH[idx];
        c.balance = 0f;
        c.width = PRESET_WIDTH[idx];
        c.comp = PRESET_COMP[idx];
        c.bands = PRESET_BANDS[idx].clone();
        if (idx == CF_IDX) {
            // 外放听声辨位（Redmi K70 Pro 实测）：底部/顶部 f10≈189/195Hz（满音量，系统动态低音补偿介入时），
            // 正常 60% 音量 230/215Hz；满音量系统会把 125/160/250Hz 抬高约 11/5/3.6dB 且失真增大。
            // 高切取 210Hz 位于两档下潜之间，切掉无效/易失真的超低频；只重压能发声的 160/250，避免枪声闷响。
            c.highpass = 210f;
            c.comp = true;
            c.compThresh = -24f;
            c.compRatio = 4f;
            c.compAttack = 3f;
            c.compRelease = 140f;
            c.deq = true;
            c.deqThresh = -22f;
            c.deqMax = 8f;
            c.width = 1f;
            c.crossfeed = 0f;
            c.virtualBass = 0f;
            c.reverb = 0f;
            c.surround = 0f;
            c.agc = false;
        }
        if (idx == HARMAN_IDX) {
            // 手机哈曼卡顿：Redmi K70 Pro 外放实测校准。虚拟低音 8 补 60–150Hz 谐波，
            // PEQ/激励/空气感/瞬态全开做出偏暖、包围感强又不刺的流行向调音；前级 -5.5 留足余量，保护扬声器 4.5。
            c.limitDb = -0.8f;
            c.highpass = 55f;
            c.comp = true;
            c.compThresh = -13f;
            c.compRatio = 2f;
            c.compAttack = 15f;
            c.compRelease = 180f;
            c.width = 1.08f;
            c.crossfeed = 0f;
            c.vocal = 0.5f;
            c.virtualBass = 8f;
            c.deq = false;
            c.deqThresh = -18f;
            c.deqMax = 6f;
            c.reverb = 0f;
            c.room = 0.35f;
            c.agc = false;
            c.agcTarget = -16f;

            c.peqOn = true;
            c.peqType = new int[]{1, 0, 0, 2};
            c.peqFreq = new float[]{190f, 350f, 3000f, 11000f};
            c.peqQ = new float[]{1f, 1f, 1f, 1f};
            c.peqGain = new float[]{1.5f, -1.5f, 0.5f, 1.0f};

            c.excOn = true;
            c.excDrive = 2.5f;
            c.excEven = 0.35f;
            c.excFreq = 2200f;
            c.airOn = true;
            c.air = 2.5f;
            c.tsOn = true;
            c.tsAttack = 3.5f;
            c.tsSustain = -1.0f;

            c.mbOn = false;
            c.mbLowThresh = -18f; c.mbLowRatio = 3f;
            c.mbMidThresh = -18f; c.mbMidRatio = 3f;
            c.mbHighThresh = -18f; c.mbHighRatio = 3f;
            c.gateOn = false;
            c.gateThresh = -50f; c.gateDepth = 12f; c.gateRelease = 150f;
            c.lufsOn = false;
            c.lufsTarget = -16f;
            c.laOn = true;
            c.laRelease = 90f;
            c.limitKnee = 2f;
            c.centerOn = false;
            c.center = 2.5f;
            c.msOn = false;
            c.msMid = 0f; c.msSide = 0f; c.msSideHp = 0f;
            c.bassmonoOn = true;
            c.bassmonoHz = 120f;
            c.surround = 0f;
            c.rvSpace = 1;
            c.rvPredelay = 18f;
            c.rvLowcut = 250f;
            c.lrGainL = 0f; c.lrGainR = 0f; c.lrDelayL = 0f; c.lrDelayR = 0f;
            c.spkProtect = 4.5f;
        }
        if (idx == IMM_IDX) {
            // 游戏沉浸式（外放）：保留虚拟低音所需的 60–150Hz 原料（高切 55Hz），
            // 用适度虚拟低音补足手机扬声器缺失的下潜；大厅/教堂式混响 + 预延迟 + 混响低切营造场景空间，
            // 宽度 1.15 + 虚拟环绕 3.0 拉开声场，轻压缩托住环境声而不压扁动态。
            c.highpass = 55f;
            c.virtualBass = 4.5f;
            c.reverb = 0.18f;
            c.room = 0.45f;
            c.rvSpace = 2;
            c.rvPredelay = 24f;
            c.rvLowcut = 250f;
            c.surround = 3.0f;
            c.crossfeed = 0f;
            c.bassmonoOn = true;
            c.bassmonoHz = 120f;
            c.comp = true;
            c.compThresh = -16f;
            c.compRatio = 2.5f;
            c.compAttack = 12f;
            c.compRelease = 180f;
            c.agc = false;
            c.spkProtect = 3.5f;
        }
        return c;
    }

    /** 若与某个内置预设音色一致则返回其索引，否则返回 CUSTOM_IDX */
    public int matchPreset() {
        for (int p = 0; p < CUSTOM_IDX; p++) {
            if (Math.abs(preamp - PRESET_PREAMP[p]) > 0.05f) continue;
            if (Math.abs(lowShelf - PRESET_LOW[p]) > 0.05f) continue;
            if (Math.abs(highShelf - PRESET_HIGH[p]) > 0.05f) continue;
            boolean ok = true;
            for (int i = 0; i < BANDS; i++) {
                if (Math.abs(bands[i] - PRESET_BANDS[p][i]) > 0.05f) {
                    ok = false;
                    break;
                }
            }
            if (ok) return p;
        }
        return CUSTOM_IDX;
    }

    public static int presetIndexByKey(String key) {
        if (key == null) return -1;
        String k = key.trim();
        for (int i = 0; i < CUSTOM_IDX; i++) {
            if (PRESET_NAMES[i].equals(k) || PRESET_NAMES_EN[i].equalsIgnoreCase(k)) return i;
        }
        return -1;
    }

    public static float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    public static Config parse(String text) {
        Config c = new Config();
        if (text == null) return c;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            try {
                if (k.equals("enabled")) c.enabled = parseBool(v, true);
                else if (k.equals("limiter")) c.limiter = parseBool(v, true);
                else if (k.equals("limit_db")) c.limitDb = clamp(Float.parseFloat(v), -24f, 0f);
                else if (k.equals("preamp")) c.preamp = clamp(Float.parseFloat(v), -12f, 6f);
                else if (k.equals("low_shelf")) c.lowShelf = clamp(Float.parseFloat(v), -18f, 18f);
                else if (k.equals("high_shelf")) c.highShelf = clamp(Float.parseFloat(v), -18f, 18f);
                else if (k.equals("balance")) c.balance = clamp(Float.parseFloat(v), -1f, 1f);
                else if (k.equals("comp_on")) c.comp = parseBool(v, false);
                else if (k.equals("comp_thresh")) c.compThresh = clamp(Float.parseFloat(v), -40f, 0f);
                else if (k.equals("comp_ratio")) c.compRatio = clamp(Float.parseFloat(v), 1f, 20f);
                else if (k.equals("comp_attack")) c.compAttack = clamp(Float.parseFloat(v), 1f, 100f);
                else if (k.equals("comp_release")) c.compRelease = clamp(Float.parseFloat(v), 20f, 1000f);
                else if (k.equals("width")) c.width = clamp(Float.parseFloat(v), 0f, 2f);
                else if (k.equals("crossfeed")) c.crossfeed = clamp(Float.parseFloat(v), 0f, 1f);
                else if (k.equals("highpass")) c.highpass = clamp(Float.parseFloat(v), 0f, 300f);
                else if (k.equals("agc")) c.agc = parseBool(v, false);
                else if (k.equals("agc_target")) c.agcTarget = clamp(Float.parseFloat(v), -30f, -8f);
                else if (k.equals("vocal")) c.vocal = clamp(Float.parseFloat(v), 0f, 9f);
                else if (k.equals("virtual_bass")) c.virtualBass = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.equals("deq_on")) c.deq = parseBool(v, false);
                else if (k.equals("deq_thresh")) c.deqThresh = clamp(Float.parseFloat(v), -40f, 0f);
                else if (k.equals("deq_max")) c.deqMax = clamp(Float.parseFloat(v), 0f, 18f);
                else if (k.equals("reverb")) c.reverb = clamp(Float.parseFloat(v), 0f, 1f);
                else if (k.equals("room")) c.room = clamp(Float.parseFloat(v), 0f, 1f);
                else if (k.equals("peq_on")) c.peqOn = parseBool(v, false);
                else if (k.length() >= 7 && k.startsWith("peq") && k.charAt(3) >= '0' && k.charAt(3) <= '3') {
                    int bi = k.charAt(3) - '0';
                    String suf = k.substring(4);
                    if (suf.equals("_type")) c.peqType[bi] = (int) clamp(Float.parseFloat(v), 0f, 3f);
                    else if (suf.equals("_freq")) c.peqFreq[bi] = clamp(Float.parseFloat(v), 20f, 20000f);
                    else if (suf.equals("_q")) c.peqQ[bi] = clamp(Float.parseFloat(v), 0.3f, 8f);
                    else if (suf.equals("_gain")) c.peqGain[bi] = clamp(Float.parseFloat(v), -18f, 18f);
                }
                else if (k.equals("exc_on")) c.excOn = parseBool(v, false);
                else if (k.equals("exc_drive")) c.excDrive = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.equals("exc_even")) c.excEven = clamp(Float.parseFloat(v), 0f, 1f);
                else if (k.equals("exc_freq")) c.excFreq = clamp(Float.parseFloat(v), 500f, 6000f);
                else if (k.equals("air_on")) c.airOn = parseBool(v, false);
                else if (k.equals("air")) c.air = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.equals("ts_on")) c.tsOn = parseBool(v, false);
                else if (k.equals("ts_attack")) c.tsAttack = clamp(Float.parseFloat(v), -12f, 12f);
                else if (k.equals("ts_sustain")) c.tsSustain = clamp(Float.parseFloat(v), -12f, 12f);
                else if (k.equals("mb_on")) c.mbOn = parseBool(v, false);
                else if (k.equals("mb_low_thresh")) c.mbLowThresh = clamp(Float.parseFloat(v), -40f, 0f);
                else if (k.equals("mb_low_ratio")) c.mbLowRatio = clamp(Float.parseFloat(v), 1f, 10f);
                else if (k.equals("mb_mid_thresh")) c.mbMidThresh = clamp(Float.parseFloat(v), -40f, 0f);
                else if (k.equals("mb_mid_ratio")) c.mbMidRatio = clamp(Float.parseFloat(v), 1f, 10f);
                else if (k.equals("mb_high_thresh")) c.mbHighThresh = clamp(Float.parseFloat(v), -40f, 0f);
                else if (k.equals("mb_high_ratio")) c.mbHighRatio = clamp(Float.parseFloat(v), 1f, 10f);
                else if (k.equals("gate_on")) c.gateOn = parseBool(v, false);
                else if (k.equals("gate_thresh")) c.gateThresh = clamp(Float.parseFloat(v), -70f, -20f);
                else if (k.equals("gate_depth")) c.gateDepth = clamp(Float.parseFloat(v), 0f, 30f);
                else if (k.equals("gate_release")) c.gateRelease = clamp(Float.parseFloat(v), 50f, 500f);
                else if (k.equals("lufs_on")) c.lufsOn = parseBool(v, false);
                else if (k.equals("lufs_target")) c.lufsTarget = clamp(Float.parseFloat(v), -30f, -8f);
                else if (k.equals("la_on")) c.laOn = parseBool(v, false);
                else if (k.equals("la_release")) c.laRelease = clamp(Float.parseFloat(v), 20f, 500f);
                else if (k.equals("limit_knee")) c.limitKnee = clamp(Float.parseFloat(v), 0f, 12f);
                else if (k.equals("center_on")) c.centerOn = parseBool(v, false);
                else if (k.equals("center")) c.center = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.equals("ms_on")) c.msOn = parseBool(v, false);
                else if (k.equals("ms_mid")) c.msMid = clamp(Float.parseFloat(v), -12f, 12f);
                else if (k.equals("ms_side")) c.msSide = clamp(Float.parseFloat(v), -12f, 12f);
                else if (k.equals("ms_side_hp")) c.msSideHp = clamp(Float.parseFloat(v), 0f, 500f);
                else if (k.equals("bassmono_on")) c.bassmonoOn = parseBool(v, false);
                else if (k.equals("bassmono_hz")) c.bassmonoHz = clamp(Float.parseFloat(v), 60f, 300f);
                else if (k.equals("surround")) c.surround = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.equals("rv_space")) c.rvSpace = (int) clamp(Float.parseFloat(v), 0f, 3f);
                else if (k.equals("rv_predelay")) c.rvPredelay = clamp(Float.parseFloat(v), 0f, 80f);
                else if (k.equals("rv_lowcut")) c.rvLowcut = clamp(Float.parseFloat(v), 0f, 1000f);
                else if (k.equals("lr_gain_l")) c.lrGainL = clamp(Float.parseFloat(v), -6f, 6f);
                else if (k.equals("lr_gain_r")) c.lrGainR = clamp(Float.parseFloat(v), -6f, 6f);
                else if (k.equals("lr_delay_l")) c.lrDelayL = clamp(Float.parseFloat(v), 0f, 5f);
                else if (k.equals("lr_delay_r")) c.lrDelayR = clamp(Float.parseFloat(v), 0f, 5f);
                else if (k.equals("spk_protect")) c.spkProtect = clamp(Float.parseFloat(v), 0f, 10f);
                else if (k.startsWith("band")) {
                    int idx = Integer.parseInt(k.substring(4));
                    if (idx >= 0 && idx < BANDS) {
                        c.bands[idx] = clamp(Float.parseFloat(v), -24f, 24f);
                    }
                }
            } catch (Exception ignore) {
            }
        }
        return c;
    }

    private static boolean parseBool(String v, boolean def) {
        if (v.equals("1") || v.equalsIgnoreCase("true")) return true;
        if (v.equals("0") || v.equalsIgnoreCase("false")) return false;
        return def;
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("# GlobalEQ v3 config: gains in dB\n");
        sb.append("enabled=").append(enabled ? 1 : 0).append('\n');
        sb.append("limiter=").append(limiter ? 1 : 0).append('\n');
        sb.append("limit_db=").append(String.format(Locale.US, "%.1f", limitDb)).append('\n');
        sb.append("preamp=").append(String.format(Locale.US, "%.1f", preamp)).append('\n');
        sb.append("low_shelf=").append(String.format(Locale.US, "%.1f", lowShelf)).append('\n');
        sb.append("high_shelf=").append(String.format(Locale.US, "%.1f", highShelf)).append('\n');
        sb.append("balance=").append(String.format(Locale.US, "%.2f", balance)).append('\n');
        sb.append("comp_on=").append(comp ? 1 : 0).append('\n');
        sb.append("comp_thresh=").append(String.format(Locale.US, "%.1f", compThresh)).append('\n');
        sb.append("comp_ratio=").append(String.format(Locale.US, "%.1f", compRatio)).append('\n');
        sb.append("comp_attack=").append(String.format(Locale.US, "%.0f", compAttack)).append('\n');
        sb.append("comp_release=").append(String.format(Locale.US, "%.0f", compRelease)).append('\n');
        sb.append("width=").append(String.format(Locale.US, "%.2f", width)).append('\n');
        sb.append("crossfeed=").append(String.format(Locale.US, "%.2f", crossfeed)).append('\n');
        sb.append("highpass=").append(String.format(Locale.US, "%.0f", highpass)).append('\n');
        sb.append("agc=").append(agc ? 1 : 0).append('\n');
        sb.append("agc_target=").append(String.format(Locale.US, "%.1f", agcTarget)).append('\n');
        sb.append("vocal=").append(String.format(Locale.US, "%.1f", vocal)).append('\n');
        sb.append("virtual_bass=").append(String.format(Locale.US, "%.1f", virtualBass)).append('\n');
        sb.append("deq_on=").append(deq ? 1 : 0).append('\n');
        sb.append("deq_thresh=").append(String.format(Locale.US, "%.1f", deqThresh)).append('\n');
        sb.append("deq_max=").append(String.format(Locale.US, "%.1f", deqMax)).append('\n');
        sb.append("reverb=").append(String.format(Locale.US, "%.2f", reverb)).append('\n');
        sb.append("room=").append(String.format(Locale.US, "%.2f", room)).append('\n');
        // v5
        sb.append("peq_on=").append(peqOn ? 1 : 0).append('\n');
        for (int i = 0; i < 4; i++) {
            sb.append("peq").append(i).append("_type=").append(peqType[i]).append('\n');
            sb.append("peq").append(i).append("_freq=").append(String.format(Locale.US, "%.0f", peqFreq[i])).append('\n');
            sb.append("peq").append(i).append("_q=").append(String.format(Locale.US, "%.2f", peqQ[i])).append('\n');
            sb.append("peq").append(i).append("_gain=").append(String.format(Locale.US, "%.1f", peqGain[i])).append('\n');
        }
        sb.append("exc_on=").append(excOn ? 1 : 0).append('\n');
        sb.append("exc_drive=").append(String.format(Locale.US, "%.1f", excDrive)).append('\n');
        sb.append("exc_even=").append(String.format(Locale.US, "%.2f", excEven)).append('\n');
        sb.append("exc_freq=").append(String.format(Locale.US, "%.0f", excFreq)).append('\n');
        sb.append("air_on=").append(airOn ? 1 : 0).append('\n');
        sb.append("air=").append(String.format(Locale.US, "%.1f", air)).append('\n');
        sb.append("ts_on=").append(tsOn ? 1 : 0).append('\n');
        sb.append("ts_attack=").append(String.format(Locale.US, "%.1f", tsAttack)).append('\n');
        sb.append("ts_sustain=").append(String.format(Locale.US, "%.1f", tsSustain)).append('\n');
        sb.append("mb_on=").append(mbOn ? 1 : 0).append('\n');
        sb.append("mb_low_thresh=").append(String.format(Locale.US, "%.1f", mbLowThresh)).append('\n');
        sb.append("mb_low_ratio=").append(String.format(Locale.US, "%.2f", mbLowRatio)).append('\n');
        sb.append("mb_mid_thresh=").append(String.format(Locale.US, "%.1f", mbMidThresh)).append('\n');
        sb.append("mb_mid_ratio=").append(String.format(Locale.US, "%.2f", mbMidRatio)).append('\n');
        sb.append("mb_high_thresh=").append(String.format(Locale.US, "%.1f", mbHighThresh)).append('\n');
        sb.append("mb_high_ratio=").append(String.format(Locale.US, "%.2f", mbHighRatio)).append('\n');
        sb.append("gate_on=").append(gateOn ? 1 : 0).append('\n');
        sb.append("gate_thresh=").append(String.format(Locale.US, "%.1f", gateThresh)).append('\n');
        sb.append("gate_depth=").append(String.format(Locale.US, "%.1f", gateDepth)).append('\n');
        sb.append("gate_release=").append(String.format(Locale.US, "%.0f", gateRelease)).append('\n');
        sb.append("lufs_on=").append(lufsOn ? 1 : 0).append('\n');
        sb.append("lufs_target=").append(String.format(Locale.US, "%.1f", lufsTarget)).append('\n');
        sb.append("la_on=").append(laOn ? 1 : 0).append('\n');
        sb.append("la_release=").append(String.format(Locale.US, "%.0f", laRelease)).append('\n');
        sb.append("limit_knee=").append(String.format(Locale.US, "%.1f", limitKnee)).append('\n');
        sb.append("center_on=").append(centerOn ? 1 : 0).append('\n');
        sb.append("center=").append(String.format(Locale.US, "%.1f", center)).append('\n');
        sb.append("ms_on=").append(msOn ? 1 : 0).append('\n');
        sb.append("ms_mid=").append(String.format(Locale.US, "%.1f", msMid)).append('\n');
        sb.append("ms_side=").append(String.format(Locale.US, "%.1f", msSide)).append('\n');
        sb.append("ms_side_hp=").append(String.format(Locale.US, "%.0f", msSideHp)).append('\n');
        sb.append("bassmono_on=").append(bassmonoOn ? 1 : 0).append('\n');
        sb.append("bassmono_hz=").append(String.format(Locale.US, "%.0f", bassmonoHz)).append('\n');
        sb.append("surround=").append(String.format(Locale.US, "%.1f", surround)).append('\n');
        sb.append("rv_space=").append(rvSpace).append('\n');
        sb.append("rv_predelay=").append(String.format(Locale.US, "%.1f", rvPredelay)).append('\n');
        sb.append("rv_lowcut=").append(String.format(Locale.US, "%.0f", rvLowcut)).append('\n');
        sb.append("lr_gain_l=").append(String.format(Locale.US, "%.1f", lrGainL)).append('\n');
        sb.append("lr_gain_r=").append(String.format(Locale.US, "%.1f", lrGainR)).append('\n');
        sb.append("lr_delay_l=").append(String.format(Locale.US, "%.2f", lrDelayL)).append('\n');
        sb.append("lr_delay_r=").append(String.format(Locale.US, "%.2f", lrDelayR)).append('\n');
        sb.append("spk_protect=").append(String.format(Locale.US, "%.1f", spkProtect)).append('\n');
        for (int i = 0; i < BANDS; i++) {
            sb.append("band").append(i).append('=').append(String.format(Locale.US, "%.1f", bands[i])).append('\n');
        }
        return sb.toString();
    }

    /** 紧凑分享码（用于二维码）：globaleq://p?c=<base64url(37 字节二进制)> */
    public String compactShareCode() {
        byte[] b = new byte[37];
        b[0] = 'G';
        b[1] = 'E';
        b[2] = '4';
        for (int i = 0; i < BANDS; i++) b[3 + i] = (byte) Math.max(-127, Math.min(127, Math.round(bands[i] * 2f)));
        b[18] = (byte) Math.max(-127, Math.min(127, Math.round(preamp)));
        b[19] = (byte) Math.max(-127, Math.min(127, Math.round(lowShelf)));
        b[20] = (byte) Math.max(-127, Math.min(127, Math.round(highShelf)));
        b[21] = (byte) Math.max(-100, Math.min(100, Math.round(balance * 100f)));
        b[22] = (byte) Math.max(0, Math.min(100, Math.round(width * 50f)));
        b[23] = (byte) Math.max(0, Math.min(100, Math.round(crossfeed * 100f)));
        b[24] = (byte) Math.max(0, Math.min(150, Math.round(highpass / 2f)));
        b[25] = (byte) Math.max(0, Math.min(90, Math.round(vocal * 10f)));
        b[26] = (byte) Math.max(0, Math.min(96, Math.round(-limitDb * 4f)));
        int fl = (enabled ? 1 : 0) | (limiter ? 2 : 0) | (comp ? 4 : 0) | (agc ? 8 : 0) | (deq ? 16 : 0);
        b[27] = (byte) fl;
        b[28] = (byte) Math.max(-40, Math.min(0, Math.round(compThresh)));
        b[29] = (byte) Math.max(4, Math.min(80, Math.round(compRatio * 4f)));
        b[30] = (byte) Math.max(1, Math.min(100, Math.round(compAttack)));
        b[31] = (byte) Math.max(5, Math.min(250, Math.round(compRelease / 4f)));
        b[32] = (byte) Math.max(-30, Math.min(-8, Math.round(agcTarget)));
        b[33] = (byte) Math.max(0, Math.min(100, Math.round(virtualBass * 10f)));
        b[34] = (byte) Math.max(-40, Math.min(0, Math.round(deqThresh)));
        b[35] = (byte) Math.max(0, Math.min(18, Math.round(deqMax)));
        b[36] = (byte) Math.max(0, Math.min(100, Math.round(reverb * 100f)));
        try {
            return "globaleq://p?c=" + Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception e) {
            return "";
        }
    }

    private static float sbyte(byte b) {
        return (float) b;
    }

    private static Config fromCompact(String b64) {
        try {
            byte[] b = Base64.decode(b64, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            if (b.length < 37 || b[0] != 'G' || b[1] != 'E' || b[2] != '4') return null;
            Config c = new Config();
            for (int i = 0; i < BANDS; i++) c.bands[i] = clamp(sbyte(b[3 + i]) / 2f, -24f, 24f);
            c.preamp = clamp(sbyte(b[18]), -12f, 6f);
            c.lowShelf = clamp(sbyte(b[19]), -18f, 18f);
            c.highShelf = clamp(sbyte(b[20]), -18f, 18f);
            c.balance = clamp(sbyte(b[21]) / 100f, -1f, 1f);
            c.width = clamp(sbyte(b[22]) / 50f, 0f, 2f);
            c.crossfeed = clamp(sbyte(b[23]) / 100f, 0f, 1f);
            c.highpass = clamp(sbyte(b[24]) * 2f, 0f, 300f);
            c.vocal = clamp(sbyte(b[25]) / 10f, 0f, 9f);
            c.limitDb = clamp(-sbyte(b[26]) / 4f, -24f, 0f);
            int fl = b[27] & 0xFF;
            c.enabled = (fl & 1) != 0;
            c.limiter = (fl & 2) != 0;
            c.comp = (fl & 4) != 0;
            c.agc = (fl & 8) != 0;
            c.deq = (fl & 16) != 0;
            c.compThresh = clamp(sbyte(b[28]), -40f, 0f);
            c.compRatio = clamp(sbyte(b[29]) / 4f, 1f, 20f);
            c.compAttack = clamp(sbyte(b[30]), 1f, 100f);
            c.compRelease = clamp(sbyte(b[31]) * 4f, 20f, 1000f);
            c.agcTarget = clamp(sbyte(b[32]), -30f, -8f);
            c.virtualBass = clamp(sbyte(b[33]) / 10f, 0f, 10f);
            c.deqThresh = clamp(sbyte(b[34]), -40f, 0f);
            c.deqMax = clamp(sbyte(b[35]), 0f, 18f);
            c.reverb = clamp(sbyte(b[36]) / 100f, 0f, 1f);
            c.room = 0.5f;
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    /** 预设分享码：globaleq://preset?d=<base64url> */
    public String shareCode() {
        try {
            String b64 = Base64.encodeToString(toText().getBytes("UTF-8"),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return "globaleq://preset?d=" + b64;
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    /** 解析分享码 / 剪贴板文本（原始 conf 也行）；失败返回 null */
    public static Config fromShareCode(String code) {
        if (code == null) return null;
        String s = code.trim();
        if (s.startsWith("globaleq://p?")) {
            int ci = s.indexOf("c=");
            if (ci < 0) return null;
            String b64 = s.substring(ci + 2).trim();
            int amp = b64.indexOf('&');
            if (amp >= 0) b64 = b64.substring(0, amp);
            return fromCompact(b64);
        }
        int idx = s.indexOf("d=");
        if (s.startsWith("globaleq://") && idx >= 0) {
            String b64 = s.substring(idx + 2).trim();
            int amp = b64.indexOf('&');
            if (amp >= 0) b64 = b64.substring(0, amp);
            try {
                byte[] raw = Base64.decode(b64, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                return parse(new String(raw, "UTF-8"));
            } catch (Exception e) {
                return null;
            }
        }
        if (s.contains("=") && (s.contains("enabled") || s.contains("band0"))) {
            return parse(s);
        }
        return null;
    }
}