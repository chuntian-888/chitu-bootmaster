package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 材质规范：按组件类型分发玻璃底（卡片 / 操作区 / 弹窗）+ 主按钮柔光
// │ 职责   一套参数表，同一类组件永远同一组数值；控件只报"我是什么"，不自己调 alpha
// │ 上游   Config.skinGlass / skinFrost / skinGlow
// │ 下游   Ui.card / Ui.cardAccent / 侧栏 / Dlg
// └──────────────────────────────────────────────────────────

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

import java.util.Random;

/**
 * v1.9.173：材质规范。
 *
 * 一、透明度分层（越靠上层越实，保证文字对比和可点区域清楚）
 *   页面底 —— 纯色，不透明
 *   卡片   —— 88%（毛玻璃 88%，磨砂 90%），能透一点底色但文字清楚
 *   操作区（侧栏 / 底部栏）—— 95%，导航区域不做过度透明
 *   弹窗   —— 98%，压在一切上面，必须最实
 *   按钮   —— 不透明渐变，绝不做玻璃
 *
 * 二、颗粒（散射）只给卡片：卡片面积小、又常压在页面上，颗粒让"雾面"成立；
 *   侧栏和弹窗是大面积，加颗粒在复杂背景上会显脏，所以一律不加。
 *
 * 三、边界：每层都有 1~1.2px 冷白描边 + 分层阴影（卡片 10 / 操作区 8 / 弹窗 14），
 *   卡片和背景不许糊在一起；强调卡用紫描边区分主次。
 *
 * 四、不跑实时模糊：Android 8.1 没有 RenderEffect（要 API 31），
 *   毛玻璃是"半透冷色底 + 两团环境反射 + 细颗粒 + 亮边"画出来的，零离屏、零掉帧。
 */
public class Skin {

    /** 卡面：原样 */
    public static final int GLASS_NONE = 0;
    /** 卡面：磨砂玻璃（中性、柔光、几乎无色） */
    public static final int GLASS_FROST = 1;
    /** 卡面：毛玻璃（冷色折射 + 颗粒散射） */
    public static final int GLASS_BLUR = 2;
    /** 卡面：液态玻璃（压扁液面高光 + 侧壁折射 + 底部厚度 + 双描边，只上卡片） */
    public static final int GLASS_LIQUID = 3;

    /** 普通卡片 */
    public static final int KIND_CARD = 0;
    /** 强调卡片（紫描边，主次分明） */
    public static final int KIND_CARD_ACCENT = 1;
    /** 操作区：侧栏 / 底部栏 */
    public static final int KIND_BAR = 2;
    /** 弹窗 */
    public static final int KIND_DIALOG = 3;

    public static int glassMode = GLASS_NONE;
    public static boolean btnGlow = false;

    /** 玻璃底缓存总预算 40MB：车机显存和 CPU 共享 DDR，不能让缓存把带宽和内存吃满 */
    private static final long CACHE_BUDGET = 40L * 1024L * 1024L;
    private static long cacheUsed = 0L;

    static boolean reserve(long bytes) {
        if (cacheUsed + bytes > CACHE_BUDGET) return false;
        cacheUsed += bytes;
        return true;
    }

    static void release(long bytes) {
        cacheUsed -= bytes;
        if (cacheUsed < 0L) cacheUsed = 0L;
    }

    public static void apply(Config c) {
        if (c == null) return;
        glassMode = c.skinLiquid ? GLASS_LIQUID
                : (c.skinFrost ? GLASS_BLUR : (c.skinGlass ? GLASS_FROST : GLASS_NONE));
        btnGlow = c.skinGlow;
    }

    // ═════════ 材质分发 ═════════

    /**
     * 按材质规范给容器上底。没开玻璃返回 null，调用方走原来的实色底。
     *
     * @param kind    KIND_*，决定透明度档位、要不要颗粒、描边粗细
     * @param radiusDp 圆角（设计单位）
     * @param accent  强调（紫描边）
     */
    public static Drawable surface(int kind, float radiusDp, boolean accent) {
        if (glassMode == GLASS_NONE) return null;
        return new GlassBg(radiusDp, kind, accent, glassMode);
    }

