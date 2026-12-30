package com.globaleq.control;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** 通知栏快捷开关磁贴 */
public class EqTileService extends TileService {
    public static void requestRefresh(Context c) {
        try {
            TileService.requestListeningState(c, new ComponentName(c, EqTileService.class));
        } catch (Throwable ignore) {
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    private void applyState(Tile t, boolean enabled) {
        if (t == null) return;
        t.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel(enabled ? "GlobalEQ 开" : "GlobalEQ 关");
        try {
            t.setIcon(Icon.createWithResource(this, R.drawable.ic_tile));
        } catch (Throwable ignore) {
        }
        t.updateTile();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        final Tile t = getQsTile();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Config cfg = Config.parse(Engine.readConfig());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        applyState(t, cfg.enabled);
                    }
                });
            }
        }).start();
    }

    @Override
    public void onClick() {
        super.onClick();
        final Tile t = getQsTile();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Engine.toggle(getApplicationContext());
                Config cfg = Config.parse(Engine.readConfig());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        applyState(t, cfg.enabled);
                    }
                });
            }
        }).start();
    }
}