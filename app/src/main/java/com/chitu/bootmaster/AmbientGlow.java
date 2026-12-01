package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 启动过程的屏幕氛围灯：四边多色环流光带 + 呼吸 BootService GlowCore.java → libglowcore.so
// │ 职责   
// │ 上游   
// │ 下游   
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
 * 启动过程「屏幕氛围灯」（v1.9.112 参考 Muviz Edge 的做法重做）。
 *
 * 与 v1.9.111 的区别：
 * 1) 不再是单色呼吸，而是沿屏幕周长铺一条「多色环流」光带：紫 → 蓝 → 青 → 粉循环，色彩沿边持续绕行；
 * 2) 每条边分内外两层台阶（外浓内淡），做出向屏幕内部真正淡出的柔光，而不是一刀切的硬边；
 * 3) 检测系统是否正在放音乐（AudioManager.isMusicActive），放歌时呼吸加快、亮度略抬；
 * 4) 三套配色可选（极光 / 霓虹 / 单色紫），配置在 Config.glowTheme。
 */
public class AmbientGlow {

    /** 配色一：极光（紫 → 蓝 → 青 → 粉） */
    public static final int[][] THEMES = {
            {0xFF7C3AED, 0xFF3B82F6, 0xFF22D3EE, 0xFFEC4899},
            {0xFF22D3EE, 0xFF3B82F6, 0xFF8B5CF6, 0xFF06B6D4},
            {0xFF8B5CF6, 0xFFA855F7, 0xFF7C3AED, 0xFF8B5CF6},
    };
    public static final String[] THEME_NAMES = {"极光", "霓虹", "单色紫"};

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
        try {
            theme = Config.load(ctx).glowTheme;
        } catch (Exception ignored) {
        }
        view = new GlowView(ctx, theme);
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
        Logger.i("启动氛围灯已显示（配色 " + THEME_NAMES[Math.max(0, Math.min(2, theme))] + "，计算层 " + GlowCore.version() + "）");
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
        private final int[] palette;

        /** 环流相位：0..1 绕周长一圈 */
        private float flow = 0f;
        /** 呼吸相位 */
        private float t = 0f;
        private float intensity = 0.34f;
        private float flash = 0f;
        private int overrideColor = 0;   // 完成/中止时的纯色，0 表示走多色环流
        private boolean fading = false;
        private int frame = 0;
        private boolean music = false;

        GlowView(Context c, int theme) {
            super(c);
            palette = THEMES[Math.max(0, Math.min(THEMES.length - 1, theme))];
            setBackgroundColor(Color.TRANSPARENT);
        }

        void setProgress(int cur, int total) {
            float frac = total <= 0 ? 0f : Math.min(1f, (float) cur / total);
            intensity = 0.32f + 0.18f * frac;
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

            // 每 12 帧查一次有没有在放歌（约 0.4 秒一次，不必每帧都问系统）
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
            if (a > 0.88f) a = 0.88f;

            int depth = (int) (Math.min(w, h) * 0.17f);
            int half = depth / 2;

            // 外层：贴边的浓光
            band(c, w, h, 0, half, a);
            // 内层：向内淡出的一半，做出柔边
            band(c, w, h, half, depth, a * 0.42f);

            postInvalidateDelayed(30);
        }

        /** 画一整圈「台阶」光带：从 insetOuter 到 insetInner 的环带 */
        private void band(Canvas c, int w, int h, int o, int i, float alpha) {
            edgeTop(c, w, o, i, alpha);
            edgeRight(c, w, h, o, i, alpha);
            edgeBottom(c, w, h, o, i, alpha);
            edgeLeft(c, h, o, i, alpha);
        }

        private void edgeTop(Canvas c, int w, int o, int i, float alpha) {
            int[] cols = cols(0.00f, 0.125f, alpha);
            p.setShader(new LinearGradient(0, 0, w, 0, cols, null, Shader.TileMode.CLAMP));
            c.drawRect(0, o, w, i, p);
        }

        private void edgeRight(Canvas c, int w, int h, int o, int i, float alpha) {
            int[] cols = cols(0.25f, 0.125f, alpha);
            p.setShader(new LinearGradient(0, 0, 0, h, cols, null, Shader.TileMode.CLAMP));
            c.drawRect(w - i, o, w - o, h - o, p);
        }

        private void edgeBottom(Canvas c, int w, int h, int o, int i, float alpha) {
            int[] cols = cols(0.75f, -0.125f, alpha);
            p.setShader(new LinearGradient(0, 0, w, 0, cols, null, Shader.TileMode.CLAMP));
            c.drawRect(0, h - i, w, h - o, p);
        }

        private void edgeLeft(Canvas c, int h, int o, int i, float alpha) {
            int[] cols = cols(1.00f, -0.125f, alpha);
            p.setShader(new LinearGradient(0, h, 0, 0, cols, null, Shader.TileMode.CLAMP));
            c.drawRect(o, 0, i, h, p);
        }

        /** v1.9.113：一条边的三点取色交给原生层（GlowCore.colors），一次 JNI 算完 */
        private int[] cols(float u0, float step, float alpha) {
            if (overrideColor != 0) {
                int c = colorAt(u0, alpha);
                return new int[]{c, c, c};
            }
            return GlowCore.colors(palette, u0, step, flow, 3, alpha);
        }

        /** 沿周长取色：u 环绕到调色板，alpha 按呼吸强度注入 */
        private int colorAt(float u, float alpha) {
            int base;
            if (overrideColor != 0) {
                base = overrideColor;
            } else {
                float pz = (u + flow) % 1f;
                if (pz < 0f) pz += 1f;
                float x = pz * palette.length;
                int idx = (int) Math.floor(x);
                int next = (idx + 1) % palette.length;
                base = blend(palette[idx % palette.length], palette[next], x - idx);
            }
            int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255);
            return Color.argb(a, Color.red(base), Color.green(base), Color.blue(base));
        }

        private int blend(int c1, int c2, float f) {
            if (f <= 0f) return c1;
            if (f >= 1f) return c2;
            int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f);
            int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f);
            int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f);
            return Color.rgb(r, g, b);
        }
    }
}
