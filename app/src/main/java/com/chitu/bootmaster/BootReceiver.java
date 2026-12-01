package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 开机 / 快速启动 / 覆盖安装广播，同周期只跑一次 系统广播 BootService
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

/**
 * 开机广播接收器。
 * 同一系统启动周期内（比如开机广播与厂商 QUICKBOOT 广播先后到达）只执行一次。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String SP = "chitu_boot_runtime";
    private static final String KEY_ELAPSED = "last_elapsed";
    private static final String KEY_TIME = "last_time";
    private static final String KEY_BOOT_COUNT = "boot_cycle";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : intent.getAction();
        Logger.init(context);
        Logger.i("收到广播: " + action);

        Config cfg = Config.load(context);
        SharedPreferences sp = context.getSharedPreferences(SP, Context.MODE_PRIVATE);
        long lastElapsed = sp.getLong(KEY_ELAPSED, -1);
        long lastWall = sp.getLong(KEY_TIME, -1);
        long now = SystemClock.elapsedRealtime();
        long nowWall = System.currentTimeMillis();

        // 判定是不是新的一次开机：光看 elapsedRealtime 会漏。
        // 上次开机只跑了几秒就重启时，两次广播的 elapsed 可能一样大（都被判成"同一次开机"），自启就被去重跳过。
        // 更稳的办法是比较「墙钟走了多久」和「elapsed 走了多久」：同一次开机两者同步，重启过则墙钟多走一大截。
        boolean newBoot;
        if (lastElapsed < 0 || lastWall <= 0) {
            newBoot = true;
        } else {
            long wallDelta = nowWall - lastWall;
            long elapsedDelta = now - lastElapsed;
            newBoot = elapsedDelta < 0 || Math.abs(wallDelta - elapsedDelta) > 60000;
        }
        int bootCycle = sp.getInt(KEY_BOOT_COUNT, 0);
        if (newBoot) bootCycle++;
        Logger.i("系统运行时长 " + (now / 1000) + " 秒，判定为" + (newBoot ? "新的一次开机" : "同一次开机内重复触发"));

        long diff = newBoot ? Long.MAX_VALUE : (now - lastElapsed) / 1000;
        int window = Math.max(10, cfg.dedupeWindowSec);
        if (!newBoot && diff < window) {
            Logger.i("距上次触发仅 " + diff + " 秒（去重窗口 " + window + " 秒），忽略本次广播");
            return;
        }

        sp.edit().putLong(KEY_ELAPSED, now)
                .putLong(KEY_TIME, System.currentTimeMillis())
                .putInt(KEY_BOOT_COUNT, bootCycle)
                .apply();

        if (!cfg.enabled) {
            Logger.i("开机自启总开关已关闭，不执行");
            return;
        }

        Intent svc = new Intent(context, BootService.class);
        svc.setAction(BootService.ACTION_RUN);
        svc.putExtra(BootService.EXTRA_SIMULATE, false);
        svc.putExtra(BootService.EXTRA_SOURCE, action + " / 第" + bootCycle + "次开机");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svc);
        } else {
            context.startService(svc);
        }
    }
}
