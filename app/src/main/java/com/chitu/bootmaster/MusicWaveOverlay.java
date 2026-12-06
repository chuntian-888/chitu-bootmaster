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

    /** v1.9.155：本应用自己的界面在前台时不要挂浮层，否则会压在设置页文字上 */
    private static boolean appFront = false;

    public static void setAppFront(boolean front) {
        appFront = front;
    }

    /** 按配置决定挂上、改参数还是撤掉；幂等 */
    public static void sync(Context c) {
        try {
            Config cfg = Config.load(c);
            // v1.9.170：还没同意免责声明时一律不挂 —— 没同意的软件不该在桌面上挂一排灯；
            // 只在这一处 hide 不够，onPause 里的 sync 会把它重新挂回来
            if (!cfg.agreed) {
                MusicWave.setPalette(null);
                hide();
                return;
            }
            MusicWave.setPalette(paletteOf(cfg));   // v1.9.146：先把配色推给条子，再决定挂/改
            if (!cfg.musicWave) {
                hide();
                return;
            }
            if (appFront) {   // v1.9.155：设置页里调参数时别把浮层重新挂上来挡住自己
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

    // ---------------- v1.9.146：这排条跟「我的配色」走 ----------------

    /** 配色是第 8 套「我的配色」、或者开着「跟着当前歌曲换色」时，条子染专辑色；其余 7 套保持冷白 */
    private static int[] paletteOf(Config cfg) {
        if (cfg == null) return null;
        // v1.9.169：只要开着「跟着当前歌曲换色」，手上有一组取到的封面色就直接染 ——
        // 不再要求用户先把配色手动停在「我的配色」。以前从预设切回别的配色，律动条就变回白条，
        // 氛围灯还在跟歌换色，两边对不上。没取过色（customPalette 为空）时仍是冷白。
        if (!cfg.followCover && cfg.glowTheme != AmbientGlow.CUSTOM_INDEX) return null;
        int[] p = AmbientGlow.customPalette;
        if (p != null && p.length >= 3) return new int[]{p[0], p[1], p[2]};
        return null;
    }

    /** 给界面用：套用/切换配色后立刻换色，不动窗口参数（不用重建浮层） */
    public static void refreshPalette(Context c) {
        try {
            MusicWave.setPalette(paletteOf(Config.load(c)));
        } catch (Throwable t) {
            Logger.w("律动条配色推送失败: " + t);
        }
    }

    /** 给界面用：直接推三色（null = 冷白） */
    public static void setPalette(int[] p) {
        MusicWave.setPalette(p);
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
            MusicWave.setPalette(paletteOf(Config.load(app)));
            view = new MusicWave(app);
            ((MusicWave) view).setFlip(Config.load(app).wavePos == 1);
            ((MusicWave) view).applyLook(Config.load(app).waveDensity, Config.load(app).waveBar);
            ((MusicWave) view).setShape(Config.load(app).waveShape);
            MusicWave.setFreq(Config.load(app).waveFreq);   // v1.9.184：音乐频率开关
            MusicWave.setAutoIdle(Config.load(app).waveAutoIdle);   // v1.9.257：没歌要不要自己动
            lp = build(app, Config.load(app));
            wm.addView(view, lp);
            // v1.9.257：律动条重新按「有没有音乐」走，这里必须把音频判据启动起来
            // （isMusicActive / 播放器状态 / 播放器上报三路合一看 AudioPulse.musicPlaying），
            // 否则开机自启场景下拿不到播放状态，条子会一直静止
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
            if (view instanceof MusicWave) {
                MusicWave mw = (MusicWave) view;
                mw.setFlip(cfg.wavePos == 1);
                mw.applyLook(cfg.waveDensity, cfg.waveBar);   // v1.9.149：密度/条宽改完当场重算
                mw.setShape(cfg.waveShape);                   // v1.9.152：柱状 / 波形带当场切换
                MusicWave.setFreq(cfg.waveFreq);              // v1.9.184：音乐频率开关当场生效
                MusicWave.setAutoIdle(cfg.waveAutoIdle);      // v1.9.257：没歌要不要自己动
            }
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
        // v1.9.151：Application context 拿到的是竖屏尺寸（900×1600），
        // 直接按 heightPixels 算 50% 会被放大成 800px。车机固定横屏，按长边=宽、短边=高取
        int screenW = Math.max(dm.widthPixels, dm.heightPixels);
        int screenH = Math.min(dm.widthPixels, dm.heightPixels);

        // v1.9.151：高度档位改成 低 14% / 中 33% / 高 50%（占屏高）。
        // 旧版夹在 40~240px，900px 高的屏最多只到 26.7%，「高」被 240px 卡死，落不到屏幕一半。
        int pct = cfg.waveThick;
        if (pct < 4) pct = 4;
        if (pct > 55) pct = 55;
        int hPx = (int) (screenH * pct / 100f);
        if (hPx < 40) hPx = 40;
        int hMax = (int) (screenH * 0.55f);
        if (hPx > hMax) hPx = hMax;

        // v1.9.214：常态上限改成把容器用满 —— 以前低 30% / 中 50% / 高 85% 是留给真实频谱的余量，
        // 可真实频谱早就不读了，合成节奏又很少贴顶，结果整条只占容器三分之一，远看就是一排矮桩。
        // 现在三种档位都接近容器顶，档位之间照样差三倍高度（14% / 33% / 50% 屏高），起伏才看得出来
        MusicWave.setIdleCap(pct <= 20 ? 0.88f : (pct <= 40 ? 0.94f : 0.98f));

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

    /**
     * 给界面用的一句话摘要。
     * v1.9.150：改成自解释写法 —— 每段都带名词，不再出现「中/中」这种看不懂的斜杠组合：
     * 「贴底 · 满宽 · 中厚 · 标准 · 中条」
     */
    public static String desc(Config cfg) {
        String pos = (cfg.wavePos == 1) ? "贴顶" : "贴底";
        String len = (cfg.waveLen >= 100) ? "满宽" : (cfg.waveLen >= 80 ? "80%宽" : "60%宽");
        String th;
        if (cfg.waveThick <= 20) th = "低";
        else if (cfg.waveThick >= 42) th = "高";
        else th = "中";
        String dn = cfg.waveDensity <= 0 ? "稀疏" : (cfg.waveDensity >= 2 ? "密排" : "标准");
        String bn = cfg.waveBar <= 0 ? "细条" : (cfg.waveBar >= 2 ? "粗条" : "中条");
        String sh = (cfg.waveShape == 2) ? "峰林" : ((cfg.waveShape == 1) ? "波形带" : "柱状");
        return pos + " · " + len + " · " + th + " · " + dn + " · " + bn + " · " + sh
                + (cfg.waveFreq ? " · 频率开" : " · 频率关");
    }
}
