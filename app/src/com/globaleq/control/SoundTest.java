package com.globaleq.control;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** 内置声音测试：左/右声道、反相、扫频、1kHz 单音 */
public class SoundTest {
    public static final int LEFT = 0, RIGHT = 1, PHASE = 2, SWEEP = 3, TONE = 4;
    private static volatile boolean playing;
    private static Thread thread;
    private static AudioTrack track;

    public static boolean isPlaying() {
        return playing;
    }

    public static void stop() {
        playing = false;
        try {
            if (track != null) {
                track.pause();
                track.flush();
                track.stop();
                track.release();
            }
        } catch (Throwable ignore) {
        }
        track = null;
        if (thread != null) thread.interrupt();
        thread = null;
    }

    public static void play(Context c, final int kind) {
        stop();
        final Context app = c.getApplicationContext();
        playing = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int sr = 48000;
                    int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO,
                            AudioFormat.ENCODING_PCM_16BIT);
                    int buf = Math.max(min, 4096);
                    AudioTrack t = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build())
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setSampleRate(sr)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                    .build())
                            .setBufferSizeInBytes(buf)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build();
                    track = t;
                    t.play();
                    short[] data = new short[960 * 2];
                    double phase = 0.0;
                    double sweepT = 0.0;
                    double amp = 0.35 * 32767.0;
                    while (playing) {
                        for (int i = 0; i < 960; i++) {
                            double f;
                            if (kind == SWEEP) {
                                f = 20.0 * Math.pow(1000.0, sweepT / 6.0);
                                sweepT += 1.0 / sr;
                                if (sweepT >= 6.0) sweepT = 0.0;
                            } else {
                                f = (kind == TONE) ? 1000.0 : 440.0;
                            }
                            phase += 2.0 * Math.PI * f / sr;
                            if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI;
                            double s = Math.sin(phase) * amp;
                            double l = 0, r = 0;
                            if (kind == LEFT) l = s;
                            else if (kind == RIGHT) r = s;
                            else if (kind == PHASE) {
                                l = s;
                                r = -s;
                            } else {
                                l = s;
                                r = s;
                            }
                            data[i * 2] = (short) l;
                            data[i * 2 + 1] = (short) r;
                        }
                        if (!playing) break;
                        t.write(data, 0, data.length);
                    }
                } catch (Throwable ignore) {
                } finally {
                    playing = false;
                }
            }
        }, "GlobalEQ-SoundTest");
        thread.setDaemon(true);
        thread.start();
    }
}