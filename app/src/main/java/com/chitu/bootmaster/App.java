package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core Application 入口：初始化日志，装载崩溃守门人 系统 Logger · CrashGuard
// │ 职责   进程级初始化；内存紧张回调（v1.9.245：onTrimMemory 统一降级）
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;

public class App extends Application implements ComponentCallbacks2 {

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

    /**
     * v1.9.245：内存紧张时统一降级 —— 之前全工程没有这个回调。
     * 只做「释放 / 降频」，不动用户已保存的状态，退出后行为不变。
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_MODERATE) {
            // 1) 日志内存缓冲：日志页最多只显示最近几百行，紧张的先砍到 60 行
            Logger.trimTo(60);
            // 2) 律动 / 氛围灯：帧间隔与叠层一起降，光带还在但不再每帧造几十个渐变
            AmbientGlow.setLowMem(true);
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            // 3) adb 通道：断掉常驻 socket 与握手缓存，下次要用再连
            try {
                AdbBridge.close();
            } catch (Throwable ignored) {
            }
            // 4) 页面里的缩略图 / 预览缓存
            AmbientGlow.setLowMem(true);
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Logger.trimTo(60);
        AmbientGlow.setLowMem(true);
        try {
            AdbBridge.close();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    public static Context ctx() {
        return appContext;
    }
}
