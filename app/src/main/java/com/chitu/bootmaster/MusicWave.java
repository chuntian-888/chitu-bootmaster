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
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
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

    /** attack：v1.9.251 回到第一版（v1.9.130）的 30ms —— 瞬间冲顶才有力 */
    private static final float TAU_ATTACK = 0.030f;
    /** release：v1.9.251 回到第一版的 420ms —— 冲上去咬住、再慢慢泄下来，余音才长 */
    private static final float TAU_RELEASE = 0.420f;
    /** 光晕追得更慢：时间常数是实条的 3 倍，永远是实条的余晖 */
    private static final float GLOW_LAG = 3.0f;

    /** 同时冲刺上限：v1.9.251 恢复第一版的 3 根。
     *  一排里永远最多三根显眼的高柱，其余都在底部游走，节奏才不平。 */
    private static final int MAX_SPRINT = 3;
    /** v1.9.251：常态高度的天花板（第一版是 16%），冲刺才有 55%~97% 的落差 */
    private static final float IDLE_CLAMP = 0.16f;
    /** v1.9.251：密度档 → 固定条数，回到第一版那种紧凑电平表（块宽封顶、居中铺开） */
    private static final int[] DENSITY_BARS = {22, 30, 42};
    private static volatile int densLevel = 1;

    /** 条身渐变：白 → 冷白 → 淡蓝 → 蓝灰，从上到下（第一版 v1.9.130 的原色） */
    private static final int[] BAR_COLORS = {0xFFFFFFFF, 0xFFF6FAFF, 0xFFD3E3F7, 0xFF8FA6C4};
    private static final float[] BAR_STOPS = {0f, 0.34f, 0.68f, 1f};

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
    /** v1.9.185：每根条的固定个性权重（0.78~1.0）—— 同一段能量在不同条上略高略低，
     *  一排看过去才像一根一根，而不是整块布一起抽 */
    private final float[] wgt = new float[MAX_BARS];
    /** v1.9.185：节拍包络 —— 每来一下鼓点冲到 1，再按 220ms 落回，整排跟着心跳一样起落 */
    private float beatEnv = 0f;
    /** v1.9.185：自动增益 —— 车机上真实频谱的幅值常在 0.15~0.3，不放大整排就只有两三成高，
     *  高低差也跟着被压扁，看着平。这里按当前最高条把整排顶到八成，慢跟随不会带出抖动 */
    private float agc = 1f;
    private final float[] f1 = new float[MAX_BARS];
    private final float[] f2 = new float[MAX_BARS];
    private final float[] ph1 = new float[MAX_BARS];
    private final float[] ph2 = new float[MAX_BARS];
    private final float[] hgt = new float[MAX_BARS];
    /** v1.9.180：波形带专用的「瞬态」高度 —— 起 25ms、落 90ms，鼓点一打就冲上去，马上收回来 */
    private final float[] fast = new float[MAX_BARS];
    private final float[] glow = new float[MAX_BARS];
    private final float[] target = new float[MAX_BARS];
    private final float[] peak = new float[MAX_BARS];
    private final float[] peakHold = new float[MAX_BARS];
    /** v1.9.182：峰林的峰值点高度（峰顶上方那些慢慢往下掉的白点） */
    private final float[] mtPeak = new float[MAX_BARS];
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

    /** v1.9.155：波形带的「铺满系数」—— 预览小块里设 1.7 把丝带撑满整块，
     *  浮在桌面上仍用 1（只占容器下方一半多，不压图标） */
    private float fillRatio = 1f;

    public void setFillRatio(float f) {
        fillRatio = (f < 0.4f) ? 0.4f : (f > 2.5f ? 2.5f : f);
        invalidate();
    }

    /** v1.9.151：常态上限 —— 跟着高度档走（低 0.30 / 中 0.42 / 高 0.55），
     *  不然「高」档只把容器拉到半屏，条本体还停在 30%，看着还是一排矮桩 */
    private static volatile float idleCap = 0.30f;
    /** v1.9.151：整体填充增益 —— 高档把常态条整体拔高，不然只有零星几根够得着半屏 */
    private static volatile float fillGain = 1f;

    /** v1.9.152：形态 —— 0 柱状（一根根分开）/ 1 波形带（顶部连成一条起伏曲线）/ 2 峰林 */
    private static volatile int shape = 0;
    /** v1.9.184：音乐频率开关 —— true 按 16 段频谱各跳各的；false 只按整体音量整排起伏 */
    private static volatile boolean freqOn = true;

    public static void setFreq(boolean on) {
        freqOn = on;
    }

    /** 波形带的竖向渐变缓存 */
    private Shader bandShader;

    // v1.9.156：波形带改成「发光波形线」后用到的三支笔 + 两个渐变
    private final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG) {
        {
            setStyle(Paint.Style.STROKE);
            setStrokeCap(Paint.Cap.ROUND);
        }
    };
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG) {{ setStyle(Paint.Style.FILL); }};
    private final Paint pHatch = new Paint(Paint.ANTI_ALIAS_FLAG) {{ setStyle(Paint.Style.STROKE); }};
    private Shader shLine, shFill;

    /** 波形带的填充画笔 */
    private final Paint pBand = new Paint(Paint.ANTI_ALIAS_FLAG);

    /* ---------------- v1.9.182：峰林（照 YW9000-X4 那种频谱显示器） ----------------
     * 画法：连成一片的实心山形峰群（不分离成一根根柱）＋ 竖向频谱色带（底深青 → 亮青
     * → 绿 → 黄 → 顶红）＋ 顶边一道亮白线 ＋ 峰顶上方飘着的白色小点 ＋ 基线下的淡倒影。
     * 这一形态的颜色是固定的「频谱色」，不跟专辑封面走 —— 跟过去就变成一条粉色山，
     * 跟 X4 那种仪表感完全不是一回事。
     */
    private final Paint pMt = new Paint(Paint.ANTI_ALIAS_FLAG) {{
        setStyle(Paint.Style.FILL);
    }};
    private final Paint pMtTop = new Paint(Paint.ANTI_ALIAS_FLAG) {{
        setStyle(Paint.Style.STROKE);
        setStrokeJoin(Paint.Join.ROUND);
        setStrokeCap(Paint.Cap.ROUND);
    }};
    private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG) {{
        setStyle(Paint.Style.FILL);
    }};
    private Shader shMt, shBaseCyan;
    /** v1.9.183：柱状每根条用的竖向色带（青→绿→黄→红；跟专辑色时换成专辑色带） */
    private Shader shBarVert;
    private static final int[] MT_COLORS = {
            0xFF084C66, 0xFF0EA5C6, 0xFF22D3EE, 0xFF7DD87A,
            0xFFFDE047, 0xFFFB923C, 0xFFF43F5E};
    private static final float[] MT_STOPS = {0f, 0.20f, 0.36f, 0.58f, 0.76f, 0.90f, 1f};

    public static void setIdleCap(float v) {
        idleCap = (v < 0.25f) ? 0.25f : (v > 0.90f ? 0.90f : v);
        fillGain = idleCap / 0.30f;
        if (fillGain < 1f) fillGain = 1f;
        if (fillGain > 3.2f) fillGain = 3.2f;
    }

    private final java.util.Random rnd = new java.util.Random();
    private boolean running = false;    private long lastNanos = 0L;
    private float t = 0f;
    /** v1.9.208：自动节奏的段数 —— 从低频到高频铺满一整排，不再问系统要频谱 */
    private static final int BANDS = 16;
    private float demoBeat = 0f;

    public MusicWave(Context c) {
        super(c);
        for (int i = 0; i < MAX_BARS; i++) {
            baseH[i] = 0.040f + rnd.nextFloat() * 0.105f;
            amp[i] = 0.060f + rnd.nextFloat() * 0.130f;
            wgt[i] = 0.80f + 0.20f * (0.5f + 0.5f * (float) Math.sin(i * 0.19f + 1.3f))
                    + rnd.nextFloat() * 0.04f;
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

    /** v1.9.251：回到第一版那种紧凑电平表 —— 条数按密度档固定，整块居中、宽度封顶 */
    private void recalc() {
        if (w <= 0) return;
        n = DENSITY_BARS[Math.max(0, Math.min(DENSITY_BARS.length - 1, densLevel))];
        if (n > MAX_BARS) n = MAX_BARS;
        // 块宽：屏宽窄就贴边，宽屏封在 820px 居中（第一版是 780），不散成一排稀线
        blockW = Math.min(w, 820f);
        blockL = (w - blockW) / 2f;
        pitch = blockW / (float) n;
        barW = Math.max(2.5f, Math.min(9f, pitch * barRatio));
    }

    /**
     * v1.9.149：密度 / 条宽改完立刻生效 —— 不拆浮窗、不重建 View，
     * 只重算条数与条宽、重建着色器，再请求一帧重绘。
     */
    public void applyLook(int density, int bar) {
        int d = Math.max(0, Math.min(DENSITY_BARS.length - 1, density));
        int b = Math.max(0, Math.min(BAR_LEVELS.length - 1, bar));
        densLevel = d;
        pitchTarget = PITCH_LEVELS[Math.min(PITCH_LEVELS.length - 1, d)];
        barRatio = BAR_LEVELS[b];
        recalc();
        buildShaders();
        invalidate();
    }

    /** v1.9.208：节奏全自动了，不再需要「演示信号」开关；方法留着兼容旧调用，什么都不做。 */
    public void setDemo(boolean on) {
        invalidate();
    }

    /**
     * v1.9.211：律动条自带节奏 —— 拍子驱动，起伏拉到最大。
     * 上一版是三层正弦叠加，均值只有两三成，做成贴底细带就还是一根平线（用户原话「波动都是很大的」）。
     * 现在改成「鼓点逻辑」：
     * ① 0.62 秒一拍；拍头瞬间满格，随后按平方快速落回，光看就知道在打拍子；
     * ② 高频段比低频段晚 75ms，整排是从左往右被推过去的，不是一起抬一起落；
     * ③ 谷底不归零（留一两成）并带段内小颤，拍与拍之间不会僵成一条直线。
     * 幅度范围约 12% ~ 100%，峰谷差足够大，低档高度也看得出明显起伏。
     */
    private float demoBand(int b) {
        int cnt = BANDS;
        float u = cnt <= 1 ? 0f : b / (float) (cnt - 1);
        // ① 拍子：奇数段自己也会错开半个拍子，整排不是一根整条在上下，而是一根根各自跳
        float period = 0.62f;
        float ph = (t - u * 0.12f + b * 0.19f) / period;
        ph = ph - (float) Math.floor(ph);
        float punch = (float) Math.pow(1f - ph, 1.5f);   // 拍头 1 → 拍尾 0
        // ② 段内小颤：16 段不完全同相，高低错落
        float wob = 0.5f + 0.5f * (float) Math.sin(t * 7.3f + b * 2.4f)
                + 0.35f * (float) Math.sin(t * 3.1f + b * 1.1f);
        if (wob < 0f) wob = 0f;
        if (wob > 1f) wob = 1f;
        float floor = 0.10f + 0.22f * wob;
        // ③ 低频略高、高频略低
        float tilt = 1.00f - 0.22f * u;
        float e = (floor + punch * 0.76f) * tilt;
        return e < 0f ? 0f : (e > 1f ? 1f : e);
    }

    /** v1.9.152：形态切换 —— 0 柱状 / 1 波形带 / 2 峰林（v1.9.182） */
    public void setShape(int s) {
        shape = (s == 2) ? 2 : ((s == 1) ? 1 : 0);
        buildShaders();
        invalidate();
    }

    /**
     * v1.9.157：把封面色 / 配色调到「能发光」的亮度。
     * 专辑封面取出来的三色经常又暗又灰（深色封面、黑白封面尤甚），直接画丝带整条会发闷、
     * 看起来像脏了。这里只抬亮度、给一个最低饱和，不动色相，所以还是那首歌的颜色。
     */
    private static int glowUp(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (c & 0x00FFFFFF), hsv);
        if (hsv[1] < 0.62f) hsv[1] = 0.62f;      // 灰白封面：给一点彩，不然丝带发灰
        if (hsv[2] < 0.88f) hsv[2] = 0.88f;      // 暗封面：抬到发光亮度
        return Color.HSVToColor(hsv);
    }

    private void buildShaders() {
        // v1.9.182：峰林的色带与青色基线 —— 放在最前面，不吃下面 palette 分支的 return
        if (h > 0 && blockW > 0) {
            shMt = new LinearGradient(0, h, 0, h * 0.45f,
                    MT_COLORS, MT_STOPS, Shader.TileMode.CLAMP);
            shBaseCyan = new LinearGradient(0, 0, blockW, 0,
                    new int[]{0x000FF1FF, 0xCC22D3EE, 0xFF67E8F9, 0xCC22D3EE, 0x000FF1FF},
                    new float[]{0f, 0.06f, 0.5f, 0.94f, 1f}, Shader.TileMode.CLAMP);
            // 柱状默认也走频谱色带，但色带压得更扁（柱一般没峰林高，压扁才走得到黄红）
            shBarVert = new LinearGradient(0, h, 0, h * 0.55f,
                    MT_COLORS, MT_STOPS, Shader.TileMode.CLAMP);
        }
        // v1.9.157：波形带的两个渐变 —— 线是横向三色（跟随「我的配色」；开了跟随专辑封面时
        // 这三色就是当前歌曲封面取出来的色），雾是竖向从线下往上淡出。
        // 封面色常常偏暗偏灰，直接拿来画丝带会发闷，所以三色都先过一遍 glowUp 拉到发光亮度。
        int[] aur = (palette != null && palette.length >= 3)
                ? new int[]{glowUp(palette[0]), glowUp(palette[1]), glowUp(palette[2])}
                : new int[]{0xFF8B5CF6, 0xFFFF3FA8, 0xFF35E3FF};
        float wEnd = (blockW > 0) ? blockW : w;
        if (wEnd > 0) {
            shLine = new LinearGradient(0, 0, wEnd, 0,
                    new int[]{withAlpha(aur[0], 0xFF), withAlpha(aur[1], 0xFF), withAlpha(aur[2], 0xFF)},
                    null, Shader.TileMode.CLAMP);
            shFill = new LinearGradient(0, 0, 0, -h * 0.62f,
                    new int[]{withAlpha(aur[1], 0x40), withAlpha(aur[0], 0x14), 0x00000000},
                    new float[]{0.02f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        }

        int[] pal = palette;
        if (pal != null && pal.length >= 3) {
            // —— 彩色态：每根条按横向位置取三色之一 ——
            shBar = null;
            for (int i = 0; i < MAX_BARS; i++) {
                float pos = (n <= 1) ? 0.5f : i / (float) (n - 1);
                barCol[i] = lerp3(pal, pos);
            }
            // v1.9.183：柱状固定用频谱色带（跟峰林一致），不再按专辑色——
            // 封面色经常是浅灰/白，拿来画柱子就是一整排白条，跟旁边完全不是一套。
            // 专辑色只留给波形带那条丝带。
            // 基线跟着配色走，但掺一点白保住那条「亮芯」，不然整条会显得发闷
            int e0 = blend(pal[0], 0xFFFFFFFF, 0.42f);
            int e1 = blend(pal[1], 0xFFFFFFFF, 0.42f);
            int e2 = blend(pal[2], 0xFFFFFFFF, 0.42f);
            shBaseH = new LinearGradient(0, 0, blockW, 0,
                    new int[]{withAlpha(e0, 0x00), withAlpha(e0, 0xCC), withAlpha(e1, 0xFF),
                            withAlpha(e2, 0xCC), withAlpha(e2, 0x00)},
                    new float[]{0f, 0.06f, 0.5f, 0.94f, 1f}, Shader.TileMode.CLAMP);
            // v1.9.251：彩色态也要光晕与顶端溢光，否则柱状又退化成「一排纯色柱子」
            int gc = blend(pal[1], 0xFFFFFFFF, 0.55f);
            float gwC = Math.max(6f, barW * 3.0f);
            shGlow = new LinearGradient(-gwC / 2f, 0, gwC / 2f, 0,
                    new int[]{0x00000000, withAlpha(gc, 0x66), withAlpha(gc, 0xC0),
                            withAlpha(gc, 0x66), 0x00000000},
                    new float[]{0f, 0.22f, 0.5f, 0.78f, 1f}, Shader.TileMode.CLAMP);
            shTop = new RadialGradient(0, 0, Math.max(5.5f, barW * 1.9f),
                    new int[]{0xCCFFFFFF, withAlpha(gc, 0x44), 0x00000000},
                    new float[]{0f, 0.32f, 1f}, Shader.TileMode.CLAMP);
            return;
        }

        for (int i = 0; i < MAX_BARS; i++) barCol[i] = 0xFFFFFFFF;
        shBar = new LinearGradient(0, -h, 0, 0, BAR_COLORS, BAR_STOPS, Shader.TileMode.CLAMP);

        // 光晕：向两侧各散出约一条宽，横向由中心白向两边透明（第一版参数）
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
        // v1.9.207：律动条不再读音乐节奏。
        // 车机上这套信号（通知使用权 / 播放器上报 / 系统标记 / 录音频谱）大概率读不出来，
        // 读不出来就整排隐身、或按错的拍子乱跳，反而是一堆说不清的 bug。
        // 现在改成自带节奏：全部走本地合成信号，不判断有没有歌，一直可见、一直起落。
        boolean playing = true;

        // v1.9.207：不再判断「有没有歌」，律动条一直可见（quietT 那套隐身逻辑留着不走）
        quietT = 0f;
        boolean gate = playing;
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
        for (int b = 0; b < BANDS; b++) {
            float e = demoBand(b);
            sum += (e > 1f ? 1f : (e < 0f ? 0f : e));
        }
        float avg = sum / BANDS;
        avgEn += (avg - avgEn) * (1f - (float) Math.exp(-dt / 0.18f));
        // v1.9.185：节拍包络 —— 鼓点一到冲到顶，再按 220ms 落回。整排跟着这个包络一起起落，
        // 才是「打拍子」；以前是每条各自抽一下，看着就是乱
        // v1.9.207：自动节奏没有真鼓点，就拿低频段的突跳顶替，照样有拍子
        float d0 = demoBand(0);
        demoBeat = d0 > 0.60f ? Math.min(1f, (d0 - 0.60f) * 2.2f) : 0f;
        float bt = demoBeat;
        beatEnv -= dt / 0.22f;
        if (beatEnv < 0f) beatEnv = 0f;
        if (bt > beatEnv) beatEnv = bt;

        // v1.9.185：自动增益 —— 拿当前最高的那根做参考，把整排顶到八成长。
        // 250ms 的慢跟随：只跟段落的整体响度，不跟着单根条的瞬间起落抖
        float top = 0.02f;
        for (int i = 0; i < n; i++) if (hgt[i] > top) top = hgt[i];
        float agcT = 0.72f / top;
        if (agcT < 1f) agcT = 1f;
        if (agcT > 2.80f) agcT = 2.80f;
        agc += (agcT - agc) * (1f - (float) Math.exp(-dt / 0.25f));
        // 邻条次峰按 0.28s 的时间常数退下去
        float nbK = (float) Math.exp(-dt / 0.28f);
        for (int i = 0; i < n; i++) nb[i] *= nbK;

        // 占位统计：冲刺中、顶停中，以及还没落干净的（>30% 高）都算
        int active = 0;
        for (int i = 0; i < n; i++) {
            if (sprint[i] || locked[i] || hgt[i] > idleCap) active++;
        }

        // 条数越多，单根抽中的机会越低，整排看上去的冲刺频率才稳定

        for (int i = 0; i < n; i++) {
            // v1.9.215：按用户要求，节奏套回第一版律动条那一套 ——「随机基线 + 两条正弦」，
            // 每根条各有自己的频率和相位（f1/f2/ph1/ph2 在构造里就随机分配好了），
            // 所以整屏是满铺的、一根一根各自起伏，而不是一整排同起同落。
            // fillGain 跟着高度档位走（idleCap/0.30），幅度直接铺满容器。
            float en = energyFor(i);
            float br = amp[i] * (0.62f * (float) Math.sin(t * f1[i] * 6.283f + ph1[i])
                    + 0.38f * (float) Math.sin(t * f2[i] * 6.283f + ph2[i]));
            // v1.9.251：回到第一版 —— 常态就是贴着基线的一排短亮线（2.5%~16%），
            // 不再乘 fillGain 把整排抬到三五成高。抬起来就没有「冲」的余地了
            float idle = baseH[i] + br;
            if (nb[i] > idle) idle = nb[i] * 0.55f;
            if (idle < 0.012f) idle = 0.012f;
            if (idle > IDLE_CLAMP) idle = IDLE_CLAMP;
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
                // v1.9.251：恢复第一版的抽签 —— 每根条自己偶尔冲一次，屏幕同时最多 3 根。
                // 以前（v1.9.180 之后）要求「这一段能量 > 0.62」才允许起跳，结果几乎永远不起，
                // 整排只剩一起一落的呼吸，看着就死板了。
                if (playing && cool[i] <= 0f && active < MAX_SPRINT && hgt[i] < 0.30f) {
                    float p = (0.0013f + en * 0.0060f) * dt * 60f;
                    if (rnd.nextFloat() < p) {
                        sprint[i] = true;
                        locked[i] = false;
                        peak[i] = 0.55f + rnd.nextFloat() * 0.42f;   // 0.55~0.97
                        active++;
                        if (i > 0) nb[i - 1] = Math.max(nb[i - 1], peak[i] * 0.30f);
                        if (i < n - 1) nb[i + 1] = Math.max(nb[i + 1], peak[i] * 0.30f);
                    }
                }
            }

            // —— 一阶跟随：上升 30ms、下落 420ms ——
            boolean rise = target[i] > hgt[i];
            // v1.9.185：右边落得比左边慢一点（0.82~1.27 倍）—— 能量看着是从左往右淌过去的，
            // 不再整排同一瞬间一起塌下来
            float pos = (n > 1) ? i / (float) (n - 1) : 0f;
            float tau = rise ? TAU_ATTACK : TAU_RELEASE * (0.82f + 0.45f * pos);
            float k = 1f - (float) Math.exp(-dt / tau);
            hgt[i] += (target[i] - hgt[i]) * k;
            if (hgt[i] < 0.010f) hgt[i] = 0.010f;

            // v1.9.180：波形带的瞬态 —— 落得快才看得出「一下一下」的节奏
            // v1.9.185：落的时间常数从 85ms 放到 120ms，丝带不再抖成锯齿，起伏连成一条线
            float tauF = en > fast[i] ? 0.028f : 0.120f;
            fast[i] += (en - fast[i]) * (1f - (float) Math.exp(-dt / tauF));
            if (!gate) fast[i] *= 0.86f;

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

            // v1.9.182：峰林的峰值点 —— 掉得比残影慢，看着像一颗颗慢慢飘下来
            if (mtPeak[i] < hgt[i]) {
                mtPeak[i] = hgt[i];
            } else {
                mtPeak[i] -= dt * 0.16f;
                if (mtPeak[i] < hgt[i]) mtPeak[i] = hgt[i];
            }
        }
    }

    /** 第 i 根条对应的能量：16 段按对数铺开，两者对数域同构，直接按比例取 */
    private float energyFor(int i) {
        float pos = i / (float) Math.max(1, n - 1);
        float fp = pos * (BANDS - 1);
        int b0 = (int) Math.floor(fp);
        if (b0 < 0) b0 = 0;
        if (b0 > BANDS - 1) b0 = BANDS - 1;
        int b1 = Math.min(BANDS - 1, b0 + 1);
        float f = fp - b0;
        if (f < 0f) f = 0f;
        if (f > 1f) f = 1f;
        float e0 = bandAt(b0), e1 = bandAt(b1);
        // v1.9.180：条比段多得多，段与段之间做插值，不然一排条会走出 16 级台阶
        float e = e0 + (e1 - e0) * f;
        // v1.9.211：信号是自造的，不再需要「压动态」那一层（以前压 0.72 是为了把真实频谱的弱段提亮，
        // 代价是把谷底抬到三成，拍子就看不出起落了）。这里保持近似线性，峰谷差原样送到条高上
        float v = Math.max(0f, e);
        // v1.9.186：右侧轻微补偿，免得高频段永远贴底；从 2.05 倍降到 1.35 倍，
        // 不然右半边整片顶格，跟「从左往右推」的拍子观感打架
        v *= 1f + 0.18f * (float) Math.pow(pos, 1.3);
        if (v > 1f) v = 1f;
        return v;
    }

    private float bandAt(int b) {
        float e;
        if (!freqOn) {
            // v1.9.184：音乐频率关掉 —— 不再分频段，整排都跟同一个整体能量走。
            // 看上去就是一起高一起低，像跟着音量呼吸，而不是各跳各的
            e = demoBand(0) * 1.30f;
        } else {
            e = demoBand(b);
        }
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

        if (shape == 2) {
            drawMountain(canvas, baseY);
        } else if (shape == 1) {
            drawWaveBand(canvas, baseY);
        } else {
            drawBars(canvas, baseY);
        }
        canvas.restore();

        // 基线最后再压一遍亮芯
        canvas.save();
        canvas.translate(blockL, 0);
        drawBaselineCore(canvas, lineY);
        canvas.restore();
    }

    /**
     * v1.9.251：柱状回到第一版（v1.9.130）的画法 ——
     * 实条（冷白/配色胶囊）+ 条后横向光晕（SCREEN，比实条慢半拍）+ 长条顶端溢光。
     * v1.9.143 曾把光晕和顶端光团整个删掉，只剩一排纯色柱子，力气全在柱身上，看着死板。
     */
    private void drawBars(Canvas canvas, float baseY) {
        if (n <= 0 || barW <= 0) return;
        int layer = canvas.saveLayer(0, 0, w, h, null);

        // —— 光晕层：在实条背后，宽度约三条、中间亮两边散 ——
        if (shGlow != null) {
            pGlow.setXfermode(screen);
            pGlow.setShader(shGlow);
            float gw = barW * 3.0f;
            for (int i = 0; i < n; i++) {
                float s = glow[i];
                if (s <= 0.006f) continue;
                float a = 0.24f + s * 0.50f;
                if (a > 0.85f) a = 0.85f;
                pGlow.setAlpha((int) (a * 255f * vis));
                float cx = blockL + (i + 0.5f) * pitch;
                canvas.save();
                canvas.translate(cx, baseY);
                canvas.scale(1f, s);
                r.set(-gw / 2f, -h, gw / 2f, 0);
                canvas.drawRect(r, pGlow);
                canvas.restore();
            }
            pGlow.setXfermode(null);
        }

        // —— 实条：圆角 2px、四色渐变、只靠 scaleY 伸缩（第一版画法）——
        float halfW = barW * 0.5f;
        float rad = Math.min(halfW, 2.0f);
        for (int i = 0; i < n; i++) {
            // v1.9.251：矮档容器里 2.5% 的常态只剩一两个像素，看起来就是一根等距梳子；
            // 给一个 3px 的可见下限，低档也看得出高低错落
            float s = Math.max(hgt[i], MIN_BAR_PX / h);
            if (s <= 0.004f) continue;
            float cx = blockL + (i + 0.5f) * pitch;
            float ex = envelope(i);
            if (palette != null && palette.length >= 3) {
                pBar.setShader(null);
                pBar.setColor(barCol[i]);
            } else if (shBar != null) {
                pBar.setShader(shBar);
            }
            pBar.setAlpha((int) (255f * ex * vis));
            canvas.save();
            canvas.translate(cx, baseY);
            canvas.scale(1f, s);
            r.set(-halfW, -h, halfW, 0);
            canvas.drawRoundRect(r, rad, rad, pBar);
            canvas.restore();
        }

        // —— 顶端溢光：长条顶上一团柔光，短条几乎没有 ——
        if (shTop != null) {
            pTop.setShader(shTop);
            float tr = Math.max(10f, barW * 3.4f);
            for (int i = 0; i < n; i++) {
                float s = hgt[i];
                if (s < 0.42f) continue;
                float a = (s - 0.42f) / 0.55f;
                if (a > 1f) a = 1f;
                a = a * a;
                pTop.setAlpha((int) (a * 0.9f * 255f * vis));
                float cx = blockL + (i + 0.5f) * pitch;
                float ty = baseY - h * s;
                canvas.save();
                canvas.translate(cx, ty);
                r.set(-tr, -tr, tr, tr);
                canvas.drawRect(r, pTop);
                canvas.restore();
            }
        }

        canvas.restoreToCount(layer);
    }

    /**
     * v1.9.152：波形带 —— 把每根条的顶用二次曲线连成一条起伏的顶边，
     * 并按每根条自身高度的三等分切成三条连续的带：底灰蓝 / 中亮蓝 / 顶纯白。
     * 这样既连成一片（没有缝），三层又能一眼分开。
     */
    private void drawWaveBand(Canvas canvas, float baseY) {
        if (n < 2 || blockW <= 0) return;
        float[] hh = new float[n];
        for (int i = 0; i < n; i++) {
            // v1.9.185：给丝带留个托底 —— 以前完全跟 fast（瞬态）走，段与段之间的空隙里
            // fast 会掉到 0，整条曲线拍扁贴在基线上，看着像断了。现在至少留住慢包络的 62%
            float v = Math.max(fast[i], hgt[i] * 0.62f);
            hh[i] = Math.max(MIN_BAR_PX, h * Math.max(0.004f, v));
        }
        // 连着画时逐根的随机起伏会变成一排针尖，只做一遍平滑就够 ——
        // 做三遍会把鼓点的尖峰抹平，看着就不跟节奏了
        {
            float[] src = hh.clone();
            for (int i = 1; i < n - 1; i++) {
                hh[i] = src[i] * 0.6f + (src[i - 1] + src[i + 1]) * 0.2f;
            }
        }
        // v1.9.156：不再涂成实心色块 —— 改成参考图那种「发光波形线」：
        // 横向紫→品红→青的渐变细线，几条叠出辉光，线下压一层很淡的雾，
        // 再补一层细竖梳纹，整体半透明，压在桌面上像一层光，不像一块板。
        // v1.9.180：按当前高度档归一化，能量满时铺到整个容器 —— 以前「低」档只到 17%，
        // 波形贴成一条线，看着像没在动
        float capRef = Math.max(0.26f, idleCap);
        float amp = h * 0.90f * fillRatio;
        // v1.9.185：跟着柱状用同一个自动增益，真实幅值偏小时丝带也能铺开；
        // 上限压到 1.7 倍，免得一下就顶成一条平顶
        float wg = Math.min(agc, 1.7f);
        for (int i = 0; i < n; i++) {
            float r = hh[i] / h / capRef * wg;
            if (r > 1f) r = 1f;
            if (r < 0f) r = 0f;
            hh[i] = amp * r;
        }

        // ① 线下的柔雾：从曲线一直淡到基线
        Path fog = curvePath(hh, 0f, baseY);
        fog.lineTo(blockL + blockW, baseY + 2f);
        fog.lineTo(blockL, baseY + 2f);
        fog.close();
        pFill.setShader(shFill);
        // v1.9.185：雾不再全不透明 —— 曲线抬起来之后这块面积变大，255 就糊成一块板，
        // 压到 190 让底下桌面透一点，看着才是「光」不是「布」
        pFill.setAlpha((int) (190f * vis));
        canvas.drawPath(fog, pFill);

        // ② 细竖梳纹（参考图里那道细密竖线）：只在线下方，极淡
        if (shLine != null) {
            canvas.save();
            canvas.clipPath(fog);
            pHatch.setShader(shLine);
            pHatch.setAlpha((int) (0x26 * vis));
            pHatch.setStrokeWidth(Math.max(1f, pitch * 0.06f));
            for (int i = 0; i < n; i++) {
                float x = blockL + (i + 0.5f) * pitch;
                canvas.drawLine(x, baseY, x, baseY - hh[i], pHatch);
            }
            canvas.restore();
        }

        // ③ 主曲线 + 一圈一圈的辉光（同一根线，越宽的层越淡）
        drawBandLine(canvas, hh, 0f, baseY, 28f, 0x14);
        drawBandLine(canvas, hh, 0f, baseY, 16f, 0x28);
        drawBandLine(canvas, hh, 0f, baseY, 8.0f, 0x58);
        // ④ 主芯：v1.9.185 固定冷白 —— 波形带原本整条跟着专辑颜色走，
        // 封面一旦是暗色（很多封面都是深底），这条线就隐进桌面里什么也看不见，现在芯永远亮
        pLine.setShader(null);
        pLine.setColor(0xFFEDE7FF);
        pLine.setStrokeWidth(3.0f);
        pLine.setAlpha((int) (0xFF * vis));
        canvas.drawPath(curvePath(hh, 0f, baseY), pLine);

        // ⑤ 两条错位的副线：让整体看起来是「一束」而不是一根
        drawBandLine(canvas, shiftBy(hh, 11), -7f, baseY, 2.4f, 0x74);
        drawBandLine(canvas, shiftBy(hh, -9), -13f, baseY, 1.8f, 0x4D);

        // ⑤ 浪尖附近撒几颗光点（参考图里那种飞溅的粒子），只在天花板上方一点点
        if (shLine != null) {
            pSpark.setShader(shLine);
            pSpark.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                if (hgt[i] < 0.22f) continue;
                float x = blockL + (i + 0.5f) * pitch;
                float y = baseY - hh[i] - 5f - ((i * 37) % 27);
                float rad = 1.2f + ((i * 13) % 3) * 0.5f;
                pSpark.setAlpha((int) (0x55 * vis));
                canvas.drawCircle(x, y, rad, pSpark);
            }
        }
    }

    /**
     * v1.9.182：峰林 —— 照 YW9000-X4 音乐频谱显示器那种效果做的：
     * 一片连着的实心山形峰群（不是一根根分开的柱），竖向青→绿→黄→红，
     * 顶边压一道亮白线，峰顶上方飘着白色峰值点，基线下面一层很淡的倒影。
     */
    private void drawMountain(Canvas canvas, float baseY) {
        if (n < 2 || blockW <= 0 || shMt == null) return;
        float capRef = Math.max(0.26f, idleCap);
        float amp = Math.min(h * 0.90f, h * 0.86f * fillRatio);

        float[] hh = new float[n];
        float maxR = 0.0001f;
        for (int i = 0; i < n; i++) {
            float pos = i / (float) (n - 1);
            float e = fast[i] > hgt[i] * 0.88f ? fast[i] : hgt[i] * 0.88f;
            float r0 = e / capRef;
            if (r0 > 1f) r0 = 1f;
            if (r0 < 0f) r0 = 0f;
            // 真实频谱越往右（高频）能量越低，再压一道斜度，右侧自然收下去
            float slope = 1f - 0.42f * (float) Math.pow(pos, 0.70);
            // v1.9.182：真实频谱只有 16 段，插值完是一条平滑的坡，看着像沙丘。
            // 这里给每根叠一层「按位置定死」的细节图案（不随时间乱跳），
            // 相邻根高低错开，才有 X4 那种一片尖峰林的观感
            float hsh = (float) (Math.sin(i * 12.9898f) * 43758.5453f);
            hsh -= (float) Math.floor(hsh);
            float detail = 0.26f + 1.30f * hsh;          // 0.26 ~ 1.56，拉出大落差
            if ((i & 1) == 1) detail *= 0.70f;           // 奇偶交替，出细齿
            if ((i % 9) == 4) detail *= 0.34f;           // 每隔几根留一道谷，别连成一堵墙
            float r1 = r0 * slope * detail;
            if (r1 > maxR) maxR = r1;
            hh[i] = r1;
        }
        // 归一化：整排最高那一峰顶到九成高，不然安静段整片贴地，看着像没动
        float norm = 0.92f / Math.max(0.34f, Math.min(1f, maxR));
        if (norm > 2.2f) norm = 2.2f;
        if (norm < 1f) norm = 1f;
        for (int i = 0; i < n; i++) {
            hh[i] = amp * hh[i] * norm;
            if (hh[i] < 1.6f) hh[i] = 1.6f;
            if (hh[i] > amp) hh[i] = amp;
        }
        // 轻平滑：只揉一点点接缝，尖峰必须留着（揉多了就成一片棉花山）
        {
            float[] src = hh.clone();
            for (int i = 1; i < n - 1; i++) {
                hh[i] = src[i] * 0.94f + (src[i - 1] + src[i + 1]) * 0.03f;
            }
        }

        // v1.9.182：密度再翻一倍 —— X4 那片频谱是「一层细针」，一根 7px 宽的柱子画出来
        // 只会是一座座圆山头。这里按原条数插值加密，再给每个细点叠一层定死的小抖动
        int n2 = Math.min(420, n * 3);
        if (n2 < 2) n2 = 2;
        float pitch2 = blockW / (float) (n2 - 1);
        float[] h2 = new float[n2];
        for (int k = 0; k < n2; k++) {
            float fx = (n <= 1) ? 0f : (k * (n - 1) / (float) (n2 - 1));
            int i0 = (int) fx;
            if (i0 > n - 2) i0 = n - 2;
            if (i0 < 0) i0 = 0;
            int i1 = i0 + 1;
            float fr = fx - i0;
            float base = hh[i0] + (hh[i1] - hh[i0]) * fr;
            float hs2 = (float) (Math.sin(k * 78.233f) * 43758.5453f);
            hs2 -= (float) Math.floor(hs2);
            // 幂律：大多数点矮、少数点特别高 —— 这才是一片「针」，而不是一排等高的齿
            float det2 = 0.30f + 1.85f * hs2 * hs2 * hs2;
            if ((k & 3) == 1) det2 *= 0.62f;
            float v = base * det2;
            // 底部留一条平整的底座（视频里那层连着的高光带），别做成锯齿
            if (v < amp * 0.105f) v = amp * 0.105f;
            if (v < 1.6f) v = 1.6f;
            if (v > amp) v = amp;
            h2[k] = v;
        }

        Path top = new Path();
        top.moveTo(blockL, baseY - h2[0]);
        for (int k = 1; k < n2; k++) {
            top.lineTo(blockL + k * pitch2, baseY - h2[k]);
        }
        Path fill = new Path(top);
        fill.lineTo(blockL + blockW, baseY + 2f);
        fill.lineTo(blockL, baseY + 2f);
        fill.close();

        // ① 倒影：关于基线镜像、压扁到 0.55，很淡
        canvas.save();
        canvas.translate(0, baseY);
        canvas.scale(1f, -0.55f);
        canvas.translate(0, -baseY);
        pMt.setShader(shMt);
        pMt.setAlpha((int) (0x4C * vis));
        canvas.drawPath(fill, pMt);
        canvas.restore();

        // ② 主体
        pMt.setShader(shMt);
        pMt.setAlpha((int) (255f * vis));
        canvas.drawPath(fill, pMt);

        // ②' 峰身竖纹：视频里那片频谱能看出一根根细柱拼起来的质感，
        // 光靠一块色是糊的；这里在填充里叠一层极淡的 1px 竖线
        canvas.save();
        canvas.clipPath(fill);
        pHatch.setShader(null);
        pHatch.setColor(0xFFFFFFFF);
        pHatch.setAlpha((int) (0x14 * vis));
        pHatch.setStrokeWidth(1f);
        for (int k = 0; k < n2; k++) {
            float x = blockL + k * pitch2;
            canvas.drawLine(x, baseY, x, baseY - h2[k], pHatch);
        }
        canvas.restore();

        // ③ 顶边亮线：细才是频谱的轮廓；粗了像给山峰描了一圈贴纸
        pMtTop.setShader(null);
        pMtTop.setStrokeWidth(Math.max(3.4f, pitch2 * 1.1f));
        pMtTop.setColor(0xFF67E8F9);
        pMtTop.setAlpha((int) (0x26 * vis));
        canvas.drawPath(top, pMtTop);
        pMtTop.setStrokeWidth(Math.max(1.6f, pitch2 * 0.45f));
        pMtTop.setColor(0xFFE0FBFF);
        pMtTop.setAlpha((int) (0x6A * vis));
        canvas.drawPath(top, pMtTop);
        pMtTop.setStrokeWidth(1.2f);
        pMtTop.setColor(0xFFFFFFFF);
        pMtTop.setAlpha((int) (0xE0 * vis));
        canvas.drawPath(top, pMtTop);

        // ④ 峰值点：峰顶上方飘着的白点，慢慢往下掉
        pDot.setColor(0xFFFFFFFF);
        for (int i = 1; i < n - 1; i += 2) {
            float pos = i / (float) (n - 1);
            float slope = 1f - 0.42f * (float) Math.pow(pos, 0.70);
            float ph = amp * (mtPeak[i] / capRef) * slope * norm;
            if (ph > amp) ph = amp;
            if (ph < hh[i] + 3f) continue;      // 只在明显高于当前峰时才画，不然糊成一层
            float x = blockL + (i + 0.5f) * pitch;
            pDot.setAlpha((int) (0xB0 * vis));
            canvas.drawCircle(x, baseY - ph - 3f, 1.4f, pDot);
        }

        // ⑤ 基线压一条亮青芯（X4 那条灯带）
        if (shBaseCyan != null) {
            pBase.setShader(shBaseCyan);
            pBase.setAlpha((int) (0x40 * vis));
            r.set(blockL, baseY - 3.2f, blockL + blockW, baseY + 3.2f);
            canvas.drawRect(r, pBase);
            pBase.setAlpha((int) (0xD8 * vis));
            r.set(blockL, baseY - 1.1f, blockL + blockW, baseY + 1.1f);
            canvas.drawRect(r, pBase);
            pBase.setAlpha(255);
        }
    }

    /** 把 hh 循环平移 k 位（k 为正向右移），副线用 */
    private float[] shiftBy(float[] src, int k) {
        float[] out = new float[src.length];
        for (int i = 0; i < src.length; i++) {
            int j = (i - k) % src.length;
            if (j < 0) j += src.length;
            out[i] = src[j];
        }
        return out;
    }

    /** 波形曲线路径：x 按节距走，y = 基线 - 高度 + 偏移，用二次曲线连成一条浪 */
    private Path curvePath(float[] hh, float yOff, float baseY) {
        Path p = new Path();
        float x0 = blockL + 0.5f * pitch;
        float y0 = baseY - hh[0] + yOff;
        p.moveTo(blockL, y0);
        p.lineTo(x0, y0);
        float px = x0, py = y0;
        for (int i = 1; i < n; i++) {
            float x = blockL + (i + 0.5f) * pitch;
            float y = baseY - hh[i] + yOff;
            p.quadTo(px, py, (px + x) * 0.5f, (py + y) * 0.5f);
            px = x;
            py = y;
        }
        p.quadTo(px, py, blockL + blockW, baseY - hh[n - 1] + yOff);
        return p;
    }

    /** 画一层发光线：宽度、透明度分层，颜色走横向渐变 */
    private void drawBandLine(Canvas canvas, float[] hh, float yOff, float baseY, float width, int alpha) {
        if (shLine == null) return;
        pLine.setShader(shLine);
        pLine.setStrokeWidth(width);
        pLine.setAlpha((int) (alpha * vis));
        canvas.drawPath(curvePath(hh, yOff, baseY), pLine);
    }

    /**
     * v1.9.151：三段色 —— 底段压暗、中段本色、顶段略提亮，三层一眼分开。
     * v1.9.169：有专辑色时整排按横向位置从左端第 1 色插到右端第 3 色，每根柱再分三段
     * （底暗 / 本色 / 加白），一根柱子是同一种色调的三层，不再一根柱上下拼三种色；
     * 以前底段掺 78% 灰蓝、中段掺 86% 亮蓝、顶段纯白，深色桌面上就是一排白条，
     * 专辑取到色了也看不出来。没配色时仍然是原来的冷白观感。
     */
    private int segColor(int bar, int k) {
        if (palette != null && palette.length >= 3) {
            int idx = bar < 0 ? 0 : (bar >= MAX_BARS ? MAX_BARS - 1 : bar);
            int base = glowUp(barCol[idx]);
            if (k == 0) return blend(base, 0xFF000000, 0.30f);
            if (k == 1) return base;
            return blend(base, 0xFFFFFFFF, 0.38f);
        }
        int base = 0xFFFFFFFF;
        if (k == 0) return blend(base, 0xFF7C93A6, 0.78f);          // 底部灰蓝
        if (k == 1) return blend(base, 0xFF4FA0D8, 0.86f);          // 中部亮蓝
        return 0xFFFFFFFF;                                           // 顶部纯白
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
        // v1.9.182：峰林走固定的青色灯带，别被专辑色的粉紫基线破坏仪表感
        if (shape == 2 && shBaseCyan != null) {
            pBase.setShader(shBaseCyan);
            pBase.setAlpha((int) (0xBE * vis));
            r.set(0, y - 0.9f, blockW, y + 0.9f);
            canvas.drawRect(r, pBase);
            pBase.setAlpha(255);
            return;
        }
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
