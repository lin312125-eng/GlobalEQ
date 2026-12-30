package com.globaleq.control;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * 广播控制入口（可用于 Tasker / MacroDroid / adb）：
 *   com.globaleq.control.TOGGLE
 *   com.globaleq.control.SET --ei enabled 1 --ef preamp -2 --ef low_shelf 3 --ef band0 4 --ef width 1.2
 *   com.globaleq.control.PRESET --es name 低音 (或 --ei index 1)
 *   com.globaleq.control.NEXT              下一内置预设
 *   com.globaleq.control.LOWLATENCY --ei on 1|0（不带 on 则切换）
 *   com.globaleq.control.QUERY             返回当前状态（ordered broadcast 的结果 extras）
 */
public class ControlReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        final String action = intent.getAction();
        if (!Engine.ACTION_SET.equals(action) && !Engine.ACTION_TOGGLE.equals(action)
                && !Engine.ACTION_PRESET.equals(action) && !Engine.ACTION_NEXT.equals(action)
                && !Engine.ACTION_LOWLATENCY.equals(action) && !Engine.ACTION_QUERY.equals(action)) {
            return;
        }
        final Context app = context.getApplicationContext();
        final Bundle extras = intent.getExtras();
        final PendingResult result = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Engine.ACTION_SET.equals(action)) {
                        Engine.applySet(app, extras);
                    } else if (Engine.ACTION_TOGGLE.equals(action)) {
                        Engine.toggle(app);
                    } else if (Engine.ACTION_PRESET.equals(action)) {
                        if (extras != null && extras.containsKey("index")) {
                            int idx = extras.getInt("index", -1);
                            if (idx < 0) {
                                try {
                                    idx = Integer.parseInt(String.valueOf(extras.get("index")));
                                } catch (Exception ignore) {
                                }
                            }
                            Engine.applyPresetIndex(app, idx);
                        } else {
                            Engine.applyPreset(app, extras == null ? null : extras.getString("name"));
                        }
                    } else if (Engine.ACTION_NEXT.equals(action)) {
                        Engine.nextPreset(app);
                    } else if (Engine.ACTION_LOWLATENCY.equals(action)) {
                        boolean on;
                        if (extras == null || !extras.containsKey("on")) {
                            on = !Engine.isLowLatency();
                        } else {
                            on = Engine.truthy(extras.get("on"));
                        }
                        Engine.setLowLatency(on);
                    } else if (Engine.ACTION_QUERY.equals(action)) {
                        Config cfg = Engine.readConfigObj();
                        int m = cfg.matchPreset();
                        Bundle b = new Bundle();
                        b.putBoolean("enabled", cfg.enabled);
                        b.putBoolean("limiter", cfg.limiter);
                        b.putBoolean("comp", cfg.comp);
                        b.putBoolean("agc", cfg.agc);
                        b.putFloat("preamp", cfg.preamp);
                        b.putFloat("low_shelf", cfg.lowShelf);
                        b.putFloat("high_shelf", cfg.highShelf);
                        b.putFloat("balance", cfg.balance);
                        b.putFloat("width", cfg.width);
                        b.putInt("preset_index", m);
                        b.putString("preset", Config.PRESET_NAMES[m]);
                        b.putBoolean("lowlatency", Engine.isLowLatency());
                        b.putString("conf", cfg.toText());
                        result.setResultCode(0);
                        result.setResultExtras(b);
                    }
                    EqService.poke(app);
                } finally {
                    result.finish();
                }
            }
        }).start();
    }
}