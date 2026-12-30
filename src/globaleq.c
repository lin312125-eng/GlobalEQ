/*
 * GlobalEQ v3 - self-written global audio effect library for Android
 * (legacy audio_effect_library_t / AELI ABI, loaded by the audio HAL).
 *
 * Features:
 *   - 15 band graphic EQ (25Hz .. 16kHz peaking biquads)
 *   - preamp gain (-24 .. +12 dB), balance
 *   - low shelf / high shelf
 *   - 2nd order high-pass (low cut)
 *   - vocal clarity: 2.8kHz bell + de-esser
 *   - stereo width (M/S) and crossfeed
 *   - stereo-linked compressor (threshold / ratio / attack / release)
 *   - loudness normalisation (slow RMS AGC towards target level)
 *   - soft limiter
 *   - real-time metering written to /data/vendor/audio/globaleq.meter
 *   - hot-reloadable settings file: /data/vendor/audio/globaleq.conf
 *
 * No AOSP code reused; written from scratch.
 */

#define LOG_TAG "GlobalEQ"

#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define GE_LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define GE_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define GE_LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

#define GE_CONF_PATH "/data/vendor/audio/globaleq.conf"
#define GE_METER_PATH "/data/vendor/audio/globaleq.meter"
#define GE_SPEC_PATH "/data/vendor/audio/globaleq.spectrum"

#define GE_SPEC_BANDS 24
#define GE_FFT_N 1024
#define RV_MAX_CH 2
#define RV_BUF_LEN 3072
#define RV_SLOTS 6
#define PEQ_BANDS 4
#define GE_LA_MAX 1536
#define GE_LR_DLY_MAX 1024
#define GE_RV_PD_MAX 8000
#define GE_SURR_DLY_MAX 512

/* ------------------------------------------------------------------ */
/* Legacy audio_effect ABI (self contained, values from public ABI)   */
/* ------------------------------------------------------------------ */

#define EFFECT_STRING_LEN_MAX 64
#define EFFECT_CONTROL_API_VERSION 0x00020000u /* 2.0 */
#define EFFECT_LIBRARY_API_VERSION 0x00030000u /* 3.0 */
#define AUDIO_EFFECT_LIBRARY_TAG ((('A') << 24) | (('E') << 16) | (('L') << 8) | ('T'))

typedef struct effect_uuid_s {
    uint32_t timeLow;
    uint16_t timeMid;
    uint16_t timeHiAndVersion;
    uint16_t clockSeq;
    uint8_t node[6];
} effect_uuid_t;

typedef struct effect_descriptor_s {
    effect_uuid_t type;
    effect_uuid_t uuid;
    uint32_t apiVersion;
    uint32_t flags;
    uint16_t cpuLoad;
    uint16_t memoryUsage;
    char name[EFFECT_STRING_LEN_MAX];
    char implementor[EFFECT_STRING_LEN_MAX];
} effect_descriptor_t;

typedef struct audio_buffer_s {
    size_t frameCount;
    union {
        void *raw;
        int32_t *s32;
        int16_t *s16;
        uint8_t *u8;
        float *f32;
    };
} audio_buffer_t;

typedef int32_t (*buffer_function_t)(void *cookie, audio_buffer_t *buffer);
typedef struct buffer_provider_s {
    buffer_function_t getBuffer;
    buffer_function_t releaseBuffer;
    void *cookie;
} buffer_provider_t;

typedef struct buffer_config_s {
    audio_buffer_t buffer;
    uint32_t samplingRate;
    uint32_t channels;
    buffer_provider_t bufferProvider;
    uint8_t format;
    uint8_t accessMode;
    uint16_t mask;
} buffer_config_t;

enum effect_buffer_access_e {
    EFFECT_BUFFER_ACCESS_WRITE = 0,
    EFFECT_BUFFER_ACCESS_READ = 1,
    EFFECT_BUFFER_ACCESS_ACCUMULATE = 2,
};

typedef struct effect_config_s {
    buffer_config_t inputCfg;
    buffer_config_t outputCfg;
} effect_config_t;

typedef struct effect_param_s {
    int32_t status;
    uint32_t psize;
    uint32_t vsize;
    char data[];
} effect_param_t;

struct effect_interface_s;
typedef struct effect_interface_s **effect_handle_t;

struct effect_interface_s {
    int32_t (*process)(effect_handle_t self, audio_buffer_t *inBuffer, audio_buffer_t *outBuffer);
    int32_t (*command)(effect_handle_t self, uint32_t cmdCode, uint32_t cmdSize, void *pCmdData,
                       uint32_t *replySize, void *pReplyData);
    int32_t (*get_descriptor)(effect_handle_t self, effect_descriptor_t *pDescriptor);
    int32_t (*process_reverse)(effect_handle_t self, audio_buffer_t *inBuffer, audio_buffer_t *outBuffer);
};

typedef int32_t (*create_effect_t)(const effect_uuid_t *uuid, int32_t sessionId, int32_t ioId,
                                   effect_handle_t *pHandle);
typedef int32_t (*release_effect_t)(effect_handle_t handle);
typedef int32_t (*get_descriptor_t)(const effect_uuid_t *uuid, effect_descriptor_t *pDescriptor);
typedef int32_t (*create_effect_3_1_t)(const effect_uuid_t *uuid, int32_t sessionId, int32_t ioId,
                                       int32_t deviceId, effect_handle_t *pHandle);

typedef struct audio_effect_library_s {
    uint32_t tag;
    uint32_t version;
    const char *name;
    const char *implementor;
    create_effect_t create_effect;
    release_effect_t release_effect;
    get_descriptor_t get_descriptor;
    create_effect_3_1_t create_effect_3_1;
} audio_effect_library_t;

/* command ids */
enum {
    EFFECT_CMD_INIT = 0,
    EFFECT_CMD_SET_CONFIG = 1,
    EFFECT_CMD_RESET = 2,
    EFFECT_CMD_ENABLE = 3,
    EFFECT_CMD_DISABLE = 4,
    EFFECT_CMD_SET_PARAM = 5,
    EFFECT_CMD_SET_PARAM_DEFERRED = 6,
    EFFECT_CMD_SET_PARAM_COMMIT = 7,
    EFFECT_CMD_GET_PARAM = 8,
    EFFECT_CMD_SET_DEVICE = 9,
    EFFECT_CMD_SET_VOLUME = 10,
    EFFECT_CMD_SET_AUDIO_MODE = 11,
    EFFECT_CMD_SET_CONFIG_REVERSE = 12,
    EFFECT_CMD_SET_INPUT_DEVICE = 13,
    EFFECT_CMD_GET_CONFIG = 14,
    EFFECT_CMD_GET_CONFIG_REVERSE = 15,
    EFFECT_CMD_GET_FEATURE_SUPPORTED_CONFIGS = 16,
    EFFECT_CMD_GET_FEATURE_CONFIG = 17,
    EFFECT_CMD_SET_FEATURE_CONFIG = 18,
    EFFECT_CMD_SET_AUDIO_SOURCE = 19,
    EFFECT_CMD_OFFLOAD = 20,
};

/* flags */
#define EFFECT_FLAG_TYPE_INSERT (0 << 0)
#define EFFECT_FLAG_INSERT_FIRST (1 << 3)
#define EFFECT_FLAG_INSERT_LAST (2 << 3)

/* audio_format_t values (legacy HAL headers) */
#define GE_FORMAT_PCM_16_BIT 0x1
#define GE_FORMAT_PCM_FLOAT 0x5

/* proprietary parameter ids used by the control app (vendor range) */
enum {
    GE_PARAM_ENABLED = 0x10000,
    GE_PARAM_PREAMP_MB = 0x10001, /* milli-dB */
    GE_PARAM_LIMITER = 0x10002,
    GE_PARAM_LOWSHELF_MB = 0x10003, /* milli-dB */
    GE_PARAM_HIGHSHELF_MB = 0x10004, /* milli-dB */
    GE_PARAM_BALANCE_MB = 0x10005,   /* milli, -1000..1000 */
    GE_PARAM_LIMIT_MB = 0x10006,     /* milli-dBFS threshold, -24000..0 */
    GE_PARAM_COMP = 0x10007,
    GE_PARAM_COMP_THRESH_MB = 0x10008,
    GE_PARAM_COMP_RATIO_M = 0x10009,
    GE_PARAM_COMP_ATTACK_MS = 0x1000A,
    GE_PARAM_COMP_RELEASE_MS = 0x1000B,
    GE_PARAM_WIDTH_M = 0x1000C,
    GE_PARAM_CROSSFEED_M = 0x1000D,
    GE_PARAM_HIGHPASS_MHZ = 0x1000E,
    GE_PARAM_AGC = 0x1000F,
    GE_PARAM_AGC_TARGET_MB = 0x10010,
    GE_PARAM_VOCAL_MB = 0x10011,
    /* v4 */
    GE_PARAM_VBASS_M = 0x10012,
    GE_PARAM_DEQ = 0x10013,
    GE_PARAM_DEQ_THRESH_MB = 0x10014,
    GE_PARAM_DEQ_MAX_MB = 0x10015,
    GE_PARAM_REVERB_M = 0x10016,
    GE_PARAM_ROOM_M = 0x10017,
    /* v5: 16 项音效能力 */
    GE_PARAM_PEQ = 0x10018,
    GE_PARAM_EXC = 0x10019,
    GE_PARAM_EXC_DRIVE_M = 0x1001A,
    GE_PARAM_EXC_EVEN_M = 0x1001B,
    GE_PARAM_EXC_FREQ_MHZ = 0x1001C,
    GE_PARAM_AIR = 0x1001D,
    GE_PARAM_AIR_M = 0x1001E,
    GE_PARAM_TS = 0x1001F,
    GE_PARAM_TS_ATTACK_MB = 0x10020,
    GE_PARAM_TS_SUSTAIN_MB = 0x10021,
    GE_PARAM_MBCOMP = 0x10022,
    GE_PARAM_MB_LOW_TH_MB = 0x10023,
    GE_PARAM_MB_LOW_RATIO_M = 0x10024,
    GE_PARAM_MB_MID_TH_MB = 0x10025,
    GE_PARAM_MB_MID_RATIO_M = 0x10026,
    GE_PARAM_MB_HIGH_TH_MB = 0x10027,
    GE_PARAM_MB_HIGH_RATIO_M = 0x10028,
    GE_PARAM_GATE = 0x10029,
    GE_PARAM_GATE_TH_MB = 0x1002A,
    GE_PARAM_GATE_DEPTH_MB = 0x1002B,
    GE_PARAM_GATE_RELEASE_MS = 0x1002C,
    GE_PARAM_LUFS_AUTO = 0x1002D,
    GE_PARAM_LUFS_TARGET_MB = 0x1002E,
    GE_PARAM_LOOKAHEAD = 0x1002F,
    GE_PARAM_LA_RELEASE_MS = 0x10030,
    GE_PARAM_LIMIT_KNEE_M = 0x10031,
    GE_PARAM_CENTER = 0x10032,
    GE_PARAM_CENTER_M = 0x10033,
    GE_PARAM_MS = 0x10034,
    GE_PARAM_MS_MID_MB = 0x10035,
    GE_PARAM_MS_SIDE_MB = 0x10036,
    GE_PARAM_MS_SIDEHP_MHZ = 0x10037,
    GE_PARAM_BASSMONO = 0x10038,
    GE_PARAM_BASSMONO_HZ = 0x10039,
    GE_PARAM_SURROUND_M = 0x1003A,
    GE_PARAM_RV_SPACE = 0x1003B,
    GE_PARAM_RV_PREDELAY_MS = 0x1003C,
    GE_PARAM_RV_LOWCUT_MHZ = 0x1003D,
    GE_PARAM_LR_DELAY_L_MS = 0x1003E,
    GE_PARAM_LR_DELAY_R_MS = 0x1003F,
    GE_PARAM_PEQ_TYPE_BASE = 0x10040, /* + b*4, b=0..3 */
    GE_PARAM_PEQ_FREQ_BASE = 0x10050, /* + b*4, Hz */
    GE_PARAM_PEQ_Q_BASE = 0x10060,    /* + b*4, x1000 */
    GE_PARAM_PEQ_GAIN_BASE = 0x10070, /* + b*4, milli-dB */
    GE_PARAM_LR_GAIN_L_MB = 0x10080,
    GE_PARAM_LR_GAIN_R_MB = 0x10081,
    GE_PARAM_SPK_PROTECT_M = 0x10082,
    GE_PARAM_BAND_MB_BASE = 0x10100, /* + band index (0..14), milli-dB */
};

/* ------------------------------------------------------------------ */
/* Descriptor                                                         */
/* ------------------------------------------------------------------ */

/* type uuid: 7c9e1f5b-2a4d-4e8a-b3f6-1d0c9a8b7e6d
 * uuid:      a1b2c3d4-e5f6-47a8-9b0c-1d2e3f4a5b6c */
static const effect_descriptor_t gDescriptor = {
        /* type */
        {0x7c9e1f5b, 0x2a4d, 0x4e8a, 0xb3f6, {0x1d, 0x0c, 0x9a, 0x8b, 0x7e, 0x6d}},
        /* uuid */
        {0xa1b2c3d4, 0xe5f6, 0x47a8, 0x9b0c, {0x1d, 0x2e, 0x3f, 0x4a, 0x5b, 0x6c}},
        EFFECT_CONTROL_API_VERSION,
        (EFFECT_FLAG_TYPE_INSERT | EFFECT_FLAG_INSERT_FIRST),
        2,   /* cpuLoad */
        4,   /* memoryUsage (KB) */
        "GlobalEQ",
        "GlobalEQ Project",
};

/* ------------------------------------------------------------------ */
/* DSP                                                                */
/* ------------------------------------------------------------------ */

#define GE_BANDS 15
#define GE_MAX_CH 16

static const float kBandFreq[GE_BANDS] = {25.f, 40.f, 63.f, 100.f, 160.f, 250.f, 400.f, 630.f, 1000.f,
                                          1600.f, 2500.f, 4000.f, 6300.f, 10000.f, 16000.f};
static const float kBandQ = 1.4f;

typedef struct {
    float b0, b1, b2, a1, a2;
} Biquad;

typedef struct {
    float z1, z2;
} BiquadState;

typedef struct {
    int enabled;
    int limiter;
    int format; /* GE_FORMAT_* */
    int nch;
    int sample_rate;
    float preamp_lin;
    float ch_gain[GE_MAX_CH]; /* balance per channel */
    float limit_lin;          /* limiter knee threshold, linear */
    Biquad coef_ls, coef_hs;  /* low shelf / high shelf */
    Biquad coef[GE_BANDS];
    uint32_t band_mask;
    /* v3 */
    int hp_on;
    Biquad coef_hp;
    int vocal_on;
    Biquad coef_vocal;
    float vocal_deess; /* 0..1 */
    float hf_a;        /* de-esser HF splitter coefficient */
    float de_a;        /* de-esser envelope coefficient */
    int width_on;
    float width;
    int cf_on;
    float cf_k, cf_a;
    int comp_on;
    float comp_thr_lin;
    float comp_ratio;
    float comp_atk, comp_rel;
    int agc_on;
    float agc_target_db;
    float agc_a;
    /* v4: virtual bass / dynamic EQ / reverb / K-weight meter */
    int vb_on;
    float vb_gain;
    Biquad coef_vb_lp, coef_vb_hp;
    int deq_on;
    float deq_thr_lin;
    float deq_max_db;
    float deq_rel;
    Biquad coef_deq_lp, coef_deq_hp;
    int rv_on;
    float rv_mix;
    float rv_fb;
    float rv_damp;
    Biquad kw_shelf, kw_hp;
    /* v5 */
    int peq_on;
    Biquad coef_peq[PEQ_BANDS];
    uint32_t peq_mask;
    int exc_on;
    float exc_drive;      /* 1..8 drive gain */
    float exc_even;       /* 0..1 偶次比例 */
    float exc_amt;        /* 混合量 */
    Biquad coef_exc_hp, coef_exc_dc;
    int air_on;
    Biquad coef_air;
    int ts_on;
    float ts_atk_gain;    /* 线性增益 (>=1 提升起音, <1 削弱) */
    float ts_sus_gain;
    float ts_fa, ts_fr, ts_sa, ts_sr;
    int mb_on;
    float mb_thr_lin[3], mb_ratio[3];
    float mb_atk, mb_rel;
    Biquad coef_mb_lp, coef_mb_hp;
    int gate_on;
    float gate_thr_lin, gate_depth_lin, gate_atk, gate_rel;
    int gate_hold;
    int lufs_on;
    float lufs_target_db, lufs_alpha;
    int la_on;
    int la_len;
    float la_atk, la_rel;
    float limit_knee_db;
    int center_on;
    float center_gain;
    Biquad coef_center_hp, coef_center_lp;
    int ms_on;
    float ms_mid_lin, ms_side_lin;
    int ms_side_hp_on;
    Biquad coef_ms_shp;
    int bm_on;
    Biquad coef_bm_lp;
    int surr_on;
    float surr_k, surr_norm;
    int surr_delay;
    Biquad coef_surr_lp;
    int rv_space;
    float rv_scale;
    int rv_pd_samples;
    int rv_lowcut_on;
    Biquad coef_rv_lc;
    float lr_gain[2];
    int lr_delay[2];
    int spk_on;
    float spk_thr_lin, spk_ratio, spk_rel;
    Biquad coef_spk_lp;
} DspParams;

