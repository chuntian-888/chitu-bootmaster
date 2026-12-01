package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 统一套用系统自带字体，不再打包字体文件 App · MainActivity 各页 全部 View 树
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * v1.9.106：不再打包字体文件，直接用系统自带字体（Android 默认 sans-serif，
 * 车机上通常是思源黑体系）。这样 APK 少了 9.4 MB 的 assets，常驻内存里
 * 也少了一整段字体文件映射。
 *
 * 之前内置「等线」是为了避开系统默认的黑体观感，代价是 9.4 MB 包体 +
 * 9.8 MB 内存映射；用户明确要求改用系统字体后按此实现。
 */
public class Fonts {

    private static Typeface regular;
    private static Typeface bold;

    public static void init(Context ctx) {
        if (regular != null) return;
        try {
            // 系统自带字体：sans-serif 跟随系统语言落到 Noto/思源黑体
            regular = Typeface.SANS_SERIF;
        } catch (Throwable t) {
            regular = Typeface.DEFAULT;
        }
        try {
            bold = Typeface.create(regular, Typeface.BOLD);
        } catch (Throwable t) {
            bold = regular;
        }
        Logger.i("字体：使用系统自带字体（未内置字体文件）");
    }

    public static Typeface regular() {
        return regular == null ? Typeface.DEFAULT : regular;
    }

    public static Typeface bold() {
        return bold == null ? regular() : bold;
    }

    /** 递归套用字体，按钮、输入框、列表项统统覆盖 */
    public static void apply(View v) {
        if (v == null) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getTypeface() != null && t.getTypeface().isBold()) {
                t.setTypeface(bold());
            } else {
                t.setTypeface(regular());
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                apply(g.getChildAt(i));
            }
        }
    }
}
