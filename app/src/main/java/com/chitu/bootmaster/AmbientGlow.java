package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 启动过程的屏幕氛围灯：沿边框跑的光带，7 种样式 × 3 套配色 BootService
// │ 职责   在屏幕上盖一层全屏透明悬浮窗，沿四边画流动光带；只管画，不管流程
// │ 上游   BootService（开机过程启动/收尾）、MainActivity 高级设置（样式/配色/试看）
// │ 下游   GlowCore.java → libglowcore.so（呼吸曲线 + 平滑光带的取色）
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * 启动过程「屏幕氛围灯」—— 沿屏幕边框跑一圈的那条光带。
 *
 * v1.9.116：从「只有一种环流」扩成 7 种样式，配色仍可独立选择。
 *
 * 样式（STYLE_NAMES）：
 *  0 环流   多色渐变沿周长匀速绕行，最稳的一种（v1.9.112 的老样子）
 *  1 彗星   一个亮头 + 长拖尾，绕圈跑，其余段几乎熄灭，对比最强
 *  2 双追   两个亮头相隔半圈同向追，一紫一青，交错时最亮
 *  3 镜面   每条边独立，光点从四角向边中往复，左右上下全对称
 *  4 彩虹   整圈连续色相循环，像一条 RGB 灯带，亮度恒定
 *  5 呼吸   整圈单色，随呼吸整体明暗、色相在紫粉之间慢漂
 *  6 电子流 沿周长的短光条阵列，像数据包在边框上跑
 *
 * 画法要点（为什么这样省电）：
 *  - 每条边只画 2 层矩形（贴边浓光 + 向内淡出的一半），靠 LeanearGradient 完成整段渐变，
 *    不做逐像素计算；一帧总共 4 边 × 2 层 × 14 个采样点，纯 Java 也毫无压力；
 *  - 贴边再叠一条 2dp 的高亮细线，让光带看起来像硬件灯带而不是一团糊光；
 *  - 每 30ms 一帧（约 33fps），不做 60fps，车机上更省电、也不会丢帧。
 */
public class AmbientGlow {

    /** 配色：极光 / 霓虹 / 单色紫 */
    public static final int[][] THEMES = {
            {0xFF7C3AED, 0xFF3B82F6, 0xFF22D3EE, 0xFFEC4899},
            {0xFF22D3EE, 0xFF3B82F6, 0xFF8B5CF6, 0xFF06B6D4},
            {0xFF8B5CF6, 0xFFA855F7, 0xFF7C3AED, 0xFF8B5CF6},
    };
    public static final String[] THEME_NAMES = {"极光", "霓虹", "单色紫"};

    /** 样式数量与名字 */
    public static final int STYLE_COUNT = 7;
    public static final String[] STYLE_NAMES = {"环流", "彗星", "双追", "镜面", "彩虹", "呼吸", "电子流"};

    /** 每种样式的一行说明，设置页显示用 */
    public static final String[] STYLE_DESC = {
            "多色渐变沿边框匀速绕行，最稳的一种",
            "一个亮头带长拖尾绕圈跑，其余段几乎熄灭",
            "两个亮头相隔半圈同向追，交错时最亮",
            "每条边独立，光点从四角向边中往复，全对称",
            "整圈连续色相循环，像一条 RGB 灯带",
            "整圈单色，随呼吸整体明暗，最安静",
            "短光条阵列沿边框流动，像数据包在跑",
    };

    /**
     * 每种样式的峰值亮度倍率。
     * 环流 / 彩虹 / 呼吸 是整圈均匀的，本身就把 alpha 铺满整圈，倍率留 1；
     * 彗星 / 双追 / 镜面 / 电子流 只有一小段是亮的，其余接近熄灭，
     * 峰值就得往上抬，否则在浅色界面上几乎看不见。
     */
    private static final float[] STYLE_GAIN = {1f, 3.2f, 2.8f, 2.4f, 1f, 1f, 2.6f};

    private static final int FRAME_MS = 30;
    /** 每条边的采样点数：14 个足够平滑，再多也没区别 */
    private static final int SAMPLES = 14;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private GlowView view;
    private AudioManager am;
    private boolean added;

    public AmbientGlow(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        try {
            am = (AudioManager) this.ctx.getSystemService(Context.AUDIO_SERVICE);
        } catch (Exception ignored) {
        }
    }

    public boolean canShow() {
        if (Build.VERSION.SDK_INT >= 23) {
            return Settings.canDrawOverlays(ctx);
        }
        return true;
    }