/* user facing settings (dB / linear ranges documented per field) */
typedef struct {
    int enabled;
    int limiter;
    float preamp_db;
    float band_db[GE_BANDS];
    float low_shelf_db;
    float high_shelf_db;
    float balance;   /* -1.0 (all left) .. +1.0 (all right) */
    float limit_db;  /* limiter threshold in dBFS, e.g. -0.9 */
    /* v3 */
    int comp_on;
    float comp_thresh_db; /* -40 .. 0 */
    float comp_ratio;     /* 1 .. 20 */
    float comp_attack_ms; /* 1 .. 100 */
    float comp_release_ms;/* 20 .. 1000 */
    float width;          /* 0 .. 2 (1 = unchanged) */
    float crossfeed;      /* 0 .. 1 */
    float highpass_hz;    /* 0 = off, 20 .. 300 */
    int agc_on;
    float agc_target_db;  /* -30 .. -8 */
    float vocal_db;       /* 0 .. 9 */
    /* v4 */
    float virtual_bass;   /* 0 .. 10 */
    int deq_on;
    float deq_thresh_db;  /* -40 .. 0 */
    float deq_max_db;     /* 0 .. 18 */
    float reverb_mix;     /* 0 .. 1 */
    float reverb_room;    /* 0 .. 1 */
    /* v5 */
    int peq_on;
    int peq_type[PEQ_BANDS];  /* 0 peaking, 1 low shelf, 2 high shelf, 3 notch */
    float peq_freq[PEQ_BANDS];/* 20 .. 20000 */
    float peq_q[PEQ_BANDS];   /* 0.3 .. 8 */
    float peq_gain_db[PEQ_BANDS];
    int exc_on;
    float exc_drive;      /* 0 .. 10 */
    float exc_even;       /* 0 .. 1 */
    float exc_freq_hz;    /* 500 .. 6000 */
    int air_on;
    float air;            /* 0 .. 10 */
    int ts_on;
    float ts_attack_db;   /* -12 .. 12 */
    float ts_sustain_db;  /* -12 .. 12 */
    int mb_on;
    float mb_low_thresh_db, mb_low_ratio;
    float mb_mid_thresh_db, mb_mid_ratio;
    float mb_high_thresh_db, mb_high_ratio;
    int gate_on;
    float gate_thresh_db; /* -70 .. -20 */
    float gate_depth_db;  /* 0 .. 30 */
    float gate_release_ms;/* 50 .. 500 */
    int lufs_on;
    float lufs_target_db; /* -30 .. -8 */
    int la_on;
    float la_release_ms;  /* 20 .. 500 */
    float limit_knee_db;  /* 0 .. 12 */
    int center_on;
    float center;         /* 0 .. 10 */
    int ms_on;
    float ms_mid_db, ms_side_db;  /* -12 .. 12 */
    float ms_side_hp_hz;  /* 0 .. 500 */
    int bassmono_on;
    float bassmono_hz;    /* 60 .. 300 */
    float surround;       /* 0 .. 10 */
    int rv_space;         /* 0 房间 1 大厅 2 教堂 3 体育馆 */
    float rv_predelay_ms; /* 0 .. 80 */
    float rv_lowcut_hz;   /* 0 .. 1000 */
    float lr_gain_l_db, lr_gain_r_db;   /* -6 .. 6 */
    float lr_delay_l_ms, lr_delay_r_ms; /* 0 .. 5 */
    float spk_protect;    /* 0 .. 10 */
} EqSettings;

typedef struct {
    const struct effect_interface_s *itfe;
    effect_config_t config;
    int state; /* 0 = uninitialized, 1 = initialized, 2 = active */

    pthread_mutex_t lock;

    EqSettings settings;

    DspParams params[2];
    atomic_int p_idx;

    /* owned by the audio thread */
    BiquadState st[GE_MAX_CH][GE_BANDS];
    BiquadState st_ls[GE_MAX_CH];
    BiquadState st_hs[GE_MAX_CH];
    BiquadState st_hp[GE_MAX_CH];
    BiquadState st_vocal[GE_MAX_CH];
    float cf_lp[2];
    float comp_env, comp_gain;
    float rms_env, agc_gain;
    float de_env[GE_MAX_CH];
    float df_lp[GE_MAX_CH];
    /* v4 audio-thread state */
    BiquadState st_vb_lp[GE_MAX_CH];
    BiquadState st_vb_hp[GE_MAX_CH];
    float vb_dc[GE_MAX_CH];
    BiquadState st_deq_lp[GE_MAX_CH];
    BiquadState st_deq_hp[GE_MAX_CH];
    float deq_env_l[GE_MAX_CH];
    float deq_env_h[GE_MAX_CH];
    float deq_gain_l[GE_MAX_CH];
    float deq_gain_h[GE_MAX_CH];
    float *rv_buf;            /* RV_MAX_CH * RV_SLOTS * RV_BUF_LEN */
    int rv_idx[RV_MAX_CH][RV_SLOTS];
    float rv_lp[RV_MAX_CH][4];
    float fft_ring[GE_FFT_N * 2];
    int fft_pos;
    BiquadState kw_st[2][2];
    double lufs_sq;
    int lufs_n;
    float lufs_hold;
    float tp_hold;
    float tp_last;
    /* v5 audio-thread state */
    BiquadState st_peq[GE_MAX_CH][PEQ_BANDS];
    BiquadState st_exc_hp[GE_MAX_CH];
    BiquadState st_exc_dc[GE_MAX_CH];
    BiquadState st_air[GE_MAX_CH];
    float ts_fast[GE_MAX_CH], ts_slow[GE_MAX_CH];
    BiquadState st_mb_lp[GE_MAX_CH];
    BiquadState st_mb_hp[GE_MAX_CH];
    float mb_env[3], mb_gain[3];
    float gate_env, gate_gain;
    int gate_hold_cnt;
    float lufs_gain;
    float *la_buf[2];
    int la_pos;
    float la_gain, la_peak, la_prev[2];
    BiquadState st_center_hp, st_center_lp;
    BiquadState st_ms_shp;
    BiquadState st_bm_lp[GE_MAX_CH];
    float surr_dly[2][GE_SURR_DLY_MAX];
    int surr_idx;
    BiquadState st_surr_lp[GE_MAX_CH];
    float rv_pd_buf[GE_RV_PD_MAX];
    int rv_pd_idx;
    BiquadState st_rv_lc;
    float lr_dly_buf[GE_MAX_CH][GE_LR_DLY_MAX];
    int lr_dly_idx;
    float spk_env, spk_gain;
    BiquadState st_spk_lp[GE_MAX_CH];
    int st_nch;
    int st_sr;
    atomic_int reset_req;
    int logged_first;

    /* metering (audio thread writes, watcher thread snapshots) */
    atomic_int m_peak_l;
    atomic_int m_peak_r;
    atomic_int m_rms;
    atomic_int m_gr;
    atomic_int m_clips;
    atomic_int m_lufs;   /* LUFS * 100 */
    atomic_int m_tp;     /* dBFS * 100 */
    atomic_int m_dr;     /* dB * 100 */
    atomic_int m_spec[GE_SPEC_BANDS]; /* 0..1000 */

    /* config file watcher */
    char conf_path[256];
    pthread_t watcher;
    atomic_int watch_run;
    int watch_started;
    long long file_mtime;
    long long file_size;
    int file_loaded;

    int32_t session_id;
    int32_t io_id;
} GlobalEqContext;

static const Biquad kIdentity = {1.f, 0.f, 0.f, 0.f, 0.f};

