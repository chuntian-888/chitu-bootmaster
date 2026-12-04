/*
 * glowcore.cpp —— 赤兔自启的原生加速层（少量 C/C++ 的典型用法）
 *
 * 只承担一件事：氛围灯每帧要算几十个 ARGB 颜色（沿周长插色 + 注入呼吸 alpha），
 * 放到 Java 里就是每帧几十次 JNI 无关的循环；这里一次 JNI 调用算完整条边的色组，
 * 顺带把「呼吸波形」「环流相位推进」也放在原生侧（纯浮点，无系统调用）。
 *
 * 面向上层只有三个导出函数，全部列在 GlowCore.kt 的 external 声明里，一一对应。
 */

#include <jni.h>
#include <cmath>
#include <cstdint>
#include <dlfcn.h>
#include <malloc.h>

namespace {

/** 在调色板色环上取色：u 归一化到 [0,1)，环绕到 n 个锚点之间线性插值 */
inline int blendAt(const jint *pal, int n, float u, int alpha) {
    float p = u - std::floor(u);            // 归一到 [0,1)
    float x = p * static_cast<float>(n);
    int i = static_cast<int>(std::floor(x));
    float f = x - static_cast<float>(i);
    int ia = i % n;
    int ib = (ia + 1) % n;

    int c1 = pal[ia];
    int c2 = pal[ib];

    int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
    int r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;

    int r = static_cast<int>(r1 + (r2 - r1) * f);
    int g = static_cast<int>(g1 + (g2 - g1) * f);
    int b = static_cast<int>(b1 + (b2 - b1) * f);

    return (alpha << 24) | (r << 16) | (g << 8) | b;
}

}  // namespace

extern "C" {

/** 版本串，用来在日志里确认原生库真的加载了 */
JNIEXPORT jstring JNICALL
Java_com_chitu_bootmaster_GlowCore_nativeVersion(JNIEnv *env, jclass) {
    return env->NewStringUTF("glowcore 1.0 (x86, -Os)");
}

/**
 * 一次算出一组颜色：从 u0 开始，每 step 取一个，共 count 个。
 * 用于「一条边的起 / 中 / 末」三点取色，避免每帧在 Java 侧循环调用。
 */
JNIEXPORT jintArray JNICALL
Java_com_chitu_bootmaster_GlowCore_nativeColors(JNIEnv *env, jclass,
                                                jintArray palette,
                                                jfloat u0, jfloat step,
                                                jfloat flow, jint count,
                                                jfloat alpha) {
    if (palette == nullptr || count <= 0) return nullptr;

    jint *pal = env->GetIntArrayElements(palette, nullptr);
    int n = env->GetArrayLength(palette);
    if (pal == nullptr || n <= 0) {
        if (pal) env->ReleaseIntArrayElements(palette, pal, JNI_ABORT);
        return nullptr;
    }

    int a = static_cast<int>(alpha * 255.0f);
    if (a < 0) a = 0;
    if (a > 255) a = 255;

    jintArray out = env->NewIntArray(count);
    if (out == nullptr) {
        env->ReleaseIntArrayElements(palette, pal, JNI_ABORT);
        return nullptr;
    }

    jint *dst = env->GetIntArrayElements(out, nullptr);
    if (dst != nullptr) {
        for (int k = 0; k < count; ++k) {
            dst[k] = blendAt(pal, n, u0 + step * static_cast<float>(k) + flow, a);
        }
        env->ReleaseIntArrayElements(out, dst, 0);
    }

    env->ReleaseIntArrayElements(palette, pal, JNI_ABORT);
    return out;
}

/**
 * 呼吸包络：t ∈ [0,1) 走一圈正弦，返回 [0,1]。
 * 斜率用 faster 控制（放歌时呼吸更快，调用方自己累计 t，这里只做形状）。
 */
JNIEXPORT jfloat JNICALL
Java_com_chitu_bootmaster_GlowCore_nativeBreath(JNIEnv *, jclass, jfloat t) {
    float v = 0.52f + 0.48f * std::sin(t * 6.2831853f);
    if (v < 0.f) v = 0.f;
    if (v > 1.f) v = 1.f;
    return v;
}

}  // extern "C"
