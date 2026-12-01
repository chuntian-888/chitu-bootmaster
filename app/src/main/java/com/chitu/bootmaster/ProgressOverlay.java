package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 启动进度悬浮窗（可拖动、记位置） BootService 系统悬浮窗
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 开机启动进度悬浮窗：深色胶囊卡 + 紫粉渐变圆形徽章 + 细进度条。
 * 上行「(3) 启动 浏览器 ……… 3/6」，中间一条渐变进度条，下行灰色小字说明当前动作。
 * 按住卡片可拖动，松手记住位置（下次开机还在原地）。
 */
public class ProgressOverlay {

    private static final String PREF = "chitu_overlay";
    private static final String K_X = "pos_x";
    private static final String K_Y = "pos_y";
    private static final String K_HAS = "has_pos";

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private LinearLayout root;
    private FrameLayout badge;
    private TextView badgeTx;
    private TextView titleTx;
    private TextView countTx;
    /** v1.9.107：右上角「停止」按钮，点一下就中止本轮启动流程 */
    private TextView stopBtn;
    private boolean stopping;
    private TextView subTx;
    /** 徽章字号（窄卡片时变得更小，和徽章直径一起缩） */
    private int badgeFont = 25;
    /** 自绘进度条：Canvas 画圆角轨道 + 渐变进度，带数值插值，避免权重跳变 */
    private BarView barView;
    private boolean added;
    private boolean dead;

    public ProgressOverlay(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    /** v1.9.58：字号也走设计基准（以前直接 setTextSize(sp)，车机 density 一大字就撑爆卡宽） */
    private void sizePx(TextView tv, float design) {
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(design));
    }