static float clampf(float v, float lo, float hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

static void compute_peaking(Biquad *bq, float f0, float gain_db, float q, int fs) {
    if (fabsf(gain_db) < 0.01f || fs <= 0) {
        *bq = kIdentity;
        return;
    }
    float A = powf(10.f, gain_db / 40.f);
    float w0 = 2.f * 3.14159265358979f * f0 / (float)fs;
    if (w0 <= 0.0001f || w0 >= 3.10f) {
        *bq = kIdentity;
        return;
    }
    float cw = cosf(w0);
    float sw = sinf(w0);
    float alpha = sw / (2.f * q);
    float b0 = 1.f + alpha * A;
    float b1 = -2.f * cw;
    float b2 = 1.f - alpha * A;
    float a0 = 1.f + alpha / A;
    float a1 = -2.f * cw;
    float a2 = 1.f - alpha / A;
    float inv = 1.f / a0;
    bq->b0 = b0 * inv;
    bq->b1 = b1 * inv;
    bq->b2 = b2 * inv;
    bq->a1 = a1 * inv;
    bq->a2 = a2 * inv;
}

/* RBJ low/high shelf biquad */
static void compute_shelf(Biquad *bq, float f0, float gain_db, int fs, int high) {
    if (fabsf(gain_db) < 0.01f || fs <= 0) {
        *bq = kIdentity;
        return;
    }
    float A = powf(10.f, gain_db / 40.f);
    float w0 = 2.f * 3.14159265358979f * f0 / (float)fs;
    if (w0 <= 0.0001f || w0 >= 3.10f) {
        *bq = kIdentity;
        return;
    }
    float cw = cosf(w0);
    float sw = sinf(w0);
    const float S = 0.8f;
    float alpha = sw * 0.5f * sqrtf((A + 1.f / A) * (1.f / S - 1.f) + 2.f);
    float sqA2a = 2.f * sqrtf(A) * alpha;
    float b0, b1, b2, a0, a1, a2;
    if (!high) {
        b0 = A * ((A + 1.f) - (A - 1.f) * cw + sqA2a);
        b1 = 2.f * A * ((A - 1.f) - (A + 1.f) * cw);
        b2 = A * ((A + 1.f) - (A - 1.f) * cw - sqA2a);
        a0 = (A + 1.f) + (A - 1.f) * cw + sqA2a;
        a1 = -2.f * ((A - 1.f) + (A + 1.f) * cw);
        a2 = (A + 1.f) + (A - 1.f) * cw - sqA2a;
    } else {
        b0 = A * ((A + 1.f) + (A - 1.f) * cw + sqA2a);
        b1 = -2.f * A * ((A - 1.f) + (A + 1.f) * cw);
        b2 = A * ((A + 1.f) + (A - 1.f) * cw - sqA2a);
        a0 = (A + 1.f) - (A - 1.f) * cw + sqA2a;
        a1 = 2.f * ((A - 1.f) - (A + 1.f) * cw);
        a2 = (A + 1.f) - (A - 1.f) * cw - sqA2a;
    }
    float inv = 1.f / a0;
    bq->b0 = b0 * inv;
    bq->b1 = b1 * inv;
    bq->b2 = b2 * inv;
    bq->a1 = a1 * inv;
    bq->a2 = a2 * inv;
}

/* RBJ 2nd order Butterworth high-pass */
static void compute_highpass(Biquad *bq, float f0, int fs) {
    if (f0 <= 0.f || fs <= 0) {
        *bq = kIdentity;
        return;
    }
    float w0 = 2.f * 3.14159265358979f * f0 / (float)fs;
    if (w0 <= 0.0001f || w0 >= 3.10f) {
        *bq = kIdentity;
        return;
    }
    float cw = cosf(w0);
    float sw = sinf(w0);
    float alpha = sw / (2.f * 0.70710678f);
    float b0 = (1.f + cw) * 0.5f;
    float b1 = -(1.f + cw);
    float b2 = (1.f + cw) * 0.5f;
    float a0 = 1.f + alpha;
    float a1 = -2.f * cw;
    float a2 = 1.f - alpha;
    float inv = 1.f / a0;
    bq->b0 = b0 * inv;
    bq->b1 = b1 * inv;
    bq->b2 = b2 * inv;
    bq->a1 = a1 * inv;
    bq->a2 = a2 * inv;
}

/* RBJ 2nd order low-pass */
static void compute_lowpass(Biquad *bq, float f0, float q, int fs) {
    if (f0 <= 0.f || fs <= 0) {
        *bq = kIdentity;
        return;
    }
    float w0 = 2.f * 3.14159265358979f * f0 / (float)fs;
    if (w0 <= 0.0001f || w0 >= 3.10f) {
        *bq = kIdentity;
        return;
    }
    float cw = cosf(w0);
    float sw = sinf(w0);
    float alpha = sw / (2.f * q);
    float b0 = (1.f - cw) * 0.5f;
    float b1 = 1.f - cw;
    float b2 = (1.f - cw) * 0.5f;
    float a0 = 1.f + alpha;
    float a1 = -2.f * cw;
    float a2 = 1.f - alpha;
    float inv = 1.f / a0;
    bq->b0 = b0 * inv;
    bq->b1 = b1 * inv;
    bq->b2 = b2 * inv;
    bq->a1 = a1 * inv;
    bq->a2 = a2 * inv;
}

/* RBJ notch (band-reject) */
static void compute_notch(Biquad *bq, float f0, float q, int fs) {
    if (f0 <= 0.f || fs <= 0) {
        *bq = kIdentity;
        return;
    }
    float w0 = 2.f * 3.14159265358979f * f0 / (float)fs;
    if (w0 <= 0.0001f || w0 >= 3.10f) {
        *bq = kIdentity;
        return;
    }
    float cw = cosf(w0);
    float sw = sinf(w0);
    float alpha = sw / (2.f * q);
    float b0 = 1.f, b1 = -2.f * cw, b2 = 1.f;
    float a0 = 1.f + alpha;
    float inv = 1.f / a0;
    bq->b0 = b0 * inv;
    bq->b1 = b1 * inv;
    bq->b2 = b2 * inv;
    bq->a1 = (-2.f * cw) * inv;
    bq->a2 = (1.f - alpha) * inv;
}

static int out_channel_count(uint32_t mask) {
    if (mask == 0) return 2;
    int n = __builtin_popcount(mask & 0x0FFFFFFFu);
    if (n <= 0) n = 2;
    if (n > GE_MAX_CH) n = GE_MAX_CH;
    return n;
}

static float time_coef(float ms, int sr) {
    if (ms < 0.1f) ms = 0.1f;
    float x = -1.f / (ms * 0.001f * (float)sr);
    float c = 1.f - expf(x);
    return clampf(c, 0.00001f, 1.f);
}

/* called with ctx->lock held */
static void recompute_params_locked(GlobalEqContext *ctx) {
    int cur = atomic_load_explicit(&ctx->p_idx, memory_order_relaxed);
    int nx = cur ^ 1;
    DspParams *P = &ctx->params[nx];
    memset(P, 0, sizeof(*P));

    int sr = (int)ctx->config.inputCfg.samplingRate;
    if (sr < 8000 || sr > 384000) sr = 48000;
    int fmt = (int)ctx->config.inputCfg.format;
    int nch = out_channel_count(ctx->config.inputCfg.channels);
    const EqSettings *S = &ctx->settings;

    P->sample_rate = sr;
    P->nch = nch;
    P->format = fmt;
    P->enabled = S->enabled ? 1 : 0;
    P->limiter = S->limiter ? 1 : 0;
    P->preamp_lin = powf(10.f, clampf(S->preamp_db, -30.f, 12.f) / 20.f);

    /* balance: -1 = all left, +1 = all right */
    float bal = clampf(S->balance, -1.f, 1.f);
    for (int c = 0; c < GE_MAX_CH; c++) P->ch_gain[c] = 1.f;
    if (nch >= 2) {
        P->ch_gain[0] = (bal > 0.f) ? (1.f - bal) : 1.f;
        P->ch_gain[1] = (bal < 0.f) ? (1.f + bal) : 1.f;
    }

    float ldb = clampf(S->limit_db, -24.f, 0.f);
    P->limit_lin = clampf(powf(10.f, ldb / 20.f), 0.05f, 1.0f);

    compute_shelf(&P->coef_ls, 120.f, clampf(S->low_shelf_db, -18.f, 18.f), sr, 0);
    compute_shelf(&P->coef_hs, 6000.f, clampf(S->high_shelf_db, -18.f, 18.f), sr, 1);

    uint32_t mask = 0;
    for (int b = 0; b < GE_BANDS; b++) {
        float g = clampf(S->band_db[b], -24.f, 24.f);
        compute_peaking(&P->coef[b], kBandFreq[b], g, kBandQ, sr);
        if (fabsf(g) >= 0.01f) mask |= (1u << b);
    }
    P->band_mask = mask;

    /* high-pass */
    float hp = clampf(S->highpass_hz, 0.f, 300.f);
    if (hp >= 10.f) {
        P->hp_on = 1;
        compute_highpass(&P->coef_hp, hp, sr);
    }

    /* vocal clarity */
    float vdb = clampf(S->vocal_db, 0.f, 9.f);
    if (vdb > 0.05f) {
        P->vocal_on = 1;
        compute_peaking(&P->coef_vocal, 2800.f, vdb, 1.0f, sr);
        P->vocal_deess = vdb / 9.f;
        P->hf_a = 1.f - expf(-2.f * 3.14159265358979f * 5000.f / (float)sr);
        P->de_a = time_coef(8.f, sr);
    }

    /* width / crossfeed */
    float width = clampf(S->width, 0.f, 2.f);
    if (fabsf(width - 1.f) > 0.01f) {
        P->width_on = 1;
        P->width = width;
    }
    float cf = clampf(S->crossfeed, 0.f, 1.f);
    if (cf > 0.01f) {
        P->cf_on = 1;
        P->cf_k = cf * 0.8f;
        P->cf_a = 1.f - expf(-2.f * 3.14159265358979f * 700.f / (float)sr);
    }

    /* compressor */
    if (S->comp_on) {
        P->comp_on = 1;
        P->comp_thr_lin = powf(10.f, clampf(S->comp_thresh_db, -40.f, 0.f) / 20.f);
        P->comp_ratio = clampf(S->comp_ratio, 1.f, 20.f);
        P->comp_atk = time_coef(clampf(S->comp_attack_ms, 1.f, 100.f), sr);
        P->comp_rel = time_coef(clampf(S->comp_release_ms, 20.f, 1000.f), sr);
    }

    /* loudness normalisation */
    if (S->agc_on) {
        P->agc_on = 1;
        P->agc_target_db = clampf(S->agc_target_db, -30.f, -8.f);
        P->agc_a = time_coef(250.f, sr);
    }

    /* v4: virtual bass (harmonics of <150Hz content) */
    float vb = clampf(S->virtual_bass, 0.f, 10.f);
    if (vb > 0.05f) {
        P->vb_on = 1;
        P->vb_gain = (vb / 10.f) * 1.15f;
        compute_lowpass(&P->coef_vb_lp, 150.f, 0.70710678f, sr);
        compute_highpass(&P->coef_vb_hp, 60.f, sr);
    }

    /* v4: two-band dynamic EQ (downward) on low (<150Hz) and high (>4kHz) */
    if (S->deq_on) {
        P->deq_on = 1;
        P->deq_thr_lin = powf(10.f, clampf(S->deq_thresh_db, -40.f, 0.f) / 20.f);
        P->deq_max_db = clampf(S->deq_max_db, 0.f, 18.f);
        P->deq_rel = time_coef(160.f, sr);
        compute_lowpass(&P->coef_deq_lp, 150.f, 0.70710678f, sr);
        compute_lowpass(&P->coef_deq_hp, 4000.f, 0.70710678f, sr);
    }

    /* v4: Schroeder reverb */
    float rvm = clampf(S->reverb_mix, 0.f, 1.f);
    if (rvm > 0.01f) {
        P->rv_on = 1;
        P->rv_mix = rvm;
        P->rv_fb = 0.62f + 0.34f * clampf(S->reverb_room, 0.f, 1.f);
        P->rv_damp = 0.18f + 0.30f * (1.f - clampf(S->reverb_room, 0.f, 1.f));
    }

    /* v5: 自由参数均衡 4 段（peaking / low shelf / high shelf / notch） */
    if (S->peq_on) {
        P->peq_on = 1;
        uint32_t pmask = 0;
        for (int b = 0; b < PEQ_BANDS; b++) {
            float f0 = clampf(S->peq_freq[b], 20.f, 20000.f);
            float q = clampf(S->peq_q[b], 0.3f, 8.f);
            float g = clampf(S->peq_gain_db[b], -18.f, 18.f);
            int ty = S->peq_type[b];
            if (ty == 1) compute_shelf(&P->coef_peq[b], f0, g, sr, 0);
            else if (ty == 2) compute_shelf(&P->coef_peq[b], f0, g, sr, 1);
            else if (ty == 3) compute_notch(&P->coef_peq[b], f0, q, sr);
            else compute_peaking(&P->coef_peq[b], f0, g, q, sr);
            if (ty == 3 || fabsf(g) >= 0.01f) pmask |= (1u << b);
        }
        P->peq_mask = pmask;
    }

    /* v5: 谐波激励器 */
    float excd = clampf(S->exc_drive, 0.f, 10.f);
    if (S->exc_on && excd > 0.05f) {
        P->exc_on = 1;
        P->exc_drive = 1.f + excd * 0.7f;
        P->exc_even = clampf(S->exc_even, 0.f, 1.f);
        P->exc_amt = 0.10f + 0.05f * excd; /* 0.15 .. 0.6 */
        compute_highpass(&P->coef_exc_hp, clampf(S->exc_freq_hz, 500.f, 6000.f), sr);
        compute_highpass(&P->coef_exc_dc, 60.f, sr);
    }

    /* v5: 空气感高频 */
    float air = clampf(S->air, 0.f, 10.f);
    if (S->air_on && air > 0.05f) {
        P->air_on = 1;
        compute_shelf(&P->coef_air, 9000.f, air * 0.8f, sr, 1);
    }

    /* v5: 瞬态整形器 */
    float tsa = clampf(S->ts_attack_db, -12.f, 12.f);
    float tss = clampf(S->ts_sustain_db, -12.f, 12.f);
    if (S->ts_on && (fabsf(tsa) > 0.05f || fabsf(tss) > 0.05f)) {
        P->ts_on = 1;
        P->ts_atk_gain = powf(10.f, tsa / 20.f);
        P->ts_sus_gain = powf(10.f, tss / 20.f);
        P->ts_fa = time_coef(0.6f, sr);
        P->ts_fr = time_coef(14.f, sr);
        P->ts_sa = time_coef(12.f, sr);
        P->ts_sr = time_coef(150.f, sr);
    }

    /* v5: 三段（低/中/高）独立压缩 */
    if (S->mb_on) {
        P->mb_on = 1;
        P->mb_thr_lin[0] = powf(10.f, clampf(S->mb_low_thresh_db, -40.f, 0.f) / 20.f);
        P->mb_thr_lin[1] = powf(10.f, clampf(S->mb_mid_thresh_db, -40.f, 0.f) / 20.f);
        P->mb_thr_lin[2] = powf(10.f, clampf(S->mb_high_thresh_db, -40.f, 0.f) / 20.f);
        P->mb_ratio[0] = clampf(S->mb_low_ratio, 1.f, 10.f);
        P->mb_ratio[1] = clampf(S->mb_mid_ratio, 1.f, 10.f);
        P->mb_ratio[2] = clampf(S->mb_high_ratio, 1.f, 10.f);
        P->mb_atk = time_coef(4.f, sr);
        P->mb_rel = time_coef(110.f, sr);
        compute_lowpass(&P->coef_mb_lp, 200.f, 0.70710678f, sr);
        compute_lowpass(&P->coef_mb_hp, 4000.f, 0.70710678f, sr);
    }

    /* v5: 噪声门 / 扩展器 */
    if (S->gate_on) {
        P->gate_on = 1;
        P->gate_thr_lin = powf(10.f, clampf(S->gate_thresh_db, -70.f, -20.f) / 20.f);
        P->gate_depth_lin = powf(10.f, -clampf(S->gate_depth_db, 0.f, 30.f) / 20.f);
        P->gate_atk = time_coef(2.f, sr);
        P->gate_rel = time_coef(clampf(S->gate_release_ms, 50.f, 500.f), sr);
        P->gate_hold = (int)(sr * 0.06f);
        if (P->gate_hold < 64) P->gate_hold = 64;
    }

    /* v5: LUFS 自适应响度 */
    if (S->lufs_on) {
        P->lufs_on = 1;
        P->lufs_target_db = clampf(S->lufs_target_db, -30.f, -8.f);
        P->lufs_alpha = time_coef(1500.f, sr);
    }

    /* v5: look-ahead 真峰值限幅 */
    float knee = clampf(S->limit_knee_db, 0.f, 12.f);
    P->limit_knee_db = knee;
    if (S->la_on) {
        P->la_on = 1;
        int len = sr / 500; /* 2ms */
        if (len < 32) len = 32;
        if (len > GE_LA_MAX - 8) len = GE_LA_MAX - 8;
        P->la_len = len;
        P->la_atk = clampf(2.2f / (float)len, 0.002f, 1.f);
        P->la_rel = time_coef(clampf(S->la_release_ms, 20.f, 500.f), sr);
    }

    /* v5: 中置提取 / 对话增强 */
    float cen = clampf(S->center, 0.f, 10.f);
    if (S->center_on && cen > 0.05f) {
        P->center_on = 1;
        P->center_gain = (cen / 10.f) * 0.9f;
        compute_highpass(&P->coef_center_hp, 250.f, sr);
        compute_lowpass(&P->coef_center_lp, 5000.f, 0.70710678f, sr);
    }

    /* v5: M/S 中侧独立处理 */
    if (S->ms_on) {
        P->ms_on = 1;
        P->ms_mid_lin = powf(10.f, clampf(S->ms_mid_db, -12.f, 12.f) / 20.f);
        P->ms_side_lin = powf(10.f, clampf(S->ms_side_db, -12.f, 12.f) / 20.f);
        float shp = clampf(S->ms_side_hp_hz, 0.f, 500.f);
        if (shp >= 10.f) {
            P->ms_side_hp_on = 1;
            compute_highpass(&P->coef_ms_shp, shp, sr);
        }
    }

    /* v5: 低音合单 */
    if (S->bassmono_on) {
        P->bm_on = 1;
        compute_lowpass(&P->coef_bm_lp, clampf(S->bassmono_hz, 60.f, 300.f), 0.70710678f, sr);
    }

    /* v5: 虚拟环绕（ITD 延时 + 头影低通交叉馈送） */
    float surr = clampf(S->surround, 0.f, 10.f);
    if (surr > 0.05f) {
        P->surr_on = 1;
        float k = (surr / 10.f) * 0.75f;
        P->surr_k = k;
        P->surr_norm = 1.f / (1.f + 0.55f * k);
        int d = (int)(sr * 0.00038f); /* ~0.38ms 耳间时间差 */
        if (d < 1) d = 1;
        if (d > GE_SURR_DLY_MAX - 2) d = GE_SURR_DLY_MAX - 2;
        P->surr_delay = d;
        compute_lowpass(&P->coef_surr_lp, 3500.f, 0.70710678f, sr);
    }

    /* v5: 混响空间 / 预延迟 / 混响低切 */
    {
        static const float kSpScale[4] = {0.62f, 1.00f, 1.32f, 1.62f};
        static const float kSpFb0[4] = {0.55f, 0.70f, 0.80f, 0.78f};
        static const float kSpFbSpan[4] = {0.16f, 0.15f, 0.12f, 0.14f};
        static const float kSpDamp[4] = {0.42f, 0.34f, 0.28f, 0.30f};
        int sp = S->rv_space;
        if (sp < 0) sp = 0;
        if (sp > 3) sp = 3;
        P->rv_space = sp;
        P->rv_scale = kSpScale[sp];
        P->rv_fb = clampf(kSpFb0[sp] + kSpFbSpan[sp] * clampf(S->reverb_room, 0.f, 1.f), 0.3f, 0.94f);
        P->rv_damp = clampf(kSpDamp[sp] - 0.10f * clampf(S->reverb_room, 0.f, 1.f), 0.05f, 0.6f);
        int pd = (int)(clampf(S->rv_predelay_ms, 0.f, 80.f) * 0.001f * (float)sr);
        if (pd > GE_RV_PD_MAX - 2) pd = GE_RV_PD_MAX - 2;
        P->rv_pd_samples = pd;
        float lc = clampf(S->rv_lowcut_hz, 0.f, 1000.f);
        if (lc >= 20.f) {
            P->rv_lowcut_on = 1;
            compute_highpass(&P->coef_rv_lc, lc, sr);
        }
    }

    /* v5: 左右独立增益与延时 */
    P->lr_gain[0] = powf(10.f, clampf(S->lr_gain_l_db, -6.f, 6.f) / 20.f);
    P->lr_gain[1] = powf(10.f, clampf(S->lr_gain_r_db, -6.f, 6.f) / 20.f);
    P->lr_delay[0] = (int)(clampf(S->lr_delay_l_ms, 0.f, 5.f) * 0.001f * (float)sr);
    P->lr_delay[1] = (int)(clampf(S->lr_delay_r_ms, 0.f, 5.f) * 0.001f * (float)sr);
    if (P->lr_delay[0] > GE_LR_DLY_MAX - 2) P->lr_delay[0] = GE_LR_DLY_MAX - 2;
    if (P->lr_delay[1] > GE_LR_DLY_MAX - 2) P->lr_delay[1] = GE_LR_DLY_MAX - 2;

    /* v5: 扬声器保护联动 */
    float spk = clampf(S->spk_protect, 0.f, 10.f);
    if (spk > 0.05f) {
        P->spk_on = 1;
        float amt = spk / 10.f;
        P->spk_thr_lin = 0.50f * (1.f - 0.55f * amt);
        P->spk_ratio = 1.f + 5.f * amt;
        P->spk_rel = time_coef(120.f, sr);
        compute_lowpass(&P->coef_spk_lp, 120.f, 0.70710678f, sr);
        if (P->vb_on) P->vb_gain *= (1.f - 0.35f * amt);
    }

    /* K-weighting approximation for LUFS meter */
    compute_shelf(&P->kw_shelf, 1681.f, 4.0f, sr, 1);
    compute_highpass(&P->kw_hp, 38.f, sr);

    atomic_store_explicit(&ctx->p_idx, nx, memory_order_release);
}

static inline int bq_is_identity(const Biquad *q) {
    return q->b0 == 1.f && q->b1 == 0.f && q->b2 == 0.f;
}

static inline float bq_run(const Biquad *q, BiquadState *s, float x) {
    float y = q->b0 * x + s->z1;
    s->z1 = q->b1 * x - q->a1 * y + s->z2;
    s->z2 = q->b2 * x - q->a2 * y;
    return y;
}

static inline float soft_limit(float x, float t) {
    if (x > t) {
        x = t + (1.f - t) * tanhf((x - t) / (1.f - t));
    } else if (x < -t) {
        x = -t + (1.f - t) * tanhf((x + t) / (1.f - t));
    }
    return x;
}

/* v5: soft-knee limiter stage */
static inline float limit_sample(float x, float t, float knee_db) {
    if (knee_db <= 0.02f) return soft_limit(x, t);
    float ax = fabsf(x);
    float thr_db = 20.f * log10f(t);
    float lvl_db = 20.f * log10f(ax + 1e-9f);
    float over = lvl_db - thr_db;
    float half = knee_db * 0.5f;
    if (over <= -half) return x;
    float gr;
    if (over >= half) gr = over;
    else {
        float u = over + half;
        gr = (u * u) / (2.f * knee_db);
    }
    if (gr > 0.f) x *= powf(10.f, -gr / 20.f);
    if (fabsf(x) > t) x = soft_limit(x, t);
    return x;
}

/* v5: look-ahead true-peak limiter (2ms delay line, stereo linked) */
static inline void la_process(GlobalEqContext *ctx, const DspParams *P, float *x, int nch) {
    if (ctx->la_buf[0] == NULL) return;
    float pk = 0.f;
    for (int c = 0; c < nch && c < 2; c++) {
        float a = fabsf(x[c]);
        if (a > pk) pk = a;
        float mid = 0.5f * (ctx->la_prev[c] + x[c]);
        if (fabsf(mid) > pk) pk = fabsf(mid);
    }
    int len = P->la_len;
    if (len < 8) len = 8;
    float decay = 1.f - 1.f / (float)(len > 4 ? len : 4);
    ctx->la_peak *= decay;
    if (pk > ctx->la_peak) ctx->la_peak = pk;
    float ceiling = P->limit_lin * 0.985f;
    float des = 1.f;
    if (ctx->la_peak > ceiling && ctx->la_peak > 1e-6f) {
        des = ceiling / ctx->la_peak;
        if (des < 0.05f) des = 0.05f;
    }
    float gcoef = des < ctx->la_gain ? P->la_atk : P->la_rel;
    ctx->la_gain += gcoef * (des - ctx->la_gain);
    int wpos = ctx->la_pos;
    float y[GE_MAX_CH];
    for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
        if (c < 2) {
            float *b = ctx->la_buf[c];
            b[wpos] = x[c];
            int rpos = wpos - len;
            if (rpos < 0) rpos += GE_LA_MAX;
            y[c] = b[rpos] * ctx->la_gain;
            ctx->la_prev[c] = x[c];
        } else {
            y[c] = x[c] * ctx->la_gain;
        }
    }
    for (int c = 0; c < nch && c < GE_MAX_CH; c++) x[c] = y[c];
    ctx->la_pos = (wpos + 1 >= GE_LA_MAX) ? 0 : wpos + 1;
}

