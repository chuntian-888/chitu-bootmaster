package com.chitu.bootmaster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * 启动过程「屏幕氛围灯」：四边内发光，沿周长缓慢环流。
 * 不拦触摸（FLAG_NOT_TOUCHABLE），纯装饰，流程结束自行淡出。
 * 色相走 HSV 环流：紫 → 品红 → 紫，完成态转青绿、中止态转红，各闪一下再淡出。
 */
public class AmbientGlow {

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private GlowView view;
    private boolean added;

    public AmbientGlow(Context ctx) {
        this.ctx = ctx.getApplicationContext();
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
        view = new GlowView(ctx);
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
        Logger.i("启动氛围灯已显示");
    }

    /** 进度联动：走过的步数越多，底色越亮一点，收尾时最亮 */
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

    public boolean isShowing() {
        return added;
    }

    private class GlowView extends View {

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final float[] hsv = new float[3];
        private float t = 0f;              // 0..1 呼吸相位
        private float intensity = 0.30f;   // 整体强度
        private float flash = 0f;          // 完成/中止时的额外闪光
        private float stateHue = 268f;     // 默认紫
        private boolean fading = false;

        GlowView(Context c) {
            super(c);
            setBackgroundColor(Color.TRANSPARENT);
        }

        void setProgress(int cur, int total) {
            float frac = total <= 0 ? 0f : Math.min(1f, (float) cur / total);
            intensity = 0.28f + 0.16f * frac;
        }

        void finish(int mode) {
            stateHue = mode == 0 ? 188f : 0f;
            flash = 1f;
            fading = true;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (fading) {
                flash -= 0.055f;
                intensity -= 0.022f;
                if (intensity <= 0f) {
                    main.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            hide();
                        }
                    }, 120);
                    return;
                }
            }

            t += 0.017f;
            if (t >= 1f) t -= 1f;
            float breathe = 0.55f + 0.45f * (float) Math.sin(t * Math.PI * 2);
            if (breathe < 0f) breathe = 0f;

            float a = intensity * (0.55f + 0.45f * breathe);
            if (flash > 0f) a += 0.32f * flash;
            if (a > 0.85f) a = 0.85f;

            int depth = (int) (Math.min(w, h) * 0.165f);
            float flow = t * 34f;   // 环流：每条边色相依次错开

            // 上边：向内淡出
            edge(c, 0, 0, 0, depth, stateHue + flow, a, true);
            // 下边
            edge(c, 0, h, 0, h - depth, stateHue + flow + 52, a * 0.92f, true);
            // 左边：横向向内淡出
            edgeH(c, 0, 0, depth, 0, stateHue + flow + 26, a * 0.96f);
            // 右边
            edgeH(c, w, 0, w - depth, 0, stateHue + flow + 78, a * 0.96f);

            postInvalidateDelayed(30);
        }

        /** 横向铺满、纵向渐隐（上下两条边用） */
        private void edge(Canvas c, float x, float y0, float x2, float y1, float hue, float alpha, boolean vertical) {
            int w = getWidth();
            int col = hueColor(hue, alpha);
            int clear = hueColor(hue, 0f);
            LinearGradient g = new LinearGradient(x, y0, x2, y1, col, clear, Shader.TileMode.CLAMP);
            p.setShader(g);
            c.drawRect(0, Math.min(y0, y1), w, Math.max(y0, y1), p);
        }

        /** 纵向铺满、横向渐隐（左右两条边用） */
        private void edgeH(Canvas c, float x0, float y, float x1, float y2, float hue, float alpha) {
            int h = getHeight();
            int col = hueColor(hue, alpha);
            int clear = hueColor(hue, 0f);
            LinearGradient g = new LinearGradient(x0, y, x1, y2, col, clear, Shader.TileMode.CLAMP);
            p.setShader(g);
            c.drawRect(Math.min(x0, x1), 0, Math.max(x0, x1), h, p);
        }

        private int hueColor(float hue, float alpha) {
            hsv[0] = ((hue % 360f) + 360f) % 360f;
            hsv[1] = 0.62f;
            hsv[2] = 1f;
            int base = Color.HSVToColor(0, hsv);
            int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255);
            return Color.argb(a, Color.red(base), Color.green(base), Color.blue(base));
        }
    }
}
