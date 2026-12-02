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
        // v1.9.126：底部频谱柱常驻 —— 只要本应用在跑就挂着，播放时随音乐摆、暂停落回一条线
        MusicWaveOverlay.sync(this);
        // v1.9.148：跟着歌换色 —— 进程在跑就一直问「现在放的是哪首」，切歌就重读封面
        CoverFollower.start(this);
    }

    public static Context ctx() {
        return appContext;
    }
}
