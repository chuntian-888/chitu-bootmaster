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
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;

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
 * 画法要点（v1.9.117 重做）：
 *  - 一条灯 = 四层光：极细白芯（约 3px）+ 主体彩光 + 中辉 + 外辉。
 *    四层全部用 ADD 混合叠加，光在暗底上「越叠越亮」而不是互相盖住，
 *    所以颜色始终饱满、边缘是过曝的白芯，才像真灯管；旧版用普通覆盖，半透明色
 *    压在深色底上饱和度被稀释，看起来就是一圈灰雾 —— 这是旧版丑的根本原因。
 *  - 外辉最淡最长（约 100px），主体与中辉叠满 alpha，形成「芯亮 → 彩 → 淡出」的曲线；
 *  - 宽度全部按 min(w,h) 比例算，12.3 寸与模拟器都不变形；
 *  - 每 30ms 一帧（约 33fps），一帧只画 4 层 × 4 边 = 16 个渐变矩形，纯 Java 也毫无压力。
 */
public class AmbientGlow {

    /** v1.9.131：绕行方向，1 顺时针 / -1 逆时针（整圈光带的反向只改这一处符号） */
    static volatile int dirSign = 1;
    /** v1.9.131：线宽倍率 0.4~2.2，粗细滑条直接乘到灯芯与外辉上 */
    static volatile float thickMul = 1f;

    /** 把设置里的「方向 / 厚度」同步给正在跑和待建的视图（预览框也读这两个静态值） */
    public static void applyLook(Config cfg) {
        if (cfg == null) return;
        dirSign = cfg.glowDir == 1 ? -1 : 1;
        float m = cfg.glowThick / 100f;
        if (m < 0.4f) m = 0.4f;
        if (m > 2.2f) m = 2.2f;
        thickMul = m;
        // v1.9.132：这个开关原来是「在设置页点一下才赋值」，冷启动进服务时一直是 false，
        // 于是「音乐律动」在设置里明明是开的、开机跑起来却不生效 —— 每次建视图都重新读一遍配置
        pulseEnabled = cfg.musicPulse;
    }

    /**
     * 配色：7 套，全部是「低饱和同色系」。
     *
     * v1.9.118 起刻意把饱和度和色相跨度一起压下来：
     * 高饱和 + 四个撞色是「刺眼霓虹、廉价感」的直接来源，
     * 这里每套只在一个色相区间里做小幅过渡，整圈看起来是一层雾光而不是彩条。
     */
    public static final int[][] THEMES = {
            {0xFFB79CFF, 0xFFC4A8F5, 0xFFD8A6E8, 0xFFA996F2},   // 极光（柔和紫粉）
            {0xFF8FD3E8, 0xFF9BC8E0, 0xFF8FB0E6, 0xFFA6D8E0},   // 霓虹（柔和青蓝）
            {0xFFA78BFA, 0xFFB49CF7, 0xFF9E86E8, 0xFFAB93F0},   // 单色紫
            {0xFF9FC2F0, 0xFFAECBEB, 0xFF8FB4E8, 0xFFB8D4F2},   // 雾蓝（磨砂冰蓝）
            {0xFFDCE6F5, 0xFFC8D6EC, 0xFFB7CBEA, 0xFFE3ECF8},   // 冷白（冷白微蓝）
            {0xFF9AA8E8, 0xFFA7B4F0, 0xFF8E9BE0, 0xFFB0BCF5},   // 紫蓝（暗态微光）
            {0xFF8FB0E6, 0xFF9BC2E0, 0xFF8FD4C8, 0xFF9FBDE8},   // 蓝紫青绿
    };
    /** v1.9.143：第 8 套「我的配色」，颜色来自颜色自定义专区 */
    public static final int CUSTOM_INDEX = 7;
    /** v1.9.143：专区选中的三色；为 null 时第 8 套退回「极光」 */
    public static volatile int[] customPalette = null;

    /** v1.9.143：把专区存的 "RRGGBB,RRGGBB,RRGGBB" 解析成三色，空串=清掉 */
    public static void setCustomFromHex(String hex) {
        if (hex == null || hex.trim().isEmpty()) {
            customPalette = null;
            return;
        }
        String[] p = hex.split(",");
        int n = 0;
        int[] tmp = new int[p.length];
        for (String one : p) {
            try {
                String q = one.trim();
                if (q.isEmpty()) continue;
                tmp[n++] = 0xFF000000 | Integer.parseInt(q, 16);
            } catch (Throwable ignore) {
            }
        }
        if (n < 3) {
            customPalette = null;
            return;
        }
        int[] out = new int[n];
        System.arraycopy(tmp, 0, out, 0, n);
        customPalette = out;
    }

    // ---------------- v1.9.148：让「跟着歌换色」能改到已经挂在桌面上的那盏灯 ----------------

    /** 当前活着的 GlowView（桌面全屏那盏 + 试看预览）；换色时统一替换色板 */
    private static final ArrayList<GlowView> LIVE = new ArrayList<GlowView>();

    static void register(GlowView v) {
        if (v == null) return;
        synchronized (LIVE) {
            if (!LIVE.contains(v)) LIVE.add(v);
        }
    }

    static void unregister(GlowView v) {
        synchronized (LIVE) {
            LIVE.remove(v);
        }
    }

    /** 换了「我的配色」的三色：所有在显示的灯当场换色，不用重启 App / 重开浮窗 */
    public static void applyCustomPalette(int[] src) {
        synchronized (LIVE) {
            for (GlowView v : LIVE) v.setPaletteSrc(src);
        }
    }

    public static final String[] THEME_NAMES = {"极光", "霓虹", "单色紫", "雾蓝", "冷白", "紫蓝", "蓝紫青绿", "我的配色"};
    /** 每套配色一句说明，选择列表里跟在名字后面 */
    public static final String[] THEME_DESC = {
            "柔和紫粉，整圈像一层雾光",
            "柔和青蓝，偏清冷",
            "单一紫，最稳最安静",
            "磨砂冰蓝，通透干净",
            "冷白微蓝，最利落",
            "紫蓝，暗态下的微光",
            "蓝紫到青绿，最放松",
            "颜色自定义专区里挑的那一套",
    };

