package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 应用内提示气泡，替代系统 Toast 全部模块 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 应用内提示气泡：半圆胶囊（两端 180° 圆头）+ 紫粉渐变圆形图标 + 白色文字。
 * 替代系统灰色方块 Toast（Android 11 起 Toast 自定义布局会被系统忽略，所以这里自己叠在 Activity 上）。
 */
public class ToastChip {

    public static final int CHECK = 0;   // 对勾：成功、已开启
    public static final int PLUS = 1;    // 加号：已加入/已插入
    public static final int MOVE = 2;    // 双向箭头：换位、移动
    public static final int DEL = 3;     // 叉：删除、失败
    public static final int INFO = 4;    // 竖线点：提醒、说明

    private static View cur;

    private ToastChip() {
    }

    public static int kindOf(String s) {
        if (s == null) return INFO;
        if (s.contains("失败") || s.contains("没找到") || s.contains("没有") || s.contains("不能")
                || s.contains("先开启") || s.contains("先点") || s.contains("已经在")) return DEL;
        if (s.contains("删除")) return DEL;
        if (s.contains("移到") || s.contains("移到第")) return MOVE;
        if (s.contains("插入") || s.contains("加入")) return PLUS;
        if (s.contains("已导出") || s.contains("已恢复") || s.contains("已开启")
                || s.contains("已关闭") || s.contains("已开始") || s.contains("已")) return CHECK;
        return INFO;
    }

    public static void show(Activity act, String text) {
        if (act == null) return;
        show(act, text, kindOf(text), null);
    }

    public static void show(Activity act, String text, int kind) {
        show(act, text, kind, null);
    }

    /**
     * @param hostOverride 气泡挂哪一层：传 Dialog 的 decorView 才能在弹窗打开时压在它上面；
     *                     传 null 就挂在 Activity 内容层上。
     */
    public static void show(Activity act, String text, View hostOverride) {
        if (act == null) return;
        show(act, text, kindOf(text), hostOverride);
    }

    public static void show(final Activity act, String text, int kind, final View hostOverride) {
        if (act == null || act.isFinishing() || text == null || text.length() == 0) return;
        final FrameLayout host;
        try {
            if (hostOverride instanceof FrameLayout) {
                host = (FrameLayout) hostOverride;
            } else if (hostOverride != null) {
                View c = hostOverride.findViewById(android.R.id.content);
                host = (c instanceof FrameLayout) ? (FrameLayout) c : null;
            } else {
                host = (FrameLayout) act.findViewById(android.R.id.content);
            }
        } catch (Exception e) {
            return;
        }
        if (host == null) return;

        // 同时只留一个气泡
        if (cur != null && cur.getParent() instanceof ViewGroup) {
            try {
                ((ViewGroup) cur.getParent()).removeView(cur);
            } catch (Exception ignored) {
            }
        }

        final int h = Ui.px(64);
        LinearLayout chip = new LinearLayout(act);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.px(12), 0, Ui.px(26), 0);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2161620);
        bg.setCornerRadius(h / 2f);            // 半圆头
        bg.setStroke(Ui.px(1), 0x668B5CF6);
        chip.setBackground(bg);

        IconView icon = new IconView(act, kind);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(38), Ui.px(38));
        ilp.rightMargin = Ui.px(13);
        chip.addView(icon, ilp);

        TextView tx = Ui.text(act, text, 22, 0xFFF3F4F8, false);
        tx.setSingleLine(true);
        chip.addView(tx);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, h);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.px(104);
        host.addView(chip, lp);
        cur = chip;

        chip.setAlpha(0f);
        chip.setTranslationY(Ui.px(18));
        chip.setScaleX(0.92f);
        chip.setScaleY(0.92f);
        chip.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(210)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.1f))
                .start();

        chip.postDelayed(new Runnable() {
            @Override
            public void run() {
                chip.animate().alpha(0f).translationY(Ui.px(10)).setDuration(180)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (chip.getParent() instanceof ViewGroup) {
                                    try {
                                        ((ViewGroup) chip.getParent()).removeView(chip);
                                    } catch (Exception ignored) {
                                    }
                                }
                                if (cur == chip) cur = null;
                            }
                        }).start();
            }
        }, 1900);
    }

    /** 半圆图标里用 Canvas 画符号，避免等线字体缺字形变成豆腐块 */
    private static class IconView extends View {
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        IconView(Context c, int kind) {
            super(c);
            this.kind = kind;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f;
            p.setShader(new LinearGradient(0, 0, w, h, 0xFF7C3AED, 0xFFEC4899, Shader.TileMode.CLAMP));
            cv.drawCircle(w / 2f, h / 2f, r, p);
            p.setShader(null);

            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.26f);
            p.setStrokeCap(Paint.Cap.ROUND);
            float cx = w / 2f, cy = h / 2f, s = r * 0.46f;

            switch (kind) {
                case CHECK:
                    path.reset();
                    path.moveTo(cx - s * 0.95f, cy + s * 0.05f);
                    path.lineTo(cx - s * 0.2f, cy + s * 0.75f);
                    path.lineTo(cx + s * 0.95f, cy - s * 0.8f);
                    cv.drawPath(path, p);
                    break;
                case PLUS:
                    cv.drawLine(cx - s, cy, cx + s, cy, p);
                    cv.drawLine(cx, cy - s, cx, cy + s, p);
                    break;
                case MOVE:
                    cv.drawLine(cx - s, cy, cx + s, cy, p);
                    cv.drawLine(cx - s, cy, cx - s * 0.35f, cy - s * 0.55f, p);
                    cv.drawLine(cx - s, cy, cx - s * 0.35f, cy + s * 0.55f, p);
                    cv.drawLine(cx + s, cy, cx + s * 0.35f, cy - s * 0.55f, p);
                    cv.drawLine(cx + s, cy, cx + s * 0.35f, cy + s * 0.55f, p);
                    break;
                case DEL:
                    cv.drawLine(cx - s, cy - s, cx + s, cy + s, p);
                    cv.drawLine(cx - s, cy + s, cx + s, cy - s, p);
                    break;
                default:
                    p.setStrokeWidth(r * 0.11f);
                    cv.drawCircle(cx, cy - s * 0.45f, r * 0.055f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(r * 0.2f);
                    cv.drawLine(cx, cy - s * 0.1f, cx, cy + s * 0.8f, p);
                    break;
            }
            p.setStyle(Paint.Style.FILL);
        }
    }
}
