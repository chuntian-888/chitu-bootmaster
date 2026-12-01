package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui 胶囊滑块（150ms 防误触，纵向滑动交还列表） MainActivity 设置页 M11 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * 可拖拽的胶囊滑块：紫色→粉色渐变进度 + 白色圆形滑块。
 * 防误触：按下不立刻改值，只有「按住 150ms」或「水平方向明显拖动」才接管触摸，
 * 手指竖直划过时把事件交还给外层列表滚动，不会手滑改掉等待秒数。
 */
public class SliderBar extends View {

    public interface OnChange {
        void onChange(int value);
    }

    /** 拖完（手指抬起）才回调，用于存盘，避免拖动过程频繁写文件 */
    public interface OnFinish {
        void onFinish(int value);
    }

    private int min = 0;
    private int max = 60;
    private int value = 0;
    private int step = 1;
    private OnChange cb;
    private OnFinish finCb;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float trackH = Ui.px(8);
    private float thumbR = Ui.px(15);

    private float downX, downY;
    private boolean active;
    private boolean giveUp;
    private Runnable holdRun;

    public SliderBar(Context c) {
        super(c);
        setFocusable(true);
        setClickable(true);
    }

    public void setRange(int min, int max) {
        this.min = Math.min(min, max);
        this.max = Math.max(min, max);
        invalidate();
    }

    public void setStep(int s) {
        step = Math.max(1, s);
        invalidate();
    }

    public void setValue(int v) {
        value = Math.max(min, Math.min(max, v));
        invalidate();
    }

    public int getValue() {
        return value;
    }

    public void setOnChange(OnChange c) {
        cb = c;
    }

    public void setOnFinish(OnFinish f) {
        finCb = f;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Math.max(Ui.px(40), getSuggestedMinimumHeight());
        setMeasuredDimension(w, h);
        trackH = Ui.px(8);
        thumbR = Math.min(Ui.px(15), h / 2f - Ui.px(2));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cy = getHeight() / 2f;
        float x0 = thumbR + Ui.px(2);
        float x1 = getWidth() - thumbR - Ui.px(2);
        if (x1 <= x0) return;

        // 底轨
        paint.setShader(null);
        paint.setColor(0x2EFFFFFF);
        rect.set(x0, cy - trackH / 2f, x1, cy + trackH / 2f);
        cv.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);

        // 已选进度：紫→粉渐变
        float ratio = max > min ? (value - min) / (float) (max - min) : 0f;
        float tx = x0 + (x1 - x0) * ratio;
        float right = Math.max(x0 + trackH, tx);
        paint.setShader(new LinearGradient(x0, 0, x1, 0, 0xFF7C3AED, 0xFFEC4899, Shader.TileMode.CLAMP));
        rect.set(x0, cy - trackH / 2f, right, cy + trackH / 2f);
        cv.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);
        paint.setShader(null);

        // 滑块：柔和外晕 + 白圆 + 紫芯
        paint.setColor(0x558B5CF6);
        cv.drawCircle(tx, cy, thumbR + Ui.px(3), paint);
        paint.setColor(0xFFFFFFFF);
        cv.drawCircle(tx, cy, thumbR, paint);
        paint.setColor(0xFF7C3AED);
        cv.drawCircle(tx, cy, Ui.px(3.5f), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = e.getX();
                downY = e.getY();
                active = false;
                giveUp = false;
                // 按住不动 150ms 才认定「我要调值」，竖直划过时不跟列表抢
                holdRun = new Runnable() {
                    @Override
                    public void run() {
                        if (!giveUp && !active) {
                            activate(downX);
                        }
                    }
                };
                postDelayed(holdRun, 150);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float dx = Math.abs(e.getX() - downX);
                float dy = Math.abs(e.getY() - downY);
                if (!active && !giveUp) {
                    if (dy > dx && dy > Ui.px(6)) {
                        // 明显在上下划 → 让列表滚
                        giveUp = true;
                        cancelHold();
                    } else if (dx > Ui.px(10) && dx > dy) {
                        activate(e.getX());
                    }
                }
                if (active) touchTo(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP: {
                cancelHold();
                if (giveUp) {
                    giveUp = false;
                    return true;
                }
                // 没等到长按就松手 → 当成轻点定位
                touchTo(e.getX());
                release();
                if (finCb != null) finCb.onFinish(value);
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                cancelHold();
                if (active) release();
                active = false;
                giveUp = false;
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    private void cancelHold() {
        if (holdRun != null) {
            removeCallbacks(holdRun);
            holdRun = null;
        }
    }

    private void activate(float x) {
        cancelHold();
        active = true;
        ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(true);
        touchTo(x);
    }

    private void release() {
        active = false;
        ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(false);
    }

    private void touchTo(float x) {
        float x0 = thumbR + Ui.px(2);
        float x1 = getWidth() - thumbR - Ui.px(2);
        if (x1 <= x0) return;
        float ratio = Math.max(0f, Math.min(1f, (x - x0) / (x1 - x0)));
        int raw = min + Math.round(ratio * (max - min));
        int v = min + Math.round((raw - min) / (float) step) * step;
        v = Math.max(min, Math.min(max, v));
        if (v != value) {
            value = v;
            invalidate();
            if (cb != null) cb.onChange(v);
        } else {
            invalidate();
        }
    }
}