    private int dpi(float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public boolean canShow() {
        if (Build.VERSION.SDK_INT >= 23) {
            return Settings.canDrawOverlays(ctx);
        }
        return true;
    }

    public void show() {
        if (!canShow()) {
            Logger.w("没有悬浮窗权限，进度浮窗不显示（可在授权页开启）");
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    addView();
                } catch (Exception e) {
                    Logger.w("进度浮窗创建失败: " + e);
                }
            }
        });
    }

    private GradientDrawable cardBg(int color, int strokeColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(Ui.px(28));
        bg.setStroke(Math.max(1, Ui.px(1)), strokeColor);
        return bg;
    }

    private GradientDrawable roundGrad(int c1, int c2, float radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(Ui.px(radius));
        return g;
    }

    /** 把 BootService 传进来的「第 3/12 步 · 」前缀去掉，避免和右上角计数重复 */
    private static String cleanDetail(String d) {
        if (d == null) return "";
        return d.replaceAll("^第\\s*\\d+\\s*/\\s*\\d+\\s*步\\s*(·\\s*)?", "").trim();
    }

    private void addView() {
        if (added || dead) return;
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);

        // v1.9.59：按用户真机截图那种「横贯长条」做——整条横跨屏幕 65%，两行信息，
        // 底部一条细进度线，像播放器横幅那样一条条滑出来，而不是一块方卡。
        Ui.init(ctx);
        DisplayMetrics dm0 = ctx.getResources().getDisplayMetrics();
        boolean portrait = dm0.widthPixels < dm0.heightPixels;
        int cardW = portrait ? Ui.px(660) : Ui.px(1240);

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shell = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF16161F, 0xFF0B0B11});
        shell.setCornerRadius(Ui.px(24));
        shell.setStroke(Math.max(1, Ui.px(1)), 0x668B5CF6);
        root.setBackground(shell);
        root.setPadding(Ui.px(20), Ui.px(18), Ui.px(20), Ui.px(18));

        // 长条偏窄时（竖屏车机、分屏）自动缩徽章和字号
        boolean tight = cardW < Ui.px(900);
        int badgeD = tight ? 40 : 44;
        badgeFont = tight ? 20 : 22;

        // —— 第一行：停按钮（最左，主驾驶一侧）+ 徽章 + 动作说明 ——
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        // v1.9.120：整条卡靠驾驶位，按钮放最左，写全「停止」两个字（胶囊形，不是单个字）
        int stopD = tight ? 36 : 44;
        int stopW = tight ? 84 : 96;
        stopBtn = new TextView(ctx);
        stopBtn.setText("停止");
        sizePx(stopBtn, tight ? 17 : 19);
        stopBtn.setTextColor(0xFFFFE4E6);
        stopBtn.setIncludeFontPadding(false);
        stopBtn.setTypeface(Fonts.bold());
        stopBtn.setGravity(Gravity.CENTER);
        stopBtn.setSingleLine(true);
        stopBtn.setLetterSpacing(0.06f);
        GradientDrawable stopBg = new GradientDrawable();
        stopBg.setColor(0x99EF4444);
        stopBg.setCornerRadius(Ui.px(stopD / 2f));
        stopBg.setStroke(Math.max(1, Ui.px(1)), 0xCCEF4444);
        stopBtn.setBackground(stopBg);
        stopBtn.setPadding(Ui.px(6), 0, Ui.px(6), 0);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (stopping) return;
                stopping = true;
                v.setAlpha(0.45f);
                ((TextView) v).setText("…");
                if (titleTx != null) titleTx.setText("正在停止");
                if (subTx != null) subTx.setText("当前步骤结束后中止，不再执行后续步骤");
                BootService.requestStop();
                Logger.i("用户点了进度浮窗上的「停止」");
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.px(stopW), Ui.px(stopD));
        slp.rightMargin = Ui.px(14);
        head.addView(stopBtn, slp);

        badge = new FrameLayout(ctx);
        badge.setBackground(roundGrad(0xFF7C3AED, 0xFFEC4899, badgeD / 2f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.px(badgeD), Ui.px(badgeD));
        blp.rightMargin = Ui.px(tight ? 12 : 14);
        badge.setLayoutParams(blp);

        badgeTx = new TextView(ctx);
        badgeTx.setTextColor(0xFFFFFFFF);
        sizePx(badgeTx, badgeFont);
        badgeTx.setIncludeFontPadding(false);
        badgeTx.setTypeface(Fonts.bold());
        badgeTx.setGravity(Gravity.CENTER);
        badge.addView(badgeTx, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        head.addView(badge);

        titleTx = new TextView(ctx);
        titleTx.setTextColor(0xFFF5F6FA);
        sizePx(titleTx, tight ? 24 : 28);
        titleTx.setSingleLine(true);
        titleTx.setIncludeFontPadding(false);
        titleTx.setTypeface(Fonts.bold());
        titleTx.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(titleTx, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // v1.9.58：计数挪到标题行右端，说明行就能占满整条卡宽，不再被计数挤成「还剩 3…」
        countTx = new TextView(ctx);
        countTx.setTextColor(0xFF9E86E8);
        sizePx(countTx, tight ? 18 : 20);
        countTx.setSingleLine(true);
        countTx.setIncludeFontPadding(false);
        countTx.setTypeface(Fonts.bold());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.px(14);
        head.addView(countTx, clp);

        // v1.9.107：计数（停按钮已提到第一行最左，见上）

        root.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // —— 第二行：动作说明（占满整条宽，单行，太长才省略）——
        subTx = new TextView(ctx);
        subTx.setTextColor(0xFFA6A6B8);
        sizePx(subTx, tight ? 17 : 19);
        subTx.setSingleLine(true);
        subTx.setIncludeFontPadding(false);
        subTx.setTypeface(Fonts.regular());
        subTx.setEllipsize(android.text.TextUtils.TruncateAt.END);

        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.px(10);
        root.addView(subTx, flp);

        // —— 第三行：贴底的渐变细进度线（自绘，进度走 300ms 缓动）——
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(8));
        barLp.topMargin = Ui.px(12);
        barView = new BarView(ctx);
        root.addView(barView, barLp);

        lp = new WindowManager.LayoutParams(
                cardW,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;

        int sb = 0;
        try {
            int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) sb = ctx.getResources().getDimensionPixelSize(id);
        } catch (Exception ignored) {
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        // v1.9.119：默认贴屏幕左上角（驾驶位一侧），不再居中 —— 主驾一眼看到、伸手就能按到「停」
        int defX = Ui.px(24);
        int defY = sb + Ui.px(12);
        boolean keepPos = sp.getBoolean(K_HAS, false) && sp.getBoolean("pos_v7", false);
        if (keepPos) {
            lp.x = sp.getInt(K_X, defX);
            lp.y = sp.getInt(K_Y, defY);
        } else {
            // 让开状态栏，别压在时钟/信号图标上
            lp.x = defX;
            lp.y = defY;
            sp.edit().putBoolean(K_HAS, false).putBoolean("pos_v7", true).apply();
        }
        // 换分辨率 / 上次拖到屏幕外时夹回可见区
        lp.x = Math.max(Ui.px(10), Math.min(lp.x, dm0.widthPixels - cardW - Ui.px(10)));
        lp.y = Math.max(sb, Math.min(lp.y, dm0.heightPixels - Ui.px(140)));

        root.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        moved = false;
                        root.setAlpha(0.9f);
                        root.setScaleX(0.98f);
                        root.setScaleY(0.98f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) (e.getRawX() - downRawX);
                        int dy = (int) (e.getRawY() - downRawY);
                        if (Math.abs(dx) > 4 || Math.abs(dy) > 4) moved = true;
                        lp.x = startX + dx;
                        lp.y = startY + dy;
                        try {
                            wm.updateViewLayout(root, lp);
                        } catch (Exception ignored) {
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        root.setAlpha(1f);
                        root.setScaleX(1f);
                        root.setScaleY(1f);
                        if (moved) {
                            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                                    .putInt(K_X, lp.x)
                                    .putInt(K_Y, lp.y)
                                    .putBoolean(K_HAS, true)
                                    .apply();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        wm.addView(root, lp);
        added = true;
        Logger.i("进度浮窗已显示（可拖动）");

        // 入场：从上面轻轻落下来，顺带一点放大，别硬弹出
        root.setAlpha(0f);
        root.setTranslationY(-Ui.px(20));
        root.setScaleX(0.95f);
        root.setScaleY(0.95f);
        root.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f)
                .setDuration(260)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
                .start();
    }

    /** 进度条：Canvas 自绘，进度按 300ms 缓动推过去，完成态整条变青绿 */
    private class BarView extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float shown = 0f;
        private float target = 0f;
        private boolean done = false;
        private android.animation.ValueAnimator anim;

        BarView(Context c) {
            super(c);
        }

        void setFrac(final float f, boolean animate) {
            target = Math.max(0f, Math.min(1f, f));
            if (!animate) {
                shown = target;
                invalidate();
                return;
            }
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(shown, target);
            anim.setDuration(300);
            anim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    shown = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        void setDone(boolean d) {
            done = d;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            p.setShader(null);
            p.setColor(0x3AFFFFFF);
            c.drawRoundRect(0, 0, w, h, r, r, p);
            if (shown <= 0f) return;
            int[] cols = done ? new int[]{0xFF10B981, 0xFF22D3EE} : new int[]{0xFF7C3AED, 0xFFEC4899};
            float end = Math.max(h, w * shown);
            // 渐变按当前进度宽度重算：刚起步时也是一整条紫→粉，颜色够亮、不会发灰
            p.setShader(new android.graphics.LinearGradient(0, 0, end, 0, cols[0], cols[1],
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, end, h, r, r, p);
            p.setShader(null);
        }
    }

    private void setProgress(int cur, int total) {
        if (barView == null) return;
        int t = Math.max(1, total);
        int c = Math.max(0, Math.min(cur, t));
        barView.setFrac(c / (float) t, true);
    }

    /** 徽章数字跳动时的轻微脉冲，让「第几步」这件事看得见 */
    private void pulseBadge() {
        if (badge == null) return;
        badge.animate().cancel();
        badge.animate().scaleX(1.16f).scaleY(1.16f).setDuration(110)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        badge.animate().scaleX(1f).scaleY(1f).setDuration(190)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f))
                                .start();
                    }
                }).start();
    }

    /** 更新为"第 cur/total 步 · 动作" */
    public void setStep(final int cur, final int total, final String action, final String detail) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (dead) return;
                if (!added) {
                    try {
                        addView();
                    } catch (Exception e) {
                        return;
                    }
                }
                if (badgeTx != null) {
                    boolean dot = cur <= 0;
                    String txt = dot ? "▶" : String.valueOf(cur);
                    if (!txt.contentEquals(badgeTx.getText())) {
                        badgeTx.setText(txt);
                        sizePx(badgeTx, dot ? badgeFont - 6 : badgeFont);
                        pulseBadge();
                    }
                }
                if (titleTx != null) titleTx.setText(action == null ? "" : action);
                if (countTx != null) countTx.setText(cur + " / " + total);
                if (subTx != null) subTx.setText(cleanDetail(detail));
                setProgress(cur, total);
            }
        });
    }

    /** 结束状态：整张卡变成完成提示，1.6 秒后淡出移除 */
    public void finish(final String title, final String detail) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (dead) return;
                if (!added) {
                    try {
                        addView();
                    } catch (Exception e) {
                        return;
                    }
                }
                if (badge != null) {
                    badge.setBackground(roundGrad(0xFF10B981, 0xFF22D3EE, badgeFont * 0.9f));
                    pulseBadge();
                }
                if (badgeTx != null) {
                    badgeTx.setText("✓");
                    sizePx(badgeTx, badgeFont);
                }
                if (titleTx != null) titleTx.setText(title);
                if (countTx != null) countTx.setText("");
                if (subTx != null) subTx.setText(cleanDetail(detail));
                if (stopBtn != null) stopBtn.setVisibility(View.GONE);
                if (barView != null) {
                    barView.setDone(true);
                    barView.setFrac(1f, true);
                }
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        hide();
                    }
                }, 1600);
            }
        });
    }

    /** 手动停止：徽章变琥珀→红，停在当前进度，1.8 秒后收起 */
    public void stopped(final int cur, final int total) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (dead) return;
                if (!added) {
                    try {
                        addView();
                    } catch (Exception e) {
                        return;
                    }
                }
                if (badge != null) {
                    badge.setBackground(roundGrad(0xFFF59E0B, 0xFFEF4444, badgeFont * 0.9f));
                    pulseBadge();
                }
                if (badgeTx != null) {
                    badgeTx.setText("停");
                    sizePx(badgeTx, badgeFont - 2);
                }
                if (titleTx != null) titleTx.setText("已停止");
                if (countTx != null) countTx.setText(Math.max(1, cur) + " / " + total);
                if (subTx != null) subTx.setText("手动中止 · 后续步骤不再执行");
                if (stopBtn != null) stopBtn.setVisibility(View.GONE);
                if (barView != null) {
                    barView.setDone(false);
                    barView.setFrac(Math.max(0f, Math.min(1f, cur / (float) Math.max(1, total))), false);
                }
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        hide();
                    }
                }, 1800);
            }
        });
    }

    public void hide() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (dead) return;
                dead = true;
                if (added && root != null && wm != null) {
                    try {
                        final View r = root;
                        r.animate().alpha(0f).translationY(-Ui.px(14)).scaleX(0.97f).scaleY(0.97f)
                                .setDuration(180)
                                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                                .withEndAction(new Runnable() {
                                    @Override
                                    public void run() {
                                        try {
                                            wm.removeView(r);
                                        } catch (Exception ignored) {
                                        }
                                    }
                                }).start();
                    } catch (Exception ignored) {
                    }
                }
                added = false;
                root = null;
            }
        });
    }
}