/* per-frame full chain; writes processed channels back into x[] */
static void process_frame(GlobalEqContext *ctx, const DspParams *P, float *x, int nch,
                          float *min_dyn_gain) {
    const float pre = P->preamp_lin;
    const bool ls_on = !bq_is_identity(&P->coef_ls);
    const bool hs_on = !bq_is_identity(&P->coef_hs);
    const bool vocal_on = P->vocal_on;
    const uint32_t mask = P->band_mask;

    /* v5: L/R independent gain trim + delay (for fixing channel imbalance) */
    if (P->lr_delay[0] > 0 || P->lr_delay[1] > 0 ||
        fabsf(P->lr_gain[0] - 1.f) > 1e-4f || fabsf(P->lr_gain[1] - 1.f) > 1e-4f) {
        int pos = ctx->lr_dly_idx;
        for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
            float v = x[c] * (c < 2 ? P->lr_gain[c] : 1.f);
            int d = (c < 2) ? P->lr_delay[c] : 0;
            if (d > 0) {
                float *b = ctx->lr_dly_buf[c];
                b[pos] = v;
                int r = pos - d;
                if (r < 0) r += GE_LR_DLY_MAX;
                v = b[r];
            }
            x[c] = v;
        }
        ctx->lr_dly_idx++;
        if (ctx->lr_dly_idx >= GE_LR_DLY_MAX) ctx->lr_dly_idx = 0;
    }

    /* v5: noise gate / expander (stereo linked, with 60ms hold) */
    if (P->gate_on) {
        float det = 0.f;
        for (int c = 0; c < nch; c++) {
            float a = fabsf(x[c]);
            if (a > det) det = a;
        }
        float ecoef = det > ctx->gate_env ? P->gate_atk : P->gate_rel;
        ctx->gate_env += ecoef * (det - ctx->gate_env);
        if (ctx->gate_env > P->gate_thr_lin) ctx->gate_hold_cnt = P->gate_hold;
        else if (ctx->gate_hold_cnt > 0) ctx->gate_hold_cnt--;
        float tg = (ctx->gate_env > P->gate_thr_lin || ctx->gate_hold_cnt > 0) ? 1.f : P->gate_depth_lin;
        float gcoef = tg < ctx->gate_gain ? P->gate_atk : P->gate_rel;
        ctx->gate_gain += gcoef * (tg - ctx->gate_gain);
        for (int c = 0; c < nch; c++) x[c] *= ctx->gate_gain;
    }

    for (int c = 0; c < nch; c++) {
        float v = x[c] * pre * P->ch_gain[c];
        if (P->hp_on) v = bq_run(&P->coef_hp, &ctx->st_hp[c], v);
        if (ls_on) v = bq_run(&P->coef_ls, &ctx->st_ls[c], v);
        if (mask) {
            BiquadState *st = ctx->st[c];
            for (int b = 0; b < GE_BANDS; b++) {
                if (!(mask & (1u << b))) continue;
                v = bq_run(&P->coef[b], &st[b], v);
            }
        }
        if (hs_on) v = bq_run(&P->coef_hs, &ctx->st_hs[c], v);
        /* v5: 4-band free parametric EQ */
        if (P->peq_on && P->peq_mask) {
            for (int b = 0; b < PEQ_BANDS; b++) {
                if (P->peq_mask & (1u << b)) v = bq_run(&P->coef_peq[b], &ctx->st_peq[c][b], v);
            }
        }
        if (vocal_on) {
            v = bq_run(&P->coef_vocal, &ctx->st_vocal[c], v);
            if (P->vocal_deess > 0.01f) {
                float lp = ctx->df_lp[c] + P->hf_a * (v - ctx->df_lp[c]);
                ctx->df_lp[c] = lp;
                float hf = v - lp;
                float env = ctx->de_env[c] + P->de_a * (fabsf(hf) - ctx->de_env[c]);
                ctx->de_env[c] = env;
                if (env > 0.06f) {
                    float over = env / 0.06f - 1.f;
                    float red = 1.f / (1.f + P->vocal_deess * 1.5f * over);
                    if (red < 0.25f) red = 0.25f;
                    v *= red;
                }
            }
        }
        /* v5: harmonic exciter (odd via tanh residual, even via squared band) */
        if (P->exc_on) {
            float z = bq_run(&P->coef_exc_hp, &ctx->st_exc_hp[c], v);
            float u = z * P->exc_drive;
            float odd = tanhf(u) - u * 0.85f;
            float sq = u * u;
            sq = bq_run(&P->coef_exc_dc, &ctx->st_exc_dc[c], sq);
            float h = (1.f - P->exc_even) * odd + P->exc_even * sq * 0.6f;
            v += h * P->exc_amt;
        }
        /* v5: air shelf (>9kHz) */
        if (P->air_on) v = bq_run(&P->coef_air, &ctx->st_air[c], v);
        /* v5: transient shaper (dual envelope) */
        if (P->ts_on) {
            float a = fabsf(v);
            float f = ctx->ts_fast[c], s = ctx->ts_slow[c];
            f += (a > f ? P->ts_fa : P->ts_fr) * (a - f);
            s += (a > s ? P->ts_sa : P->ts_sr) * (a - s);
            ctx->ts_fast[c] = f;
            ctx->ts_slow[c] = s;
            float r = (f - s) / (s + 0.02f);
            if (r > 1.f) r = 1.f;
            if (r < -1.f) r = -1.f;
            if (r > 0.f) v *= 1.f + r * (P->ts_atk_gain - 1.f);
            else v *= 1.f + (-r) * (P->ts_sus_gain - 1.f);
        }
        /* v4: virtual bass — harmonics generated from low-passed content */
        if (P->vb_on) {
            float low = bq_run(&P->coef_vb_lp, &ctx->st_vb_lp[c], v);
            float h = low * fabsf(low);
            float hh = bq_run(&P->coef_vb_hp, &ctx->st_vb_hp[c], h);
            v += hh * P->vb_gain;
        }
        /* v4: two-band downward dynamic EQ (low <150Hz / high >4kHz) */
        if (P->deq_on) {
            float low = bq_run(&P->coef_deq_lp, &ctx->st_deq_lp[c], v);
            float lp4 = bq_run(&P->coef_deq_hp, &ctx->st_deq_hp[c], v);
            float high = v - lp4;
            float mid = v - low - high;
            float el = ctx->deq_env_l[c];
            float al = fabsf(low) > el ? 0.02f : P->deq_rel;
            el += al * (fabsf(low) - el);
            ctx->deq_env_l[c] = el;
            float gl = 1.f;
            if (el > P->deq_thr_lin && el > 1e-7f) {
                float red = 20.f * log10f(el / P->deq_thr_lin) * 0.75f; /* 4:1 */
                if (red > P->deq_max_db) red = P->deq_max_db;
                gl = powf(10.f, -red / 20.f);
            }
            ctx->deq_gain_l[c] += P->deq_rel * (gl - ctx->deq_gain_l[c]);
            float eh = ctx->deq_env_h[c];
            float ah = fabsf(high) > eh ? 0.02f : P->deq_rel;
            eh += ah * (fabsf(high) - eh);
            ctx->deq_env_h[c] = eh;
            float gh = 1.f;
            if (eh > P->deq_thr_lin && eh > 1e-7f) {
                float red = 20.f * log10f(eh / P->deq_thr_lin) * 0.75f;
                if (red > P->deq_max_db) red = P->deq_max_db;
                gh = powf(10.f, -red / 20.f);
            }
            ctx->deq_gain_h[c] += P->deq_rel * (gh - ctx->deq_gain_h[c]);
            v = low * ctx->deq_gain_l[c] + mid + high * ctx->deq_gain_h[c];
        }
        x[c] = v;
    }

    /* v5: center channel extraction / dialogue & footstep boost */
    if (P->center_on && nch >= 2) {
        float m = 0.5f * (x[0] + x[1]);
        float band = bq_run(&P->coef_center_hp, &ctx->st_center_hp, m);
        band = bq_run(&P->coef_center_lp, &ctx->st_center_lp, band);
        x[0] += P->center_gain * band;
        x[1] += P->center_gain * band;
    }
    /* v5: M/S independent processing */
    if (P->ms_on && nch >= 2) {
        float m = 0.5f * (x[0] + x[1]) * P->ms_mid_lin;
        float s = 0.5f * (x[0] - x[1]);
        if (P->ms_side_hp_on) s = bq_run(&P->coef_ms_shp, &ctx->st_ms_shp, s);
        s *= P->ms_side_lin;
        x[0] = m + s;
        x[1] = m - s;
    }
    /* v5: bass mono maker */
    if (P->bm_on && nch >= 2) {
        float l0 = bq_run(&P->coef_bm_lp, &ctx->st_bm_lp[0], x[0]);
        float l1 = bq_run(&P->coef_bm_lp, &ctx->st_bm_lp[1], x[1]);
        float common = 0.5f * (l0 + l1);
        x[0] = x[0] - l0 + common;
        x[1] = x[1] - l1 + common;
    }
    /* v5: virtual surround (ITD + head-shadow LPF crossfeed) */
    if (P->surr_on && nch >= 2) {
        int pos = ctx->surr_idx;
        float in0 = x[0], in1 = x[1];
        ctx->surr_dly[0][pos] = in0;
        ctx->surr_dly[1][pos] = in1;
        int r = pos - P->surr_delay;
        if (r < 0) r += GE_SURR_DLY_MAX;
        float oL = ctx->surr_dly[0][r];
        float oR = ctx->surr_dly[1][r];
        float cL = bq_run(&P->coef_surr_lp, &ctx->st_surr_lp[0], oR);
        float cR = bq_run(&P->coef_surr_lp, &ctx->st_surr_lp[1], oL);
        x[0] = (in0 + P->surr_k * cL) * P->surr_norm;
        x[1] = (in1 + P->surr_k * cR) * P->surr_norm;
        ctx->surr_idx = (pos + 1 >= GE_SURR_DLY_MAX) ? 0 : pos + 1;
    }

    /* stereo width + crossfeed */
    if (nch >= 2) {
        if (P->width_on) {
            float m = 0.5f * (x[0] + x[1]);
            float s = 0.5f * (x[0] - x[1]) * P->width;
            x[0] = m + s;
            x[1] = m - s;
        }
        if (P->cf_on) {
            ctx->cf_lp[0] += P->cf_a * (x[1] - ctx->cf_lp[0]);
            ctx->cf_lp[1] += P->cf_a * (x[0] - ctx->cf_lp[1]);
            float k = P->cf_k;
            float g = 1.f / (1.f + k);
            x[0] = (x[0] + k * ctx->cf_lp[0]) * g;
            x[1] = (x[1] + k * ctx->cf_lp[1]) * g;
        }
    }

    /* v4: light Schroeder reverb (4 combs + 2 allpass, 2 channels) */
    if (P->rv_on && ctx->rv_buf != NULL) {
        static const int kComb[4] = {1116, 1188, 1277, 1356};
        static const int kAp[2] = {556, 441};
        float sc = ((float)P->sample_rate / 48000.f) * (P->rv_scale > 0.05f ? P->rv_scale : 1.f);
        if (sc < 0.25f) sc = 0.25f;
        int comb_len[4], ap_len[2];
        for (int i = 0; i < 4; i++) {
            comb_len[i] = (int)(kComb[i] * sc);
            if (comb_len[i] < 32) comb_len[i] = 32;
            if (comb_len[i] > RV_BUF_LEN - 2) comb_len[i] = RV_BUF_LEN - 2;
        }
        for (int i = 0; i < 2; i++) {
            ap_len[i] = (int)(kAp[i] * sc);
            if (ap_len[i] < 16) ap_len[i] = 16;
            if (ap_len[i] > RV_BUF_LEN - 2) ap_len[i] = RV_BUF_LEN - 2;
        }
        float send = 0.f;
        for (int c = 0; c < nch; c++) send += x[c];
        send /= (float)nch;
        if (P->rv_lowcut_on) send = bq_run(&P->coef_rv_lc, &ctx->st_rv_lc, send);
        if (P->rv_pd_samples > 0) {
            int pdi = ctx->rv_pd_idx;
            ctx->rv_pd_buf[pdi] = send;
            int rd = pdi - P->rv_pd_samples;
            if (rd < 0) rd += GE_RV_PD_MAX;
            send = ctx->rv_pd_buf[rd];
            ctx->rv_pd_idx = (pdi + 1 >= GE_RV_PD_MAX) ? 0 : pdi + 1;
        }
        int nrv = nch >= 2 ? 2 : 1;
        float wet[2] = {0.f, 0.f};
        for (int c = 0; c < nrv && c < RV_MAX_CH; c++) {
            float w = 0.f;
            float in = send * 0.35f;
            for (int s = 0; s < 4; s++) {
                float *buf = ctx->rv_buf + ((size_t)c * RV_SLOTS + s) * RV_BUF_LEN;
                int idx = ctx->rv_idx[c][s];
                float y = buf[idx];
                ctx->rv_lp[c][s] = y * (1.f - P->rv_damp) + ctx->rv_lp[c][s] * P->rv_damp;
                buf[idx] = in + ctx->rv_lp[c][s] * P->rv_fb;
                if (++idx >= comb_len[s]) idx = 0;
                ctx->rv_idx[c][s] = idx;
                w += y;
            }
            w *= 0.25f;
            for (int a = 0; a < 2; a++) {
                float *buf = ctx->rv_buf + ((size_t)c * RV_SLOTS + 4 + a) * RV_BUF_LEN;
                int idx = ctx->rv_idx[c][4 + a];
                float bo = buf[idx];
                float y = -w + bo;
                buf[idx] = w + bo * 0.5f;
                if (++idx >= ap_len[a]) idx = 0;
                ctx->rv_idx[c][4 + a] = idx;
                w = y;
            }
            wet[c] = w;
        }
        float dry = 1.f - 0.35f * P->rv_mix;
        for (int c = 0; c < nch; c++) {
            float w = (c < RV_MAX_CH) ? wet[c] : wet[0];
            x[c] = x[c] * dry + w * P->rv_mix;
        }
    }

    /* v5: 3-band compressor (low <200Hz / mid / high >4kHz) */
    if (P->mb_on) {
        float lo[GE_MAX_CH], mi[GE_MAX_CH], hi[GE_MAX_CH];
        float mx[3] = {0.f, 0.f, 0.f};
        for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
            float l = bq_run(&P->coef_mb_lp, &ctx->st_mb_lp[c], x[c]);
            float lp4 = bq_run(&P->coef_mb_hp, &ctx->st_mb_hp[c], x[c]);
            float h = x[c] - lp4;
            float m = x[c] - l - h;
            lo[c] = l; mi[c] = m; hi[c] = h;
            float a0 = fabsf(l), a1 = fabsf(m), a2 = fabsf(h);
            if (a0 > mx[0]) mx[0] = a0;
            if (a1 > mx[1]) mx[1] = a1;
            if (a2 > mx[2]) mx[2] = a2;
        }
        for (int b = 0; b < 3; b++) {
            float e = ctx->mb_env[b];
            e += (mx[b] > e ? P->mb_atk : P->mb_rel) * (mx[b] - e);
            ctx->mb_env[b] = e;
            float tg = 1.f;
            if (e > P->mb_thr_lin[b] && e > 1e-7f) {
                tg = powf(e / P->mb_thr_lin[b], 1.f / P->mb_ratio[b] - 1.f);
            }
            float gc = tg < ctx->mb_gain[b] ? P->mb_atk : P->mb_rel;
            ctx->mb_gain[b] += gc * (tg - ctx->mb_gain[b]);
        }
        for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
            x[c] = lo[c] * ctx->mb_gain[0] + mi[c] * ctx->mb_gain[1] + hi[c] * ctx->mb_gain[2];
        }
    }

    /* v5: speaker protection — dynamic low-band control (<120Hz) */
    if (P->spk_on) {
        float lo[GE_MAX_CH];
        float det = 0.f;
        for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
            lo[c] = bq_run(&P->coef_spk_lp, &ctx->st_spk_lp[c], x[c]);
            float a = fabsf(lo[c]);
            if (a > det) det = a;
        }
        float ecoef = det > ctx->spk_env ? time_coef(3.f, P->sample_rate) : P->spk_rel;
        ctx->spk_env += ecoef * (det - ctx->spk_env);
        float tg = 1.f;
        if (ctx->spk_env > P->spk_thr_lin && ctx->spk_env > 1e-7f) {
            tg = powf(ctx->spk_env / P->spk_thr_lin, 1.f / P->spk_ratio - 1.f);
        }
        float gc = tg < ctx->spk_gain ? P->mb_atk : P->spk_rel;
        ctx->spk_gain += gc * (tg - ctx->spk_gain);
        for (int c = 0; c < nch && c < GE_MAX_CH; c++) {
            x[c] = lo[c] * ctx->spk_gain + (x[c] - lo[c]);
        }
    }

    /* dynamics: compressor (stereo linked) */
    float gain = 1.f;
    if (P->comp_on) {
        float det = fabsf(x[0]);
        for (int c = 1; c < nch; c++) {
            float a = fabsf(x[c]);
            if (a > det) det = a;
        }
        float coef = det > ctx->comp_env ? P->comp_atk : P->comp_rel;
        ctx->comp_env += coef * (det - ctx->comp_env);
        float tg = 1.f;
        if (ctx->comp_env > P->comp_thr_lin && ctx->comp_env > 1e-7f) {
            tg = powf(ctx->comp_env / P->comp_thr_lin, 1.f / P->comp_ratio - 1.f);
        }
        float gcoef = tg < ctx->comp_gain ? P->comp_atk : P->comp_rel;
        ctx->comp_gain += gcoef * (tg - ctx->comp_gain);
        gain *= ctx->comp_gain;
    }

    /* loudness normalisation: slow RMS AGC */
    if (P->agc_on) {
        float p = 0.f;
        for (int c = 0; c < nch; c++) p += x[c] * x[c];
        p /= (float)nch;
        ctx->rms_env += P->agc_a * (p - ctx->rms_env);
        float target = ctx->agc_gain;
        if (ctx->rms_env > 1e-9f) {
            float cur_db = 10.f * log10f(ctx->rms_env);
            float want_db = clampf(P->agc_target_db - cur_db, -12.f, 12.f);
            target = powf(10.f, want_db / 20.f);
        }
        ctx->agc_gain += P->agc_a * (target - ctx->agc_gain);
        gain *= ctx->agc_gain;
    }

    /* v5: LUFS auto loudness — slow gain match towards target LUFS using measured value */
    if (P->lufs_on) {
        float want = ctx->lufs_gain;
        if (ctx->lufs_hold > -50.f && ctx->lufs_hold < 0.f) {
            float diff = clampf(P->lufs_target_db - ctx->lufs_hold, -12.f, 12.f);
            want = powf(10.f, diff / 20.f);
        }
        ctx->lufs_gain += P->lufs_alpha * (want - ctx->lufs_gain);
        gain *= ctx->lufs_gain;
    }

    if (gain < *min_dyn_gain) *min_dyn_gain = gain;
    if (gain != 1.f) {
        for (int c = 0; c < nch; c++) x[c] *= gain;
    }
}

