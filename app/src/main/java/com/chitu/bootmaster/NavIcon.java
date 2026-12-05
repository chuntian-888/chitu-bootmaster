package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     ui Canvas 画的侧栏线性图标 MainActivity 侧栏 M01 无
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * 侧栏细线条图标（纯 Canvas 绘制，不依赖字体字形与图片资源）。
 * 统一 1x1 归一化坐标：以控件中心为原点，边长 = min(宽,高)。
 */
public class NavIcon extends View {

    public static final int LOGO = 0;   // 品牌：闪电
    public static final int DASH = 1;   // 总控台：四宫格
    public static final int POWER = 2;  // 开机启动项：电源
    public static final int GEAR = 3;   // 高级设置：齿轮
    public static final int LOG = 4;    // 运行日志：文本行
    public static final int INFO = 5;   // 关于 · 授权：信息
    public static final int CLEAN = 6;  // 内存清理：垃圾桶
    public static final int WAVE = 7;   // 律动条：一排高低柱

    private final int type;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color = 0xFF8E8E9C;

    // v1.9.245：onDraw 里每帧 new Path / RectF 的老写法改掉 —— 两个对象全类复用，
    // 画之前 reset()。侧栏图标重绘频率不高，但切页时六个图一起重绘，能省就省。
    private final Path tmpPath = new Path();
    private final RectF tmpRect = new RectF();

    public NavIcon(Context c, int type) {
        super(c);
        this.type = type;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    public void setIconColor(int c) {
        this.color = c;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        stroke.setColor(color);
        stroke.setStrokeWidth(s * 0.085f);
        fill.setColor(color);

        // 归一化辅助：把 -0.5..0.5 的坐标映射到控件里
        float u = s; // 一个单位长度

        switch (type) {
            case LOGO: {
                // v1.9.153：实心大闪电改成细线轮廓 —— 顶栏那颗实心三角太抢眼，线稿轻一些
                Path p = tmpPath;
                p.reset();
                p.moveTo(cx + 0.08f * u, cy - 0.46f * u);
                p.lineTo(cx - 0.27f * u, cy + 0.05f * u);
                p.lineTo(cx - 0.03f * u, cy + 0.05f * u);
                p.lineTo(cx - 0.08f * u, cy + 0.46f * u);
                p.lineTo(cx + 0.27f * u, cy - 0.05f * u);
                p.lineTo(cx + 0.03f * u, cy - 0.05f * u);
                p.close();
                stroke.setStrokeWidth(s * 0.14f);
                cv.drawPath(p, stroke);
                break;
            }
            case DASH: {
                float d = 0.30f * u;
                float r = 0.055f * u;
                float off = 0.20f * u;
                for (int i = 0; i < 4; i++) {
                    float x = (i % 2 == 0 ? -off : off);
                    float y = (i < 2 ? -off : off);
                    tmpRect.set(cx + x - d / 2, cy + y - d / 2, cx + x + d / 2, cy + y + d / 2);
                    cv.drawRoundRect(tmpRect, r, r, stroke);
                }
                break;
            }
            case POWER: {
                float r = 0.32f * u;
                tmpRect.set(cx - r, cy - r, cx + r, cy + r);
                cv.drawArc(tmpRect, 305f, 290f, false, stroke);
                cv.drawLine(cx, cy - 0.42f * u, cx, cy - 0.02f * u, stroke);
                break;
            }
            case GEAR: {
                cv.drawCircle(cx, cy, 0.30f * u, stroke);
                cv.drawCircle(cx, cy, 0.10f * u, stroke);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45);
                    float x1 = (float) (cx + Math.cos(a) * 0.31f * u);
                    float y1 = (float) (cy + Math.sin(a) * 0.31f * u);
                    float x2 = (float) (cx + Math.cos(a) * 0.42f * u);
                    float y2 = (float) (cy + Math.sin(a) * 0.42f * u);
                    cv.drawLine(x1, y1, x2, y2, stroke);
                }
                break;
            }
            case LOG: {
                float[] ys = {-0.20f, 0f, 0.20f};
                for (float yy : ys) {
                    cv.drawCircle(cx - 0.31f * u, cy + yy * u, 0.045f * u, fill);
                    cv.drawLine(cx - 0.16f * u, cy + yy * u, cx + 0.34f * u, cy + yy * u, stroke);
                }
                break;
            }
            case INFO: {
                cv.drawCircle(cx, cy, 0.36f * u, stroke);
                cv.drawCircle(cx, cy - 0.16f * u, 0.045f * u, fill);
                cv.drawLine(cx, cy - 0.03f * u, cx, cy + 0.20f * u, stroke);
                break;
            }
            case WAVE: {
                // v1.9.154：律动条 —— 五根高低柱，像频谱
                float[] hs = {-0.24f, 0.10f, -0.34f, 0.04f, -0.18f};
                for (int i = 0; i < hs.length; i++) {
                    float x = cx + (i - 2) * 0.165f * u;
                    cv.drawLine(x, cy + 0.30f * u, x, cy + hs[i] * u, stroke);
                }
                break;
            }
            case CLEAN:
            default: {
                // 垃圾桶：盖子 + 提手 + 桶身 + 两条竖纹
                cv.drawLine(cx - 0.30f * u, cy - 0.22f * u, cx + 0.30f * u, cy - 0.22f * u, stroke);
                cv.drawLine(cx - 0.10f * u, cy - 0.30f * u, cx + 0.10f * u, cy - 0.30f * u, stroke);
                Path body = tmpPath;
                body.reset();
                body.moveTo(cx - 0.23f * u, cy - 0.14f * u);
                body.lineTo(cx - 0.17f * u, cy + 0.34f * u);
                body.lineTo(cx + 0.17f * u, cy + 0.34f * u);
                body.lineTo(cx + 0.23f * u, cy - 0.14f * u);
                cv.drawPath(body, stroke);
                cv.drawLine(cx - 0.07f * u, cy - 0.02f * u, cx - 0.05f * u, cy + 0.22f * u, stroke);
                cv.drawLine(cx + 0.07f * u, cy - 0.02f * u, cx + 0.05f * u, cy + 0.22f * u, stroke);
                break;
            }
        }
    }
}
