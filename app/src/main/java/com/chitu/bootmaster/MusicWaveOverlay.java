package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.126 底部频谱柱的浮层管家
// │ 职责   把 MusicWave 挂到系统最上层（贴屏幕底、不挡点击），app 一启动就调 sync()
// │ 上游   App.onCreate / MainActivity 的开关
// │ 下游   WindowManager + AudioPulse
// └────────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

public final class MusicWaveOverlay {

    private static View view;
    private static WindowManager wm;

    /** 按配置决定挂上还是撤掉；幂等 */
    public static void sync(Context c) {
        try {
            if (Config.load(c).musicWave) show(c);
            else hide();
        } catch (Throwable t) {
            Logger.w("音乐律动条同步失败: " + t);
        }
    }

    public static void show(Context c) {
        if (view != null) return;
        final Context app = c.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app)) {
            Logger.w("没有悬浮窗权限，音乐律动条不显示");
            return;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            view = new MusicWave(app);
            int hPx = (int) (app.getResources().getDisplayMetrics().heightPixels * 0.145f);
            if (hPx < 64) hPx = 64;
            if (hPx > 120) hPx = 120;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, hPx,
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM;
            wm.addView(view, lp);
            AudioPulse.start(app);
            Logger.i("音乐律动条已挂上（底部 " + hPx + "px）");
        } catch (Throwable t) {
            view = null;
            Logger.w("音乐律动条创建失败: " + t);
        }
    }

    public static void hide() {
        if (wm != null && view != null) {
            try {
                wm.removeView(view);
            } catch (Throwable ignore) {
            }
        }
        view = null;
    }

    public static boolean shown() {
        return view != null;
    }
}
