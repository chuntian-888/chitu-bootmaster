package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.141 音乐频谱律动条（录音棚电平表那种）
// │ 职责   一排贴底的冷白细光条，铺满整条底边，每根各自呼吸、零星冲刺、顶停、缓落
// │ 上游   MusicWaveOverlay（app 一启动就挂上，不挡点击）
// │ 下游   AudioPulse.bands / musicPlaying
// └────────────────────────────────────────────────────────────
// 本版改了三件事：
// 1. 铺满：不再把整块封在中间 780px（那就是「左右两头空着」的原因），
//    条数按屏宽自适应（目标节距 11px），宽屏窄屏都从头铺到尾；
// 2. 圆角：条不再是大方框，按真实高度画 drawRoundRect，头顶是半个胶囊，
//    半径跟着条宽和高度收，矮条也不会变成一坨椭圆；
// 3. 节奏：条多了，单根触发率按条数归一，观感仍是「零星几根冲上去」。

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;

public class MusicWave extends View implements Choreographer.FrameCallback {

    /** 条数上限（宽屏才会用满；实际条数按屏宽算，见 recalc） */
    public static final int MAX_BARS = 200;
    /** 目标节距：默认 17px 一条；v1.9.149 起可在「律动条外观」里切 疏 26 / 中 17 / 密 12 */
    private static final float[] PITCH_LEVELS = {26f, 17f, 12f};
    /** 条宽占节距的比例：细 20% / 中 30% / 粗 42%；条越宽，缝自然越窄 */
    private static final float[] BAR_LEVELS = {0.20f, 0.30f, 0.42f};
    /** 当前生效的节距与条宽比例（静态：新建的实例也直接沿用，切歌重建不会跳回默认） */
    private static volatile float pitchTarget = 17f;
    private static volatile float barRatio = 0.30f;

    /** attack：30ms，一冲就到顶 */
    private static final float TAU_ATTACK = 0.030f;
    /** release：420ms，慢慢淌下来 */
    private static final float TAU_RELEASE = 0.420f;
    /** 光晕追得更慢：时间常数是实条的 3 倍，永远是实条的余晖 */
    private static final float GLOW_LAG = 3.0f;

    /** 同时冲刺上限 */
    private static final int MAX_SPRINT = 3;

    /** 条身渐变：顶端略带透明的白 → 冷白 → 淡蓝 → 半透明蓝灰 */
    private static final int[] BAR_COLORS = {0xFFFFFFFF, 0xFFFFFFFF, 0xFFF7FCFF, 0xFFFFFFFF};
    private static final float[] BAR_STOPS = {0f, 0.30f, 0.64f, 1f};

    // —— v1.9.146：这排条也吃「我的配色」 ——
    // 专辑封面取到的三色（或专区里挑的三色）一变，这里就跟着换；
    // 没选「我的配色」时 palette 为 null，退回 v1.9.141 的冷白，观感不变。
    private static volatile int[] palette = null;
    private static volatile int paletteSig = 0;
    private int drawnSig = Integer.MIN_VALUE;
    /** 每根条自己的颜色（按横向位置在三色间插值，预计算，绘制时直接 setColor） */
    private final int[] barCol = new int[MAX_BARS];

