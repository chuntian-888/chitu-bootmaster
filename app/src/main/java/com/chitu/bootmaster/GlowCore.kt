package com.chitu.bootmaster

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core
// │ 职责   氛围灯计算层：色组预设 / JNI 桥 / JVM 兜底实现
// │ 上游   AmbientGlow.java
// │ 下游   libglowcore.so（加载失败自动回退本文件内的 JVM 实现）
// └──────────────────────────────────────────────────────────

/**
 * GlowCore —— 氛围灯的计算层（Kotlin）。
 *
 * 分工是这套混合架构的样板：
 *  - UI / 生命周期 / 配置读写：Java（MainActivity、BootService、AmbientGlow 等，老代码不动）
 *  - 纯计算 + 预设数据 + 原生桥：Kotlin（本文件）
 *  - 最热的每帧计算：C++（glowcore.cpp，一次 JNI 调用算完整条边的色组）
 *
 * 原生库加载失败时（例如某些裁剪版 ROM 缺 libc++ 支持）自动回退到 Kotlin 内的纯 JVM 实现，
 * 上层完全无感 —— 这也是混合架构该有的兜底。
 */
object GlowCore {

    /** 三套配色的锚点（ARGB），顺序即环流顺序 */
    val THEMES: Array<IntArray> = arrayOf(
        intArrayOf(0xFF7C3AED.toInt(), 0xFF3B82F6.toInt(), 0xFF22D3EE.toInt(), 0xFFEC4899.toInt()), // 极光
        intArrayOf(0xFF22D3EE.toInt(), 0xFF3B82F6.toInt(), 0xFF8B5CF6.toInt(), 0xFF06B6D4.toInt()), // 霓虹
        intArrayOf(0xFF8B5CF6.toInt(), 0xFFA855F7.toInt(), 0xFF7C3AED.toInt(), 0xFF8B5CF6.toInt()), // 单色紫
    )

    val THEME_NAMES: Array<String> = arrayOf("极光", "霓虹", "单色紫")

    /** 原生库是否可用（加载失败自动 false） */
    @Volatile
    var nativeReady: Boolean = false
        private set

    private const val LIB = "glowcore"

    init {
        nativeReady = try {
            System.loadLibrary(LIB)
            true
        } catch (t: Throwable) {
            Logger.w("原生库 lib$LIB.so 加载失败，回退 Kotlin 实现：$t")
            false
        }
    }

    // ---- 原生声明（与 glowcore.cpp 的三个导出函数一一对应）----
    @JvmStatic external fun nativeVersion(): String
    @JvmStatic external fun nativeColors(palette: IntArray, u0: Float, step: Float, flow: Float, count: Int, alpha: Float): IntArray
    @JvmStatic external fun nativeBreath(t: Float): Float

    /** 库里报的版本串，日志里能看到就说明 C++ 那层真的进去了 */
    @JvmStatic
    fun version(): String = if (nativeReady) {
        try {
            nativeVersion()
        } catch (t: Throwable) {
            "jvm-fallback"
        }
    } else {
        "jvm-fallback"
    }

    /**
     * 取一组颜色：从 u0 起按 step 采 count 个，叠上 flow 相位与呼吸 alpha。
     * 原生可用走 C++，不可用走下面的纯 JVM 同款实现，结果一致。
     */
    @JvmStatic
    fun colors(palette: IntArray, u0: Float, step: Float, flow: Float, count: Int, alpha: Float): IntArray {
        if (nativeReady) {
            try {
                nativeColors(palette, u0, step, flow, count, alpha)?.let { return it }
            } catch (t: Throwable) {
                Logger.w("原生取色失败，改用 JVM 实现：$t")
            }
        }
        return jvmColors(palette, u0, step, flow, count, alpha)
    }

    /** 呼吸包络 [0,1] */
    @JvmStatic
    fun breath(t: Float): Float {
        if (nativeReady) {
            try {
                return nativeBreath(t)
            } catch (t: Throwable) {
                // 落到下面
            }
        }
        val v = 0.52f + 0.48f * Math.sin(t.toDouble() * 6.2831853).toFloat()
        return v.coerceIn(0f, 1f)
    }

    private fun jvmColors(palette: IntArray, u0: Float, step: Float, flow: Float, count: Int, alpha: Float): IntArray {
        val out = IntArray(count)
        val a = (alpha * 255f).coerceIn(0f, 255f).toInt()
        for (k in 0 until count) {
            out[k] = blendAt(palette, u0 + step * k + flow, a)
        }
        return out
    }

    private fun blendAt(palette: IntArray, u: Float, alpha: Int): Int {
        val n = palette.size
        var p = u - Math.floor(u.toDouble()).toFloat()
        if (p < 0f) p += 1f
        val x = p * n
        val i = Math.floor(x.toDouble()).toInt()
        val f = x - i
        val c1 = palette[i % n]
        val c2 = palette[(i + 1) % n]
        val r = ((c1 shr 16 and 0xFF) + ((c2 shr 16 and 0xFF) - (c1 shr 16 and 0xFF)) * f).toInt()
        val g = ((c1 shr 8 and 0xFF) + ((c2 shr 8 and 0xFF) - (c1 shr 8 and 0xFF)) * f).toInt()
        val b = ((c1 and 0xFF) + ((c2 and 0xFF) - (c1 and 0xFF)) * f).toInt()
        return (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }
}
