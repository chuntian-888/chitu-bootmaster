package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.130 音乐频谱律动条（录音棚电平表那种）
// │ 职责   一排在底部基线上呼吸的冷白细光条，每根各自随机冲刺、顶停、缓落
// │ 上游   MusicWaveOverlay（app 一启动就挂上，不挡点击）
// │ 下游   AudioPulse.bands / musicPlaying（拿不到真频谱就纯合成节奏）
// └────────────────────────────────────────────────────────────
// 设计要点（跟 v1.9.126 那版的区别）：
// 1. 单循环（Choreographer）统一算 30 根条的包络，绝不给每根条各挂定时器；
// 2. 只走 scaleY：条本身永远是「满高 4px 宽」的一个形状，靠 canvas.scale 纵向压扁，
//    绝不改 height，所以圆角、渐变都随比例一起缩，短条就是一道亮线；
// 3. 冲刺是「快起 → 顶住 → 慢落」：attack 时间常数 30ms、release 420ms，
//    顶停用布尔锁 + 倒计时（只设一次），不在每帧重置，否则条会永远黏在顶上；
// 4. 同时冲刺上限 3 根，其余继续在底部游走，节奏才有起伏而不是齐跳。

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

    /** 条数：写死 30 根，跟参考规格一致 */
    public static final int BARS = 30;

    /** attack：30ms，一冲就到顶 */
    private static final float TAU_ATTACK = 0.030f;
    /** release：420ms，慢慢淌下来 */
    private static final float TAU_RELEASE = 0.420f;
    /** 光晕追得更慢：时间常数是实条的 3 倍，永远是实条的余晖 */
    private static final float GLOW_LAG = 3.0f;

    /** 同时冲刺上限 */
    private static final int MAX_SPRINT = 3;

    /** 条身渐变：白 → 冷白 → 淡蓝 → 蓝灰，从上到下 */
    private static final int[] BAR_COLORS = {0xFFFFFFFF, 0xFFF6FAFF, 0xFFD3E3F7, 0xFF8FA6C4};
    private static final float[] BAR_STOPS = {0f, 0.34f, 0.68f, 1f};

    private final Paint pBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBasGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private Shader shBar, shGlow, shTop, shBaseH, shBaseGlow;
    private final PorterDuffXfermode screen = new PorterDuffXfermode(PorterDuff.Mode.SCREEN);

    private int w, h;
    private float barW = 4f, pitch = 8f;
    /** 30 根条组成的那块「表」铺在容器正中，宽度超过 MAX_BLOCK 就不再铺开，免得散成一片 */
    private float blockL = 0f, blockW = 0f;
    private static final float MAX_BLOCK = 780f;
    /** 顶部基线时整块上下翻转 */
    private boolean flip = false;

    // —— 每根条的状态（全部在同一个循环里推进）——
    private final float[] baseH = new float[BARS];   // 常态高度 2.5%~11%
    private final float[] amp = new float[BARS];     // 呼吸振幅 5%~15%
    private final float[] f1 = new float[BARS];      // 慢正弦
    private final float[] f2 = new float[BARS];      // 快正弦
    private final float[] ph1 = new float[BARS];
    private final float[] ph2 = new float[BARS];
    private final float[] hgt = new float[BARS];     // 实条当前 scale（0~1）
    private final float[] glow = new float[BARS];    // 光晕当前 scale，落后于 hgt
    private final float[] target = new float[BARS];
    private final float[] peak = new float[BARS];    // 本次冲刺的目标高度
    private final float[] hold = new float[BARS];    // 顶停留秒数（倒计时）
    private final float[] cool = new float[BARS];    // 冷却秒数
    private final boolean[] sprint = new boolean[BARS];
    private final boolean[] locked = new boolean[BARS];

    private final java.util.Random rnd = new java.util.Random();
    private boolean running = false;
    private long lastNanos = 0L;
    private float t = 0f;

    public MusicWave(Context c) {
        super(c);
        for (int i = 0; i < BARS; i++) {
            // 常态：2.5% ~ 11%，看着就是底部一条不齐的短线
            baseH[i] = 0.025f + rnd.nextFloat() * 0.085f;
            amp[i] = 0.05f + rnd.nextFloat() * 0.10f;
            f1[i] = 0.45f + rnd.nextFloat() * 0.65f;
            f2[i] = 1.60f + rnd.nextFloat() * 1.70f;
            ph1[i] = rnd.nextFloat() * 6.283f;
            ph2[i] = rnd.nextFloat() * 6.283f;
            hgt[i] = baseH[i];
            glow[i] = baseH[i];
            target[i] = baseH[i];
        }
    }

    // ---------------- 尺寸 / 着色器 ----------------

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw;
        h = nh;
        // 30 根排成一块紧凑的电平表：条宽 ≈ 节距一半（对应 4px 条 + 4px 间距的节奏），
        // 块宽封顶 MAX_BLOCK，屏太宽时居中而不是拉成一片稀疏的线
        blockW = Math.min(w, MAX_BLOCK);
        blockL = (w - blockW) / 2f;
        pitch = blockW / (float) BARS;
        barW = Math.max(2.5f, Math.min(9f, pitch * 0.48f));
        buildShaders();
    }

    private void buildShaders() {
        shBar = new LinearGradient(0, -h, 0, 0, BAR_COLORS, BAR_STOPS, Shader.TileMode.CLAMP);

        // 光晕：向两侧各散出约一条宽，横向由中心白向两边透明
        float gw = barW * 3.0f;
        shGlow = new LinearGradient(-gw / 2f, 0, gw / 2f, 0,
                new int[]{0x00CFE4FF, 0x66FFFFFF, 0xAAEEF6FF, 0x66FFFFFF, 0x00CFE4FF},
                new float[]{0f, 0.20f, 0.5f, 0.80f, 1f}, Shader.TileMode.CLAMP);

        // 顶端那团溢光
        shTop = new RadialGradient(0, 0, Math.max(10f, barW * 3.4f),
                new int[]{0xCCFFFFFF, 0x44CFE4FF, 0x00000000}, new float[]{0f, 0.32f, 1f},
                Shader.TileMode.CLAMP);

        // 基线：1px 亮芯，两端淡出；上下几条极淡的辉线当外发光
        shBaseH = new LinearGradient(0, 0, blockW, 0,
                new int[]{0x00EAF4FF, 0xCCFFFFFF, 0xFFFFFFFF, 0xCCFFFFFF, 0x00EAF4FF},
                new float[]{0f, 0.12f, 0.5f, 0.88f, 1f}, Shader.TileMode.CLAMP);
        shBaseGlow = new LinearGradient(0, 0, blockW, 0,
                new int[]{0x00BFD8FF, 0x55BFD8FF, 0x88CFE4FF, 0x55BFD8FF, 0x00BFD8FF},
                new float[]{0f, 0.14f, 0.5f, 0.86f, 1f}, Shader.TileMode.CLAMP);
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

    /** 全幅统一推进：30 根条、光晕、冷却、限流都在这一个函数里 */
    private void step(float dt) {
        t += dt;
        boolean playing = AudioPulse.musicPlaying;

        // 占位统计：冲刺中、顶停中，以及还没落干净的（>30% 高）都算，这样屏幕上永远最多 3 根显眼的
        int active = 0;
        for (int i = 0; i < BARS; i++) {
            if (sprint[i] || locked[i] || hgt[i] > 0.30f) active++;
        }

        for (int i = 0; i < BARS; i++) {
            float en = energyFor(i);

            // —— 常态：两条不同频率的正弦叠出来的呼吸 ——
            float br = amp[i] * (0.62f * (float) Math.sin(t * f1[i] * 6.283f + ph1[i])
                    + 0.38f * (float) Math.sin(t * f2[i] * 6.283f + ph2[i]));
            float idle = baseH[i] + br;
            if (idle < 0.012f) idle = 0.012f;
            if (idle > 0.16f) idle = 0.16f;

            if (sprint[i]) {
                target[i] = peak[i];
                // 咬住：只在第一次够到顶时落锁，之后靠倒计时，不再重置
                if (!locked[i] && hgt[i] >= peak[i] * 0.965f) {
                    locked[i] = true;
                    hold[i] = 0.07f + rnd.nextFloat() * 0.15f;   // 70~220ms
                }
                if (locked[i]) {
                    hold[i] -= dt;
                    if (hold[i] <= 0f) {
                        locked[i] = false;
                        sprint[i] = false;
                        cool[i] = 0.95f + rnd.nextFloat() * 1.7f;   // 落下去这段时间也算在冷却里，约 0.95~2.65s
                        // 名额不放：这根还没落下去，等 hgt 掉到 30% 以下下一帧统计时自然让位
                    }
                }
            } else {
                target[i] = idle;
                if (cool[i] > 0f) cool[i] -= dt;
                // 冷却完了才抽奖；有歌在放才跳，暂停就只剩呼吸
                if (playing && cool[i] <= 0f && active < MAX_SPRINT && hgt[i] < 0.30f) {
                    float p = (0.0013f + en * 0.0060f) * dt * 60f;
                    if (rnd.nextFloat() < p) {
                        sprint[i] = true;
                        locked[i] = false;
                        peak[i] = 0.55f + rnd.nextFloat() * 0.42f;  // 0.55~0.97
                        active++;
                    }
                }
            }

            // —— 一阶跟随：上升 30ms、下落 420ms ——
            boolean rise = target[i] > hgt[i];
            float tau = rise ? TAU_ATTACK : TAU_RELEASE;
            float k = 1f - (float) Math.exp(-dt / tau);
            hgt[i] += (target[i] - hgt[i]) * k;
            if (hgt[i] < 0.010f) hgt[i] = 0.010f;

            // —— 光晕：同一个目标，但时间常数 3 倍，看着就是落到后的余晖 ——
            float tauG = tau * GLOW_LAG;
            glow[i] += (hgt[i] - glow[i]) * (1f - (float) Math.exp(-dt / tauG));
            if (glow[i] < 0.004f) glow[i] = 0.004f;
        }
    }

    /**
     * 第 i 根条对应的能量。
     * 30 根条按对数分布在 20Hz~16kHz，低频段 bar 少、高频 bar 多；
     * AudioPulse 的 16 段本身也是指数分段，两者在对数域里同构，所以直接按比例取。
     */
    private float energyFor(int i) {
        float pos = i / (float) (BARS - 1);
        int band = Math.round(pos * (AudioPulse.BAND_COUNT - 1));
        if (band < 0) band = 0;
        if (band >= AudioPulse.BAND_COUNT) band = AudioPulse.BAND_COUNT - 1;
        float e = AudioPulse.bands[band];
        return e > 1f ? 1f : (e < 0f ? 0f : e);
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        int n = BARS;
        if (w <= 0 || h <= 0) return;
        if (shBar == null) buildShaders();

        // 基线所在的那条 y：贴底留 1px 余量，免得沉到屏幕最末一行被切掉
        float lineY = flip ? 1f : h - 1f;

        // —— 基线：始终不动 ——
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaseline(canvas, lineY);
        canvas.restore();

        // 整块放进一个离屏层，光晕才能用 SCREEN 跟条身叠在一起
        int layer = canvas.saveLayer(0, 0, w, h, null);

        float baseY = lineY;
        if (flip) {
            canvas.translate(0, h);
            canvas.scale(1f, -1f);
        }

        // —— 光晕层（在实条背后，慢半拍）——
        pGlow.setXfermode(screen);
        pGlow.setShader(shGlow);
        for (int i = 0; i < n; i++) {
            float cx = blockL + (i + 0.5f) * pitch;
            float s = glow[i];
            if (s <= 0.006f) continue;
            float alpha = 0.24f + s * 0.50f;      // 0.24 + 当前高度 × 0.5
            if (alpha > 0.85f) alpha = 0.85f;
            pGlow.setAlpha((int) (alpha * 255f));
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            float gw = barW * 3.0f;
            r.set(-gw / 2f, -h, gw / 2f, 0);
            canvas.drawRect(r, pGlow);
            canvas.restore();
        }
        pGlow.setXfermode(null);

        // —— 实条：圆角 2px、四色渐变、只靠 scaleY 伸缩 ——
        pBar.setShader(shBar);
        pBar.setAlpha(255);
        for (int i = 0; i < n; i++) {
            float cx = blockL + (i + 0.5f) * pitch;
            float s = hgt[i];
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            r.set(-barW / 2f, -h, barW / 2f, 0);
            canvas.drawRoundRect(r, 2f, 2f, pBar);
            canvas.restore();
        }

        // —— 顶端溢光：长条顶上一团柔光，短条几乎没有 ——
        pTop.setShader(shTop);
        float tr = Math.max(10f, barW * 3.4f);
        for (int i = 0; i < n; i++) {
            float s = hgt[i];
            if (s < 0.42f) continue;
            float a = (s - 0.42f) / 0.55f;
            if (a > 1f) a = 1f;
            a = a * a;                            // 短条基本不留光
            pTop.setAlpha((int) (a * 0.9f * 255f));
            float cx = blockL + (i + 0.5f) * pitch;
            float ty = baseY - h * s;
            canvas.save();
            canvas.translate(cx, ty);
            r.set(-tr, -tr, tr, tr);
            canvas.drawRect(r, pTop);
            canvas.restore();
        }

        canvas.restoreToCount(layer);

        // 基线最后再压一遍亮芯，保证不被条的底端糊掉
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaselineCore(canvas, lineY);
        canvas.restore();
    }

    private void drawBaseline(Canvas canvas, float y) {
        pBasGlow.setShader(shBaseGlow);
        pBasGlow.setAlpha(90);
        r.set(0, y - 4f, blockW, y + 4f);
        canvas.drawRect(r, pBasGlow);
        pBasGlow.setAlpha(44);
        r.set(0, y - 7f, blockW, y + 7f);
        canvas.drawRect(r, pBasGlow);
        drawBaselineCore(canvas, y);
    }

    private void drawBaselineCore(Canvas canvas, float y) {
        pBase.setShader(shBaseH);
        pBase.setAlpha(255);
        r.set(0, y - 0.7f, blockW, y + 0.7f);
        canvas.drawRect(r, pBase);
        // 线芯再压一层更白的窄线，保证 1px 亮线在深底上不糊
        pBase.setAlpha(230);
        r.set(0, y - 0.5f, blockW, y + 0.5f);
        canvas.drawRect(r, pBase);
        pBase.setAlpha(255);
    }
}