    /**
     * 4 套「推荐风格」：不是新画法，而是一组现成的搭配（配色 + 样式），
     * 点一下就同时把配色和样式配好，省得自己一档档试。
     */
    public static final String[] PRESET_NAMES = {"磨砂柔焦", "线性流光", "四角微光", "上下呼吸"};
    public static final String[] PRESET_DESC = {
            "低饱和雾光，整圈柔化无硬边，最耐看",
            "贴边一条细亮线，整圈缓慢呼吸，最利落",
            "光从四角向内衰减，全对称，最低调",
            "上下边为主、左右极淡，蓝紫到青绿",
    };
    /** 每套风格对应的 {配色下标, 样式下标} */
    public static final int[][] PRESETS = {
            {3, 7},
            {4, 8},
            {5, 9},
            {6, 10},
    };

    /** 样式数量与名字 */
    public static final int STYLE_COUNT = 23;
    public static final String[] STYLE_NAMES = {
            "环流", "彗星", "双追", "镜面", "彩虹", "呼吸", "电子流",
            "柔焦", "流光", "四角", "上下",
            "虚线框", "四段断口", "刻度阵列", "圆点绕圈", "粒子点", "跑圈", "跑马线",
            "律动", "律动波",
            "波浪", "波浪 · 双", "波浪 · 上下"};

    /** v1.9.125：音乐律动总开关（打开才走 AudioPulse 的实时能量） */
    public static boolean pulseEnabled = false;

    /** 每种样式的一行说明，设置页显示用（v1.9.132 起全部改成大白话，并标清楚是不是「绕屏一圈」） */
    public static final String[] STYLE_DESC = {
            "【绕屏一圈】彩色光带贴着四条边绕圈跑，最稳，日常首选",
            "【绕屏一圈】一个亮点带长尾巴，绕满一圈头尾相接，最像参考里的「追逐」",
            "【绕屏一圈】两个亮点一前一后追，亮的地方多一些",
            "【单边往复】四条边各自在本边上跑来跑去，左右上下全对称",
            "【绕屏一圈】整圈颜色顺着一路渐变，像 RGB 灯带在转",
            "【整圈明暗】整圈一起亮、一起暗，没有移动，最安静",
            "【绕屏一圈】一串小光条排着队绕边跑，像数据流",
            "【不动】整圈一层雾光，磨砂玻璃后面的感觉，没有硬边",
            "【不动】贴边一条细亮线，慢慢呼吸，最干净利落",
            "【四角】四个角最亮，往每条边的中间渐渐淡掉",
            "【上下为主】只有上下两条边亮，左右几乎看不见",
            "【绕屏一圈】一圈虚线慢慢转，断口之间有呼吸感",
            "【四段】四条边各留一段，四个角空出来，像四盏分开的灯",
            "【绕屏一圈】贴边一圈小刻度，长短起伏，像电平表",
            "【绕屏一圈】一圈小圆点排着队绕行，像机场跑道灯",
            "【绕屏一圈】大小不一的点沿边飘，带一点颗粒感",
            "【绕屏一圈 · 你要的就是这个】一整条实线贴着四条边绕一圈，头部最亮、尾巴渐隐",
            "【绕屏一圈】一圈小色块排队跑，块间留口，最像跑马灯",
            "【跟音乐】小色块跟着节奏跳动，音乐停了就停在暗处",
            "【跟音乐】整圈光跟着音乐起伏，低频重的时候最亮",
            "【贴边起伏】一条正弦线贴着四条边爬，像心电图",
            "【贴边起伏】两条波线错开走，中间留一道缝",
            "【贴边起伏】只在上下两条边起波，左右留空，最克制",
    };

    /**
     * 每种样式的峰值亮度倍率。
     * ADD 混合下 alpha 叠到 1 就饱和，倍率不必给太大，只用来把窄峰样式的头压出来。
     * 整圈均匀的样式倍率留 1。
     */
    private static final float[] STYLE_GAIN = {1f, 1.16f, 1.12f, 1.08f, 1f, 1f, 1.10f, 1f, 1.30f, 1.16f, 1f, 1f, 1f, 1f, 1f, 1f, 1.10f, 1.14f, 1.10f, 1.06f, 1.18f, 1.22f, 1.12f};

    /**
     * 每种样式的光带宽度倍率。
     * 只有「流光」是刻意做成窄带（贴边一条细线），其余都按满深度铺开。
     */
    private static final float[] STYLE_DEPTH = {1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 0.46f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 0.30f, 0.34f, 0.26f};

    private static final int FRAME_MS = 30;
    /** 每条边的采样点数：14 个足够平滑，再多也没区别 */
    private static final int SAMPLES = 14;

    /**
     * 光的层数。
     * 每层是一条「宽度递窄、亮度递强」的矩形边带，12 层叠起来，
     * 沿径向的亮度就是连续衰减的曲线，看不到台阶 —— 4 层时能明显看出
     * 「贴了几条不同亮度的带子」，那是旧版显脏的直接原因。
     */
    private static final int LAYERS = 12;
    /** 最宽那层相对 depth 的亮度基准 */
    private static final float LAYER_BASE = 0.26f;

    /**
     * v1.9.245：内存紧张档位。系统回调 onTrimMemory 时置 true。
     * v1.9.246：默认档位改成省电（6 层 / 55ms），用户可在「律动条」页拨到高画质（12 层 / 30ms）。
     *
     * 省电：每帧构造 4 边 × 6 层 = 24 个渐变；高画质：4 × 12 = 48 个。
     */
    private static volatile boolean lowMem = false;
    private static volatile boolean highQuality = false;

    public static void setLowMem(boolean on) {
        lowMem = on;
    }

    /** 高画质开关：true = 12 层 / 30ms，false = 6 层 / 55ms（默认） */
    public static void setHighQuality(boolean on) {
        highQuality = on;
    }

    public static boolean isHighQuality() {
        return highQuality;
    }

    private static int layers() {
        return (highQuality && !lowMem) ? LAYERS : 6;
    }

