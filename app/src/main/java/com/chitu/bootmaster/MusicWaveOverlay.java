package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.126 频谱柱的浮层管家（v1.9.127 起位置/长度/厚度可调）
// │ 职责   把 MusicWave 挂到系统最上层（不挡点击），app 一启动就调 sync()
// │ 上游   App.onCreate / MainActivity 的开关与「律动条外观」
// │ 下游   WindowManager + AudioPulse
// └────────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

public final class MusicWaveOverlay {

    private static View view;
    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;

    /** 按配置决定挂上、改参数还是撤掉；幂等 */
    public static void sync(Context c) {
        try {
            Config cfg = Config.load(c);
            if (!cfg.musicWave) {
                hide();
                return;
            }
            if (view != null) {
                apply(c, cfg);
                return;
            }
            show(c);
        } catch (Throwable t) {
            Logger.w("音乐律动条同步失败: " + t);
        }
    }

    public static void show(Context c) {
        if (view != null) {
            apply(c, Config.load(c));
            return;
        }
        final Context app = c.getApplicationContext();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(app)) {
            Logger.w("没有悬浮窗权限，音乐律动条不显示");
            return;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            view = new MusicWave(app);
            ((MusicWave) view).setFlip(Config.load(app).wavePos == 1);
            lp = build(app, Config.load(app));
            wm.addView(view, lp);
            AudioPulse.start(app);
            Logger.i("音乐律动条已挂上（" + desc(Config.load(app)) + "）");
        } catch (Throwable t) {
            view = null;
            lp = null;
            Logger.w("音乐律动条创建失败: " + t);
        }
    }

    /** v1.9.127：位置 / 长度 / 厚度改完不重建视图，只改窗口参数 */
    private static void apply(Context c, Config cfg) {
        try {
            if (view == null || wm == null) {
                show(c);
                return;
            }
            lp = build(c.getApplicationContext(), cfg);
            if (view instanceof MusicWave) ((MusicWave) view).setFlip(cfg.wavePos == 1);
            wm.updateViewLayout(view, lp);
            Logger.i("音乐律动条外观已更新（" + desc(cfg) + "）");
        } catch (Throwable t) {
            Logger.w("音乐律动条参数更新失败: " + t);
            hide();
            show(c);
        }
    }

    private static WindowManager.LayoutParams build(Context app, Config cfg) {
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;

        // 厚度：占屏高 8% / 14% / 20%，夹在 40~240px 之间
        int pct = cfg.waveThick;
        if (pct < 4) pct = 4;
        if (pct > 30) pct = 30;
        int hPx = (int) (screenH * pct / 100f);
        if (hPx < 40) hPx = 40;
        if (hPx > 240) hPx = 240;

        // 长度：占屏宽 60% / 80% / 100%，不满宽时居中
        int lenPct = cfg.waveLen;
        if (lenPct < 30) lenPct = 30;
        if (lenPct > 100) lenPct = 100;
        int wPx;
        int gravity = (cfg.wavePos == 1) ? Gravity.TOP : Gravity.BOTTOM;
        if (lenPct >= 100) {
            wPx = WindowManager.LayoutParams.MATCH_PARENT;
        } else {
            wPx = (int) (screenW * lenPct / 100f);
            gravity |= Gravity.CENTER_HORIZONTAL;
        }

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                wPx, hPx,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = gravity;
        return p;
    }

    public static void hide() {
        if (wm != null && view != null) {
            try {
                wm.removeView(view);
            } catch (Throwable ignore) {
            }
        }
        view = null;
        lp = null;
    }

    public static boolean shown() {
        return view != null;
    }

    /** 给界面用的一句话摘要：「底部 · 全宽 · 中」 */
    public static String desc(Config cfg) {
        String pos = (cfg.wavePos == 1) ? "顶部" : "底部";
        String len = (cfg.waveLen >= 100) ? "全宽" : (cfg.waveLen + "%");
        String th;
        if (cfg.waveThick <= 10) th = "薄";
        else if (cfg.waveThick >= 18) th = "厚";
        else th = "中";
        return pos + " · " + len + " · " + th;
    }
}
