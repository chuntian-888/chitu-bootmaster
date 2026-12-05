package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui UI 原子件：尺寸缩放 / 卡片 / 文字 / 按钮 / 渐变 全部界面 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 车机 UI 工具类（暗色 Fintech / Dashboard 风格，v1.9.8 重构）。
 * 布局按 1920x720 设计稿为基准（设计单位 = 像素），再按实际屏幕高度等比缩放。
 *
 * 设计语言：深灰黑底 + 紫/青渐层强调 + 大圆角卡片 + 细描边 + 柔和阴影。
 */
public class Ui {

    // ---------- 底色 ----------
    /** 页面底色：#0F0F13 */
    public static final int BG = 0xFF0F0F13;
    /** 侧栏 / 次级面板：#15151C */
    public static final int SIDE = 0xFF15151C;
    /** 卡片底：#1A1A22 */
    public static final int CARD = 0xFF1A1A22;
    /** 卡片内控件底：#232330 */
    public static final int CARD_2 = 0xFF232330;
    /** 悬停 / 选中底：#2A2A38 */
    public static final int CARD_HI = 0xFF2C2C3A;
    /** 弹窗底：#1E1E24 */
    public static final int DIALOG = 0xFF1E1E24;

    // ---------- 主色 ----------
    /** 主紫 #8B5CF6 */
    public static final int ACCENT = 0xFF8B5CF6;
    /** 渐层深紫 #6D28D9 */
    public static final int ACCENT_DARK = 0xFF6D28D9;
    /** 青色 #22D3EE */
    public static final int CYAN = 0xFF22D3EE;
    /** 粉紫 #EC4899 */
    public static final int PINK = 0xFFEC4899;

    // ---------- 文字 ----------
    public static final int TEXT = 0xFFFFFFFF;
    /** 说明文字 #8E8E9C */
    public static final int TEXT_SUB = 0xFF8E8E9C;
    /** 更弱一级 #5E5E6C */
    public static final int TEXT_DIM = 0xFF5E5E6C;

    /** 极细描边（半透明白） */
    public static final int LINE = 0x24FFFFFF;
    /** 紫色微光描边 */
    public static final int LINE_PURPLE = 0x558B5CF6;

    public static final int OK = 0xFF34D399;
    public static final int WARN = 0xFFFBBF24;
    public static final int BAD = 0xFFF87171;

    /** 主按钮渐变：紫 → 粉 */
    public static final int[] GRAD_PRIMARY = {0xFF7C3AED, 0xFFEC4899};
    /** 强调渐变：紫 → 青 */
    public static final int[] GRAD_COOL = {0xFF8B5CF6, 0xFF22D3EE};

    public static float scale = 1f;
    /** 当前是否竖屏（高度 > 宽度） */
    public static boolean portrait = false;
    public static int screenW = 1280;
    public static int screenH = 720;

    // 横屏设计稿 1920x720，竖屏设计稿 720x1280
    private static final float LAND_W = 1920f;
    private static final float LAND_H = 720f;
    private static final float PORT_W = 720f;
    private static final float PORT_H = 1280f;

    /**
     * 只做横屏车机（v1.9.243 起竖屏整块去掉）：按 1920x720 设计稿缩放到实际屏幕，
     * 取宽高都不超框的较小系数，12.3 寸 1920x720 / 1600x900 这类车机都不会溢出。
     */
    public static void init(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int w = dm.widthPixels;
        int h = dm.heightPixels;
        if (w <= 0) w = 1280;
        if (h <= 0) h = 720;
        screenW = w;
        screenH = h;
        portrait = false;
        float s = Math.min(h / LAND_H, w / LAND_W);
        if (s < 0.5f) s = 0.5f;
        if (s > 3f) s = 3f;
        scale = s;
    }

    public static int px(float design) {
        return Math.round(design * scale);
    }

