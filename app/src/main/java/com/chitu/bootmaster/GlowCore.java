package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core
// │ 职责   氛围灯计算层：JNI 桥 + 加载原生库 + JVM 兜底实现
// │ 上游   AmbientGlow.java
// │ 下游   libglowcore.so（加载失败自动回退本文件内的 JVM 实现）
// └──────────────────────────────────────────────────────────

/**
 * GlowCore —— 氛围灯的计算层（v1.9.115 由 GlowCore.kt 改写为 Java）。
 *
 * 分工：
 *  - 界面 / 生命周期 / 配置 / 配色锚点：Java（AmbientGlow 自己持有 THEMES）
 *  - 本文件：原生库加载、JNI 声明、三个对外静态方法、加载失败时的同款 JVM 实现
 *  - 最热的每帧计算：C++（glowcore.cpp，一次 JNI 算完整条边的色组）
 *
 * 为什么从 Kotlin 改回 Java：只为这一层引 Kotlin，会把整份 kotlin-stdlib
 * （约 2.0 MB dex、988 个类）打进包，包体从 0.44 MB 涨到 1.01 MB，
 * 而本文件实际只用掉其中二十来个类。改回 Java 后逻辑一字不差、JNI 出口不变，
 * 包体回到 0.45 MB 级，PSS 也回落 —— 收益远大于那点语法便利。
 *
 * 原生库加载失败时（裁剪版 ROM 缺符号等）自动回退到本文件内的纯 JVM 实现，
 * 上层完全无感。日志里 "计算层 glowcore 1.0 (x86, -Os)" 与 "计算层 jvm-fallback"
 * 能区分走了哪条路。
 */
public final class GlowCore {

    private static final String LIB = "glowcore";

    /** 原生库是否可用；加载失败为 false，全部走 JVM 实现 */
    private static volatile boolean nativeReady = false;

    static {
        try {
            System.loadLibrary(LIB);
            nativeReady = true;
        } catch (Throwable t) {
            Logger.w("原生库 lib" + LIB + ".so 加载失败，回退 JVM 实现：" + t);
            nativeReady = false;
        }
    }

    private GlowCore() {
    }

    // ---- 原生声明（与 glowcore.cpp 的三个导出函数一一对应）----
    private static native String nativeVersion();

    private static native int[] nativeColors(int[] palette, float u0, float step,
                                             float flow, int count, float alpha);

    private static native float nativeBreath(float t);

    public static boolean isNativeReady() {
        return nativeReady;
    }

    /** 库里报的版本串；日志里能看到就说明 C++ 那层真的进去了 */
    public static String version() {
        if (nativeReady) {
            try {
                String v = nativeVersion();
                if (v != null) return v;
            } catch (Throwable t) {
                // 落到兜底
            }
        }
        return "jvm-fallback";
    }

    /**
     * 取一组颜色：从 u0 起按 step 采 count 个，叠上 flow 相位与呼吸 alpha。
     * 原生可用走 C++，不可用走下面的纯 JVM 同款实现，结果一致。
     */
    public static int[] colors(int[] palette, float u0, float step,
                               float flow, int count, float alpha) {
        if (nativeReady) {
            try {
                int[] r = nativeColors(palette, u0, step, flow, count, alpha);
                if (r != null) return r;
            } catch (Throwable t) {
                Logger.w("原生取色失败，改用 JVM 实现：" + t);
            }
        }
        return jvmColors(palette, u0, step, flow, count, alpha);
    }

    /** 呼吸包络 [0,1] */
    public static float breath(float t) {
        if (nativeReady) {
            try {
                return nativeBreath(t);
            } catch (Throwable e) {
                // 落到兜底
            }
        }
        float v = 0.52f + 0.48f * (float) Math.sin(t * 6.2831853);
        return Math.max(0f, Math.min(1f, v));
    }

    private static int[] jvmColors(int[] palette, float u0, float step,
                                   float flow, int count, float alpha) {
        int[] out = new int[count];
        int a = (int) Math.max(0f, Math.min(255f, alpha * 255f));
        for (int k = 0; k < count; k++) {
            out[k] = blendAt(palette, u0 + step * k + flow, a);
        }
        return out;
    }

    private static int blendAt(int[] palette, float u, int alpha) {
        int n = palette.length;
        float p = u - (float) Math.floor(u);
        if (p < 0f) p += 1f;
        float x = p * n;
        int i = (int) Math.floor(x);
        float f = x - i;
        int c1 = palette[i % n];
        int c2 = palette[(i + 1) % n];
        int r = ((c1 >> 16 & 0xFF) + (int) (((c2 >> 16 & 0xFF) - (c1 >> 16 & 0xFF)) * f));
        int g = ((c1 >> 8 & 0xFF) + (int) (((c2 >> 8 & 0xFF) - (c1 >> 8 & 0xFF)) * f));
        int b = ((c1 & 0xFF) + (int) (((c2 & 0xFF) - (c1 & 0xFF)) * f));
        return (alpha << 24) | (r << 16) | (g << 8) | b;
    }
}
