package com.globaleq.control;

import android.app.Application;
import android.content.Context;

/** 应用入口：初始化三层挂载检测（普通 / Shizuku / Root）并自动选择可用后端。 */
public class GlobalEqApp extends Application {
    private static Context appCtx;

    public static Context ctx() {
        return appCtx;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        appCtx = getApplicationContext();
        BackendManager.get(this).start();
    }
}