    private final Paint pBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pPeak = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSpark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBasGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private Shader shBar, shGlow, shTop, shBaseH, shBaseGlow;
    private final PorterDuffXfermode screen = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);

    private int w, h;
    /** 实际条数（按屏宽算出来，最多 MAX_BARS） */
    private int n = 80;
    private float barW = 3.2f, pitch = 11f;
    private float blockL = 0f, blockW = 0f;
    /** 顶部基线时整块上下翻转 */
    private boolean flip = false;

    // —— 每根条的状态（全部在同一个循环里推进）——
    private final float[] baseH = new float[MAX_BARS];
    private final float[] amp = new float[MAX_BARS];
    private final float[] f1 = new float[MAX_BARS];
    private final float[] f2 = new float[MAX_BARS];
    private final float[] ph1 = new float[MAX_BARS];
    private final float[] ph2 = new float[MAX_BARS];
    private final float[] hgt = new float[MAX_BARS];
    private final float[] glow = new float[MAX_BARS];
    private final float[] target = new float[MAX_BARS];
    private final float[] peak = new float[MAX_BARS];
    private final float[] peakHold = new float[MAX_BARS];
    private final float[] nb = new float[MAX_BARS];
    private final float[] hold = new float[MAX_BARS];
    private final float[] cool = new float[MAX_BARS];
    private final boolean[] sprint = new boolean[MAX_BARS];
    private final boolean[] locked = new boolean[MAX_BARS];

    /** 整体能量（16 段平均），用来让基线、底光跟着音乐呼吸 */
    private float avgEn = 0f;

    /** v1.9.137：整块的可见度。没在放歌就淡到 0（连基线都不画），也就是「隐身」 */
    private float vis = 1f;
    /** 连续没歌的时长（秒）：留 0.30s 缓冲，切歌/短暂中断不至于立刻闪没 */
    private float quietT = 0f;
    /** v1.9.142：可见度上一次的状态，供日志对照 */
    private boolean lastVOn = true;
    /** v1.9.142：最小可见高度，太矮的条在车机上会变成一排虚点 */
    private static final float MIN_BAR_PX = 3.0f;

    private final java.util.Random rnd = new java.util.Random();
    private boolean running = false;
    private long lastNanos = 0L;
    private float t = 0f;

    public MusicWave(Context c) {
        super(c);
        for (int i = 0; i < MAX_BARS; i++) {
            baseH[i] = 0.040f + rnd.nextFloat() * 0.105f;
            amp[i] = 0.060f + rnd.nextFloat() * 0.130f;
            f1[i] = 0.58f + rnd.nextFloat() * 0.22f;
            f2[i] = 1.85f + rnd.nextFloat() * 0.35f;
            ph1[i] = i * 0.42f + rnd.nextFloat() * 0.12f;
            ph2[i] = i * 0.95f + rnd.nextFloat() * 0.20f;
            hgt[i] = baseH[i];
            glow[i] = baseH[i];
            target[i] = baseH[i];
            peakHold[i] = baseH[i];
        }
    }

    // ---------------- 尺寸 / 着色器 ----------------

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw;
        h = nh;
        // v1.9.141：铺满整条底边。条数跟屏宽走，节距按「密度」档位定，
        // 所以 1600 的车机和 900 的竖屏都是同一种观感，不再一头空一半。
        recalc();
        buildShaders();
    }

    /** v1.9.149：按节距算条数、按比例定条宽；改密度/条宽时也走这里 */
    private void recalc() {
        if (w <= 0) return;
        int cnt = Math.round(w / Math.max(6f, pitchTarget));
        if (cnt < 36) cnt = 36;
        if (cnt > MAX_BARS) cnt = MAX_BARS;
        n = cnt;
        blockL = 0f;
        blockW = w;
        pitch = blockW / (float) n;
        barW = Math.max(2.0f, Math.min(pitch * 0.92f, pitch * barRatio));
    }

    /**
     * v1.9.149：密度 / 条宽改完立刻生效 —— 不拆浮窗、不重建 View，
     * 只重算条数与条宽、重建着色器，再请求一帧重绘。
     */
    public void applyLook(int density, int bar) {
        int d = Math.max(0, Math.min(PITCH_LEVELS.length - 1, density));
        int b = Math.max(0, Math.min(BAR_LEVELS.length - 1, bar));
        pitchTarget = PITCH_LEVELS[d];
        barRatio = BAR_LEVELS[b];
        recalc();
        buildShaders();
        invalidate();
    }

    private void buildShaders() {
        int[] pal = palette;
        if (pal != null && pal.length >= 3) {
            // —— 彩色态：条身不再用垂直渐变，每根条按横向位置取三色之一 ——
            shBar = null;
            for (int i = 0; i < MAX_BARS; i++) {
                float pos = (n <= 1) ? 0.5f : i / (float) (n - 1);
                barCol[i] = lerp3(pal, pos);
            }
            // 基线跟着配色走，但掺一点白保住那条「亮芯」，不然整条会显得发闷
            int e0 = blend(pal[0], 0xFFFFFFFF, 0.42f);
            int e1 = blend(pal[1], 0xFFFFFFFF, 0.42f);
            int e2 = blend(pal[2], 0xFFFFFFFF, 0.42f);
            shBaseH = new LinearGradient(0, 0, blockW, 0,
                    new int[]{withAlpha(e0, 0x00), withAlpha(e0, 0xCC), withAlpha(e1, 0xFF),
                            withAlpha(e2, 0xCC), withAlpha(e2, 0x00)},
                    new float[]{0f, 0.06f, 0.5f, 0.94f, 1f}, Shader.TileMode.CLAMP);
            return;
        }

        for (int i = 0; i < MAX_BARS; i++) barCol[i] = 0xFFFFFFFF;
        shBar = new LinearGradient(0, -h, 0, 0, BAR_COLORS, BAR_STOPS, Shader.TileMode.CLAMP);

        // 光晕：向两侧各散出约两条宽，横向由中心白向两边透明
        float gw = barW * 2.9f;
        shGlow = new LinearGradient(-gw / 2f, 0, gw / 2f, 0,
                new int[]{0x00CFE4FF, 0x73FFFFFF, 0xB8F2F9FF, 0x73FFFFFF, 0x00CFE4FF},
                new float[]{0f, 0.22f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP);

        // 顶端那团溢光
        shTop = new RadialGradient(0, 0, Math.max(5.5f, barW * 1.9f),
                new int[]{0xCCFFFFFF, 0x44CFE4FF, 0x00000000}, new float[]{0f, 0.32f, 1f},
                Shader.TileMode.CLAMP);

        // 基线：1px 亮芯，两端淡出；上下几条极淡的辉线当外发光
        shBaseH = new LinearGradient(0, 0, blockW, 0,
                new int[]{0x00EAF4FF, 0xCCFFFFFF, 0xFFFFFFFF, 0xCCFFFFFF, 0x00EAF4FF},
                new float[]{0f, 0.06f, 0.5f, 0.94f, 1f}, Shader.TileMode.CLAMP);
        shBaseGlow = new LinearGradient(0, 0, blockW, 0,
                new int[]{0x00BFD8FF, 0x55BFD8FF, 0x88CFE4FF, 0x55BFD8FF, 0x00BFD8FF},
                new float[]{0f, 0.08f, 0.5f, 0.92f, 1f}, Shader.TileMode.CLAMP);
    }

    // ---------------- 配色 ----------------

    /** v1.9.146：外部（我的配色的三条写入路径）把三色推给这排条；null = 退回冷白 */
    public static void setPalette(int[] p) {
        int[] np = null;
        if (p != null && p.length >= 3) np = new int[]{p[0], p[1], p[2]};
        palette = np;
        paletteSig++;
    }

    /** 三色按横向位置插值：左端第 1 色、中点第 2 色、右端第 3 色 */
    private static int lerp3(int[] p, float t) {
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        float u = t * 2f;
        if (u <= 1f) return blend(p[0], p[1], u);
        return blend(p[1], p[2], u - 1f);
    }

    private static int blend(int a, int b, float k) {
        if (k < 0f) k = 0f;
        if (k > 1f) k = 1f;
        int r = (int) (((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * k));
        int g = (int) (((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * k));
        int bl = (int) ((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * k));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static int withAlpha(int c, int a) {
        return (c & 0x00FFFFFF) | (a << 24);
    }

    public void setFlip(boolean f) {
        flip = f;
    }

    // ---------------- 帧循环 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!running) {
            running = true;
            lastNanos = 0L;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        float dt = 0.016f;
        if (lastNanos != 0L) {
            dt = (nanos - lastNanos) / 1e9f;
            if (dt < 0.001f) dt = 0.001f;
            if (dt > 0.064f) dt = 0.064f;
        }
        lastNanos = nanos;
        step(dt);
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** 全幅统一推进：所有条、光晕、冷却、限流都在这一个函数里 */
    private void step(float dt) {
        t += dt;
        boolean playing = AudioPulse.musicPlaying;

        // 没歌就整块隐身。放歌 → 立刻可见；没歌连续 0.30s → 可见度降到 0
        if (playing) {
            quietT = 0f;
        } else {
            quietT += dt;
        }
        boolean gate = playing || quietT < 0.30f;
        float visT = gate ? 1f : 0f;
        float kV = 1f - (float) Math.exp(-dt / (visT > vis ? 0.14f : 0.16f));
        vis += (visT - vis) * kV;
        if (vis < 0.006f) vis = 0f;
        boolean vOn = vis > 0.01f;
        if (vOn != lastVOn) {
            lastVOn = vOn;
            Logger.i("律动条 → " + (vOn ? "显示" : "隐身") + "（playing=" + playing + " n=" + n + "）");
        }

        // 整体能量（16 段平均），做慢跟随，给基线和底光一点呼吸
        float sum = 0f;
        for (int b = 0; b < AudioPulse.BAND_COUNT; b++) {
            float e = AudioPulse.bands[b];
            sum += (e > 1f ? 1f : (e < 0f ? 0f : e));
        }
        float avg = sum / AudioPulse.BAND_COUNT;
        avgEn += (avg - avgEn) * (1f - (float) Math.exp(-dt / 0.18f));
        // 邻条次峰按 0.28s 的时间常数退下去
        float nbK = (float) Math.exp(-dt / 0.28f);
        for (int i = 0; i < n; i++) nb[i] *= nbK;

        // 占位统计：冲刺中、顶停中，以及还没落干净的（>30% 高）都算
        int active = 0;
        for (int i = 0; i < n; i++) {
            if (sprint[i] || locked[i] || hgt[i] > 0.30f) active++;
        }

        // 条数越多，单根抽中的机会越低，整排看上去的冲刺频率才稳定
        float pScale = 80f / (float) n;

        for (int i = 0; i < n; i++) {
            float en = energyFor(i);

            // —— 常态：两条不同频率的正弦叠出来的呼吸 ——
            float br = amp[i] * (0.62f * (float) Math.sin(t * f1[i] * 6.283f + ph1[i])
                    + 0.38f * (float) Math.sin(t * f2[i] * 6.283f + ph2[i]));
            float idle = baseH[i] + br;
            if (nb[i] > idle) idle = nb[i];
            if (idle < 0.012f) idle = 0.012f;
            if (idle > 0.30f) idle = 0.30f;
            if (!gate) idle = 0f;

            if (sprint[i]) {
                target[i] = peak[i];
                if (!locked[i] && hgt[i] >= peak[i] * 0.965f) {
                    locked[i] = true;
                    hold[i] = 0.07f + rnd.nextFloat() * 0.15f;   // 70~220ms
                }
                if (locked[i]) {
                    hold[i] -= dt;
                    if (hold[i] <= 0f) {
                        locked[i] = false;
                        sprint[i] = false;
                        cool[i] = 0.95f + rnd.nextFloat() * 1.7f;
                    }
                }
            } else {
                target[i] = idle;
                if (cool[i] > 0f) cool[i] -= dt;
                if (playing && cool[i] <= 0f && active < MAX_SPRINT && hgt[i] < 0.30f) {
                    float p = (0.0015f + en * 0.0055f) * pScale * dt * 60f;
                    if (rnd.nextFloat() < p) {
                        sprint[i] = true;
                        locked[i] = false;
                        peak[i] = 0.55f + rnd.nextFloat() * 0.42f;
                        active++;
                        if (i > 0) nb[i - 1] = Math.max(nb[i - 1], peak[i] * 0.42f);
                        if (i < n - 1) nb[i + 1] = Math.max(nb[i + 1], peak[i] * 0.42f);
                    }
                }
            }

            // —— 一阶跟随：上升 30ms、下落 420ms ——
            boolean rise = target[i] > hgt[i];
            float tau = rise ? TAU_ATTACK : TAU_RELEASE;
            float k = 1f - (float) Math.exp(-dt / tau);
            hgt[i] += (target[i] - hgt[i]) * k;
            if (hgt[i] < 0.010f) hgt[i] = 0.010f;

            // —— 光晕：落后实条半个拍子 ——
            float tauG = tau * GLOW_LAG;
            glow[i] += (hgt[i] - glow[i]) * (1f - (float) Math.exp(-dt / tauG));
            if (glow[i] < 0.004f) glow[i] = 0.004f;

            // —— 峰值残影 ——
            if (hgt[i] >= peakHold[i]) {
                peakHold[i] = hgt[i];
            } else {
                peakHold[i] -= dt * 0.42f;
                if (peakHold[i] < hgt[i]) peakHold[i] = hgt[i];
            }
        }
    }

    /** 第 i 根条对应的能量：16 段按对数铺开，两者对数域同构，直接按比例取 */
    private float energyFor(int i) {
        float pos = i / (float) Math.max(1, n - 1);
        int band = Math.round(pos * (AudioPulse.BAND_COUNT - 1));
        if (band < 0) band = 0;
        if (band >= AudioPulse.BAND_COUNT) band = AudioPulse.BAND_COUNT - 1;
        float e = AudioPulse.bands[band];
        return e > 1f ? 1f : (e < 0f ? 0f : e);
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (w <= 0 || h <= 0) return;
        // 没歌、且已淡完 → 一笔都不画（连基线都不留），彻底隐身
        if (vis <= 0.01f) return;
        // v1.9.146：配色一变（专辑取色 / 专区套用 / 切回预设）就重建一次，别每帧重建
        int sig = paletteSig;
        if (sig != drawnSig) {
            drawnSig = sig;
            buildShaders();
        }

        float lineY = flip ? 1f : h - 1f;
        float dir = flip ? -1f : 1f;

        canvas.save();
        canvas.translate(blockL, 0);
        drawBaseline(canvas, lineY, avgEn);
        canvas.restore();

        // v1.9.142 定稿：只画条身自己
        // —— 光晕、峰值残影、顶端光团全部去掉。它们贴在深色车机桌面上会变成
        //    一排灰色小方块，看着像「大方框」；参考图那种干净冷白条才是要的。
        canvas.save();
        float baseY = lineY;
        if (flip) {
            canvas.translate(0, h);
            canvas.scale(1f, -1f);
        }

        if (shBar != null) pBar.setShader(shBar);
        for (int i = 0; i < n; i++) {
            float s = hgt[i];
            if (s <= 0.004f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            float lv = 1f;
            // 彩色态：每根条按自己的位置取色（预计算在 barCol），不走垂直渐变
            if (shBar == null) {
                pBar.setShader(null);
                pBar.setColor(barCol[i]);
            }
            pBar.setAlpha((int) (255f * lv * ex * vis));
            float hh = h * s;
            if (hh < MIN_BAR_PX) hh = MIN_BAR_PX;
            float rad = Math.min(barW * 0.5f, hh * 0.5f);
            canvas.save();
            canvas.translate(cx, baseY);
            r.set(-barW / 2f, -hh, barW / 2f, 0f);
            canvas.drawRoundRect(r, rad, rad, pBar);
            canvas.restore();
        }
        canvas.restore();

        // 基线最后再压一遍亮芯
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaselineCore(canvas, lineY);
        canvas.restore();
    }

    /** 横向柔光包络：全宽铺满，只让最边上轻微收一点，不在中间搞山峰 */
    private float envelope(int i) {
        if (n <= 1) return 1f;
        float pos = i / (float) (n - 1);
        return 0.90f + 0.10f * (float) Math.cos((pos - 0.5f) * 3.14159f);
    }

    private void drawBaseline(Canvas canvas, float y, float en) {
        drawBaselineCore(canvas, y);
    }

    private void drawBaselineCore(Canvas canvas, float y) {
        pBase.setShader(shBaseH);
        pBase.setAlpha((int) (150 * vis));
        r.set(0, y - 0.7f, blockW, y + 0.7f);
        canvas.drawRect(r, pBase);
        pBase.setAlpha((int) (120 * vis));
        r.set(0, y - 0.5f, blockW, y + 0.5f);
        canvas.drawRect(r, pBase);
        pBase.setAlpha((int) (150 * vis));
    }
}