    public static GradientDrawable bg(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(radius));
        return d;
    }

    public static GradientDrawable bgStroke(int color, float radius, int strokeColor, float strokeW) {
        GradientDrawable d = bg(color, radius);
        d.setStroke(Math.max(1, px(strokeW)), strokeColor);
        return d;
    }

    /** 纯色 + 描边 + 独立圆角半径（用于胶囊按钮，圆角通常给很大值） */
    public static GradientDrawable pill(int color, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(999));
        if (strokeColor != 0) d.setStroke(Math.max(1, px(1)), strokeColor);
        return d;
    }

    /** 线性渐变（左→右） */
    public static GradientDrawable grad(int c1, int c2, float radius) {
        return grad(new int[]{c1, c2}, radius);
    }

    /** 多色线性渐变（左→右） */
    public static GradientDrawable grad(int[] colors, float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        d.setCornerRadius(px(radius));
        return d;
    }

    /** 多色斜向渐变（左上→右下），用来做按钮和强调块 */
    public static GradientDrawable gradDiag(int[] colors, float radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(px(radius));
        return d;
    }

    /** 主按钮渐变胶囊 */
    public static GradientDrawable gradPill(int[] colors) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        d.setCornerRadius(px(999));
        return d;
    }

    /** 给 view 加柔和阴影（靠 elevation + 圆角 outline） */
    public static void shadow(View v, float designDp) {
        v.setElevation(px(designDp));
    }

    public static TextView text(Context c, CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(px(5), 1.0f);
        if (bold) t.setTypeface(Fonts.regular(), android.graphics.Typeface.BOLD);
        else t.setTypeface(Fonts.regular());
        return t;
    }

    /** 卡片容器：大圆角 + 1px 半透明描边 + 柔和阴影；玻璃态按材质规范取「卡片」档 */
    public static LinearLayout card(Context c, int orientation) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(orientation);
        android.graphics.drawable.Drawable glass = Skin.surface(Skin.KIND_CARD, 24, false);
        if (glass != null) {
            l.setBackground(glass);
            shadow(l, Skin.elevation(Skin.KIND_CARD));
        } else {
            l.setBackground(bgStroke(CARD, 24, LINE, 1));
            shadow(l, 6);
        }
        l.setPadding(px(28), px(22), px(28), px(22));
        return l;
    }

    /** 卡片外壳（带一层轻微紫色外描边，用于重点卡片） */
    public static LinearLayout cardAccent(Context c, int orientation) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(orientation);
        android.graphics.drawable.Drawable glass = Skin.surface(Skin.KIND_CARD_ACCENT, 24, true);
        if (glass != null) {
            l.setBackground(glass);
            shadow(l, Skin.elevation(Skin.KIND_CARD_ACCENT));
        } else {
            l.setBackground(bgStroke(CARD, 24, LINE_PURPLE, 1));
            shadow(l, 10);
        }
        l.setPadding(px(28), px(22), px(28), px(22));
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpw(float weight, int h) {
        return new LinearLayout.LayoutParams(0, h, weight);
    }

    public static LinearLayout.LayoutParams lpWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1)));
        p.topMargin = px(12);
        p.bottomMargin = px(12);
        v.setLayoutParams(p);
        return v;
    }

    /** 按下轻微缩一下、松手弹回：给所有能点的控件一点"手感"，不拦截点击事件 */
    public static void press(final View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().cancel();
                        view.animate().scaleX(0.96f).scaleY(0.96f)
                                .setDuration(90)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                                .start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(170)
                                .setInterpolator(new OvershootInterpolator(1.3f))
                                .start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    public static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(28));
        b.setTextColor(primary ? Color.WHITE : TEXT);
        b.setTypeface(Fonts.regular());
        if (primary && Skin.btnGlow) {
            // 主按钮柔光（v1.9.171）：外两圈紫粉光晕，中间还是原来的渐变
            b.setBackground(Skin.glowPill(GRAD_PRIMARY));
            b.setPadding(px(38), 0, px(38), 0);
        } else {
            b.setBackground(primary ? gradPill(GRAD_PRIMARY) : pill(CARD_2, LINE));
            b.setPadding(px(34), 0, px(34), 0);
        }
        b.setMinHeight(px(80));
        b.setMinWidth(px(140));
        b.setStateListAnimator(null);
        press(b);
        return b;
    }

    public static EditText edit(Context c, String value, int widthDp) {
        EditText e = new EditText(c);
        e.setText(value == null ? "" : value);
        e.setTextColor(TEXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(28));
        e.setTypeface(Fonts.regular());
        e.setGravity(Gravity.CENTER);
        e.setSingleLine(true);
        e.setBackground(bgStroke(CARD_2, 14, LINE, 1));
        e.setPadding(px(14), 0, px(14), 0);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(widthDp), px(68));
        e.setLayoutParams(p);
        return e;
    }

    public static void marginTop(View v, float dp) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).topMargin = px(dp);
            v.setLayoutParams(lp);
        }
    }
}