    private static int frameMs() {
        return (highQuality && !lowMem) ? FRAME_MS : 55;
    }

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
            // v1.9.125：开机过程点亮氛围灯时，如果开了音乐律动就把采样一起拉起来（还没起过的话）
            pulseEnabled = cfg.musicPulse;
            if (cfg.musicPulse) AudioPulse.start(ctx);
            applyLook(cfg);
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
        register(view);   // v1.9.148：登记进来，切歌换色时能直接改到这一盏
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
                unregister(view);
                view = null;
                added = false;
            }
        });
    }

    /**
     * v1.9.121：给设置页造一个能直接嵌进布局的预览 View —— 和全屏那盏走的是同一条绘制链，
     * 只是画在自己的小画布上，不占系统悬浮窗、不需要悬浮窗权限。
     *
     * @param animated true = 跟着 30fps 动（大预览）；false = 只画一帧（列表行首的小图）
     * @param mini     true = 小尺寸下深度按比例算，不套 14px 下限，免得太粗
     */
    public static View makePreviewView(Context c, int theme, int style, boolean animated, boolean mini) {
        // v1.9.131：预览也吃「方向 / 厚度」，否则重启后预览框会一直按默认值画，跟设置对不上
        try {
            applyLook(Config.load(c));
        } catch (Exception ignored) {
        }
        AmbientGlow host = new AmbientGlow(c);
        GlowView v = host.new GlowView(c, theme, style);
        v.animated = animated;
        v.mini = mini;
        v.preview = !mini;
        return v;
    }

    private boolean musicPlaying() {
        try {
            if (am == null) return false;
            if (am.isMusicActive()) return true;
            // v1.9.133：有的车机 isMusicActive 报不准，但频谱/包络确实有能量，那就按「在放」算
            return AudioPulse.level > 0.05f;
        } catch (Exception e) {
            return false;
        }
    }

    private class GlowView extends View {

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        /** ADD 混合：光叠加进画面，越叠越亮；普通覆盖会把颜色压成灰 */
        private final PorterDuffXfermode add = new PorterDuffXfermode(PorterDuff.Mode.ADD);
        /** v1.9.148：跟着歌换色要能替换，所以不再是 final；引用整体换掉，绘制时读一次即可 */
        private volatile int[] palette;
        private final int style;
        /** 本样式的峰值倍率（见 STYLE_GAIN） */
        private final float gain;

        /** 环流相位：0..1 绕周长一圈 */
        private float flow = 0f;
        /** v1.9.132：音乐律动开着时的「有没有在放歌」淡入淡出系数，0 就是整圈熄掉 */
        private float musicFade = 1f;
        /** 呼吸相位 */
        private float t = 0f;
        private float intensity = 0.80f;
        private float flash = 0f;
        private int overrideColor = 0;   // 完成/中止时的纯色，0 表示走当前样式
        private boolean fading = false;
        private int frame = 0;
        private boolean music = false;
        /** v1.9.121：嵌在设置页里的预览实例 —— 静态时只画一帧，动态时跟着 30fps 跑 */
        private boolean animated = true;
        /** 迷你预览（列表行首那种小图）：深度按比例算，不套 14px 下限 */
        private boolean mini = false;
        /** v1.9.121：设置页里那块大预览 —— 按屏高 10% 加深光带，缩小后仍读得出走法 */
        private boolean preview = false;

        /** v1.9.122：沿周长路径类样式（线 / 点 / 刻度 / 波纹）用的 8 段颜色桶，复用不 new */
        private static final int SEGS = 16;
        private final Path[] segPath = new Path[SEGS];
        private final Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        /** v1.9.125：本帧的音频能量（律动 / 律动波用） */
        private float pulse = 0.30f;
        private final float[] ptA = new float[2];
        private final float[] ptB = new float[2];

        /** 复用的采样缓冲，避免每帧 new 数组（GC 压力） */
        private final int[] buf = new int[SAMPLES];

        GlowView(Context c, int theme, int style) {
            super(c);
            int tIdx = Math.max(0, Math.min(THEMES.length - 1, theme));
            int[] src = THEMES[tIdx];
            if (theme == CUSTOM_INDEX && customPalette != null && customPalette.length >= 3) {
                src = customPalette;
            }
            // v1.9.143：先复制再提亮，绝不原地改 THEMES（否则自定义会污染内置色板）
            palette = new int[src.length];
            System.arraycopy(src, 0, palette, 0, src.length);
            // 色板在构造时一次性提亮到 V=1：ADD 叠加下只有高亮度色才「发光」，
            // 旧色板的中等明度紫叠上去偏暗，看起来像雾而不是灯。
            for (int i = 0; i < palette.length; i++) palette[i] = 0xFF000000 | lift(palette[i]);
            this.style = Math.max(0, Math.min(STYLE_COUNT - 1, style));
            this.gain = STYLE_GAIN[this.style];
            setBackgroundColor(Color.TRANSPARENT);
        }

        /** 保持色相、把明度顶到 1，并保证最低饱和度，避免提亮后发灰 */
        private int lift(int c) {
            float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            hsv[1] = Math.min(hsv[1], 0.52f);                // 压住饱和度：刺眼霓虹的根源
            if (hsv[1] < 0.22f) hsv[1] = 0.22f;             // 别压成灰
            if (hsv[2] < 0.90f) hsv[2] = 0.90f;            // 明度抬上来，光才通透
            return Color.HSVToColor(hsv) & 0x00FFFFFF;
        }

        /** v1.9.148：换歌换色时整块换掉色板；不复用旧数组，避免绘制中途读到半新半旧 */
        void setPaletteSrc(int[] src) {
            if (src == null || src.length < 3) return;
            int[] np = new int[src.length];
            for (int i = 0; i < src.length; i++) np[i] = 0xFF000000 | lift(src[i]);
            palette = np;
            postInvalidate();
        }

        void setProgress(int cur, int total) {
            float frac = total <= 0 ? 0f : Math.min(1f, (float) cur / total);
            intensity = 0.80f + 0.10f * frac;
        }

        void finish(int mode) {
            overrideColor = mode == 0 ? 0xFF22D3EE : 0xFFEF4444;
            flash = 1f;
            fading = true;
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            // v1.9.124：设置页那块预览不再铺满内容区（太压人），改成最多占内容区宽 62%，
            // 同时高度不许超过屏高 42%（12.3 寸 1920×720 上按宽算会到 843px，直接顶出屏幕）。
            // 全屏浮窗、列表缩略图照旧走默认测量，别把 WRAP_CONTENT 量成 0。
            if (preview) {
                int w = MeasureSpec.getSize(wSpec);
                if (w > 0) {
                    int wLimitByBox = Math.round(w * 0.52f);
                    int screenH = getResources().getDisplayMetrics().heightPixels;
                    int wLimitByH = Math.round(screenH * 0.30f * 16f / 9f);
                    int ww = Math.max(Math.round(w * 0.3f), Math.min(wLimitByBox, wLimitByH));
                    setMeasuredDimension(ww, Math.round(ww * 9f / 16f));
                    return;
                }
            }
            super.onMeasure(wSpec, hSpec);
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
            // v1.9.133：判不到「在放歌」时不再整圈熄灭 —— 车机若把音频走独立功放，isMusicActive
            // 可能是恒 false，那样开音乐律动等于把灯关死（就是「功能用不了」的现场）。
            // 改成收敛成一条静止的淡光：亮度剩 34%、速度剩 18%，一放歌立刻回满。
            boolean quiet = pulseEnabled && !music && !preview && !mini;
            musicFade += ((quiet ? 0f : 1f) - musicFade) * 0.10f;
            if (musicFade < 0.004f) musicFade = 0f;
            else if (musicFade > 0.996f) musicFade = 1f;

            float speed = music ? 0.042f : 0.020f;
            // v1.9.125：律动样式按实时音频能量走，响的时候跑得快、静下来就慢到几乎不动
            float en = 0.30f;
            if (style >= 18) {
                en = mini ? 0.62f : AudioPulse.drawLevel(pulseEnabled);
                // 预览框里通常没在放歌，给个中等能量让它看得出「会跳」，不然像坏了一样死黑
                if (preview && en < 0.15f) en = 0.45f;
                // v1.9.133：静止时也留一排很短的块，别让律动样式在暂停那一刻变成空白
                if (!preview && !mini && en < 0.22f) en = 0.22f;
            }
            pulse = en;
            if (mini) {
                // v1.9.121：列表里的小图只画一帧，相位钉死在一个「好看帧」上，
                // 否则不同列表项会各自停在不同角落，看起来像全黑。
                flow = 0.30f;
                t = 0.42f;
            } else {
                // v1.9.133：静止态只走 18% 的进度，看起来是「停在那儿」而不是还在跑
                float sp = speed * (0.18f + 0.82f * musicFade);
                if (style >= 18) sp = speed * (0.18f + 1.45f * en) * (0.20f + 0.80f * musicFade);
                flow += sp * dirSign;                 // v1.9.131：逆时针就是把相位反着推，取样全部跟着走
                if (flow >= 1f) flow -= 1f;
                else if (flow < 0f) flow += 1f;
                t += music ? 0.056f : 0.026f;
                if (t >= 1f) t -= 1f;
            }

            float breathe = GlowCore.breath(t);
            if (breathe < 0f) breathe = 0f;
            // v1.9.133：静止态留 34% 亮度，播歌时再抬 22%，两者差一倍多，一眼能看出「在不在跟」
            float a = intensity * (0.5f + 0.5f * breathe) * (0.34f + 0.66f * musicFade);
            if (music) a *= 1.22f;
            if (flash > 0f) a += 0.3f * flash;
            // 缩略图只有 60px 高，同样的 alpha 在这么小的面积上根本读不出来，单独抬一档
            if (mini) a *= 1.85f;
            else if (preview) a *= 1.30f;
            if (a > 0.95f) a = 0.95f;
            // v1.9.125：律动波整圈亮度直接跟能量走，静音时只剩一条很淡的底线
            if (style == 19) a *= (0.22f + 1.05f * en);

            // 缩略图按「小图比例」加深光带，不然 4px 的光在 60px 高的格子里看不见
            float depth = mini ? Math.min(w, h) * 0.34f * STYLE_DEPTH[style]
                    : (preview ? Math.min(w, h) * 0.088f : Math.min(w, h) * 0.076f) * STYLE_DEPTH[style];
            depth *= thickMul;
            float depthCap = Math.min(w, h) * (mini ? 0.44f : 0.24f);
            if (depth > depthCap) depth = depthCap;
            if (!mini && depth < 14f) depth = 14f;
            if (depth < 3f) depth = 3f;
            float coreW = mini ? Math.max(4.2f, h * 0.05f) * thickMul
                    : Math.max(2f, h * 0.0026f * thickMul);   // 900 高约 2px 的灯芯，细一点才不刺眼

            // v1.9.122：线 / 点 / 刻度类样式走「沿周长路径」分支，不再叠 bloom 光带
            // v1.9.125：律动波（19）是整圈柔光，仍走 bloom，别被这个分支带走
            if (style >= 11 && style != 19) {
                drawPathStyles(c, w, h, a);
                if (animated && isShown()) postInvalidateDelayed(frameMs());
                return;
            }

            // 由宽到窄叠 LAYERS 层：宽度递减、亮度递增，叠出连续衰减的光晕
            final int nl = layers();
            for (int i = 0; i < nl; i++) {
                float t = i / (float) (nl - 1);
                float bw = (i == nl - 1) ? coreW : depth * (1f - 0.90f * t);
                float la = (i == nl - 1) ? 0.52f : LAYER_BASE * (float) Math.pow(t, 1.35f);
                if (bw < 1f || la < 0.003f) continue;
                bloom(c, w, h, bw, a * la, 0.16f * t * t * t * t);
            }

            if (animated && isShown()) postInvalidateDelayed(frameMs());
        }

        // ========== v1.9.122：沿周长路径类样式 ==========
        // 思路：把屏幕一圈参数化成 u ∈ [0,1)（上→右→下→左），每种样式只决定
        // 「在 u 的哪些位置画多长的线 / 多大的点」，颜色统一按 u 取配色，
        // 再按 8 个颜色桶攒成 8 条 Path，一桶一次 drawPath。

        /** u → 屏幕坐标（内缩 6px，别让光被裁）；v1.9.123 起按「弧长」等分，长短边上的段才一样长 */
        private void pointAt(int w, int h, float u, float[] out) {
            float ins = 6f, W = w - 12f, H = h - 12f, L = 2f * (W + H);
            if (W <= 0f || H <= 0f) {
                out[0] = ins;
                out[1] = ins;
                return;
            }
            float q = u - (float) Math.floor(u);
            if (q < 0f) q += 1f;
            float s = q * L;
            if (s < W) {
                out[0] = ins + s;
                out[1] = ins;
            } else if (s < W + H) {
                out[0] = w - ins;
                out[1] = ins + (s - W);
            } else if (s < 2f * W + H) {
                out[0] = w - ins - (s - W - H);
                out[1] = h - ins;
            } else {
                out[0] = ins;
                out[1] = h - ins - (s - 2f * W - H);
            }
        }

        /** u 所在边的法线（朝屏幕内侧），分界同样按弧长 */
        private void normalAt(int w, int h, float u, float[] out) {
            float W = w - 12f, H = h - 12f, L = 2f * (W + H);
            float q = u - (float) Math.floor(u);
            if (q < 0f) q += 1f;
            float s = (W > 0f && H > 0f) ? q * L : 0f;
            if (s < W) {
                out[0] = 0f;
                out[1] = 1f;
            } else if (s < W + H) {
                out[0] = -1f;
                out[1] = 0f;
            } else if (s < 2f * W + H) {
                out[0] = 0f;
                out[1] = -1f;
            } else {
                out[0] = 1f;
                out[1] = 0f;
            }
        }

        private int segOf(float u) {
            float q = u - (float) Math.floor(u);
            if (q < 0f) q += 1f;
            int s = (int) (q * SEGS);
            return s >= SEGS ? SEGS - 1 : s;
        }

        /** 把攒好的 8 桶一次性画掉；stroke=false 时按「填充圆点」画 */
        private void flushSegs(Canvas c, float a, float strokeW, boolean stroke) {
            lp.setXfermode(add);
            lp.setStyle(stroke ? Paint.Style.STROKE : Paint.Style.FILL);
            lp.setStrokeCap(style == 16 ? Paint.Cap.BUTT : Paint.Cap.ROUND);
            lp.setStrokeJoin(Paint.Join.ROUND);
            for (int i = 0; i < SEGS; i++) {
                Path sp = segPath[i];
                if (sp == null || sp.isEmpty()) continue;
                float uc = (i + 0.5f) / SEGS;
                int rgb = style == 16 ? vivid(paletteAt(uc)) : paletteAt(uc);
                // 跑圈：每个颜色桶按「离头部多远」单独给亮度，头亮尾暗，才跑得起来
                float k = 1f;
                if (style == 16) {
                    float e = env(uc, 0.5f);
                    k = 0.45f + 0.55f * e;
                }
                if (stroke && style != 16) {
                    // 先一层宽而淡的柔光，再压一层细芯：小圆点/细线才不显得「塑料」
                    lp.setColor(blendRgb(rgb, 0x00FFFFFF, 0.30f));
                    lp.setAlpha((int) (255f * Math.min(1f, a * 0.34f)));
                    lp.setStrokeWidth(strokeW * 5f);
                    c.drawPath(sp, lp);
                    lp.setColor(rgb);
                    lp.setAlpha((int) (255f * Math.min(1f, a * 0.92f * k)));
                    lp.setStrokeWidth(strokeW);
                    c.drawPath(sp, lp);
                } else if (stroke) {
                    // 跑圈只画一层实色，再叠一条更细的白芯：像截屏里那种「亮色块」而不是糊雾
                    lp.setColor(rgb);
                    lp.setAlpha((int) (255f * Math.min(1f, a * 1.35f * k)));
                    lp.setStrokeWidth(strokeW);
                    c.drawPath(sp, lp);
                    lp.setColor(0x00FFFFFF | rgb);
                    lp.setAlpha((int) (255f * Math.min(1f, a * 0.45f * k)));
                    lp.setStrokeWidth(strokeW * 0.42f);
                    c.drawPath(sp, lp);
                } else {
                    lp.setColor(blendRgb(rgb, 0x00FFFFFF, 0.20f));
                    lp.setAlpha((int) (255f * Math.min(1f, a * 0.20f * k)));
                    lp.setStrokeWidth(0f);
                    lp.setStyle(Paint.Style.FILL);
                    c.drawPath(sp, lp);
                    lp.setColor(rgb);
                    lp.setAlpha((int) (255f * Math.min(1f, a * 0.92f)));
                    c.drawPath(sp, lp);
                    lp.setStyle(Paint.Style.FILL);
                }
            }
            lp.setXfermode(null);
            for (int i = 0; i < SEGS; i++) {
                if (segPath[i] != null) segPath[i].reset();
            }
        }

        private void ensureSegPaths() {
            for (int i = 0; i < SEGS; i++) {
                if (segPath[i] == null) segPath[i] = new Path();
            }
        }

        /** 一圈等长断口（on 亮 / off 灭），phase 驱动断口向前走 */
        private void fillDashes(int w, int h, float on, float off, float phase, float thick) {
            float L = 2f * ((w - 12f) + (h - 12f));
            float period = on + off;
            int n = (int) (L / period) + 2;
            for (int i = 0; i < n; i++) {
                float u = (i * period) / L + phase;
                pointAt(w, h, u, ptA);
                pointAt(w, h, u + on / L, ptB);
                Path sp = segPath[segOf(u)];
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptB[0], ptB[1]);
            }
        }

        /** 四条边各留一段，四角空出来（v1.9.123 起按弧长算，长短边各留各的） */
        private void fillFourGaps(int w, int h, float frac) {
            float W = w - 12f, H = h - 12f, L = 2f * (W + H);
            for (int i = 0; i < 4; i++) {
                float sideLen = (i % 2 == 0) ? W : H;          // 0 上、1 右、2 下、3 左
                float s0 = (i == 0) ? 0f : (i == 1 ? W : (i == 2 ? W + H : 2f * W + H));
                float pad = (1f - frac) * 0.5f * sideLen;
                float u0 = (s0 + pad) / L;
                pointAt(w, h, u0, ptA);
                pointAt(w, h, u0 + (sideLen * frac) / L, ptB);
                Path sp = segPath[segOf(u0)];
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptB[0], ptB[1]);
            }
        }

        /** 贴边一圈短刻度，长短沿圈起伏并缓慢流动 */
        private void fillTicks(int w, int h, float time) {
            float L = 2f * ((w - 12f) + (h - 12f));
            float gapPx = 9f;
            int n = (int) (L / gapPx);
            for (int i = 0; i < n; i++) {
                float u = (i * gapPx) / L;
                pointAt(w, h, u, ptA);
                normalAt(w, h, u, ptB);
                float amp = 3f + 7f * (0.5f + 0.5f * (float) Math.sin(u * 62f + time * 6.2831853f));
                Path sp = segPath[segOf(u)];
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptA[0] + ptB[0] * amp, ptA[1] + ptB[1] * amp);
            }
        }

        /** 一圈圆点；radVar>0 时半径沿圈交替变化 */
        private void fillDots(int w, int h, int count, float rad, float radVar, float spin) {
            for (int i = 0; i < count; i++) {
                float u = (float) i / count + spin;
                pointAt(w, h, u, ptA);
                float r = rad;
                if (radVar > 0f) {
                    r += radVar * (0.5f + 0.5f * (float) Math.sin(u * 25.13274f + spin * 20f));
                }
                segPath[segOf(u)].addCircle(ptA[0], ptA[1], Math.max(1f, r), Path.Direction.CW);
            }
        }

        /** 跑圈用色：色板本身被提亮成浅色，直接叠会糊成白，这里把饱和度和明度重新拉回彩色 */
        private int vivid(int c) {
            float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            if (hsv[1] < 0.62f) hsv[1] = 0.62f;
            if (hsv[2] > 0.86f) hsv[2] = 0.86f;
            return Color.HSVToColor(hsv) & 0x00FFFFFF;
        }

        /** 跑圈：整圈按 16 个颜色桶各攒一条连续折线，桶内不 moveTo，才不会出一串珠子 */
        private void fillRibbon(int w, int h) {
            float L = 2f * ((w - 12f) + (h - 12f));
            float du = 2.2f / L;
            for (int seg = 0; seg < SEGS; seg++) {
                Path sp = segPath[seg];
                float u0 = (float) seg / SEGS;
                float u1 = (float) (seg + 1) / SEGS;
                pointAt(w, h, u0, ptA);
                sp.moveTo(ptA[0], ptA[1]);
                float u = u0;
                while (u < u1) {
                    u += du;
                    pointAt(w, h, u, ptA);
                    sp.lineTo(ptA[0], ptA[1]);
                }
            }
        }

        /**
         * v1.9.128「波浪」——一条正弦线贴着边走，像心电图贴着边爬。
         * lines=2 时再叠一条反相的（中间留缝）；onlyTB 时只画上下两边。
         * 摆幅直接吃音乐能量：响的时候起伏变大、跑得快，静音时贴着边几乎拉直。
         */
        private void drawWaveStyle(Canvas c, int w, int h, float a, int lines, boolean onlyTB) {
            float v = Math.min(w, h);
            float thick = (mini ? Math.max(3.2f, v * 0.062f) : Math.max(2.0f, v * 0.0030f)) * thickMul;
            float amp = Math.max(1.5f, v * (mini ? 0.042f : 0.012f));
            for (int k = 0; k < lines; k++) {
                fillWave(w, h, amp, k * (float) Math.PI, onlyTB);
                flushSegs(c, a, thick, true);
            }
        }

        /** 沿周长采样写正弦波，按 16 个颜色桶分段，跨角不切直线 */
        private void fillWave(int w, int h, float amp, float phaseOff, boolean onlyTB) {
            ensureSegPaths();
            float W = w - 12f, H = h - 12f, L = 2f * (W + H);
            if (W <= 0f || H <= 0f) return;
            float du = 2.0f / L;
            // 波长：屏越小越短，保证每个边上都能看到 2~4 个波
            float waveLen = Math.max(26f, Math.min(w, h) * 0.17f);
            float e = pulse;
            if (e < 0.12f) e = 0.12f;
            float A = amp * (0.22f + 1.05f * e);
            float topEnd = W / L;
            float bot0 = (W + H) / L, bot1 = (2f * W + H) / L;
            float base = flow * 6.2831853f + phaseOff;
            for (int seg = 0; seg < SEGS; seg++) {
                float u0 = (float) seg / SEGS, u1 = (float) (seg + 1) / SEGS;
                if (onlyTB) {
                    boolean keep = (u1 <= topEnd) || (u0 >= bot0 && u1 <= bot1);
                    if (!keep) continue;
                }
                Path sp = segPath[seg];
                float u = u0;
                pointAt(w, h, u, ptA);
                normalAt(w, h, u, ptB);
                float off = A * (float) Math.sin(u * L / waveLen * 6.2831853f + base);
                sp.moveTo(ptA[0] + ptB[0] * off, ptA[1] + ptB[1] * off);
                while (u < u1) {
                    u += du;
                    if (u > u1) u = u1;
                    pointAt(w, h, u, ptA);
                    normalAt(w, h, u, ptB);
                    off = A * (float) Math.sin(u * L / waveLen * 6.2831853f + base);
                    sp.lineTo(ptA[0] + ptB[0] * off, ptA[1] + ptB[1] * off);
                }
            }
        }

        /**
         * v1.9.123「跑马线」——照着 Muviz Edge 的默认灯效做的：
         * 一圈等距短色块，**每块颜色固定**（按块序号取调色板），
         * 整列块沿周长整体推进，块与块之间留 22% 的空口。
         * 和「跑圈」的区别：跑圈是一条连续色带在流动，这个是碎块在滚。
         */
        private void drawMarquee(Canvas c, int w, int h, float a, float thick, float en) {
            ensureSegPaths();
            float L = 2f * ((w - 12f) + (h - 12f));
            float period = Math.max(16f, Math.min(140f, (float) Math.min(w, h) * 0.075f));
            int n = Math.max(14, Math.round(L / period));
            // 段长随能量伸缩：静音时短块几乎缩成点，响起来才拉成长条
            float segFill = 0.42f + 0.40f * en;
            float segU = segFill / (float) n;
            Path sp = segPath[0];
            lp.setXfermode(add);
            lp.setStyle(Paint.Style.STROKE);
            lp.setStrokeCap(Paint.Cap.BUTT);
            lp.setStrokeJoin(Paint.Join.MITER);
            int coreA = (int) (255f * Math.min(0.62f, a * 0.52f) * (0.25f + 0.9f * en));
            int mainA = (int) (255f * Math.min(1f, a * 1.30f) * (0.30f + 0.85f * en));
            for (int i = 0; i < n; i++) {
                float u0 = (float) i / (float) n + flow;
                int rgb = vivid(paletteAt((float) i / (float) n));
                sp.reset();
                addSeg(sp, w, h, u0, u0 + segU);
                lp.setColor(rgb);
                lp.setAlpha(mainA);
                lp.setStrokeWidth(thick);
                c.drawPath(sp, lp);
                if (coreA > 0) {
                    lp.setColor(0x00FFFFFF);
                    lp.setAlpha(coreA);
                    lp.setStrokeWidth(Math.max(1f, thick * 0.26f));
                    c.drawPath(sp, lp);
                }
            }
            sp.reset();
            lp.setXfermode(null);
            lp.setStyle(Paint.Style.FILL);
        }

        /** 把一段沿周长弧（u0→u1）写进 path，跨角时在角点拆成两笔，避免直线切进屏幕里 */
        private void addSeg(Path sp, int w, int h, float u0, float u1) {
            float W = w - 12f, H = h - 12f, L = 2f * (W + H);
            float q0 = u0 - (float) Math.floor(u0);
            if (q0 < 0f) q0 += 1f;
            float s0 = q0 * L;
            float s1 = s0 + (u1 - u0) * L;
            // u0 所在边之后第一个角点（按弧长）
            float k = W;
            if (s0 >= W) k = W + H;
            if (s0 >= W + H) k = 2f * W + H;
            if (s0 >= 2f * W + H) k = L;
            pointAt(w, h, q0, ptA);
            if (s1 > k) {
                pointAt(w, h, k / L, ptB);
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptB[0], ptB[1]);
                pointAt(w, h, k / L, ptA);
                pointAt(w, h, s1 / L, ptB);
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptB[0], ptB[1]);
            } else {
                pointAt(w, h, s1 / L, ptB);
                sp.moveTo(ptA[0], ptA[1]);
                sp.lineTo(ptB[0], ptB[1]);
            }
        }

        /** 主线：按 style 分派，画完统一 flush */
        private void drawPathStyles(Canvas c, int w, int h, float a) {
            ensureSegPaths();
            float v = Math.min(w, h);
            float thick = (mini ? Math.max(4.2f, v * 0.085f)
                    : (preview ? Math.max(3.0f, v * 0.0042f) : Math.max(2.2f, v * 0.0032f))) * thickMul;
            // v1.9.131：线类样式也垫一层贴边柔光，线才像会发光的灯管，而不是贴纸
            // v1.9.132：缩略图也垫，而且垫得更重 —— 小格子里只剩下一圈亮线，才有「一圈」这个印象
            float bloomW = mini ? Math.max(9f, v * 0.17f)
                    : (preview ? Math.max(10f, v * 0.08f) : Math.max(12f, v * 0.05f));
            bloom(c, w, h, bloomW * thickMul, a * (mini ? 0.30f : (preview ? 0.14f : 0.16f)), 0f);
            boolean fill = false;
            switch (style) {
                case 11:   // 虚线框：均匀断口绕圈缓走
                    fillDashes(w, h, v * 0.020f, v * 0.016f, flow, thick);
                    break;
                case 12:   // 四段断口：每边一段，四角空
                    fillFourGaps(w, h, 0.62f);
                    break;
                case 13:   // 刻度阵列：贴边短刻度，长短起伏
                    fillTicks(w, h, t);
                    break;
                case 14:   // 圆点绕圈：等大圆点绕边缓行
                    fill = true;
                    fillDots(w, h, (int) Math.max(18f, Math.min(72f, v / 9f)), v * 0.011f, 0f, flow);
                    break;
                case 15:   // 粒子点：大小交替的点阵
                    fill = true;
                    fillDots(w, h, (int) Math.max(24f, Math.min(96f, v / 7f)), v * 0.0075f, v * 0.0075f, flow * 0.6f);
                    break;
                case 16:   // 跑圈：一整条彩色光带贴着边绕圈跑
                    thick = Math.max(6f, v * 0.021f) * thickMul;
                    fillRibbon(w, h);
                    break;
                case 17:   // 跑马线：等距短色块整列绕边跑（Muviz Edge 那套）
                    drawMarquee(c, w, h, a, (mini ? Math.max(3.4f, v * 0.065f)
                            : Math.max(4f, v * 0.0115f)) * thickMul, 1f);
                    return;
                case 18:   // 律动：跑马线跟着音频能量跑
                    drawMarquee(c, w, h, a, (mini ? Math.max(3.4f, v * 0.065f)
                            : Math.max(4f, v * 0.0115f)) * (0.55f + 1.05f * pulse) * thickMul, pulse);
                    return;
                case 20:   // 波浪：单条正弦线贴边走
                    drawWaveStyle(c, w, h, a, 1, false);
                    return;
                case 21:   // 波浪·双：两条反相
                    drawWaveStyle(c, w, h, a, 2, false);
                    return;
                case 22:   // 波浪·上下：只在上下边起波
                    drawWaveStyle(c, w, h, a, 1, true);
                    return;
                default:
                    // 还没做的样式先退回柔焦，别画出空白屏
                    fill = false;
                    fillFourGaps(w, h, 1f);
                    break;
            }
            flushSegs(c, a, thick, !fill);
        }

        /** 画一整圈某一层光：四条边各铺一条渐变矩形，ADD 叠加 */
        private void bloom(Canvas c, int w, int h, float bw, float alpha, float whiteMix) {
            if (bw <= 0f || alpha <= 0f) return;
            p.setXfermode(add);
            p.setAlpha(255);
            // 上边：u 0.00 → 0.25，左起
            side(c, 0.00f, 0, 0, w, 0, 0, 0, w, bw, alpha, whiteMix);
            // 右边：u 0.25 → 0.50，上起
            side(c, 0.25f, 0, 0, 0, h, w - bw, 0, w, h, alpha, whiteMix);
            // 下边：u 0.50 → 0.75，右起
            side(c, 0.50f, w, 0, 0, 0, 0, h - bw, w, h, alpha, whiteMix);
            // 左边：u 0.75 → 1.00，下起
            side(c, 0.75f, 0, h, 0, 0, 0, 0, bw, h, alpha, whiteMix);
            p.setXfermode(null);
        }

        /**
         * 一条边的绘制：按边长采 SAMPLES 个颜色，一次 LinearGradient 铺满整段。
         *
         * @param u0    这条边起点在周长上的参数（0 / 0.25 / 0.5 / 0.75）
         * @param ax/ay 渐变起点，bx/by 渐变终点（决定颜色沿哪条方向插值）
         * @param rx1/ry1/rx2/ry2 要填的矩形
         */
        private void side(Canvas c, float u0, float ax, float ay, float bx, float by,
                          float rx1, float ry1, float rx2, float ry2,
                          float alpha, float whiteMix) {
            float step = 0.25f / (SAMPLES - 1);
            for (int k = 0; k < SAMPLES; k++) {
                float tt = (float) k / (SAMPLES - 1);
                buf[k] = sample(u0 + step * k, tt, alpha, whiteMix);
            }
            p.setShader(new LinearGradient(ax, ay, bx, by, buf, null, Shader.TileMode.CLAMP));
            c.drawRect(Math.min(rx1, rx2), Math.min(ry1, ry2),
                    Math.max(rx1, rx2), Math.max(ry1, ry2), p);
        }

        // ---------- 取色：7 种样式在这里分叉 ----------

        /**
         * 一个采样点的最终颜色（含 alpha）。
         *
         * @param u        周长参数（0..1，可能超出范围，内部环绕）
         * @param tt       边内进度（0..1），只有镜面样式会用到
         * @param whiteMix 掺白比例：越靠内的层越掺白，做出灯芯过曝的感觉
         */
        private int sample(float u, float tt, float alpha, float whiteMix) {
            int rgb;
            float aa;
            if (overrideColor != 0) {
                rgb = overrideColor & 0x00FFFFFF;
                aa = alpha;
            } else {
                float env = env(u, tt);
                aa = alpha * env * gain;
                rgb = color(u, tt) & 0x00FFFFFF;
            }
            if (aa < 0f) aa = 0f;
            if (aa > 1f) aa = 1f;
            if (whiteMix > 0f) rgb = blendRgb(rgb, 0x00FFFFFF, whiteMix);
            return ((int) (aa * 255f) << 24) | rgb;
        }

        /** 亮度包络：决定光带哪里亮哪里暗，这是每种样式最大的区别 */
        private float env(float u, float tt) {
            float p = u - (float) Math.floor(u);
            if (p < 0f) p += 1f;
            switch (style) {
                case 1: {           // 彗星 / 追逐：亮头 + 近段急降 + 远段淡长尾，一圈跑完再来
                    float d = p - flow;
                    if (d < 0f) d += 1f;
                    float hot = (float) Math.exp(-d * 22f);
                    float tail = (float) Math.exp(-d * 5.2f);
                    return 0.10f + 0.90f * (0.66f * hot + 0.34f * tail);
                }
                case 2: {           // 双追：两个头，相隔半圈
                    float d1 = p - flow;
                    if (d1 < 0f) d1 += 1f;
                    float d2 = p - flow - 0.5f;
                    if (d2 < 0f) d2 += 1f;
                    float e1 = (float) Math.exp(-d1 * 26f);
                    float e2 = (float) Math.exp(-d2 * 26f);
                    return 0.13f + 0.87f * Math.max(e1, e2);
                }
                case 3: {           // 镜面：边内坐标两端 0、中点 1，光点往复跑
                    float s = 1f - Math.abs(2f * tt - 1f);
                    float ph = flow * 2f;
                    if (ph > 1f) ph = 2f - ph;
                    float d = Math.abs(s - ph);
                    return 0.13f + 0.87f * (float) Math.exp(-d * 5.5f);
                }
                case 6: {           // 电子流：短光条阵列
                    float g = p * 6f - flow * 6f;
                    g = g - (float) Math.floor(g);
                    if (g < 0.13f) return 0.14f + 0.86f * (1f - g / 0.13f);
                    return 0.10f;
                }
                case 7:             // 柔焦：整圈匀开，不加任何亮区，就是一层雾光
                    return 1f;
                case 8:             // 流光：整圈缓慢呼吸，节奏比「呼吸」更慢
                    return 0.70f + 0.30f * (0.5f + 0.5f * (float) Math.sin(t * 3.1415927f));
                case 9: {           // 四角：离最近的角越远越暗，四角最亮
                    float d = Math.min(Math.min(Math.abs(p), Math.abs(p - 0.25f)),
                            Math.min(Math.abs(p - 0.5f), Math.min(Math.abs(p - 0.75f), Math.abs(p - 1f))));
                    return 0.20f + 0.80f * (float) Math.exp(-d * 7f);
                }
                case 10: {          // 上下：上下边亮、左右边暗，余弦过渡，配缓慢呼吸
                    float w = 0.5f + 0.5f * (float) Math.cos(4f * 3.1415927f * (p - 0.125f));
                    float br = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(t * 3.1415927f));
                    return (0.16f + 0.84f * w) * br;
                }
                case 5:             // 呼吸：整圈均匀，只靠整体明暗呼吸
                    return 1f;
                default: {          // 环流 / 彩虹：颜色绕圈，亮度上再叠一个移动亮区，
                    // 不然整圈亮度一样，看着像静止的渐变条，看不出「在跑」
                    float d = p - flow;
                    if (d < 0f) d += 1f;
                    if (d > 0.5f) d = 1f - d;
                    return 0.72f + 0.28f * (float) Math.exp(-(d * d) / 0.0145f);
                }
            }
        }

        /** 颜色（不带 alpha）：决定光带是什么色 */
        private int color(float u, float tt) {
            float p = u - (float) Math.floor(u);
            if (p < 0f) p += 1f;
            switch (style) {
                case 1: {           // 彗星头最亮，往白里偏（白芯由层参数再加）
                    return blendRgb(paletteAt(p + flow), 0x00FFFFFF, 0.16f);
                }
                case 2: {           // 双追：一头紫一头青，取配色首尾
                    float d1 = p - flow;
                    if (d1 < 0f) d1 += 1f;
                    float d2 = p - flow - 0.5f;
                    if (d2 < 0f) d2 += 1f;
                    return Math.exp(-d1 * 26f) >= Math.exp(-d2 * 26f)
                            ? palette[0] : palette[palette.length - 1];
                }
                case 3: {           // 镜面：颜色随边内位置缓变
                    return blendRgb(palette[0], palette[2], tt);
                }
                case 4: {           // 彩虹：整圈连续色相（一圈红橙黄绿青蓝紫）
                    return Color.HSVToColor(new float[]{p * 360f, 0.85f, 1f});   // 色相是 0~360 度
                }
                case 5: {           // 呼吸：单色，色相在首尾之间慢漂
                    float m = 0.5f + 0.5f * (float) Math.sin(t * 6.2831853f);
                    return blendRgb(palette[0], palette[palette.length - 1], m);
                }
                case 6: {           // 电子流：相邻光条交替取色
                    int i = ((int) (p * 6f)) & 1;
                    return i == 0 ? palette[0] : palette[2];
                }
                case 7:             // 柔焦：色相几乎不动，极慢漂移，像雾后透光
                    return paletteAt(p * 0.30f + flow * 0.10f);
                case 8:             // 流光：偏冷白的一条细线
                    return blendRgb(palette[1], 0x00FFFFFF, 0.32f);
                case 9:             // 四角：同色系里缓变
                    return paletteAt(p * 0.30f + 0.12f);
                case 10:            // 上下：首色到尾色横向过渡（蓝紫 → 青绿）
                    return blendRgb(palette[0], palette[2], p);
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
