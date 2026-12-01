package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 拉起目标应用（startActivity + 1px 悬浮窗豁免） BootService 系统 ActivityManager
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.List;

/**
 * 拉起方式只有一种：普通 startActivity（Android 8 车机在后台服务里也能拉起；
 * Android 10+ 靠 holdWindow 挂 1px 悬浮窗拿豁免）。
 * v1.9.28 起 ROOT / auto 两种方式已从界面与逻辑里下线，老配置里的值一律按普通方式执行。
 */
public class Launcher {

    public static ComponentName resolveComponent(Context ctx, String pkg) {
        PackageManager pm = ctx.getPackageManager();
        Intent it = pm.getLaunchIntentForPackage(pkg);
        if (it != null && it.getComponent() != null) return it.getComponent();
        // 有些车机自带应用没有标准的 LAUNCHER 入口，退一步查 MAIN/LAUNCHER
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        q.setPackage(pkg);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        if (list != null && !list.isEmpty()) {
            ResolveInfo ri = list.get(0);
            return new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
        }
        return null;
    }

    public static boolean launch(Context ctx, String pkg, String mode) {
        if (pkg == null || pkg.length() == 0) return false;
        // Android 10+ 后台 startActivity 会被拦，先挂 1px 悬浮窗拿到豁免
        holdWindow(ctx);
        // v1.9.28 起只用普通 Intent 一种方式（ROOT / auto 两种模式已从界面下线，
        // 老配置里的 "root"/"auto" 一律按普通方式处理）
        return launchByIntent(ctx, pkg);
    }

    private static boolean launchByIntent(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent it = pm.getLaunchIntentForPackage(pkg);
            if (it == null) {
                ComponentName cn = resolveComponent(ctx, pkg);
                if (cn == null) {
                    Logger.w("找不到启动入口: " + pkg);
                    return false;
                }
                it = new Intent(Intent.ACTION_MAIN);
                it.addCategory(Intent.CATEGORY_LAUNCHER);
                it.setComponent(cn);
            }
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    | Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT);
            ctx.startActivity(it);
            return true;
        } catch (Exception e) {
            Logger.e("普通方式拉起异常 " + pkg + " : " + e);
            return false;
        }
    }


    private static View ghostView = null;
    private static WindowManager ghostWm = null;

    /** 挂一个 1px 的临时悬浮窗：Android 10+ 只有「有可见窗口」才允许后台拉起界面 */
    public static void holdWindow(Context ctx) {
        raiseGhost(ctx);
    }

    /** 流程结束后释放临时窗口 */
    public static void dropWindow() {
        removeGhost();
    }

    /**
     * WindowManager 的 addView/removeView 必须在主线程执行。
     * 服务里是在工作线程跑流程，直接调会抛 CalledFromWrongThreadException 被吞掉，导致窗口残留，
     * 所以统一转到主线程并等它执行完（最多等 1.5 秒，不阻塞流程的正常节奏）。
     */
    private static void runOnMain(Runnable r) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            r.run();
            return;
        }
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } catch (Exception ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        }
    }

    private static void raiseGhost(final Context ctx) {
        if (ghostView != null) return;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                try {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(ctx)) {
                Logger.w("没有悬浮窗权限，返回桌面可能被系统拦掉（去「关于 · 授权」里开一下）");
                return;
            }
            ghostWm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            ghostView = new View(ctx);
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    1, 1, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.LEFT | Gravity.TOP;
            lp.x = 0;
            lp.y = 0;
            ghostWm.addView(ghostView, lp);
            Logger.i("已挂临时悬浮窗（1px），用于绕过后台启动限制");
                } catch (Exception e) {
                    Logger.w("挂临时悬浮窗失败: " + e);
                    ghostView = null;
                    ghostWm = null;
                }
            }
        });
    }

    private static void removeGhost() {
        runOnMain(new Runnable() {
            @Override
            public void run() {
                try {
                    if (ghostWm != null && ghostView != null) ghostWm.removeView(ghostView);
                } catch (Exception ignore) {
                }
            }
        });
        ghostView = null;
        ghostWm = null;
    }

    /**
     * 返回主页：比「返回桌面」更硬的一步。
     * 先按 CATEGORY_HOME 解析出系统桌面，显式把它的入口 Activity 拉到前台，
     * 再补发一记 HOME 兜底 —— 有些车机会把主屏幕键当成"回应用自己的主页"，
     * 显式拉起桌面能保证一定落在车机主屏幕上。
     */
    public static void goLauncherHome(Context ctx) {
        holdWindow(ctx);
        boolean explicit = false;
        try {
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = ctx.getPackageManager().resolveActivity(q, 0);
            if (ri != null && ri.activityInfo != null) {
                Intent ex = new Intent(Intent.ACTION_MAIN);
                ex.addCategory(Intent.CATEGORY_HOME);
                ex.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
                ex.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                ctx.startActivity(ex);
                explicit = true;
                Logger.i("已显式拉起车机桌面: " + ri.activityInfo.packageName + "/" + ri.activityInfo.name);
            }
        } catch (Exception e) {
            Logger.e("显式拉起桌面失败: " + e);
        }
        try {
            Thread.sleep(420);
        } catch (Exception ignore) {
        }
        try {
            Intent it = new Intent(Intent.ACTION_MAIN);
            it.addCategory(Intent.CATEGORY_HOME);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            ctx.startActivity(it);
            Logger.i("已补发 HOME 兜底" + (explicit ? "（桌面已在前台）" : ""));
        } catch (Exception e) {
            Logger.e("补发 HOME 失败: " + e);
        }
        try {
            Thread.sleep(900);
        } catch (Exception ignore) {
        }
    }

    /** 回到桌面：先用临时悬浮窗保底 → 发 HOME Intent */
    public static void goHome(Context ctx) {
        // 临时悬浮窗由 BootService 全程持有（finish 时统一释放），这里只保证它存在
        holdWindow(ctx);
        try {
            Intent it = new Intent(Intent.ACTION_MAIN);
            it.addCategory(Intent.CATEGORY_HOME);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            ctx.startActivity(it);
            Logger.i("已发送回到桌面指令");
        } catch (Exception e) {
            Logger.e("回到桌面失败: " + e);
        }
        try {
            Thread.sleep(1200);
        } catch (Exception ignore) {
        }
    }
}