/* v4 metering per output frame: FFT ring, K-weighted loudness energy, true peak */
static void meter_feed(GlobalEqContext *ctx, const DspParams *P, const float *x, int nch) {
    float mono = x[0];
    if (nch >= 2) mono = 0.5f * (x[0] + x[1]);
    ctx->fft_ring[(ctx->fft_pos) & (GE_FFT_N - 1)] = mono;
    ctx->fft_pos++;

    float pk = 0.f;
    for (int c = 0; c < nch && c < 2; c++) {
        float a = fabsf(x[c]);
        if (a > pk) pk = a;
        float mid = fabsf(0.5f * (ctx->tp_last + x[c])); /* inter-sample estimate */
        if (mid > pk) pk = mid;
        float w = bq_run(&P->kw_shelf, &ctx->kw_st[c][0], x[c]);
        w = bq_run(&P->kw_hp, &ctx->kw_st[c][1], w);
        ctx->lufs_sq += (double)w * (double)w;
    }
    ctx->tp_last = x[0];
    if (pk > ctx->tp_hold) ctx->tp_hold = pk;

    ctx->lufs_n++;
    int need = (int)(P->sample_rate * 0.4f);
    if (need < 1000) need = 1000;
    if (ctx->lufs_n >= need) {
        double mean = ctx->lufs_sq / ((double)ctx->lufs_n * (double)(nch < 1 ? 1 : nch));
        float l = (float)(-0.691 + 10.0 * log10(mean + 1e-12));
        ctx->lufs_hold = clampf(l, -70.f, 3.f);
        ctx->lufs_sq = 0.0;
        ctx->lufs_n = 0;
    }
}

