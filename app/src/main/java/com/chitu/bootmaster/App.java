package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core Application 入口：初始化日志，装载崩溃守门人 系统 Logger · CrashGuard
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Application;
import android.content.Context;

public class App extends Application {

    private static Context appContext;

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        Logger.init(this);
        // v1.9.114：先装崩溃守门人，再打日志 —— 早期崩溃也能留下现场
        CrashGuard.install(this);
        Logger.i("应用启动 v" + BuildConfig.VERSION_NAME + "（code " + BuildConfig.VERSION_CODE + "）");
    }

    public static Context ctx() {
        return appContext;
    }
}