    /** 阴影层次：卡片 10 / 强调卡 12 / 操作区 8 / 弹窗 14 */
    public static int elevation(int kind) {
        if (kind == KIND_DIALOG) return 14;
        if (kind == KIND_BAR) return 8;
        if (kind == KIND_CARD_ACCENT) return 12;
        return 10;
    }

    /** 毛玻璃的颗粒：64×64 稀疏噪点，平铺；只给卡片用 */
    private static Bitmap noiseTile;

    private static Bitmap noise() {
        if (noiseTile != null) return noiseTile;
        int n = 64;
        Bitmap bm = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        int[] px = new int[n * n];
        Random r = new Random(20261204L);
        for (int i = 0; i < px.length; i++) {
            if (r.nextInt(100) < 20) {
                int a = 4 + r.nextInt(10);                    // 远看是雾面，近看才见颗粒
                int v = r.nextInt(100) < 62 ? 0xFF : 0x00;
                px[i] = (a << 24) | (v << 16) | (v << 8) | v;
            } else {
                px[i] = 0;
            }
        }
        bm.setPixels(px, 0, n, 0, 0, n, n);
        noiseTile = bm;
        return bm;
    }

    static class GlassBg extends Drawable {
        private final float radius;
        private final int kind;
        private final boolean accent;
        private final int mode;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        GlassBg(float radiusDp, int kind, boolean accent, int mode) {
            radius = Ui.px(radiusDp);
            this.kind = kind;
            this.accent = accent;
            this.mode = mode;
        }

        // ── 低端 GPU 优化（Atom x5-E3940 / HD Graphics 500，12 EU，约 187 GFLOPS）──
        // 玻璃底是纯静态的，跟内容无关：整块离屏画一次存成 Bitmap，之后每帧只做 1 次 blit，
        // 而不是 6~8 层全卡面积 alpha 混合。12 EU 的老核显最怕的就是大面积叠加混合。
        private Bitmap cache;

        /** 这块缓存占的字节数，用来结算给全局预算 */
        private long cacheBytes = 0;

        @Override
        protected void onBoundsChange(Rect bounds) {
            drop();                  // 尺寸变了（转屏 / 重建）才丢缓存
        }

        @Override
        public boolean setVisible(boolean visible, boolean restart) {
            // 切页不丢缓存：重建比 blit 贵得多，40MB 预算本来就够放下几页
            return super.setVisible(visible, restart);
        }

        private void drop() {
            if (cache != null) {
                // 不主动 recycle：渲染线程可能还在引用这块纹理，交给 GC 收拾更安全
                Skin.release(cacheBytes);
            }
            cache = null;
            cacheBytes = 0;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            if (cache == null && !buildCache(b.width(), b.height())) {
                paintInto(canvas, b.left, b.top, b.width(), b.height());
                return;
            }
            canvas.drawBitmap(cache, b.left, b.top, null);
        }

        /** 单块超过 1.6M 像素、或全局已超 40MB 就不再缓存，避免吃显存（车机是共享内存） */
        private boolean buildCache(int w, int h) {
            if ((long) w * h > 1600000L) return false;
            long bytes = (long) w * h * 4L;
            if (!Skin.reserve(bytes)) return false;
            try {
                cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError e) {
                Skin.release(bytes);
                cache = null;
                return false;
            }
            cacheBytes = bytes;
            Canvas cc = new Canvas(cache);
            paintInto(cc, 0, 0, w, h);
            return true;
        }