/* in-place radix-2 FFT, n must be power of two */
static void fft_radix2(float *re, float *im, int n) {
    int j = 0;
    for (int i = 1; i < n; i++) {
        int bit = n >> 1;
        while (j & bit) {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if (i < j) {
            float tr = re[i]; re[i] = re[j]; re[j] = tr;
            float ti = im[i]; im[i] = im[j]; im[j] = ti;
        }
    }
    for (int len = 2; len <= n; len <<= 1) {
        float ang = -2.f * 3.14159265358979f / (float)len;
        float wr = cosf(ang), wi = sinf(ang);
        for (int i = 0; i < n; i += len) {
            float cr = 1.f, ci = 0.f;
            for (int k = 0; k < len / 2; k++) {
                float ur = re[i + k], ui = im[i + k];
                float vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci;
                float vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr;
                re[i + k] = ur + vr;
                im[i + k] = ui + vi;
                re[i + k + len / 2] = ur - vr;
                im[i + k + len / 2] = ui - vi;
                float ncr = cr * wr - ci * wi;
                ci = cr * wi + ci * wr;
                cr = ncr;
            }
        }
    }
}

static void analyze_publish(GlobalEqContext *ctx, const DspParams *P) {
    int n = GE_FFT_N;
    float re[GE_FFT_N], im[GE_FFT_N];
    int start = ctx->fft_pos & (n - 1);
    for (int i = 0; i < n; i++) {
        float w = 0.5f - 0.5f * cosf(2.f * 3.14159265358979f * (float)i / (float)(n - 1));
        re[i] = ctx->fft_ring[(start + i) & (n - 1)] * w;
        im[i] = 0.f;
    }
    fft_radix2(re, im, n);
    float fs = (float)P->sample_rate;
    for (int b = 0; b < GE_SPEC_BANDS; b++) {
        float f0 = 20.f * powf(1000.f, (float)b / (float)GE_SPEC_BANDS);
        float f1 = 20.f * powf(1000.f, (float)(b + 1) / (float)GE_SPEC_BANDS);
        int k0 = (int)(f0 * (float)n / fs);
        int k1 = (int)(f1 * (float)n / fs);
        if (k0 < 1) k0 = 1;
        if (k1 <= k0) k1 = k0 + 1;
        if (k1 > n / 2) k1 = n / 2;
        float sum = 0.f;
        int cnt = 0;
        for (int k = k0; k < k1 && k <= n / 2; k++) {
            sum += sqrtf(re[k] * re[k] + im[k] * im[k]);
            cnt++;
        }
        float mag = cnt > 0 ? sum / (float)cnt : 0.f;
        float norm = mag / ((float)n * 0.25f); /* Hann window scaling */
        float db = 20.f * log10f(norm + 1e-7f);
        float v = clampf((db + 72.f) / 72.f, 0.f, 1.f);
        atomic_store_explicit(&ctx->m_spec[b], (int)(v * 1000.f), memory_order_relaxed);
    }
    float tp_db = 20.f * log10f(ctx->tp_hold + 1e-9f);
    if (tp_db < -90.f) tp_db = -90.f;
    float lufs = ctx->lufs_hold;
    float dr = tp_db - lufs;
    if (dr < 0.f) dr = 0.f;
    atomic_store_explicit(&ctx->m_lufs, (int)(lufs * 100.f), memory_order_relaxed);
    atomic_store_explicit(&ctx->m_tp, (int)(tp_db * 100.f), memory_order_relaxed);
    atomic_store_explicit(&ctx->m_dr, (int)(dr * 100.f), memory_order_relaxed);
    ctx->tp_hold *= 0.985f;
}

/* process interleaved buffers, both f32 and s16 */
static void dsp_process(GlobalEqContext *ctx, const DspParams *P, const void *in, void *out,
                        size_t frames, int accumulate) {
    const int nch = P->nch;
    const int lim = P->limiter;
    const float limt = P->limit_lin;
    float x[GE_MAX_CH];

    if (!P->enabled) {
        size_t n = frames * (size_t)nch;
        if (P->format == GE_FORMAT_PCM_FLOAT) {
            const float *fi = (const float *)in;
            float *fo = (float *)out;
            if (accumulate) {
                for (size_t i = 0; i < n; i++) fo[i] += fi[i];
            } else if (out != in) {
                memcpy(fo, fi, n * sizeof(float));
            }
        } else {
            const int16_t *fi = (const int16_t *)in;
            int16_t *fo = (int16_t *)out;
            if (accumulate) {
                for (size_t i = 0; i < n; i++) {
                    int v = (int)fo[i] + (int)fi[i];
                    if (v > 32767) v = 32767;
                    if (v < -32768) v = -32768;
                    fo[i] = (int16_t)v;
                }
            } else if (out != in) {
                memcpy(fo, fi, n * sizeof(int16_t));
            }
        }
        return;
    }

    if (in == out) accumulate = 0;

    float peak_l = 0.f, peak_r = 0.f, sum_sq = 0.f;
    float min_gain = 1.f;
    int clips = 0;

    if (P->format == GE_FORMAT_PCM_FLOAT) {
        const float *fi = (const float *)in;
        float *fo = (float *)out;
        for (size_t f = 0; f < frames; f++) {
            const float *fin = fi + f * (size_t)nch;
            float *fout = fo + f * (size_t)nch;
            for (int c = 0; c < nch; c++) x[c] = fin[c];
            process_frame(ctx, P, x, nch, &min_gain);
            if (P->la_on) la_process(ctx, P, x, nch);
            float a0 = 0.f, a1 = 0.f;
            for (int c = 0; c < nch; c++) {
                float v = x[c];
                if (lim) {
                    if (fabsf(v) > limt) clips++;
                    v = limit_sample(v, limt, P->limit_knee_db);
                }
                sum_sq += v * v;
                x[c] = v;
                if (c == 0) a0 = fabsf(v); else if (c == 1) a1 = fabsf(v);
                if (accumulate) fout[c] += v; else fout[c] = v;
            }
            meter_feed(ctx, P, x, nch);
            if (a0 > peak_l) peak_l = a0;
            if (a1 > peak_r) peak_r = a1;
            if (nch == 1 && a0 > peak_r) peak_r = a0;
        }
    } else {
        const int16_t *fi = (const int16_t *)in;
        int16_t *fo = (int16_t *)out;
        for (size_t f = 0; f < frames; f++) {
            const int16_t *fin = fi + f * (size_t)nch;
            int16_t *fout = fo + f * (size_t)nch;
            for (int c = 0; c < nch; c++) x[c] = ((float)fin[c]) * (1.f / 32768.f);
            process_frame(ctx, P, x, nch, &min_gain);
            if (P->la_on) la_process(ctx, P, x, nch);
            float a0 = 0.f, a1 = 0.f;
            for (int c = 0; c < nch; c++) {
                float v = x[c];
                if (lim) {
                    if (fabsf(v) > limt) clips++;
                    v = limit_sample(v, limt, P->limit_knee_db);
                }
                sum_sq += v * v;
                float av = fabsf(v);
                if (c == 0) a0 = av; else if (c == 1) a1 = av;
                float sv = v * 32767.f;
                if (accumulate) sv += (float)fout[c];
                if (sv > 32767.f) sv = 32767.f;
                if (sv < -32768.f) sv = -32768.f;
                x[c] = v;
                fout[c] = (int16_t)lrintf(sv);
            }
            meter_feed(ctx, P, x, nch);
            if (a0 > peak_l) peak_l = a0;
            if (a1 > peak_r) peak_r = a1;
            if (nch == 1 && a0 > peak_r) peak_r = a0;
        }
    }

    if (frames > 0) {
        float rms = sqrtf(sum_sq / ((float)frames * (float)nch));
        float gr = min_gain > 1e-4f ? -20.f * log10f(min_gain) : 80.f;
        if (gr < 0.f) gr = 0.f;
        atomic_store_explicit(&ctx->m_peak_l, (int)(peak_l * 1e6f), memory_order_relaxed);
        atomic_store_explicit(&ctx->m_peak_r, (int)(peak_r * 1e6f), memory_order_relaxed);
        atomic_store_explicit(&ctx->m_rms, (int)(rms * 1e6f), memory_order_relaxed);
        atomic_store_explicit(&ctx->m_gr, (int)(gr * 1000.f), memory_order_relaxed);
        if (clips > 0) atomic_fetch_add_explicit(&ctx->m_clips, clips, memory_order_relaxed);
        analyze_publish(ctx, P);
    }
}

/* ------------------------------------------------------------------ */
/* Config file handling                                               */
/* ------------------------------------------------------------------ */

static void settings_defaults(EqSettings *s) {
    memset(s, 0, sizeof(*s));
    s->enabled = 1;
    s->limiter = 1;
    s->preamp_db = 0.f;
    s->low_shelf_db = 0.f;
    s->high_shelf_db = 0.f;
    s->balance = 0.f;
    s->limit_db = -0.9f;
    for (int i = 0; i < GE_BANDS; i++) s->band_db[i] = 0.f;
    s->comp_on = 0;
    s->comp_thresh_db = -18.f;
    s->comp_ratio = 3.f;
    s->comp_attack_ms = 10.f;
    s->comp_release_ms = 150.f;
    s->width = 1.f;
    s->crossfeed = 0.f;
    s->highpass_hz = 0.f;
    s->agc_on = 0;
    s->agc_target_db = -16.f;
    s->vocal_db = 0.f;
    s->virtual_bass = 0.f;
    s->deq_on = 0;
    s->deq_thresh_db = -18.f;
    s->deq_max_db = 6.f;
    s->reverb_mix = 0.f;
    s->reverb_room = 0.5f;
    /* v5 */
    s->peq_on = 0;
    for (int i = 0; i < PEQ_BANDS; i++) {
        s->peq_type[i] = 0;
        s->peq_freq[i] = (i == 0) ? 100.f : (i == 1) ? 800.f : (i == 2) ? 3000.f : 9000.f;
        s->peq_q[i] = 1.f;
        s->peq_gain_db[i] = 0.f;
    }
    s->exc_on = 0; s->exc_drive = 4.f; s->exc_even = 0.3f; s->exc_freq_hz = 2000.f;
    s->air_on = 0; s->air = 4.f;
    s->ts_on = 0; s->ts_attack_db = 0.f; s->ts_sustain_db = 0.f;
    s->mb_on = 0;
    s->mb_low_thresh_db = -18.f; s->mb_low_ratio = 3.f;
    s->mb_mid_thresh_db = -18.f; s->mb_mid_ratio = 3.f;
    s->mb_high_thresh_db = -18.f; s->mb_high_ratio = 3.f;
    s->gate_on = 0; s->gate_thresh_db = -50.f; s->gate_depth_db = 12.f; s->gate_release_ms = 150.f;
    s->lufs_on = 0; s->lufs_target_db = -16.f;
    s->la_on = 0; s->la_release_ms = 120.f; s->limit_knee_db = 0.f;
    s->center_on = 0; s->center = 5.f;
    s->ms_on = 0; s->ms_mid_db = 0.f; s->ms_side_db = 0.f; s->ms_side_hp_hz = 0.f;
    s->bassmono_on = 0; s->bassmono_hz = 120.f;
    s->surround = 0.f;
    s->rv_space = 1; s->rv_predelay_ms = 0.f; s->rv_lowcut_hz = 0.f;
    s->lr_gain_l_db = 0.f; s->lr_gain_r_db = 0.f; s->lr_delay_l_ms = 0.f; s->lr_delay_r_ms = 0.f;
    s->spk_protect = 0.f;
}

static int setf(float *dst, float v) {
    if (fabsf(*dst - v) > 0.0005f) {
        *dst = v;
        return 1;
    }
    return 0;
}

static int seti(int *dst, int v) {
    if (*dst != v) {
        *dst = v;
        return 1;
    }
    return 0;
}

/* parse config text into settings; returns 1 if anything changed */
static int parse_settings_text(const char *text, EqSettings *s) {
    EqSettings ns = *s;
    int changed = 0;
    const char *p = text;
    while (*p) {
        const char *eol = strchr(p, '\n');
        size_t len = eol ? (size_t)(eol - p) : strlen(p);
        char line[256];
        if (len >= sizeof(line)) len = sizeof(line) - 1;
        memcpy(line, p, len);
        line[len] = 0;
        char *t = line;
        while (*t == ' ' || *t == '\t' || *t == '\r') t++;
        size_t tl = strlen(t);
        while (tl > 0 && (t[tl - 1] == ' ' || t[tl - 1] == '\t' || t[tl - 1] == '\r')) t[--tl] = 0;
        if (tl > 0 && t[0] != '#') {
            char *eq = strchr(t, '=');
            if (eq) {
                *eq = 0;
                char *k = t;
                char *v = eq + 1;
                while (*v == ' ') v++;
                size_t kl = strlen(k);
                while (kl > 0 && (k[kl - 1] == ' ' || k[kl - 1] == '\t')) k[--kl] = 0;
                char *endp = NULL;
                double dv = strtod(v, &endp);
                if (endp == v) {
                    /* non numeric: ignore */
                } else if (strcmp(k, "enabled") == 0) {
                    changed |= seti(&ns.enabled, (int)dv ? 1 : 0);
                } else if (strcmp(k, "limiter") == 0) {
                    changed |= seti(&ns.limiter, (int)dv ? 1 : 0);
                } else if (strcmp(k, "preamp") == 0) {
                    changed |= setf(&ns.preamp_db, clampf((float)dv, -24.f, 12.f));
                } else if (strcmp(k, "low_shelf") == 0) {
                    changed |= setf(&ns.low_shelf_db, clampf((float)dv, -18.f, 18.f));
                } else if (strcmp(k, "high_shelf") == 0) {
                    changed |= setf(&ns.high_shelf_db, clampf((float)dv, -18.f, 18.f));
                } else if (strcmp(k, "balance") == 0) {
                    changed |= setf(&ns.balance, clampf((float)dv, -1.f, 1.f));
                } else if (strcmp(k, "limit_db") == 0) {
                    changed |= setf(&ns.limit_db, clampf((float)dv, -24.f, 0.f));
                } else if (strcmp(k, "comp_on") == 0) {
                    changed |= seti(&ns.comp_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "comp_thresh") == 0) {
                    changed |= setf(&ns.comp_thresh_db, clampf((float)dv, -40.f, 0.f));
                } else if (strcmp(k, "comp_ratio") == 0) {
                    changed |= setf(&ns.comp_ratio, clampf((float)dv, 1.f, 20.f));
                } else if (strcmp(k, "comp_attack") == 0) {
                    changed |= setf(&ns.comp_attack_ms, clampf((float)dv, 1.f, 100.f));
                } else if (strcmp(k, "comp_release") == 0) {
                    changed |= setf(&ns.comp_release_ms, clampf((float)dv, 20.f, 1000.f));
                } else if (strcmp(k, "width") == 0) {
                    changed |= setf(&ns.width, clampf((float)dv, 0.f, 2.f));
                } else if (strcmp(k, "crossfeed") == 0) {
                    changed |= setf(&ns.crossfeed, clampf((float)dv, 0.f, 1.f));
                } else if (strcmp(k, "highpass") == 0) {
                    changed |= setf(&ns.highpass_hz, clampf((float)dv, 0.f, 300.f));
                } else if (strcmp(k, "agc") == 0) {
                    changed |= seti(&ns.agc_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "agc_target") == 0) {
                    changed |= setf(&ns.agc_target_db, clampf((float)dv, -30.f, -8.f));
                } else if (strcmp(k, "vocal") == 0) {
                    changed |= setf(&ns.vocal_db, clampf((float)dv, 0.f, 9.f));
                } else if (strcmp(k, "virtual_bass") == 0) {
                    changed |= setf(&ns.virtual_bass, clampf((float)dv, 0.f, 10.f));
                } else if (strcmp(k, "deq_on") == 0) {
                    changed |= seti(&ns.deq_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "deq_thresh") == 0) {
                    changed |= setf(&ns.deq_thresh_db, clampf((float)dv, -40.f, 0.f));
                } else if (strcmp(k, "deq_max") == 0) {
                    changed |= setf(&ns.deq_max_db, clampf((float)dv, 0.f, 18.f));
                } else if (strcmp(k, "reverb") == 0) {
                    changed |= setf(&ns.reverb_mix, clampf((float)dv, 0.f, 1.f));
                } else if (strcmp(k, "room") == 0) {
                    changed |= setf(&ns.reverb_room, clampf((float)dv, 0.f, 1.f));
                } else if (strcmp(k, "peq_on") == 0) {
                    changed |= seti(&ns.peq_on, (int)dv ? 1 : 0);
                } else if (strncmp(k, "peq", 3) == 0 && k[3] >= '0' && k[3] <= '3') {
                    int bi = k[3] - '0';
                    const char *suf = k + 4;
                    if (strcmp(suf, "_type") == 0) changed |= seti(&ns.peq_type[bi], (int)dv < 0 ? 0 : ((int)dv > 3 ? 3 : (int)dv));
                    else if (strcmp(suf, "_freq") == 0) changed |= setf(&ns.peq_freq[bi], clampf((float)dv, 20.f, 20000.f));
                    else if (strcmp(suf, "_q") == 0) changed |= setf(&ns.peq_q[bi], clampf((float)dv, 0.3f, 8.f));
                    else if (strcmp(suf, "_gain") == 0) changed |= setf(&ns.peq_gain_db[bi], clampf((float)dv, -18.f, 18.f));
                } else if (strcmp(k, "exc_on") == 0) {
                    changed |= seti(&ns.exc_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "exc_drive") == 0) {
                    changed |= setf(&ns.exc_drive, clampf((float)dv, 0.f, 10.f));
                } else if (strcmp(k, "exc_even") == 0) {
                    changed |= setf(&ns.exc_even, clampf((float)dv, 0.f, 1.f));
                } else if (strcmp(k, "exc_freq") == 0) {
                    changed |= setf(&ns.exc_freq_hz, clampf((float)dv, 500.f, 6000.f));
                } else if (strcmp(k, "air_on") == 0) {
                    changed |= seti(&ns.air_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "air") == 0) {
                    changed |= setf(&ns.air, clampf((float)dv, 0.f, 10.f));
                } else if (strcmp(k, "ts_on") == 0) {
                    changed |= seti(&ns.ts_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "ts_attack") == 0) {
                    changed |= setf(&ns.ts_attack_db, clampf((float)dv, -12.f, 12.f));
                } else if (strcmp(k, "ts_sustain") == 0) {
                    changed |= setf(&ns.ts_sustain_db, clampf((float)dv, -12.f, 12.f));
                } else if (strcmp(k, "mb_on") == 0) {
                    changed |= seti(&ns.mb_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "mb_low_thresh") == 0) {
                    changed |= setf(&ns.mb_low_thresh_db, clampf((float)dv, -40.f, 0.f));
                } else if (strcmp(k, "mb_low_ratio") == 0) {
                    changed |= setf(&ns.mb_low_ratio, clampf((float)dv, 1.f, 10.f));
                } else if (strcmp(k, "mb_mid_thresh") == 0) {
                    changed |= setf(&ns.mb_mid_thresh_db, clampf((float)dv, -40.f, 0.f));
                } else if (strcmp(k, "mb_mid_ratio") == 0) {
                    changed |= setf(&ns.mb_mid_ratio, clampf((float)dv, 1.f, 10.f));
                } else if (strcmp(k, "mb_high_thresh") == 0) {
                    changed |= setf(&ns.mb_high_thresh_db, clampf((float)dv, -40.f, 0.f));
                } else if (strcmp(k, "mb_high_ratio") == 0) {
                    changed |= setf(&ns.mb_high_ratio, clampf((float)dv, 1.f, 10.f));
                } else if (strcmp(k, "gate_on") == 0) {
                    changed |= seti(&ns.gate_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "gate_thresh") == 0) {
                    changed |= setf(&ns.gate_thresh_db, clampf((float)dv, -70.f, -20.f));
                } else if (strcmp(k, "gate_depth") == 0) {
                    changed |= setf(&ns.gate_depth_db, clampf((float)dv, 0.f, 30.f));
                } else if (strcmp(k, "gate_release") == 0) {
                    changed |= setf(&ns.gate_release_ms, clampf((float)dv, 50.f, 500.f));
                } else if (strcmp(k, "lufs_on") == 0) {
                    changed |= seti(&ns.lufs_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "lufs_target") == 0) {
                    changed |= setf(&ns.lufs_target_db, clampf((float)dv, -30.f, -8.f));
                } else if (strcmp(k, "la_on") == 0) {
                    changed |= seti(&ns.la_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "la_release") == 0) {
                    changed |= setf(&ns.la_release_ms, clampf((float)dv, 20.f, 500.f));
                } else if (strcmp(k, "limit_knee") == 0) {
                    changed |= setf(&ns.limit_knee_db, clampf((float)dv, 0.f, 12.f));
                } else if (strcmp(k, "center_on") == 0) {
                    changed |= seti(&ns.center_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "center") == 0) {
                    changed |= setf(&ns.center, clampf((float)dv, 0.f, 10.f));
                } else if (strcmp(k, "ms_on") == 0) {
                    changed |= seti(&ns.ms_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "ms_mid") == 0) {
                    changed |= setf(&ns.ms_mid_db, clampf((float)dv, -12.f, 12.f));
                } else if (strcmp(k, "ms_side") == 0) {
                    changed |= setf(&ns.ms_side_db, clampf((float)dv, -12.f, 12.f));
                } else if (strcmp(k, "ms_side_hp") == 0) {
                    changed |= setf(&ns.ms_side_hp_hz, clampf((float)dv, 0.f, 500.f));
                } else if (strcmp(k, "bassmono_on") == 0) {
                    changed |= seti(&ns.bassmono_on, (int)dv ? 1 : 0);
                } else if (strcmp(k, "bassmono_hz") == 0) {
                    changed |= setf(&ns.bassmono_hz, clampf((float)dv, 60.f, 300.f));
                } else if (strcmp(k, "surround") == 0) {
                    changed |= setf(&ns.surround, clampf((float)dv, 0.f, 10.f));
                } else if (strcmp(k, "rv_space") == 0) {
                    changed |= seti(&ns.rv_space, (int)dv < 0 ? 0 : ((int)dv > 3 ? 3 : (int)dv));
                } else if (strcmp(k, "rv_predelay") == 0) {
                    changed |= setf(&ns.rv_predelay_ms, clampf((float)dv, 0.f, 80.f));
                } else if (strcmp(k, "rv_lowcut") == 0) {
                    changed |= setf(&ns.rv_lowcut_hz, clampf((float)dv, 0.f, 1000.f));
                } else if (strcmp(k, "lr_gain_l") == 0) {
                    changed |= setf(&ns.lr_gain_l_db, clampf((float)dv, -6.f, 6.f));
                } else if (strcmp(k, "lr_gain_r") == 0) {
                    changed |= setf(&ns.lr_gain_r_db, clampf((float)dv, -6.f, 6.f));
                } else if (strcmp(k, "lr_delay_l") == 0) {
                    changed |= setf(&ns.lr_delay_l_ms, clampf((float)dv, 0.f, 5.f));
                } else if (strcmp(k, "lr_delay_r") == 0) {
                    changed |= setf(&ns.lr_delay_r_ms, clampf((float)dv, 0.f, 5.f));
                } else if (strcmp(k, "spk_protect") == 0) {
                    changed |= setf(&ns.spk_protect, clampf((float)dv, 0.f, 10.f));
                } else if (strncmp(k, "band", 4) == 0) {
                    int idx = (int)strtol(k + 4, NULL, 10);
                    if (idx >= 0 && idx < GE_BANDS) {
                        changed |= setf(&ns.band_db[idx], clampf((float)dv, -24.f, 24.f));
                    }
                }
            }
        }
        p = eol ? eol + 1 : p + strlen(p);
    }
    if (changed) *s = ns;
    return changed;
}

static long long stat_mtime_ns(const struct stat *st) {
    return (long long)st->st_mtim.tv_sec * 1000000000LL + (long long)st->st_mtim.tv_nsec;
}

static void try_load_conf(GlobalEqContext *ctx, int force) {
    struct stat st;
    if (stat(ctx->conf_path, &st) != 0) {
        if (force) GE_LOGW("config %s not found, using defaults", ctx->conf_path);
        return;
    }
    long long mt = stat_mtime_ns(&st);
    if (!force && ctx->file_loaded && mt == ctx->file_mtime && (long long)st.st_size == ctx->file_size)
        return;
    ctx->file_mtime = mt;
    ctx->file_size = (long long)st.st_size;
    ctx->file_loaded = 1;

    FILE *fp = fopen(ctx->conf_path, "re");
    if (!fp) {
        GE_LOGW("open config failed: %s", strerror(errno));
        return;
    }
    char buf[8192];
    size_t n = fread(buf, 1, sizeof(buf) - 1, fp);
    fclose(fp);
    buf[n] = 0;

    EqSettings ns = ctx->settings;
    int changed = parse_settings_text(buf, &ns);
    pthread_mutex_lock(&ctx->lock);
    int real_change = changed || memcmp(&ns, &ctx->settings, sizeof(ns)) != 0;
    if (real_change) {
        ctx->settings = ns;
    }
    recompute_params_locked(ctx);
    atomic_store_explicit(&ctx->reset_req, 1, memory_order_release);
    pthread_mutex_unlock(&ctx->lock);
    if (real_change) {
        GE_LOGI("config loaded: en=%d lim=%d limdb=%.1f pre=%.1f ls=%.1f hs=%.1f bal=%.2f "
                "comp=%d/%.0f:%.1f/%.0f:%.0f w=%.2f cf=%.2f hp=%.0f agc=%d/%.0f voc=%.1f b0-2=[%.1f %.1f %.1f]",
                ns.enabled, ns.limiter, ns.limit_db, ns.preamp_db, ns.low_shelf_db, ns.high_shelf_db,
                ns.balance, ns.comp_on, ns.comp_thresh_db, ns.comp_ratio, ns.comp_attack_ms,
                ns.comp_release_ms, ns.width, ns.crossfeed, ns.highpass_hz, ns.agc_on,
                ns.agc_target_db, ns.vocal_db, ns.band_db[0], ns.band_db[1], ns.band_db[2]);
    }
}

static void write_meter(GlobalEqContext *ctx) {
    float pl = (float)atomic_load_explicit(&ctx->m_peak_l, memory_order_relaxed) / 1e6f;
    float pr = (float)atomic_load_explicit(&ctx->m_peak_r, memory_order_relaxed) / 1e6f;
    float rms = (float)atomic_load_explicit(&ctx->m_rms, memory_order_relaxed) / 1e6f;
    float gr = (float)atomic_load_explicit(&ctx->m_gr, memory_order_relaxed) / 1000.f;
    int clips = atomic_load_explicit(&ctx->m_clips, memory_order_relaxed);
    float lufs = (float)atomic_load_explicit(&ctx->m_lufs, memory_order_relaxed) / 100.f;
    float tp = (float)atomic_load_explicit(&ctx->m_tp, memory_order_relaxed) / 100.f;
    float dr = (float)atomic_load_explicit(&ctx->m_dr, memory_order_relaxed) / 100.f;
    char b[192];
    int n = snprintf(b, sizeof(b), "pl=%.4f pr=%.4f rms=%.4f gr=%.2f clips=%d lufs=%.1f tp=%.2f dr=%.1f\n",
                     pl, pr, rms, gr, clips, lufs, tp, dr);
    FILE *f = fopen(GE_METER_PATH, "we");
    if (f) {
        fwrite(b, 1, (size_t)n, f);
        fclose(f);
        chmod(GE_METER_PATH, 0666);
    }
    char sb[GE_SPEC_BANDS * 8 + 8];
    int sn = 0;
    for (int i = 0; i < GE_SPEC_BANDS; i++) {
        int v = atomic_load_explicit(&ctx->m_spec[i], memory_order_relaxed);
        sn += snprintf(sb + sn, sizeof(sb) - (size_t)sn, "%s%d", i ? " " : "", v);
    }
    sn += snprintf(sb + sn, sizeof(sb) - (size_t)sn, "\n");
    FILE *sf = fopen(GE_SPEC_PATH, "we");
    if (sf) {
        fwrite(sb, 1, (size_t)sn, sf);
        fclose(sf);
        chmod(GE_SPEC_PATH, 0666);
    }
}

static void *watcher_main(void *arg) {
    GlobalEqContext *ctx = (GlobalEqContext *)arg;
    while (atomic_load_explicit(&ctx->watch_run, memory_order_relaxed)) {
        try_load_conf(ctx, 0);
        write_meter(ctx);
        struct timespec ts = {0, 100 * 1000 * 1000}; /* 100ms */
        nanosleep(&ts, NULL);
    }
    return NULL;
}

static void watcher_start(GlobalEqContext *ctx) {
    atomic_store(&ctx->watch_run, 1);
    if (pthread_create(&ctx->watcher, NULL, watcher_main, ctx) == 0) {
        ctx->watch_started = 1;
    } else {
        ctx->watch_started = 0;
        GE_LOGE("watcher thread create failed");
    }
}

static void watcher_stop(GlobalEqContext *ctx) {
    if (ctx->watch_started) {
        atomic_store(&ctx->watch_run, 0);
        pthread_join(ctx->watcher, NULL);
        ctx->watch_started = 0;
    }
}

/* ------------------------------------------------------------------ */
/* Effect control interface                                           */
/* ------------------------------------------------------------------ */

static void set_default_config(GlobalEqContext *ctx) {
    effect_config_t *c = &ctx->config;
    memset(c, 0, sizeof(*c));
    c->inputCfg.accessMode = EFFECT_BUFFER_ACCESS_READ;
    c->inputCfg.channels = 0x3; /* AUDIO_CHANNEL_OUT_STEREO */
    c->inputCfg.format = GE_FORMAT_PCM_FLOAT;
    c->inputCfg.samplingRate = 48000;
    c->inputCfg.mask = 0xFFFF;
    c->outputCfg.accessMode = EFFECT_BUFFER_ACCESS_ACCUMULATE;
    c->outputCfg.channels = 0x3;
    c->outputCfg.format = GE_FORMAT_PCM_FLOAT;
    c->outputCfg.samplingRate = 48000;
    c->outputCfg.mask = 0xFFFF;
}

static int32_t ge_process(effect_handle_t self, audio_buffer_t *inBuffer, audio_buffer_t *outBuffer) {
    GlobalEqContext *ctx = (GlobalEqContext *)self;
    if (ctx == NULL) return -EINVAL;
    if (inBuffer == NULL || inBuffer->raw == NULL || outBuffer == NULL || outBuffer->raw == NULL ||
        inBuffer->frameCount != outBuffer->frameCount || inBuffer->frameCount == 0) {
        return -EINVAL;
    }

    int k = atomic_load_explicit(&ctx->p_idx, memory_order_acquire);
    const DspParams *P = &ctx->params[k];

    /* state handling owned by this thread */
    if (atomic_exchange_explicit(&ctx->reset_req, 0, memory_order_acq_rel) != 0 ||
        ctx->st_nch != P->nch || ctx->st_sr != P->sample_rate) {
        memset(ctx->st, 0, sizeof(ctx->st));
        memset(ctx->st_ls, 0, sizeof(ctx->st_ls));
        memset(ctx->st_hs, 0, sizeof(ctx->st_hs));
        memset(ctx->st_hp, 0, sizeof(ctx->st_hp));
        memset(ctx->st_vocal, 0, sizeof(ctx->st_vocal));
        memset(ctx->cf_lp, 0, sizeof(ctx->cf_lp));
        memset(ctx->de_env, 0, sizeof(ctx->de_env));
        memset(ctx->df_lp, 0, sizeof(ctx->df_lp));
        memset(ctx->st_vb_lp, 0, sizeof(ctx->st_vb_lp));
        memset(ctx->st_vb_hp, 0, sizeof(ctx->st_vb_hp));
        memset(ctx->vb_dc, 0, sizeof(ctx->vb_dc));
        memset(ctx->st_deq_lp, 0, sizeof(ctx->st_deq_lp));
        memset(ctx->st_deq_hp, 0, sizeof(ctx->st_deq_hp));
        memset(ctx->deq_env_l, 0, sizeof(ctx->deq_env_l));
        memset(ctx->deq_env_h, 0, sizeof(ctx->deq_env_h));
        for (int i = 0; i < GE_MAX_CH; i++) {
            ctx->deq_gain_l[i] = 1.f;
            ctx->deq_gain_h[i] = 1.f;
        }
        if (ctx->rv_buf) {
            memset(ctx->rv_buf, 0, sizeof(float) * RV_MAX_CH * RV_SLOTS * RV_BUF_LEN);
            memset(ctx->rv_idx, 0, sizeof(ctx->rv_idx));
            memset(ctx->rv_lp, 0, sizeof(ctx->rv_lp));
        }
        memset(ctx->kw_st, 0, sizeof(ctx->kw_st));
        ctx->lufs_sq = 0.0;
        ctx->lufs_n = 0;
        ctx->lufs_hold = -70.f;
        ctx->tp_hold = 0.f;
        ctx->tp_last = 0.f;
        ctx->comp_env = 0.f;
        ctx->comp_gain = 1.f;
        ctx->rms_env = 0.f;
        ctx->agc_gain = 1.f;
        /* v5 reset */
        memset(ctx->st_peq, 0, sizeof(ctx->st_peq));
        memset(ctx->st_exc_hp, 0, sizeof(ctx->st_exc_hp));
        memset(ctx->st_exc_dc, 0, sizeof(ctx->st_exc_dc));
        memset(ctx->st_air, 0, sizeof(ctx->st_air));
        memset(ctx->ts_fast, 0, sizeof(ctx->ts_fast));
        memset(ctx->ts_slow, 0, sizeof(ctx->ts_slow));
        memset(ctx->st_mb_lp, 0, sizeof(ctx->st_mb_lp));
        memset(ctx->st_mb_hp, 0, sizeof(ctx->st_mb_hp));
        for (int b = 0; b < 3; b++) {
            ctx->mb_env[b] = 0.f;
            ctx->mb_gain[b] = 1.f;
        }
        ctx->gate_env = 0.f;
        ctx->gate_gain = 1.f;
        ctx->gate_hold_cnt = 0;
        ctx->lufs_gain = 1.f;
        if (ctx->la_buf[0]) memset(ctx->la_buf[0], 0, sizeof(float) * GE_LA_MAX);
        if (ctx->la_buf[1]) memset(ctx->la_buf[1], 0, sizeof(float) * GE_LA_MAX);
        ctx->la_pos = 0;
        ctx->la_gain = 1.f;
        ctx->la_peak = 0.f;
        ctx->la_prev[0] = 0.f;
        ctx->la_prev[1] = 0.f;
        memset(&ctx->st_center_hp, 0, sizeof(ctx->st_center_hp));
        memset(&ctx->st_center_lp, 0, sizeof(ctx->st_center_lp));
        memset(&ctx->st_ms_shp, 0, sizeof(ctx->st_ms_shp));
        memset(ctx->st_bm_lp, 0, sizeof(ctx->st_bm_lp));
        memset(ctx->surr_dly, 0, sizeof(ctx->surr_dly));
        ctx->surr_idx = 0;
        memset(ctx->st_surr_lp, 0, sizeof(ctx->st_surr_lp));
        memset(ctx->rv_pd_buf, 0, sizeof(ctx->rv_pd_buf));
        ctx->rv_pd_idx = 0;
        memset(&ctx->st_rv_lc, 0, sizeof(ctx->st_rv_lc));
        memset(ctx->lr_dly_buf, 0, sizeof(ctx->lr_dly_buf));
        ctx->lr_dly_idx = 0;
        ctx->spk_env = 0.f;
        ctx->spk_gain = 1.f;
        memset(ctx->st_spk_lp, 0, sizeof(ctx->st_spk_lp));
        ctx->st_nch = P->nch;
        ctx->st_sr = P->sample_rate;
    }

    int accumulate = (ctx->config.outputCfg.accessMode == EFFECT_BUFFER_ACCESS_ACCUMULATE);

    if (!ctx->logged_first) {
        ctx->logged_first = 1;
        GE_LOGI("process first: frames=%zu fmt=0x%x nch=%d sr=%d inplace=%d acc=%d en=%d",
                inBuffer->frameCount, P->format, P->nch, P->sample_rate,
                inBuffer->raw == outBuffer->raw, accumulate, P->enabled);
    }

    dsp_process(ctx, P, inBuffer->raw, outBuffer->raw, inBuffer->frameCount, accumulate);
    return 0;
}

static int32_t ge_set_config(GlobalEqContext *ctx, const effect_config_t *c) {
    if (c->inputCfg.samplingRate != c->outputCfg.samplingRate) return -EINVAL;
    if (c->inputCfg.channels != c->outputCfg.channels) return -EINVAL;
    if (c->inputCfg.format != c->outputCfg.format) return -EINVAL;
    if (c->outputCfg.accessMode != EFFECT_BUFFER_ACCESS_WRITE &&
        c->outputCfg.accessMode != EFFECT_BUFFER_ACCESS_ACCUMULATE)
        return -EINVAL;
    uint8_t fmt = c->inputCfg.format;
    if (fmt != GE_FORMAT_PCM_FLOAT && fmt != GE_FORMAT_PCM_16_BIT) {
        GE_LOGW("unsupported format 0x%x", fmt);
        return -EINVAL;
    }
    if (c->inputCfg.samplingRate < 8000 || c->inputCfg.samplingRate > 384000) return -EINVAL;

    pthread_mutex_lock(&ctx->lock);
    ctx->config = *c;
    recompute_params_locked(ctx);
    pthread_mutex_unlock(&ctx->lock);
    atomic_store(&ctx->reset_req, 1);
    GE_LOGI("SET_CONFIG ok: sr=%u ch=0x%x fmt=0x%x frames=%zu", c->inputCfg.samplingRate,
            c->inputCfg.channels, fmt, c->inputCfg.buffer.frameCount);
    return 0;
}

static double read_param_value(const GlobalEqContext *ctx, uint32_t id, int *ok) {
    *ok = 1;
    const EqSettings *s = &ctx->settings;
    if (id == GE_PARAM_ENABLED) return (double)s->enabled;
    if (id == GE_PARAM_LIMITER) return (double)s->limiter;
    if (id == GE_PARAM_PREAMP_MB) return (double)(s->preamp_db * 1000.0f);
    if (id == GE_PARAM_LOWSHELF_MB) return (double)(s->low_shelf_db * 1000.0f);
    if (id == GE_PARAM_HIGHSHELF_MB) return (double)(s->high_shelf_db * 1000.0f);
    if (id == GE_PARAM_BALANCE_MB) return (double)(s->balance * 1000.0f);
    if (id == GE_PARAM_LIMIT_MB) return (double)(s->limit_db * 1000.0f);
    if (id == GE_PARAM_COMP) return (double)s->comp_on;
    if (id == GE_PARAM_COMP_THRESH_MB) return (double)(s->comp_thresh_db * 1000.0f);
    if (id == GE_PARAM_COMP_RATIO_M) return (double)(s->comp_ratio * 1000.0f);
    if (id == GE_PARAM_COMP_ATTACK_MS) return (double)(s->comp_attack_ms * 1000.0f);
    if (id == GE_PARAM_COMP_RELEASE_MS) return (double)(s->comp_release_ms * 1000.0f);
    if (id == GE_PARAM_WIDTH_M) return (double)(s->width * 1000.0f);
    if (id == GE_PARAM_CROSSFEED_M) return (double)(s->crossfeed * 1000.0f);
    if (id == GE_PARAM_HIGHPASS_MHZ) return (double)(s->highpass_hz * 1000.0f);
    if (id == GE_PARAM_AGC) return (double)s->agc_on;
    if (id == GE_PARAM_AGC_TARGET_MB) return (double)(s->agc_target_db * 1000.0f);
    if (id == GE_PARAM_VOCAL_MB) return (double)(s->vocal_db * 1000.0f);
    if (id == GE_PARAM_VBASS_M) return (double)(s->virtual_bass * 1000.0f);
    if (id == GE_PARAM_DEQ) return (double)s->deq_on;
    if (id == GE_PARAM_DEQ_THRESH_MB) return (double)(s->deq_thresh_db * 1000.0f);
    if (id == GE_PARAM_DEQ_MAX_MB) return (double)(s->deq_max_db * 1000.0f);
    if (id == GE_PARAM_REVERB_M) return (double)(s->reverb_mix * 1000.0f);
    if (id == GE_PARAM_ROOM_M) return (double)(s->reverb_room * 1000.0f);
    /* v5 */
    if (id == GE_PARAM_PEQ) return (double)s->peq_on;
    if (id == GE_PARAM_EXC) return (double)s->exc_on;
    if (id == GE_PARAM_EXC_DRIVE_M) return (double)(s->exc_drive * 1000.0f);
    if (id == GE_PARAM_EXC_EVEN_M) return (double)(s->exc_even * 1000.0f);
    if (id == GE_PARAM_EXC_FREQ_MHZ) return (double)(s->exc_freq_hz * 1000.0f);
    if (id == GE_PARAM_AIR) return (double)s->air_on;
    if (id == GE_PARAM_AIR_M) return (double)(s->air * 1000.0f);
    if (id == GE_PARAM_TS) return (double)s->ts_on;
    if (id == GE_PARAM_TS_ATTACK_MB) return (double)(s->ts_attack_db * 1000.0f);
    if (id == GE_PARAM_TS_SUSTAIN_MB) return (double)(s->ts_sustain_db * 1000.0f);
    if (id == GE_PARAM_MBCOMP) return (double)s->mb_on;
    if (id == GE_PARAM_MB_LOW_TH_MB) return (double)(s->mb_low_thresh_db * 1000.0f);
    if (id == GE_PARAM_MB_LOW_RATIO_M) return (double)(s->mb_low_ratio * 1000.0f);
    if (id == GE_PARAM_MB_MID_TH_MB) return (double)(s->mb_mid_thresh_db * 1000.0f);
    if (id == GE_PARAM_MB_MID_RATIO_M) return (double)(s->mb_mid_ratio * 1000.0f);
    if (id == GE_PARAM_MB_HIGH_TH_MB) return (double)(s->mb_high_thresh_db * 1000.0f);
    if (id == GE_PARAM_MB_HIGH_RATIO_M) return (double)(s->mb_high_ratio * 1000.0f);
    if (id == GE_PARAM_GATE) return (double)s->gate_on;
    if (id == GE_PARAM_GATE_TH_MB) return (double)(s->gate_thresh_db * 1000.0f);
    if (id == GE_PARAM_GATE_DEPTH_MB) return (double)(s->gate_depth_db * 1000.0f);
    if (id == GE_PARAM_GATE_RELEASE_MS) return (double)(s->gate_release_ms * 1000.0f);
    if (id == GE_PARAM_LUFS_AUTO) return (double)s->lufs_on;
    if (id == GE_PARAM_LUFS_TARGET_MB) return (double)(s->lufs_target_db * 1000.0f);
    if (id == GE_PARAM_LOOKAHEAD) return (double)s->la_on;
    if (id == GE_PARAM_LA_RELEASE_MS) return (double)(s->la_release_ms * 1000.0f);
    if (id == GE_PARAM_LIMIT_KNEE_M) return (double)(s->limit_knee_db * 1000.0f);
    if (id == GE_PARAM_CENTER) return (double)s->center_on;
    if (id == GE_PARAM_CENTER_M) return (double)(s->center * 1000.0f);
    if (id == GE_PARAM_MS) return (double)s->ms_on;
    if (id == GE_PARAM_MS_MID_MB) return (double)(s->ms_mid_db * 1000.0f);
    if (id == GE_PARAM_MS_SIDE_MB) return (double)(s->ms_side_db * 1000.0f);
    if (id == GE_PARAM_MS_SIDEHP_MHZ) return (double)(s->ms_side_hp_hz * 1000.0f);
    if (id == GE_PARAM_BASSMONO) return (double)s->bassmono_on;
    if (id == GE_PARAM_BASSMONO_HZ) return (double)(s->bassmono_hz * 1000.0f);
    if (id == GE_PARAM_SURROUND_M) return (double)(s->surround * 1000.0f);
    if (id == GE_PARAM_RV_SPACE) return (double)s->rv_space;
    if (id == GE_PARAM_RV_PREDELAY_MS) return (double)(s->rv_predelay_ms * 1000.0f);
    if (id == GE_PARAM_RV_LOWCUT_MHZ) return (double)(s->rv_lowcut_hz * 1000.0f);
    if (id == GE_PARAM_LR_DELAY_L_MS) return (double)(s->lr_delay_l_ms * 1000.0f);
    if (id == GE_PARAM_LR_DELAY_R_MS) return (double)(s->lr_delay_r_ms * 1000.0f);
    if (id == GE_PARAM_LR_GAIN_L_MB) return (double)(s->lr_gain_l_db * 1000.0f);
    if (id == GE_PARAM_LR_GAIN_R_MB) return (double)(s->lr_gain_r_db * 1000.0f);
    if (id == GE_PARAM_SPK_PROTECT_M) return (double)(s->spk_protect * 1000.0f);
    if (id >= GE_PARAM_PEQ_TYPE_BASE && id < GE_PARAM_PEQ_TYPE_BASE + PEQ_BANDS * 4 &&
        ((id - GE_PARAM_PEQ_TYPE_BASE) % 4) == 0) {
        return (double)s->peq_type[(id - GE_PARAM_PEQ_TYPE_BASE) / 4];
    }
    if (id >= GE_PARAM_PEQ_FREQ_BASE && id < GE_PARAM_PEQ_FREQ_BASE + PEQ_BANDS * 4 &&
        ((id - GE_PARAM_PEQ_FREQ_BASE) % 4) == 0) {
        return (double)(s->peq_freq[(id - GE_PARAM_PEQ_FREQ_BASE) / 4] * 1000.0f);
    }
    if (id >= GE_PARAM_PEQ_Q_BASE && id < GE_PARAM_PEQ_Q_BASE + PEQ_BANDS * 4 &&
        ((id - GE_PARAM_PEQ_Q_BASE) % 4) == 0) {
        return (double)(s->peq_q[(id - GE_PARAM_PEQ_Q_BASE) / 4] * 1000.0f);
    }
    if (id >= GE_PARAM_PEQ_GAIN_BASE && id < GE_PARAM_PEQ_GAIN_BASE + PEQ_BANDS * 4 &&
        ((id - GE_PARAM_PEQ_GAIN_BASE) % 4) == 0) {
        return (double)(s->peq_gain_db[(id - GE_PARAM_PEQ_GAIN_BASE) / 4] * 1000.0f);
    }
    if (id >= GE_PARAM_BAND_MB_BASE && id < GE_PARAM_BAND_MB_BASE + GE_BANDS) {
        int b = (int)(id - GE_PARAM_BAND_MB_BASE);
        return (double)(s->band_db[b] * 1000.0f);
    }
    *ok = 0;
    return 0.0;
}

/* returns 1 if handled */
static int apply_param_locked(EqSettings *s, uint32_t id, double dv) {
    if (id == GE_PARAM_ENABLED) s->enabled = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_LIMITER) s->limiter = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_PREAMP_MB) s->preamp_db = clampf((float)dv, -24.f, 12.f);
    else if (id == GE_PARAM_LOWSHELF_MB) s->low_shelf_db = clampf((float)dv, -18.f, 18.f);
    else if (id == GE_PARAM_HIGHSHELF_MB) s->high_shelf_db = clampf((float)dv, -18.f, 18.f);
    else if (id == GE_PARAM_BALANCE_MB) s->balance = clampf((float)dv, -1.f, 1.f);
    else if (id == GE_PARAM_LIMIT_MB) s->limit_db = clampf((float)dv, -24.f, 0.f);
    else if (id == GE_PARAM_COMP) s->comp_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_COMP_THRESH_MB) s->comp_thresh_db = clampf((float)dv, -40.f, 0.f);
    else if (id == GE_PARAM_COMP_RATIO_M) s->comp_ratio = clampf((float)dv, 1.f, 20.f);
    else if (id == GE_PARAM_COMP_ATTACK_MS) s->comp_attack_ms = clampf((float)dv, 1.f, 100.f);
    else if (id == GE_PARAM_COMP_RELEASE_MS) s->comp_release_ms = clampf((float)dv, 20.f, 1000.f);
    else if (id == GE_PARAM_WIDTH_M) s->width = clampf((float)dv, 0.f, 2.f);
    else if (id == GE_PARAM_CROSSFEED_M) s->crossfeed = clampf((float)dv, 0.f, 1.f);
    else if (id == GE_PARAM_HIGHPASS_MHZ) s->highpass_hz = clampf((float)dv, 0.f, 300.f);
    else if (id == GE_PARAM_AGC) s->agc_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_AGC_TARGET_MB) s->agc_target_db = clampf((float)dv, -30.f, -8.f);
    else if (id == GE_PARAM_VOCAL_MB) s->vocal_db = clampf((float)dv, 0.f, 9.f);
    else if (id == GE_PARAM_VBASS_M) s->virtual_bass = clampf((float)dv, 0.f, 10.f);
    else if (id == GE_PARAM_DEQ) s->deq_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_DEQ_THRESH_MB) s->deq_thresh_db = clampf((float)dv, -40.f, 0.f);
    else if (id == GE_PARAM_DEQ_MAX_MB) s->deq_max_db = clampf((float)dv, 0.f, 18.f);
    else if (id == GE_PARAM_REVERB_M) s->reverb_mix = clampf((float)dv, 0.f, 1.f);
    else if (id == GE_PARAM_ROOM_M) s->reverb_room = clampf((float)dv, 0.f, 1.f);
    else if (id == GE_PARAM_PEQ) s->peq_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_EXC) s->exc_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_EXC_DRIVE_M) s->exc_drive = clampf((float)dv, 0.f, 10.f);
    else if (id == GE_PARAM_EXC_EVEN_M) s->exc_even = clampf((float)dv, 0.f, 1.f);
    else if (id == GE_PARAM_EXC_FREQ_MHZ) s->exc_freq_hz = clampf((float)dv, 500.f, 6000.f);
    else if (id == GE_PARAM_AIR) s->air_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_AIR_M) s->air = clampf((float)dv, 0.f, 10.f);
    else if (id == GE_PARAM_TS) s->ts_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_TS_ATTACK_MB) s->ts_attack_db = clampf((float)dv, -12.f, 12.f);
    else if (id == GE_PARAM_TS_SUSTAIN_MB) s->ts_sustain_db = clampf((float)dv, -12.f, 12.f);
    else if (id == GE_PARAM_MBCOMP) s->mb_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_MB_LOW_TH_MB) s->mb_low_thresh_db = clampf((float)dv, -40.f, 0.f);
    else if (id == GE_PARAM_MB_LOW_RATIO_M) s->mb_low_ratio = clampf((float)dv, 1.f, 10.f);
    else if (id == GE_PARAM_MB_MID_TH_MB) s->mb_mid_thresh_db = clampf((float)dv, -40.f, 0.f);
    else if (id == GE_PARAM_MB_MID_RATIO_M) s->mb_mid_ratio = clampf((float)dv, 1.f, 10.f);
    else if (id == GE_PARAM_MB_HIGH_TH_MB) s->mb_high_thresh_db = clampf((float)dv, -40.f, 0.f);
    else if (id == GE_PARAM_MB_HIGH_RATIO_M) s->mb_high_ratio = clampf((float)dv, 1.f, 10.f);
    else if (id == GE_PARAM_GATE) s->gate_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_GATE_TH_MB) s->gate_thresh_db = clampf((float)dv, -70.f, -20.f);
    else if (id == GE_PARAM_GATE_DEPTH_MB) s->gate_depth_db = clampf((float)dv, 0.f, 30.f);
    else if (id == GE_PARAM_GATE_RELEASE_MS) s->gate_release_ms = clampf((float)dv, 50.f, 500.f);
    else if (id == GE_PARAM_LUFS_AUTO) s->lufs_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_LUFS_TARGET_MB) s->lufs_target_db = clampf((float)dv, -30.f, -8.f);
    else if (id == GE_PARAM_LOOKAHEAD) s->la_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_LA_RELEASE_MS) s->la_release_ms = clampf((float)dv, 20.f, 500.f);
    else if (id == GE_PARAM_LIMIT_KNEE_M) s->limit_knee_db = clampf((float)dv, 0.f, 12.f);
    else if (id == GE_PARAM_CENTER) s->center_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_CENTER_M) s->center = clampf((float)dv, 0.f, 10.f);
    else if (id == GE_PARAM_MS) s->ms_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_MS_MID_MB) s->ms_mid_db = clampf((float)dv, -12.f, 12.f);
    else if (id == GE_PARAM_MS_SIDE_MB) s->ms_side_db = clampf((float)dv, -12.f, 12.f);
    else if (id == GE_PARAM_MS_SIDEHP_MHZ) s->ms_side_hp_hz = clampf((float)dv, 0.f, 500.f);
    else if (id == GE_PARAM_BASSMONO) s->bassmono_on = dv != 0.0 ? 1 : 0;
    else if (id == GE_PARAM_BASSMONO_HZ) s->bassmono_hz = clampf((float)dv, 60.f, 300.f);
    else if (id == GE_PARAM_SURROUND_M) s->surround = clampf((float)dv, 0.f, 10.f);
    else if (id == GE_PARAM_RV_SPACE) s->rv_space = (int)dv < 0 ? 0 : ((int)dv > 3 ? 3 : (int)dv);
    else if (id == GE_PARAM_RV_PREDELAY_MS) s->rv_predelay_ms = clampf((float)dv, 0.f, 80.f);
    else if (id == GE_PARAM_RV_LOWCUT_MHZ) s->rv_lowcut_hz = clampf((float)dv, 0.f, 1000.f);
    else if (id == GE_PARAM_LR_DELAY_L_MS) s->lr_delay_l_ms = clampf((float)dv, 0.f, 5.f);
    else if (id == GE_PARAM_LR_DELAY_R_MS) s->lr_delay_r_ms = clampf((float)dv, 0.f, 5.f);
    else if (id == GE_PARAM_LR_GAIN_L_MB) s->lr_gain_l_db = clampf((float)dv, -6.f, 6.f);
    else if (id == GE_PARAM_LR_GAIN_R_MB) s->lr_gain_r_db = clampf((float)dv, -6.f, 6.f);
    else if (id == GE_PARAM_SPK_PROTECT_M) s->spk_protect = clampf((float)dv, 0.f, 10.f);
    else if (id >= GE_PARAM_PEQ_TYPE_BASE && id < GE_PARAM_PEQ_TYPE_BASE + PEQ_BANDS * 4 &&
             ((id - GE_PARAM_PEQ_TYPE_BASE) % 4) == 0) {
        int bi = (int)(id - GE_PARAM_PEQ_TYPE_BASE) / 4;
        int t = (int)dv;
        s->peq_type[bi] = t < 0 ? 0 : (t > 3 ? 3 : t);
    } else if (id >= GE_PARAM_PEQ_FREQ_BASE && id < GE_PARAM_PEQ_FREQ_BASE + PEQ_BANDS * 4 &&
               ((id - GE_PARAM_PEQ_FREQ_BASE) % 4) == 0) {
        int bi = (int)(id - GE_PARAM_PEQ_FREQ_BASE) / 4;
        s->peq_freq[bi] = clampf((float)dv, 20.f, 20000.f);
    } else if (id >= GE_PARAM_PEQ_Q_BASE && id < GE_PARAM_PEQ_Q_BASE + PEQ_BANDS * 4 &&
               ((id - GE_PARAM_PEQ_Q_BASE) % 4) == 0) {
        int bi = (int)(id - GE_PARAM_PEQ_Q_BASE) / 4;
        s->peq_q[bi] = clampf((float)dv, 0.3f, 8.f);
    } else if (id >= GE_PARAM_PEQ_GAIN_BASE && id < GE_PARAM_PEQ_GAIN_BASE + PEQ_BANDS * 4 &&
               ((id - GE_PARAM_PEQ_GAIN_BASE) % 4) == 0) {
        int bi = (int)(id - GE_PARAM_PEQ_GAIN_BASE) / 4;
        s->peq_gain_db[bi] = clampf((float)dv, -18.f, 18.f);
    } else if (id >= GE_PARAM_BAND_MB_BASE && id < GE_PARAM_BAND_MB_BASE + GE_BANDS) {
        s->band_db[id - GE_PARAM_BAND_MB_BASE] = clampf((float)dv, -24.f, 24.f);
    } else {
        return 0;
    }
    return 1;
}

