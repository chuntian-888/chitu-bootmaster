package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.126 底部频谱柱：屏幕最下沿那一排细竖条
// │ 职责   播歌时随 16 段频谱高低起伏，暂停后落回一条几乎看不见的细线
// │ 上游   MusicWaveOverlay（app 一启动就挂上）
// │ 下游   AudioPulse.bands / level / musicPlaying
// └────────────────────────────────────────────────────────────
// 说明：跟在屏幕四边走的那圈氛围灯不是一回事。这排条是常驻的：只要本应用在跑就在那儿，
// 不占焦点、不挡点击（FLAG_NOT_TOUCHABLE），纯看。

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

public class MusicWave extends View {

    /** 每根柱的目标节距（px，按 12.3 寸 1920 宽调的：约 24px 一根）；宽度变了就按这个密度重排 */
    private static final float PITCH = 24f;
    /** 静音时留下的最小高度 */
    private static final float MIN_H = 2.5f;
    /** 30fps，车机 CPU 省一点 */
    private static final long FRAME_MS = 33;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int barCount = 78;
    private float barW = 3f;
    private float gap = 21f;
    private float phase = 0f;

    public MusicWave(Context c) {
        super(c);
        p.setColor(0xFFE9EDFA);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutBars(w);
    }

    /** v1.9.127：柱数跟宽度走 —— 长度调到 60% 也维持同样的疏密和粗细，不会挤成一团 */
    private void layoutBars(int w) {
        int n = Math.max(12, (int) Math.round(w / PITCH));
        float pitch = w / (float) n;
        barCount = n;
        barW = Math.max(2f, pitch * 0.125f);
        gap = pitch - barW;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = barCount;
        if (n <= 0) return;
        float w = getWidth(), h = getHeight();
        if (barW <= 0 || gap < 0) layoutBars((int) w);
        float total = n * barW + (n - 1) * gap;
        float left = (w - total) / 2f;
        phase = SystemClock.uptimeMillis() / 1000f;

        boolean playing = AudioPulse.musicPlaying;
        // 静音时整条只留一层很淡的痕，看起来就是「停了」
        int alpha = playing ? (int) (62 + 78 * Math.min(1f, AudioPulse.level * 2.4f)) : 14;
        if (alpha > 132) alpha = 132;
        p.setAlpha(alpha);

        float usable = (h - MIN_H - 6f) * 0.50f;
        for (int i = 0; i < n; i++) {
            int seg = (int) (i * (float) AudioPulse.BAND_COUNT / n);
            if (seg >= AudioPulse.BAND_COUNT) seg = AudioPulse.BAND_COUNT - 1;
            float e = playing ? AudioPulse.bands[seg] : 0f;
            // 相邻柱错半个相位，看上去才像"一排"而不是一整块
            float s1 = (float) Math.abs(Math.sin(phase * 1.7f + i * 1.9f));
            float s2 = 0.55f + 0.45f * (float) Math.sin(phase * 3.1f + i * 0.37f);
            float wob = 0.10f + 0.90f * s1 * s2;
            float hh = MIN_H + e * usable * wob;
            if (hh < MIN_H) hh = MIN_H;
            if (hh > h) hh = h;
            float x0 = left + i * (barW + gap);
            r.set(x0, h - hh, x0 + barW, h);
            canvas.drawRoundRect(r, barW / 2f, barW / 2f, p);
        }
        postInvalidateDelayed(FRAME_MS);
    }
}