        private void paintInto(Canvas canvas, float left, float top, float w, float h) {
            rect.set(left, top, left + w, top + h);
            boolean card = (kind == KIND_CARD || kind == KIND_CARD_ACCENT);
            boolean liquid = card && mode == GLASS_LIQUID;   // 液态只上卡片，侧栏和弹窗不铺
            boolean blur = !liquid && mode == GLASS_BLUR;

            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(255);
            paint.setShader(null);

            if (liquid) {
                // ① 底：比毛玻璃再清透一点，但仍 82%，文字压得住
                paint.setColor(0xD20F1424);
                canvas.drawRoundRect(rect, radius, radius, paint);

                // ② 液相梯度：上亮、中部偏青、底部压暗，像一汪有厚度的液体
                paint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                        new int[]{0x20FFFFFF, 0x12A8C4FF, 0x0A0B0F1E},
                        new float[]{0f, 0.38f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setShader(null);

                // ③ 液面高光：贴着顶边的一枚压扁椭圆 —— 是一道亮带，不是一团白雾
                //    只在上部 34% 高度内混合，面积压到三分之一
                float cx = rect.centerX();
                float cy = rect.top + h * 0.09f;
                float rw = Math.min(w * 0.34f, Ui.px(380));
                canvas.save();
                canvas.clipRect(rect.left, rect.top, rect.right, rect.top + h * 0.34f);
                canvas.translate(cx, cy);
                canvas.scale(1f, 0.14f);
                paint.setShader(new RadialGradient(0, 0, rw,
                        new int[]{0x5AFFFFFF, 0x1690C0FF, 0x00FFFFFF},
                        new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(0, 0, rw, paint);
                paint.setShader(null);
                canvas.restore();

                // ④ 两侧壁折射：左右各一条窄亮带，只画 18px 宽的边条
                canvas.save();
                canvas.clipRect(rect.left, rect.top, rect.left + Ui.px(18), rect.bottom);
                paint.setShader(new LinearGradient(rect.left, 0, rect.left + Ui.px(14), 0,
                        0x26FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setShader(null);
                canvas.restore();
                canvas.save();
                canvas.clipRect(rect.right - Ui.px(18), rect.top, rect.right, rect.bottom);
                paint.setShader(new LinearGradient(rect.right - Ui.px(14), 0, rect.right, 0,
                        0x00FFFFFF, 0x26FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setShader(null);
                canvas.restore();

                // ⑤ 底部内阴影：液体的厚度压在最下面，只作用在底部 30px
                canvas.save();
                canvas.clipRect(rect.left, rect.bottom - Ui.px(32), rect.right, rect.bottom);
                paint.setShader(new LinearGradient(0, rect.bottom - Ui.px(26), 0, rect.bottom,
                        0x00FFFFFF, 0x3C000000, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setShader(null);
                canvas.restore();
            } else {
                // ① 底：透明度按层级取档，操作区和弹窗不做过渡透
                paint.setColor(base(blur));
                canvas.drawRoundRect(rect, radius, radius, paint);

                // ② 竖向高光
                paint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                        blur ? new int[]{0x349CC2FF, 0x125E4EB4, 0x07161A38}
                             : new int[]{0x26FFFFFF, 0x12FFFFFF, 0x06FFFFFF},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, paint);

                // ③ 环境反射：卡片给两团（有材质细节），操作区/弹窗只给顶部一道淡光（不乱）
                if (card) {
                    if (blur) {
                        paint.setShader(new RadialGradient(rect.left + w * 0.16f, rect.top - h * 0.18f,
                                Math.max(w, h) * 0.86f,
                                new int[]{0x36E6F1FF, 0x148FB6FF, 0x00A98CFF},
                                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                        canvas.drawRoundRect(rect, radius, radius, paint);
                        paint.setShader(new RadialGradient(rect.right - w * 0.06f, rect.top + h * 0.10f,
                                Math.max(w, h) * 0.62f,
                                new int[]{0x1EA97CFF, 0x0E5F3FC8, 0x00FFFFFF},
                                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                        canvas.drawRoundRect(rect, radius, radius, paint);
                    } else {
                        paint.setShader(new LinearGradient(rect.left, rect.top,
                                rect.left + w * 0.55f, rect.top + h * 0.75f,
                                0x1EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                        canvas.drawRoundRect(rect, radius, radius, paint);
                    }
                } else {
                    paint.setShader(new LinearGradient(0, rect.top, 0, rect.top + Math.min(h, Ui.px(120)),
                            0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                    canvas.drawRoundRect(rect, radius, radius, paint);
                }
                paint.setShader(null);

                // ④ 颗粒：只有毛玻璃的卡片有；操作区/弹窗和液态一律不加
                if (blur && card) {
                    Bitmap bmp = noise();
                    paint.setShader(new android.graphics.BitmapShader(
                            bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
                    paint.setAlpha(accent ? 200 : 255);
                    canvas.drawRoundRect(rect, radius, radius, paint);
                    paint.setShader(null);
                }
            }

            // ⑤ 顶部切边高光：液态最亮，毛玻璃次之，操作区不做
            if (kind != KIND_BAR) {
                float ly = rect.top + Math.max(1f, Ui.px(liquid ? 1f : (blur ? 1.2f : 1.6f)));
                float pad = radius * (blur || liquid ? 0.42f : 0.55f);
                Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
                lp.setStyle(Paint.Style.STROKE);
                lp.setStrokeWidth(Math.max(1f, Ui.px(liquid ? 2f : (blur ? 1.8f : 1.4f))));
                lp.setShader(new LinearGradient(rect.left + pad, 0, rect.right - pad, 0,
                        liquid ? new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF}
                               : (blur ? new int[]{0x00FFFFFF, 0x99EAF3FF, 0x00FFFFFF}
                                       : new int[]{0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF}),
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawLine(rect.left + pad, ly, rect.right - pad, ly, lp);
            }

            // ⑥ 描边：边界必须清楚；液态用「外亮内暗」双层，玻璃厚度才看得出
            if (liquid) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setShader(null);
                paint.setStrokeWidth(Math.max(1f, Ui.px(1.4f)));
                paint.setColor(accent ? 0x77B9A6FF : 0x66FFFFFF);
                RectF o = new RectF(rect);
                o.inset(Ui.px(0.7f), Ui.px(0.7f));
                canvas.drawRoundRect(o, Math.max(0, radius - Ui.px(0.7f)), Math.max(0, radius - Ui.px(0.7f)), paint);

                paint.setStrokeWidth(Math.max(1f, Ui.px(1f)));
                paint.setColor(0x26000000);
                RectF i = new RectF(rect);
                i.inset(Ui.px(2.4f), Ui.px(2.4f));
                canvas.drawRoundRect(i, Math.max(0, radius - Ui.px(2.4f)), Math.max(0, radius - Ui.px(2.4f)), paint);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, Ui.px(strokeWidth())));
            paint.setColor(strokeColor());
            RectF s = new RectF(rect);
            float half = Math.max(1f, Ui.px(1)) / 2f;
            s.inset(half, half);
            canvas.drawRoundRect(s, radius, radius, paint);
        }

        private int base(boolean blur) {
            if (blur) {
                if (kind == KIND_DIALOG) return 0xFA101420;   // 98%
                if (kind == KIND_BAR) return 0xF20C1018;      // 95%
                return 0xE00C101C;                            // 88%
            }
            if (kind == KIND_DIALOG) return 0xFA1D1D27;
            if (kind == KIND_BAR) return 0xF215151C;
            return 0xE6181822;                                // 90%
        }

        private float strokeWidth() {
            if (kind == KIND_BAR) return 1f;
            if (kind == KIND_DIALOG) return 1.2f;
            return mode == GLASS_BLUR ? 1.2f : 1f;
        }

        private int strokeColor() {
            if (kind == KIND_BAR) return 0x24FFFFFF;
            if (kind == KIND_DIALOG) return accent ? 0x5A8B5CF6 : 0x44FFFFFF;
            return accent ? 0x55A98BFF : (mode == GLASS_BLUR ? 0x3FEAF3FF : 0x33FFFFFF);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    // ═════════ 主按钮柔光 ═════════

    /**
     * 主按钮：中间是原来的不透明渐变胶囊，外面套两圈紫粉柔光。
     * 按钮本体一律不透明 —— 玻璃材质只出现在容器层，操作元件永远保持最高对比。
     * 没有画到 view 外面（Android 8.1 会裁剪），用 LayerDrawable 在按钮矩形里内缩。
     */
    public static Drawable glowPill(int[] colors) {
        GradientDrawable halo = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x388B5CF6, 0x38EC4899});
        halo.setCornerRadius(Ui.px(999));

        GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x5C8B5CF6, 0x5CEC4899});
        ring.setCornerRadius(Ui.px(999));

        GradientDrawable core = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        core.setCornerRadius(Ui.px(999));
        core.setStroke(Math.max(1, Ui.px(1)), 0x59FFFFFF);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{halo, ring, core});
        ld.setLayerInset(1, Ui.px(3), Ui.px(3), Ui.px(3), Ui.px(3));
        ld.setLayerInset(2, Ui.px(6), Ui.px(6), Ui.px(6), Ui.px(6));
        return ld;
    }

}