static int is_bool_param(uint32_t id) {
    return id == GE_PARAM_ENABLED || id == GE_PARAM_LIMITER || id == GE_PARAM_COMP || id == GE_PARAM_AGC
           || id == GE_PARAM_DEQ || id == GE_PARAM_PEQ || id == GE_PARAM_EXC || id == GE_PARAM_AIR
           || id == GE_PARAM_TS || id == GE_PARAM_MBCOMP || id == GE_PARAM_GATE
           || id == GE_PARAM_LUFS_AUTO || id == GE_PARAM_LOOKAHEAD || id == GE_PARAM_CENTER
           || id == GE_PARAM_MS || id == GE_PARAM_BASSMONO;
}

static int32_t ge_command(effect_handle_t self, uint32_t cmdCode, uint32_t cmdSize, void *pCmdData,
                          uint32_t *replySize, void *pReplyData) {
    GlobalEqContext *ctx = (GlobalEqContext *)self;
    if (ctx == NULL || ctx->state == 0) return -EINVAL;

    switch (cmdCode) {
        case EFFECT_CMD_INIT:
            if (pReplyData == NULL || replySize == NULL || *replySize != sizeof(int))
                return -EINVAL;
            pthread_mutex_lock(&ctx->lock);
            set_default_config(ctx);
            /* keep settings loaded from globaleq.conf at create time */
            recompute_params_locked(ctx);
            pthread_mutex_unlock(&ctx->lock);
            atomic_store(&ctx->reset_req, 1);
            *(int *)pReplyData = 0;
            break;

        case EFFECT_CMD_SET_CONFIG:
            if (pCmdData == NULL || cmdSize != sizeof(effect_config_t) || pReplyData == NULL ||
                replySize == NULL || *replySize != sizeof(int))
                return -EINVAL;
            *(int *)pReplyData = ge_set_config(ctx, (const effect_config_t *)pCmdData);
            break;

        case EFFECT_CMD_GET_CONFIG:
            if (pReplyData == NULL || replySize == NULL || *replySize != sizeof(effect_config_t))
                return -EINVAL;
            pthread_mutex_lock(&ctx->lock);
            *(effect_config_t *)pReplyData = ctx->config;
            pthread_mutex_unlock(&ctx->lock);
            break;

        case EFFECT_CMD_RESET:
            atomic_store(&ctx->reset_req, 1);
            break;

        case EFFECT_CMD_ENABLE:
            if (pReplyData == NULL || replySize == NULL || *replySize != sizeof(int)) return -EINVAL;
            ctx->state = 2;
            *(int *)pReplyData = 0;
            break;

        case EFFECT_CMD_DISABLE:
            if (pReplyData == NULL || replySize == NULL || *replySize != sizeof(int)) return -EINVAL;
            ctx->state = 1;
            *(int *)pReplyData = 0;
            break;

        case EFFECT_CMD_SET_PARAM: {
            if (pCmdData == NULL || pReplyData == NULL || replySize == NULL ||
                *replySize < sizeof(int32_t))
                return -EINVAL;
            *(int32_t *)pReplyData = 0;
            const effect_param_t *p = (const effect_param_t *)pCmdData;
            if (cmdSize < sizeof(effect_param_t) || p->psize != sizeof(uint32_t)) {
                *(int32_t *)pReplyData = -EINVAL;
                break;
            }
            if (sizeof(effect_param_t) + p->psize + p->vsize > cmdSize) {
                *(int32_t *)pReplyData = -EINVAL;
                break;
            }
            uint32_t id = *(const uint32_t *)p->data;
            const char *val = p->data + p->psize;
            int is_float = (p->vsize == sizeof(float));
            if (p->vsize != sizeof(int32_t) && p->vsize != sizeof(float)) {
                *(int32_t *)pReplyData = -EINVAL;
                break;
            }
            double dv;
            if (is_float) {
                float f;
                memcpy(&f, val, sizeof(f));
                dv = (double)f;
            } else {
                int32_t iv;
                memcpy(&iv, val, sizeof(iv));
                if (is_bool_param(id))
                    dv = (double)iv;
                else
                    dv = (double)iv / 1000.0; /* milli -> unit */
            }
            pthread_mutex_lock(&ctx->lock);
            int handled = apply_param_locked(&ctx->settings, id, dv);
            if (handled) recompute_params_locked(ctx);
            pthread_mutex_unlock(&ctx->lock);
            if (!handled) *(int32_t *)pReplyData = -EINVAL;
            break;
        }

        case EFFECT_CMD_GET_PARAM: {
            if (pCmdData == NULL || pReplyData == NULL || replySize == NULL) return -EINVAL;
            if (cmdSize < sizeof(effect_param_t) + sizeof(uint32_t)) return -EINVAL;
            if (*replySize < sizeof(effect_param_t) + sizeof(uint32_t) + sizeof(int32_t))
                return -EINVAL;
            memcpy(pReplyData, pCmdData, sizeof(effect_param_t) + sizeof(uint32_t));
            effect_param_t *p = (effect_param_t *)pReplyData;
            p->status = 0;
            uint32_t id = *(const uint32_t *)p->data;
            int ok = 0;
            double dv;
            pthread_mutex_lock(&ctx->lock);
            dv = read_param_value(ctx, id, &ok);
            pthread_mutex_unlock(&ctx->lock);
            if (!ok) {
                p->status = -EINVAL;
                break;
            }
            int32_t iv = (int32_t)lrint(dv);
            memcpy(p->data + p->psize, &iv, sizeof(iv));
            p->vsize = sizeof(iv);
            *replySize = sizeof(effect_param_t) + p->psize + sizeof(iv);
            break;
        }

        case EFFECT_CMD_SET_DEVICE:
        case EFFECT_CMD_SET_VOLUME:
        case EFFECT_CMD_SET_AUDIO_MODE:
        case EFFECT_CMD_SET_INPUT_DEVICE:
        case EFFECT_CMD_SET_AUDIO_SOURCE:
        case EFFECT_CMD_OFFLOAD:
        case EFFECT_CMD_SET_PARAM_DEFERRED:
        case EFFECT_CMD_SET_PARAM_COMMIT:
            if (pReplyData != NULL && replySize != NULL && *replySize >= sizeof(int)) {
                *(int *)pReplyData = 0;
            }
            break;

        case EFFECT_CMD_SET_CONFIG_REVERSE:
        case EFFECT_CMD_GET_CONFIG_REVERSE:
            if (pReplyData != NULL && replySize != NULL && *replySize >= sizeof(int)) {
                *(int *)pReplyData = -ENOSYS;
            }
            break;

        default:
            GE_LOGW("unknown command %u", cmdCode);
            return -EINVAL;
    }
    return 0;
}

