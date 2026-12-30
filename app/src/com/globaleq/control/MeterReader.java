package com.globaleq.control;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** 读取引擎写出的实时电平 / 响度 / 频谱文件（后台线程） */
public class MeterReader {
    public interface Listener {
        void onMeter(float pl, float pr, float rms, float grDb, int clips);
    }

    public interface StatListener {
        void onStats(float lufs, float truePeakDb, float drDb);
    }

    public interface SpecListener {
        void onSpec(int[] bands);
    }

    private Thread thread;
    private volatile boolean running;
    private Process proc;
    private StatListener statListener;
    private SpecListener specListener;

    public void setStatListener(StatListener l) {
        statListener = l;
    }

    public void setSpecListener(SpecListener l) {
        specListener = l;
    }

    public void start(final Listener l) {
        if (running) return;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String cmd = "while true; do cat " + Engine.METER + " 2>/dev/null; echo; cat " + Engine.SPECTRUM + " 2>/dev/null; echo; sleep 0.1; done";
                    proc = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
                    String line;
                    while (running && (line = br.readLine()) != null) {
                        String s = line.trim();
                        if (s.isEmpty()) continue;
                        if (s.indexOf('=') < 0) {
                            /* spectrum line: 24 space separated ints */
                            String[] parts = s.split("\\s+");
                            if (parts.length >= 16 && specListener != null) {
                                int[] v = new int[Math.min(parts.length, 32)];
                                for (int i = 0; i < v.length; i++) {
                                    try {
                                        v[i] = Integer.parseInt(parts[i]);
                                    } catch (Exception e) {
                                        v[i] = 0;
                                    }
                                }
                                try {
                                    specListener.onSpec(v);
                                } catch (Throwable ignore) {
                                }
                            }
                            continue;
                        }
                        float pl = 0, pr = 0, rms = 0, gr = 0, lufs = -70, tp = -90, dr = 0;
                        int clips = 0;
                        for (String kv : s.split("\\s+")) {
                            int eq = kv.indexOf('=');
                            if (eq <= 0) continue;
                            String k = kv.substring(0, eq);
                            float v;
                            try {
                                v = Float.parseFloat(kv.substring(eq + 1));
                            } catch (Exception e) {
                                continue;
                            }
                            if (k.equals("pl")) pl = v;
                            else if (k.equals("pr")) pr = v;
                            else if (k.equals("rms")) rms = v;
                            else if (k.equals("gr")) gr = v;
                            else if (k.equals("clips")) clips = (int) v;
                            else if (k.equals("lufs")) lufs = v;
                            else if (k.equals("tp")) tp = v;
                            else if (k.equals("dr")) dr = v;
                        }
                        try {
                            l.onMeter(pl, pr, rms, gr, clips);
                            if (statListener != null) statListener.onStats(lufs, tp, dr);
                        } catch (Throwable ignore) {
                        }
                    }
                } catch (Exception ignore) {
                }
            }
        }, "GlobalEQ-Meter");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        try {
            if (proc != null) proc.destroy();
        } catch (Throwable ignore) {
        }
        if (thread != null) thread.interrupt();
        thread = null;
        proc = null;
    }
}