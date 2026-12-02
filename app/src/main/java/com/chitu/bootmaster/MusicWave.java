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

    /** 条数：v1.9.135 从 30 加到 48，节距从 26px 收到 16px，才有一排密实的细光条 */
    public static final int BARS = 48;

    /** attack：30ms，一冲就到顶 */
    private static final float TAU_ATTACK = 0.030f;
    /** release：420ms，慢慢淌下来 */
    private static final float TAU_RELEASE = 0.420f;
    /** 光晕追得更慢：时间常数是实条的 3 倍，永远是实条的余晖 */
    private static final float GLOW_LAG = 3.0f;

    /** 同时冲刺上限 */
    private static final int MAX_SPRINT = 3;

    /** 条身渐变：顶端略带透明的白 → 冷白 → 淡蓝 → 半透明蓝灰（边缘不是死白，才不生硬） */
    private static final int[] BAR_COLORS = {0xE8FFFFFF, 0xFFF6FBFF, 0xFFE4F1FF, 0xB8C8DDF4};
    private static final float[] BAR_STOPS = {0f, 0.30f, 0.64f, 1f};

    private final Paint pBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pTop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pPeak = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSpark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBody = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pMist = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBasGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private Shader shBar, shGlow, shTop, shBaseH, shBaseGlow, shMist;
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
    private final float[] peakHold = new float[BARS]; // v1.9.135：峰值残影（缓缓下落的一条白线）
    private final float[] nb = new float[BARS];      // v1.9.135：被邻条带起来的次峰
    private final float[] hold = new float[BARS];    // 顶停留秒数（倒计时）
    private final float[] cool = new float[BARS];    // 冷却秒数
    private final boolean[] sprint = new boolean[BARS];
    private final boolean[] locked = new boolean[BARS];

    /** 整体能量（16 段平均），用来让基线、底光跟着音乐呼吸 */
    private float avgEn = 0f;

    /** v1.9.137：整块的可见度。没在放歌就淡到 0（连基线都不画），也就是「隐身」 */
    private float vis = 1f;
    /** 连续没歌的时长（秒）：留 0.45s 缓冲，切歌/短暂中断不至于立刻闪没 */
    private float quietT = 0f;

    private final java.util.Random rnd = new java.util.Random();
    private boolean running = false;
    private long lastNanos = 0L;
    private float t = 0f;

    public MusicWave(Context c) {
        super(c);
        for (int i = 0; i < BARS; i++) {
            // 常态：5% ~ 27%，彼此错开，一排看过去就有起伏（太矮的话整排像针脚）
            baseH[i] = 0.050f + rnd.nextFloat() * 0.220f;
            amp[i] = 0.060f + rnd.nextFloat() * 0.130f;
            // v1.9.135：相位改成「随 i 线性偏移」，整排走的是同一道行波，像水面推过去；
            // 原来每根相位全随机，看着是各顾各地抖，这也是「呆呆的」的一部分原因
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
        // 30 根排成一块紧凑的电平表：条宽 ≈ 节距一半（对应 4px 条 + 4px 间距的节奏），
        // 块宽封顶 MAX_BLOCK，屏太宽时居中而不是拉成一片稀疏的线
        blockW = Math.min(w, MAX_BLOCK);
        blockL = (w - blockW) / 2f;
        pitch = blockW / (float) BARS;
        // v1.9.135：48 根细线 —— 节距 24%、2.6~5.6px，条有厚度，边缘靠雾层和半透明顶端柔化
        barW = Math.max(2.6f, Math.min(5.6f, pitch * 0.24f));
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

        // 雾层（v1.9.135）：比条宽一倍多的横向柔光，中心亮、两侧透明，用来把细条连成光带
        shMist = new LinearGradient(-pitch * 0.80f, 0, pitch * 0.80f, 0,
                new int[]{0x00CFE4FF, 0x3DFFFFFF, 0x62EAF4FF, 0x3DFFFFFF, 0x00CFE4FF},
                new float[]{0f, 0.22f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP);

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

        // v1.9.137：没歌就整块隐身。放歌 → 立刻视为可见；没歌连续 0.9s → 可见度降到 0
        if (playing) {
            quietT = 0f;
        } else {
            quietT += dt;
        }
        boolean gate = playing || quietT < 0.45f;      // 「仍在放」的宽限窗口
        float visT = gate ? 1f : 0f;
        float kV = 1f - (float) Math.exp(-dt / (visT > vis ? 0.16f : 0.20f));
        vis += (visT - vis) * kV;
        if (vis < 0.006f) vis = 0f;

        // v1.9.135：整体能量（16 段平均），做慢跟随，给基线和底光一点呼吸
        float sum = 0f;
        for (int b = 0; b < AudioPulse.BAND_COUNT; b++) {
            float e = AudioPulse.bands[b];
            sum += (e > 1f ? 1f : (e < 0f ? 0f : e));
        }
        float avg = sum / AudioPulse.BAND_COUNT;
        avgEn += (avg - avgEn) * (1f - (float) Math.exp(-dt / 0.18f));
        // 邻条次峰按 0.28s 的时间常数退下去
        float nbK = (float) Math.exp(-dt / 0.28f);
        for (int i = 0; i < BARS; i++) nb[i] *= nbK;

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
            if (nb[i] > idle) idle = nb[i];            // v1.9.135：邻条冲刺时把这边也带起来一点
            if (idle < 0.012f) idle = 0.012f;
            if (idle > 0.40f) idle = 0.40f;
            // v1.9.137：没在放歌时连「呼吸」也停 —— 否则暂停后这一排还在慢慢起伏，
            // 用户说的「停了还在上下跳」就是它。这里把目标压到 0，配合 vis 彻底隐形。
            if (!gate) idle = 0f;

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
                    float p = (0.0026f + en * 0.0090f) * dt * 60f;
                    if (rnd.nextFloat() < p) {
                        sprint[i] = true;
                        locked[i] = false;
                        peak[i] = 0.55f + rnd.nextFloat() * 0.42f;  // 0.55~0.97
                        active++;
                        // v1.9.135：把左右相邻各带起一小截，跳起来是「一簇」不是孤零零一根
                        if (i > 0) nb[i - 1] = Math.max(nb[i - 1], peak[i] * 0.42f);
                        if (i < BARS - 1) nb[i + 1] = Math.max(nb[i + 1], peak[i] * 0.42f);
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

            // —— v1.9.135：峰值残影，一碰到新高就顶到那儿，然后每秒落 0.42 ——
            if (hgt[i] >= peakHold[i]) {
                peakHold[i] = hgt[i];
            } else {
                peakHold[i] -= dt * 0.42f;
                if (peakHold[i] < hgt[i]) peakHold[i] = hgt[i];
            }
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
        // v1.9.137：没歌、且已淡完 → 一笔都不画（连基线都不留），彻底隐身
        if (vis <= 0.01f) return;
        if (shBar == null) buildShaders();

        // 基线所在的那条 y：贴底留 1px 余量，免得沉到屏幕最末一行被切掉
        float lineY = flip ? 1f : h - 1f;
        float dir = flip ? -1f : 1f;      // 从基线往屏幕内侧的方向

        // v1.9.135：底光 —— 贴着基线一条横向柔光，跟着整体能量变亮，音乐一响底座先亮
        pBasGlow.setShader(shBaseGlow);
        int ga = (int) ((0.10f + 0.44f * avgEn) * 255f * vis);
        if (ga > 128) ga = 128;
        pBasGlow.setAlpha(ga);
        float gTop = lineY - dir * 14f;
        r.set(blockL, Math.min(lineY, gTop), blockL + blockW, Math.max(lineY, gTop));
        canvas.drawRect(r, pBasGlow);

        // —— 基线 ——
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaseline(canvas, lineY, avgEn);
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
            float s = glow[i];
            if (s <= 0.006f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            float alpha = (0.22f + s * 0.66f) * ex * vis;
            if (alpha > 0.82f) alpha = 0.82f;
            pGlow.setAlpha((int) (alpha * 255f));
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            float gw = barW * 3.4f;      // 比条宽 3 倍多，条周围有一圈柔光，细条才不生硬
            r.set(-gw / 2f, -h, gw / 2f, 0);
            canvas.drawRect(r, pGlow);
            canvas.restore();
        }
        pGlow.setXfermode(null);

        // —— 雾层：每根条背后铺一块「比条宽一倍多」的极淡光雾，把条与条之间的缝补上 ——
        // v1.9.135：雾要用横向渐变（中心亮、两侧淡），实心矩形会在相邻雾柱之间留一道硬边，
        // 看着像一片片玻璃片；渐变的雾叠起来才是连续的柔光带。
        pMist.setShader(shMist);
        for (int i = 0; i < n; i++) {
            float s = hgt[i];
            if (s <= 0.02f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            pMist.setAlpha((int) ((0.16f + 0.42f * s) * ex * 255f * vis));
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            r.set(-pitch * 0.80f, -h, pitch * 0.80f, 0);
            canvas.drawRect(r, pMist);
            canvas.restore();
        }
        pMist.setShader(null);

        // —— 实条：细光条 + 压缩渐变 + 两侧淡描边（做出柔光边）——
        // v1.9.135：去掉原来的「1px 白针尖」（放大后就是一颗方头，显呆），
        // 改成每根条画两遍：宽而淡的一层当辉光边、窄而实的一层当条身，细条才有「发光」而不是「针」。
        pBar.setShader(shBar);
        for (int i = 0; i < n; i++) {
            float s = hgt[i];
            if (s <= 0.004f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            float lv = 0.52f + 0.48f * Math.min(1f, s * 2.0f);
            int a = (int) (255f * lv * ex * vis);

            // 外圈：宽 1.9 倍、alpha 只有三成，像条身上糊了一层柔光
            pBar.setAlpha((int) (a * 0.30f));
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            r.set(-barW * 0.95f, -h, barW * 0.95f, 0);
            canvas.drawRect(r, pBar);
            canvas.restore();

            // 条身：窄、实
            pBar.setAlpha(a);
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            r.set(-barW / 2f, -h, barW / 2f, 0);
            canvas.drawRect(r, pBar);
            canvas.restore();
        }

        // —— 峰值残影：条顶上方一条更亮的细白线，缓缓往下淌（电平表的标志性细节）——
        pPeak.setColor(0xFFFFFFFF);
        for (int i = 0; i < n; i++) {
            float ph = peakHold[i];
            float gap = ph - hgt[i];
            if (gap < 0.035f || ph < 0.16f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            float a = gap * 0.95f;
            if (a > 0.55f) a = 0.55f;
            pPeak.setAlpha((int) (a * ex * 255f * vis));
            float py = baseY - h * ph;
            canvas.drawRect(cx - barW / 2f, py - 0.9f, cx + barW / 2f, py + 0.9f, pPeak);
        }

        // —— 顶端高光：一颗小亮核 + 一圈柔光，条越高越亮越大；短条也有头，不至于糊成一道线 ——
        pTop.setShader(shTop);
        pSpark.setColor(0xFFFFFFFF);
        for (int i = 0; i < n; i++) {
            float s = hgt[i];
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            float ty = baseY - h * s;
            float a = (0.46f + 0.54f * Math.min(1f, s * 2.2f)) * ex;
            pTop.setAlpha((int) (a * 0.72f * 255f * vis));
            float rad = 4.0f + 3.8f * s;
            r.set(cx - rad, ty - rad, cx + rad, ty + rad);
            canvas.drawRect(r, pTop);
            pSpark.setAlpha((int) (a * 0.95f * 255f * vis));
            canvas.drawCircle(cx, ty, 1.7f + 1.3f * s, pSpark);
        }
        pTop.setShader(null);

        canvas.restoreToCount(layer);

        // 基线最后再压一遍亮芯，保证不被条的底端糊掉
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaselineCore(canvas, lineY);
        canvas.restore();
    }

    /** v1.9.135：横向柔光包络 —— 中间最亮、两端 68%，整排才不像一条均匀的条形码 */
    private float envelope(int i) {
        float pos = i / (float) (BARS - 1);
        return 0.68f + 0.32f * (float) Math.cos((pos - 0.5f) * 3.14159f);
    }

    private void drawBaseline(Canvas canvas, float y, float en) {
        pBasGlow.setShader(shBaseGlow);
        pBasGlow.setAlpha((int) ((62 + 40 * en) * vis));
        r.set(0, y - 4f, blockW, y + 4f);
        canvas.drawRect(r, pBasGlow);
        pBasGlow.setAlpha((int) ((32 + 24 * en) * vis));
        r.set(0, y - 7f, blockW, y + 7f);
        canvas.drawRect(r, pBasGlow);
        drawBaselineCore(canvas, y);
    }

    private void drawBaselineCore(Canvas canvas, float y) {
        pBase.setShader(shBaseH);
        pBase.setAlpha((int) (255 * vis));
        r.set(0, y - 0.7f, blockW, y + 0.7f);
        canvas.drawRect(r, pBase);
        // 线芯再压一层更白的窄线，保证 1px 亮线在深底上不糊
        pBase.setAlpha((int) (230 * vis));
        r.set(0, y - 0.5f, blockW, y + 0.5f);
        canvas.drawRect(r, pBase);
        pBase.setAlpha((int) (255 * vis));
    }
}
