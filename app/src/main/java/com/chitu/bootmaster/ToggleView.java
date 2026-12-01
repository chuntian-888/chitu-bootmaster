package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 自绘胶囊开关，替掉系统 Switch MainActivity 各设置项 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * 自绘的车机风格开关（胶囊 + 滑块），
 * 不用系统 Switch —— 车机主题下系统 Switch 会被裁成一个点，触控区域也太小。
 */
public class ToggleView extends View {

    public interface OnChecked {
        void onChecked(boolean checked);
    }

    private boolean checked;
    private float pos;
    /** 动画中滑块的横向拉伸量（0 正常，切换时中段最胖），让开关有"手感" */
    private float stretch;
    private OnChecked listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private ValueAnimator animator;

    public ToggleView(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
    }

    public void setChecked(boolean v) {
        checked = v;
        pos = v ? 1f : 0f;
        invalidate();
    }

    public boolean isChecked() {
        return checked;
    }

    public void setOnChecked(OnChecked l) {
        listener = l;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(Ui.px(96), Ui.px(52));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        rect.set(0, 0, w, h);

        int offColor = 0xFF39424F;
        int onColor = Ui.ACCENT;
        paint.setColor(blend(offColor, onColor, pos));
        canvas.drawRoundRect(rect, r, r, paint);

        paint.setColor(0xFFF2F5F9);
        float thumbR = r - Ui.px(5);
        float cx = r + (w - 2 * r) * pos;
        // 切换过程中滑块横向拉伸，跑到中间最宽，像 iOS / Material 的开关
        float rx = thumbR * (1f + stretch);
        rect.set(cx - rx, r - thumbR, cx + rx, r + thumbR);
        canvas.drawRoundRect(rect, thumbR, thumbR, paint);
    }

    private int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int rr = (int) (ar + (br - ar) * t);
        int rg = (int) (ag + (bg - ag) * t);
        int rb = (int) (ab + (bb - ab) * t);
        return 0xFF000000 | (rr << 16) | (rg << 8) | rb;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                setAlpha(0.75f);
                return true;
            case MotionEvent.ACTION_CANCEL:
                setAlpha(1f);
                return true;
            case MotionEvent.ACTION_UP:
                setAlpha(1f);
                if (e.getX() >= -Ui.px(10) && e.getX() <= getWidth() + Ui.px(10)) {
                    performClick();
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        checked = !checked;
        animateTo(checked ? 1f : 0f);
        if (listener != null) listener.onChecked(checked);
        return true;
    }

    private void animateTo(final float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(pos, target);
        animator.setDuration(220);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                pos = (Float) a.getAnimatedValue();
                float f = a.getAnimatedFraction();
                // 中段最胖：sin 曲线，0 → 0.3 → 0
                stretch = (float) Math.sin(Math.PI * Math.min(1f, f)) * 0.30f;
                if (f >= 1f) stretch = 0f;
                invalidate();
            }
        });
        animator.start();
    }
}
