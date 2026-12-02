package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 自绘暗色弹窗（深色渐变 + 大圆角 + 渐变主按钮） MainActivity 各弹窗入口 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * v1.9.74：自己的暗色弹窗，替掉系统 AlertDialog。
 *
 * 系统 AlertDialog 在车机上是灰白方框 + 系统正黑体，跟应用里的深灰紫卡片完全是两张皮。
 * 这里统一成：深色渐变卡底 + 28 大圆角 + 紫色细描边 + 等线字体 + 渐变胶囊主按钮，
 * 标题下压一行说明，内容区超高就自己滚，底下按钮固定不动。
 */
public class Dlg {

    public interface OnAct {
        void on();
    }

    public interface OnIndex {
        void on(int i);
    }

    public final Dialog dialog;
    private final Activity act;
    private final LinearLayout body;
    private final LinearLayout foot;
    private final ScrollView scroll;

    private Dlg(Activity a, String title, String sub) {
        act = a;
        dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF21212D, 0xFF15151B});
        bg.setCornerRadius(Ui.px(28));
        bg.setStroke(Math.max(1, Ui.px(1)), 0x668B5CF6);
        root.setBackground(bg);
        root.setPadding(Ui.px(32), Ui.px(28), Ui.px(32), Ui.px(24));

        // 标题上面一道短渐变条，暗示品牌色，别让整块死气沉沉
        View bar = new View(a);
        bar.setBackground(Ui.grad(new int[]{0xFF8B5CF6, 0xFFEC4899}, 999));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.px(52), Math.max(2, Ui.px(4)));
        blp.bottomMargin = Ui.px(16);
        root.addView(bar, blp);

        if (!TextUtils.isEmpty(title)) {
            root.addView(Ui.text(a, title, 32, Ui.TEXT, true));
        }
        if (!TextUtils.isEmpty(sub)) {
            TextView st = Ui.text(a, sub, 21, Ui.TEXT_SUB, false);
            st.setLineSpacing(Ui.px(6), 1f);
            Ui.marginTop(st, 10);
            root.addView(st);
        }

        scroll = new ScrollView(a);
        scroll.setFillViewport(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.px(18);
        root.addView(scroll, slp);

        foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = Ui.px(22);
        root.addView(foot, flp);

        dialog.setContentView(root);
    }

    public static Dlg make(Activity a, String title) {
        return make(a, title, null);
    }

    public static Dlg make(Activity a, String title, String sub) {
        return new Dlg(a, title, sub);
    }

    // ---------------- 内容 ----------------

    /** 输入框：深色圆角底，聚焦时描边转紫 */
    public EditText input(String hint, String init, final boolean pwd) {
        final EditText e = new EditText(act);
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_VERTICAL);
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.px(24));
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(0xFF7C7C8E);
        e.setTypeface(Fonts.regular());
        e.setBackground(Ui.bgStroke(Ui.CARD_2, 16, 0x22FFFFFF, 1));
        e.setPadding(Ui.px(22), 0, Ui.px(22), 0);
        if (pwd) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
        }
        if (init != null) {
            e.setText(init);
            e.setSelection(e.getText().length());
        }
        if (!TextUtils.isEmpty(hint)) e.setHint(hint);
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                int stroke = has ? Ui.ACCENT : 0x22FFFFFF;
                e.setBackground(Ui.bgStroke(Ui.CARD_2, 16, stroke, 1));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.px(86));
        lp.topMargin = Ui.px(12);
        body.addView(e, lp);
        return e;
    }

    /** 说明段落（弱色，可多行） */
    public Dlg note(String s) {
        TextView t = Ui.text(act, s, 21, 0xFFA5A5B4, false);
        t.setLineSpacing(Ui.px(7), 1f);
        Ui.marginTop(t, 12);
        body.addView(t);
        return this;
    }

    /**
     * v1.9.121：行首带一个自定义视图的列表行 —— 配色用渐变色块、样式用迷你预览，
     * 点之前就能看出这一项长什么样。
     */
    public Dlg item(final String s, final int idx, final View lead, final OnIndex cb) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.bgStroke(0xFF242432, 16, 0x1FFFFFFF, 1));
        row.setPadding(Ui.px(16), Ui.px(14), Ui.px(20), Ui.px(14));
        if (lead != null) {
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            llp.rightMargin = Ui.px(16);
            row.addView(lead, llp);
        }
        TextView t = Ui.text(act, s, 22, Ui.TEXT, false);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView go = Ui.text(act, "›", 26, 0xFF8E8E9C, false);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = Ui.px(12);
        row.addView(go, glp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on(idx);
            }
        });
        Ui.press(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(10);
        body.addView(row, lp);
        return this;
    }

    /** 点击型列表行：整行可点，右边一个 › */
    public Dlg item(final String s, final int idx, final OnIndex cb) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.bgStroke(0xFF242432, 16, 0x1FFFFFFF, 1));
        row.setPadding(Ui.px(22), Ui.px(18), Ui.px(20), Ui.px(18));
        TextView t = Ui.text(act, s, 22, Ui.TEXT, false);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView go = Ui.text(act, "›", 26, 0xFF8E8E9C, false);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = Ui.px(12);
        row.addView(go, glp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on(idx);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (cb != null) cb.on(idx);
                return true;
            }
        });
        Ui.press(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(10);
        body.addView(row, lp);
        return this;
    }

    /** v1.9.86：行尾带「✕」的一行——左边点开，右边直接删 */
    public Dlg itemDel(final String s, final int idx, final OnIndex open, final OnAct del) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.bgStroke(0xFF242432, 16, 0x1FFFFFFF, 1));
        row.setPadding(Ui.px(22), Ui.px(13), Ui.px(13), Ui.px(13));
        TextView t = Ui.text(act, s, 22, Ui.TEXT, false);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView go = Ui.text(act, "›", 26, 0xFF8E8E9C, false);
        go.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.px(40), -1);
        row.addView(go, glp);
        TextView x = Ui.text(act, "✕", 24, 0xFFFFC7D2, true);
        x.setGravity(Gravity.CENTER);
        x.setBackground(Ui.pill(0xFF3A2028, 0x66FF6B8A));
        Ui.press(x);
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(Ui.px(80), Ui.px(64));
        xlp.leftMargin = Ui.px(10);
        row.addView(x, xlp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (open != null) open.on(idx);
            }
        });
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (del != null) del.on();
            }
        });
        Ui.press(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(10);
        body.addView(row, lp);
        return this;
    }

    /** v1.9.78：两列胶囊按钮网格（照车机管家文件菜单那种排法） */
    public Dlg grid(String[] labels, final OnIndex cb) {
        LinearLayout row = null;
        int w = Math.min(Ui.screenW - Ui.px(200), Ui.px(620));
        int cell = (w - Ui.px(70)) / 2;
        for (int i = 0; i < labels.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = Ui.px(12);
                body.addView(row, rlp);
            }
            final int idx = i;
            TextView t = Ui.text(act, labels[i], 25, Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setBackground(Ui.pill(0xFF1B3A6B, 0x66FFFFFF));
            Ui.press(t);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cb != null) cb.on(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, Ui.px(84));
            lp.leftMargin = Ui.px(14);
            row.addView(t, lp);
        }
        return this;
    }

    /** 内容区里的小文字链（比如「清掉已存登录态」） */
    public Dlg link(String s, final OnAct cb) {        TextView t = Ui.text(act, s, 21, 0xFF9F8CFC, false);
        t.setPadding(0, Ui.px(14), 0, Ui.px(4));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on();
            }
        });
        Ui.press(t);
        body.addView(t);
        return this;
    }

    /** 自定义内容直接塞进滚动区 */
    public LinearLayout content() {
        return body;
    }

    // ---------------- 按钮 ----------------

    private TextView pill(String text, int textColor, boolean bold, GradientDrawable bg) {
        TextView t = Ui.text(act, text, 23, textColor, bold);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setBackground(bg);
        t.setMinWidth(Ui.px(160));
        t.setPadding(Ui.px(30), 0, Ui.px(30), 0);
        Ui.press(t);
        return t;
    }

    /** 主按钮：紫→粉渐变胶囊，整块填满也不突兀 */
    public TextView primary(String text, final OnAct cb) {
        TextView t = pill(text, Color.WHITE, true, Ui.gradPill(Ui.GRAD_PRIMARY));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(84));
        lp.leftMargin = Ui.px(12);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on();
            }
        });
        foot.addView(t, lp);
        return t;
    }

    /** 危险主按钮：红渐变，删除类操作专用 */
    public TextView primaryDanger(String text, final OnAct cb) {
        TextView t = pill(text, Color.WHITE, true, Ui.gradPill(new int[]{0xFFF43F5E, 0xFFB91C1C}));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(84));
        lp.leftMargin = Ui.px(12);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on();
            }
        });
        foot.addView(t, lp);
        return t;
    }

    /** 次按钮：只有描边的暗色胶囊 */
    public TextView secondary(String text, final OnAct cb) {
        TextView t = pill(text, 0xFFC9C9D6, false, Ui.pill(0xFF232330, 0x33FFFFFF));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.px(84));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cb != null) cb.on();
                else dismiss();
            }
        });
        foot.addView(t, lp);
        return t;
    }

    // ---------------- 显示 ----------------

    public void show() {
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = dialogWidth();
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.66f;
            lp.gravity = Gravity.CENTER;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        dialog.show();
        // 量一下内容，超过一屏就让它内部滚动，标题和按钮始终留在原地
        final int maxH = Math.max(Ui.px(220), Ui.screenH - Ui.px(330));
        // v1.9.143：原来用 scroll.post 量宽度，那时窗口还没 layout、宽度是 0，直接 return，
        // 「超过一屏就内部滚动」从来没生效过 —— 长列表（颜色专区）会顶到按钮上。
        // 改成延迟几帧再量：宽度还是 0 就再等一帧，最多 8 次；全程 try/catch，
        // 绝不能在测量里把主线程崩掉（ViewTreeObserver 在 Dialog 未 attach 时会失效）。
        final int[] tries = new int[]{0};
        final Runnable[] fit = new Runnable[1];
        fit[0] = new Runnable() {
            @Override
            public void run() {
                try {
                    int inner = scroll.getWidth() - scroll.getPaddingLeft() - scroll.getPaddingRight();
                    if (inner <= 0) {
                        if (tries[0]++ < 8) scroll.postDelayed(fit[0], 50);
                        return;
                    }
                    body.measure(View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.AT_MOST),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    int bh = body.getMeasuredHeight();
                    if (bh > maxH) {
                        ViewGroup.LayoutParams p = scroll.getLayoutParams();
                        p.height = maxH;
                        scroll.setLayoutParams(p);
                    }
                } catch (Throwable ignore) {
                }
            }
        };
        scroll.postDelayed(fit[0], 50);
    }

    public void dismiss() {
        try {
            dialog.dismiss();
        } catch (Throwable ignore) {
        }
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    private int dialogWidth() {
        int hardMax = Math.max(Ui.px(380), Ui.screenW - Ui.px(72));
        return Math.min(hardMax, Ui.px(780));
    }

    // ---------------- 常用三种 ----------------

    /** 只说一句，一个「知道了」 */
    public static void info(Activity a, String title, String msg, String okText) {
        final Dlg d = make(a, title);
        if (!TextUtils.isEmpty(msg)) d.note(msg);
        d.primary(TextUtils.isEmpty(okText) ? "知道了" : okText, new OnAct() {
            @Override
            public void on() {
                d.dismiss();
            }
        });
        d.show();
    }

    /** 两选一：主按钮执行动作，次按钮关掉 */
    public static void confirm(Activity a, String title, String msg, String okText, String cancelText, final OnAct ok) {
        final Dlg d = make(a, title);
        if (!TextUtils.isEmpty(msg)) d.note(msg);
        d.secondary(TextUtils.isEmpty(cancelText) ? "取消" : cancelText, null);
        d.primary(TextUtils.isEmpty(okText) ? "确定" : okText, new OnAct() {
            @Override
            public void on() {
                d.dismiss();
                if (ok != null) ok.on();
            }
        });
        d.show();
    }

    /** 危险确认：红按钮，删东西之前用 */
    public static void danger(Activity a, String title, String msg, String okText, final OnAct ok) {
        final Dlg d = make(a, title);
        if (!TextUtils.isEmpty(msg)) d.note(msg);
        d.secondary("取消", null);
        d.primaryDanger(TextUtils.isEmpty(okText) ? "确定删除" : okText, new OnAct() {
            @Override
            public void on() {
                d.dismiss();
                if (ok != null) ok.on();
            }
        });
        d.show();
    }
}