    public void show() {
        if (added) return;
        if (!canShow()) {
            Logger.w("没有悬浮窗权限，启动氛围灯不显示");
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    addView();
                } catch (Exception e) {
                    Logger.w("氛围灯创建失败: " + e);
                }
            }
        });
    }

    private void addView() {
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        Ui.init(ctx);
        int theme = 0;
        int style = 0;
        try {
            Config cfg = Config.load(ctx);
            theme = cfg.glowTheme;
            style = cfg.glowStyle;
        } catch (Exception ignored) {
        }
        view = new GlowView(ctx, theme, style);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        wm.addView(view, lp);
        added = true;
        Logger.i("启动氛围灯已显示（样式 " + STYLE_NAMES[Math.max(0, Math.min(STYLE_COUNT - 1, style))]
                + "，配色 " + THEME_NAMES[Math.max(0, Math.min(2, theme))]
                + "，计算层 " + GlowCore.version() + "）");
    }

    /** 进度联动：走过的步数越多，底色越亮一点 */
    public void setProgress(int cur, int total) {
        if (view == null) return;
        view.setProgress(cur, total);
    }

    /** 0 = 全部完成（转青绿），1 = 手动中止（转红） */
    public void finish(int mode) {
        if (view == null) return;
        view.finish(mode);
    }

    public void hide() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!added || wm == null || view == null) {
                    added = false;
                    return;
                }
                try {
                    wm.removeView(view);
                } catch (Exception ignored) {
                }
                view = null;
                added = false;
            }
        });
    }

    private boolean musicPlaying() {
        try {
            return am != null && am.isMusicActive();
        } catch (Exception e) {
            return false;
        }
    }

    private class GlowView extends View {

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] palette;
        private final int style;
        /** 本样式的峰值倍率（见 STYLE_GAIN） */
        private final float gain;

        /** 环流相位：0..1 绕周长一圈 */
        private float flow = 0f;
        /** 呼吸相位 */
        private float t = 0f;
        private float intensity = 0.52f;
        private float flash = 0f;
        private int overrideColor = 0;   // 完成/中止时的纯色，0 表示走当前样式
        private boolean fading = false;
        private int frame = 0;
        private boolean music = false;

        /** 复用的采样缓冲，避免每帧 new 数组（GC 压力） */
        private final int[] buf = new int[SAMPLES];

        GlowView(Context c, int theme, int style) {
            super(c);
            palette = THEMES[Math.max(0, Math.min(THEMES.length - 1, theme))];
            this.style = Math.max(0, Math.min(STYLE_COUNT - 1, style));
            this.gain = STYLE_GAIN[this.style];
            line.setStyle(Paint.Style.FILL);
            setBackgroundColor(Color.TRANSPARENT);
        }

        void setProgress(int cur, int total) {
            float frac = total <= 0 ? 0f : Math.min(1f, (float) cur / total);
            intensity = 0.52f + 0.22f * frac;
        }

        void finish(int mode) {
            overrideColor = mode == 0 ? 0xFF22D3EE : 0xFFEF4444;
            flash = 1f;
            fading = true;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (fading) {
                flash -= 0.05f;
                intensity -= 0.028f;
                if (intensity <= 0f) {
                    main.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            hide();
                        }
                    }, 140);
                    return;
                }
            }

            // 每 12 帧查一次有没有在放歌（约 0.36 秒一次，不必每帧都问系统）
            if (frame % 12 == 0) music = musicPlaying();
            frame++;

            float speed = music ? 0.032f : 0.021f;
            flow += speed;
            if (flow >= 1f) flow -= 1f;
            t += music ? 0.056f : 0.026f;
            if (t >= 1f) t -= 1f;

            float breathe = GlowCore.breath(t);
            if (breathe < 0f) breathe = 0f;
            float a = intensity * (0.5f + 0.5f * breathe);
            if (music) a *= 1.12f;
            if (flash > 0f) a += 0.3f * flash;
            if (a > 0.95f) a = 0.95f;

            int depth = (int) (Math.min(w, h) * 0.055f);
            if (depth < 10) depth = 10;
            int core = (int) (depth * 0.34f);

            // 第一层：贴边核心，这是"灯管"本身，峰值最亮
            band(c, w, h, 0, core, a);
            // 第二层：从核心边缘向内淡出，做出真正柔和的余光
            band(c, w, h, core, depth, a * 0.32f);
            // 贴边高亮细线：压在最外侧，让边缘有"实体灯带"的锐度
            edgeLine(c, w, h, Math.max(2, (int) (h * 0.005f)), Math.min(1f, a * 2.2f));

            postInvalidateDelayed(FRAME_MS);
        }

        /** 画一整圈光带：从 insetOuter 到 insetInner 的环带 */
        private void band(Canvas c, int w, int h, int o, int i, float alpha) {
            edgeTop(c, w, o, i, alpha);
            edgeRight(c, w, h, o, i, alpha);
            edgeBottom(c, w, h, o, i, alpha);
            edgeLeft(c, h, o, i, alpha);
        }

        private void edgeTop(Canvas c, int w, int o, int i, float alpha) {
            // 上边：左 → 右，u 从 0 到 0.25
            fill(c, 0.00f, 1, 0, 0, w, 0, 0, o, w, i, alpha);
        }

        private void edgeRight(Canvas c, int w, int h, int o, int i, float alpha) {
            // 右边：上 → 下，u 从 0.25 到 0.5
            fill(c, 0.25f, 1, 0, 0, 0, h, w - i, 0, w - o, h, alpha);
        }

        private void edgeBottom(Canvas c, int w, int h, int o, int i, float alpha) {
            // 下边：右 → 左，u 从 0.75 递减回 0.5
            fill(c, 0.75f, -1, w, 0, 0, 0, 0, h - i, w, h - o, alpha);
        }

        private void edgeLeft(Canvas c, int h, int o, int i, float alpha) {
            // 左边：下 → 上，u 从 1.0 递减到 0.75
            fill(c, 1.00f, -1, 0, h, 0, 0, o, 0, i, h, alpha);
        }

        /**
         * 一条边的实际绘制：算 SAMPLES 个颜色，用一次 LinearGradient 铺满整段。
         *
         * @param u0   这条边起点在周长上的参数（0 / 0.25 / 0.5 / 0.75 / 1.0）
         * @param dir  +1 沿边方向 u 递增，-1 递减（下边、左边）
         * @param ax/ay 渐变起点，bx/by 渐变终点
         * @param rx1/ry1/rx2/ry2 要填的矩形范围
         */
        private void fill(Canvas c, float u0, int dir,
                          float ax, float ay, float bx, float by,
                          int rx1, int ry1, int rx2, int ry2, float alpha) {
            float step = 0.25f / (SAMPLES - 1);
            for (int k = 0; k < SAMPLES; k++) {
                // 边内进度 0..1，给镜面样式用
                float tt = (SAMPLES - 1) <= 0 ? 0f : (float) k / (SAMPLES - 1);
                float u = u0 + dir * step * k;
                buf[k] = sample(u, tt, alpha);
            }
            p.setShader(new LinearGradient(ax, ay, bx, by, buf, null, Shader.TileMode.CLAMP));
            c.drawRect(Math.min(rx1, rx2), Math.min(ry1, ry2),
                    Math.max(rx1, rx2), Math.max(ry1, ry2), p);
        }

        /** 贴边细线：一圈 2dp 高亮，亮度比柔光更高，让光带像灯带 */
        private void edgeLine(Canvas c, int w, int h, int th, float alpha) {
            int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255f);
            int col;
            if (overrideColor != 0) {
                col = (a << 24) | (overrideColor & 0x00FFFFFF);
            } else {
                int rgb = color(0.5f, 0.5f);
                // 提亮：往白里靠一点
                col = (a << 24) | blendRgb(rgb, 0x00FFFFFF, 0.35f);
            }
            line.setShader(null);
            line.setColor(col);
            c.drawRect(0, 0, w, th, line);
            c.drawRect(0, h - th, w, h, line);
            c.drawRect(0, 0, th, h, line);
            c.drawRect(w - th, 0, w, h, line);
        }

        // ---------- 取色：7 种样式在这里分叉 ----------

        /**
         * 一个采样点的最终颜色（含 alpha）。
         *
         * @param u  周长参数（0..1，可能超出范围，内部环绕）
         * @param tt 边内进度（0..1），只有镜面样式会用到
         */
        private int sample(float u, float tt, float alpha) {
            if (overrideColor != 0) {
                int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255f);
                return (a << 24) | (overrideColor & 0x00FFFFFF);
            }
            float env = env(u, tt);
            float aa = alpha * env * gain;
            if (aa < 0f) aa = 0f;
            if (aa > 1f) aa = 1f;
            int a = (int) (aa * 255f);
            return (a << 24) | (color(u, tt) & 0x00FFFFFF);
        }

        /** 亮度包络：决定光带哪里亮哪里暗，这是每种样式最大的区别 */
        private float env(float u, float tt) {
            float p = u - (float) Math.floor(u);
            if (p < 0f) p += 1f;
            switch (style) {
                case 1: {           // 彗星：一个亮头 + 指数拖尾
                    float d = p - flow;
                    if (d < 0f) d += 1f;
                    return 0.02f + 0.98f * (float) Math.exp(-d * 13f);
                }
                case 2: {           // 双追：两个头，相隔半圈
                    float d1 = p - flow;
                    if (d1 < 0f) d1 += 1f;
                    float d2 = p - flow - 0.5f;
                    if (d2 < 0f) d2 += 1f;
                    float e1 = (float) Math.exp(-d1 * 13f);
                    float e2 = (float) Math.exp(-d2 * 13f);
                    return 0.02f + 0.98f * Math.max(e1, e2);
                }
                case 3: {           // 镜面：边内坐标两端 0、中点 1，光点往复跑
                    float s = 1f - Math.abs(2f * tt - 1f);
                    float ph = flow * 2f;
                    if (ph > 1f) ph = 2f - ph;
                    float d = Math.abs(s - ph);
                    return 0.02f + 0.98f * (float) Math.exp(-d * 5.5f);
                }
                case 6: {           // 电子流：短光条阵列
                    float g = p * 6f - flow * 6f;
                    g = g - (float) Math.floor(g);
                    if (g < 0.13f) return 0.07f + 0.93f * (1f - g / 0.13f);
                    return 0.04f;
                }
                default:
                    return 1f;      // 环流 / 彩虹 / 呼吸：整圈均匀
            }
        }

        /** 颜色（不带 alpha）：决定光带是什么色 */
        private int color(float u, float tt) {
            float p = u - (float) Math.floor(u);
            if (p < 0f) p += 1f;
            switch (style) {
                case 1: {           // 彗星头最亮，往白里偏
                    return blendRgb(paletteAt(p + flow), 0x00FFFFFF, 0.34f);
                }
                case 2: {           // 双追：一头紫一头青，取配色首尾
                    float d1 = p - flow;
                    if (d1 < 0f) d1 += 1f;
                    float d2 = p - flow - 0.5f;
                    if (d2 < 0f) d2 += 1f;
                    return Math.exp(-d1 * 13f) >= Math.exp(-d2 * 13f)
                            ? palette[0] : palette[palette.length - 1];
                }
                case 3: {           // 镜面：颜色随边内位置缓变
                    return blendRgb(palette[0], palette[2], tt);
                }
                case 4: {           // 彩虹：整圈连续色相
                    return Color.HSVToColor(new float[]{(p * 2f + flow) % 1f, 0.95f, 1f});
                }
                case 5: {           // 呼吸：单色，色相在首尾之间慢漂
                    float m = 0.5f + 0.5f * (float) Math.sin(t * 6.2831853f);
                    return blendRgb(palette[0], palette[palette.length - 1], m);
                }
                case 6: {           // 电子流：相邻光条交替取色
                    int i = ((int) (p * 6f)) & 1;
                    return i == 0 ? palette[0] : palette[2];
                }
                default:            // 环流：沿周长绕调色板
                    return paletteAt(p + flow);
            }
        }

        /** 沿调色板取色，位置自动环绕 */
        private int paletteAt(float v) {
            float p = v - (float) Math.floor(v);
            if (p < 0f) p += 1f;
            float x = p * palette.length;
            int i = (int) Math.floor(x);
            float f = x - i;
            int c1 = palette[i % palette.length];
            int c2 = palette[(i + 1) % palette.length];
            return blendRgb(c1, c2, f);
        }

        private int blendRgb(int c1, int c2, float f) {
            if (f <= 0f) return c1 & 0x00FFFFFF;
            if (f >= 1f) return c2 & 0x00FFFFFF;
            int r = ((c1 >> 16 & 0xFF) + (int) (((c2 >> 16 & 0xFF) - (c1 >> 16 & 0xFF)) * f));
            int g = ((c1 >> 8 & 0xFF) + (int) (((c2 >> 8 & 0xFF) - (c1 >> 8 & 0xFF)) * f));
            int b = ((c1 & 0xFF) + (int) (((c2 & 0xFF) - (c1 & 0xFF)) * f));
            return (r << 16) | (g << 8) | b;
        }
    }
}