static int32_t ge_get_descriptor(effect_handle_t self, effect_descriptor_t *pDescriptor) {
    GlobalEqContext *ctx = (GlobalEqContext *)self;
    if (ctx == NULL || pDescriptor == NULL) return -EINVAL;
    *pDescriptor = gDescriptor;
    return 0;
}

static const struct effect_interface_s gInterface = {
        ge_process,
        ge_command,
        ge_get_descriptor,
        NULL, /* process_reverse */
};

/* ------------------------------------------------------------------ */
/* Library entry points                                               */
/* ------------------------------------------------------------------ */

static int32_t uuid_matches(const effect_uuid_t *uuid) {
    return memcmp(uuid, &gDescriptor.uuid, sizeof(effect_uuid_t)) == 0 ||
           memcmp(uuid, &gDescriptor.type, sizeof(effect_uuid_t)) == 0;
}

static int32_t ge_create_impl(const effect_uuid_t *uuid, int32_t sessionId, int32_t ioId,
                              int32_t deviceId, effect_handle_t *pHandle) {
    (void)deviceId;
    if (pHandle == NULL || uuid == NULL) return -EINVAL;
    *pHandle = NULL;
    if (!uuid_matches(uuid)) {
        return -EINVAL;
    }

    GlobalEqContext *ctx = (GlobalEqContext *)calloc(1, sizeof(GlobalEqContext));
    if (!ctx) return -ENOMEM;

    ctx->itfe = &gInterface;
    pthread_mutex_init(&ctx->lock, NULL);
    atomic_init(&ctx->p_idx, 0);
    atomic_init(&ctx->reset_req, 0);
    atomic_init(&ctx->watch_run, 0);
    atomic_init(&ctx->m_peak_l, 0);
    atomic_init(&ctx->m_peak_r, 0);
    atomic_init(&ctx->m_rms, 0);
    atomic_init(&ctx->m_gr, 0);
    atomic_init(&ctx->m_clips, 0);
    atomic_init(&ctx->m_lufs, -7000);
    atomic_init(&ctx->m_tp, -9000);
    atomic_init(&ctx->m_dr, 0);
    for (int i = 0; i < GE_SPEC_BANDS; i++) atomic_init(&ctx->m_spec[i], 0);
    ctx->rv_buf = (float *)calloc((size_t)RV_MAX_CH * RV_SLOTS * RV_BUF_LEN, sizeof(float));
    ctx->la_buf[0] = (float *)calloc(GE_LA_MAX, sizeof(float));
    ctx->la_buf[1] = (float *)calloc(GE_LA_MAX, sizeof(float));
    ctx->lufs_hold = -70.f;
    ctx->comp_gain = 1.f;
    ctx->agc_gain = 1.f;
    ctx->lufs_gain = 1.f;
    ctx->la_gain = 1.f;
    ctx->gate_gain = 1.f;
    ctx->spk_gain = 1.f;
    for (int b = 0; b < 3; b++) ctx->mb_gain[b] = 1.f;
    ctx->state = 1; /* initialized */
    ctx->session_id = sessionId;
    ctx->io_id = ioId;
    snprintf(ctx->conf_path, sizeof(ctx->conf_path), "%s", GE_CONF_PATH);

    set_default_config(ctx);
    settings_defaults(&ctx->settings);
    recompute_params_locked(ctx);

    /* initial config load (no watcher yet) */
    try_load_conf(ctx, 1);
    watcher_start(ctx);

    *pHandle = (effect_handle_t)ctx;
    GE_LOGI("created ctx=%p session=%d io=%d", (void *)ctx, sessionId, ioId);
    return 0;
}

static int32_t ge_create(const effect_uuid_t *uuid, int32_t sessionId, int32_t ioId,
                         effect_handle_t *pHandle) {
    return ge_create_impl(uuid, sessionId, ioId, 0, pHandle);
}

static int32_t ge_create_3_1(const effect_uuid_t *uuid, int32_t sessionId, int32_t ioId,
                             int32_t deviceId, effect_handle_t *pHandle) {
    return ge_create_impl(uuid, sessionId, ioId, deviceId, pHandle);
}

static int32_t ge_release(effect_handle_t handle) {
    GlobalEqContext *ctx = (GlobalEqContext *)handle;
    if (ctx == NULL) return -EINVAL;
    GE_LOGI("release ctx=%p", (void *)ctx);
    watcher_stop(ctx);
    if (ctx->rv_buf) free(ctx->rv_buf);
    if (ctx->la_buf[0]) free(ctx->la_buf[0]);
    if (ctx->la_buf[1]) free(ctx->la_buf[1]);
    pthread_mutex_destroy(&ctx->lock);
    free(ctx);
    return 0;
}

static int32_t ge_lib_get_descriptor(const effect_uuid_t *uuid, effect_descriptor_t *pDescriptor) {
    if (pDescriptor == NULL || uuid == NULL) return -EINVAL;
    if (uuid_matches(uuid)) {
        *pDescriptor = gDescriptor;
        return 0;
    }
    return -EINVAL;
}

__attribute__((visibility("default"), used)) audio_effect_library_t AELI = {
        .tag = AUDIO_EFFECT_LIBRARY_TAG,
        .version = EFFECT_LIBRARY_API_VERSION,
        .name = "GlobalEQ Library",
        .implementor = "GlobalEQ Project",
        .create_effect = ge_create,
        .release_effect = ge_release,
        .get_descriptor = ge_lib_get_descriptor,
        .create_effect_3_1 = ge_create_3_1,
};