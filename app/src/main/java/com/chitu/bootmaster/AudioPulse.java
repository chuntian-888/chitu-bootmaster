package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.125 音频律动的采样器：有没有歌在放、能量多大、低频多重
// │ 职责   给氛围灯（AmbientGlow 的「律动」「律动波」两种样式）提供 0~1 的实时能量
// │ 上游   MainActivity 的「音乐律动」开关
// │ 下游   AudioManager（判断是否在播放）+ Visualizer（取波形 / 频谱）
// └────────────────────────────────────────────────────────────
// 说明：没有录音权限、或车机把音频走了独立功放、Visualizer 抛异常，都会自动退到
// 「只靠 isMusicActive 判断在不在放」，用合成包络假装律动 —— 暂停时照样会停。

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.Looper;

public final class AudioPulse {

    /** 平滑后的总能量 0~1 */
    public static volatile float level = 0f;
    /** 平滑后的低频能量 0~1（鼓点最明显） */
    public static volatile float bass = 0f;
    /** v1.9.141：判据来源，给设置页的「音频判据」自检用 */
    public static volatile String judgeSource = "未启动";
    /** v1.9.141：诊断用的数字，会话条数 / 播放配置条数 / STARTED 条数 / isMusicActive */
    public static volatile int diagSessions = 0;
    public static volatile int diagCfgs = 0;
    public static volatile int diagStarted = 0;
    public static volatile boolean diagMusicActive = false;
    /** 通知使用权是否已给（MediaSession 判据的前提） */
    public static volatile boolean diagSessionAllowed = false;

    private static Context appCtx = null;
    /** v1.9.142：媒体会话结果的缓存（200ms 问一次，Binder 调用别每帧都打） */
    private static Boolean sessCache = null;
    private static boolean sessValid = false;
    private static float sessT = 0f;
    /** v1.9.142：判据变化才写一条日志，方便真机上自查 */
    private static String lastSig = "";
    /** 当前是否有音乐在播放 */
    public static volatile boolean musicPlaying = false;
    /** 是否真的拿到了频谱（false 时走合成包络） */
    public static volatile boolean visualizerOk = false;

    /** v1.9.126：频谱柱要用的分段能量，0~1，低频在前 */
    public static final int BAND_COUNT = 16;
    public static volatile float[] bands = new float[BAND_COUNT];

    /** v1.9.180：鼓点脉冲 0~1 —— 低频突然抬起来时置 1，随后衰减，给律动条一个「这一下」 */
    public static volatile float beat = 0f;
    private static float bassPrev = 0f;

    /** v1.9.180：自适应增益 —— 整体一个参考峰值，限住上限但不抹平段间差别 */
    private static float globalPeak = 4f;
    private static float rmsRef = 0.05f;

    private static volatile boolean running = false;
    private static AudioManager am;

    /** v1.9.138：AudioPlaybackConfiguration.PLAYER_STATE_STARTED 的取值，反射取一次 */
    private static final int STATE_STARTED = resolveStartedState();

    private static int resolveStartedState() {
        try {
            return android.media.AudioPlaybackConfiguration.class
                    .getField("PLAYER_STATE_STARTED").getInt(null);
        } catch (Throwable t) {
            return 3;
        }
    }
    private static Visualizer vis;
    private static float targetL = 0f, targetB = 0f;
    private static float envL = 0f, envB = 0f;
    /** 每段的目标值与平滑值 */
    private static final float[] bandTarget = new float[BAND_COUNT];
    private static final float[] bandEnv = new float[BAND_COUNT];
    private static float synthPhase = 0f;
    /** 自检日志节流 */
    private static float logT = 0f;
    /** v1.9.137：isMusicActive 说有歌、但频谱连着 2.5s 一点能量都没有，用来改判「其实没放」 */
    private static float silentT = 0f;
    private static final Handler H = new Handler(Looper.getMainLooper());

    private static final Runnable LOOP = new Runnable() {
        @Override
        public void run() {
            tick();
            H.postDelayed(this, 40);
        }
    };

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED;
    }

    /** 幂等；没权限也能调，只是拿不到频谱、改走合成包络 */
    public static void start(Context c) {
        if (running) return;
        running = true;
        appCtx = c.getApplicationContext();
        try {
            am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        } catch (Throwable t) {
            am = null;
        }
        if (hasPermission(c)) tryVisualizer();
        H.postDelayed(LOOP, 60);
    }

    private static void tryVisualizer() {        try {
            releaseVis();
            vis = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = 1024;
            if (range != null && range.length >= 2) size = Math.max(range[0], Math.min(size, range[1]));
            vis.setCaptureSize(size);
            vis.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] wf, int rate) {
                    onWave(wf);
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
                    onFft(fft);
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, true);
            vis.setEnabled(true);
            visualizerOk = true;
            Logger.i("频谱采集已启用：size=" + size + " rate=" + (Visualizer.getMaxCaptureRate() / 2));
        } catch (Throwable t) {
            visualizerOk = false;
            releaseVis();
            Logger.e("频谱采集不可用，退到合成包络：" + t);
        }
    }

    public static void releaseVis() {
        if (vis != null) {
            try { vis.setEnabled(false); } catch (Throwable ignore) { }
            try { vis.release(); } catch (Throwable ignore) { }
            vis = null;
        }
        visualizerOk = false;
    }

    /** 用户刚授权录音后重试一次频谱 */
    public static void retryVisualizer(Context c) {
        if (!running) {
            start(c);
            return;
        }
        if (hasPermission(c) && !visualizerOk) tryVisualizer();
    }

    /** 8bit PCM，128 是中点 */
    private static void onWave(byte[] wf) {
        if (wf == null || wf.length == 0) return;
        float sum = 0f;
        for (int i = 0; i < wf.length; i++) {
            float v = (wf[i] - 128) / 128f;
            sum += v * v;
        }
        float rms = (float) Math.sqrt(sum / wf.length);
        // v1.9.180：不再乘固定 4.6（那样永远打满、看不出强弱）。
        // 用一个慢落的参考峰值做自适应，歌小声也能摆起来、大声也不顶死。
        if (rms > rmsRef) rmsRef += (rms - rmsRef) * 0.25f;
        else rmsRef *= 0.9992f;
        if (rmsRef < 0.02f) rmsRef = 0.02f;
        float e = rms / rmsRef;
        if (e > 1f) e = 1f;
        targetL = e;
    }

    /** Visualizer 的 FFT：byte 数组按 [实,虚] 交替，前几个 bin 是低频 */
    private static void onFft(byte[] fft) {
        if (fft == null || fft.length < 8) return;
        int bins = Math.min(10, fft.length / 2);   // 8000Hz / 1024 ≈ 7.8Hz 一格，前 10 格 ≈ 78Hz
        float e = 0f;
        for (int i = 1; i < bins; i++) {
            float re = fft[2 * i], im = fft[2 * i + 1];
            e += re * re + im * im;
        }
        float mag = (float) Math.sqrt(e / (float) (bins - 1));
        float b = mag / 96f;
        if (b > 1f) b = 1f;
        targetB = b;

        // v1.9.126：按指数分 16 段，给底部频谱柱用。高频补一点增益，免得右边永远贴地
        int total = fft.length / 2;
        if (total > 16) {
            float[] raw = new float[BAND_COUNT];
            float mx = 0f;
            for (int s = 0; s < BAND_COUNT; s++) {
                int from = (int) Math.floor(Math.pow(total, s / (double) BAND_COUNT));
                int to = (int) Math.ceil(Math.pow(total, (s + 1) / (double) BAND_COUNT));
                if (from < 1) from = 1;
                if (to <= from) to = from + 1;
                if (to > total) to = total;
                float e2 = 0f;
                int cnt = 0;
                for (int i = from; i < to; i++) {
                    float re = fft[2 * i], im = fft[2 * i + 1];
                    e2 += re * re + im * im;
                    cnt++;
                }
                float m = (float) Math.sqrt(e2 / Math.max(1, cnt));
                raw[s] = m;
                if (m > mx) mx = m;
            }
            // v1.9.180：整体一个参考峰值（不是每段各算一个）。
            // 每段各算会把这个段「自己的一点点声音」也放大成满格，
            // 结果十六段全差不多高，看着就是一排等长的短线，跟频谱没关系。
            if (mx > globalPeak) globalPeak += (mx - globalPeak) * 0.20f;
            else globalPeak *= 0.9992f;
            float ref = Math.max(4f, globalPeak * 1.55f);
            for (int s = 0; s < BAND_COUNT; s++) {
                float m = raw[s] * (1f + s * 0.035f);   // 高频稍微抬一点，右侧不至于全趴着
                float v = m / ref;
                v = (float) Math.pow(v, 0.72);
                if (raw[s] < 3f) v = 0f;               // 底噪不放大
                bandTarget[s] = v > 1f ? 1f : v;
            }
        }
    }

    private static void tick() {
        boolean playing = false;
        String src = "系统标记";
        diagCfgs = 0;
        diagStarted = 0;
        try {
            diagMusicActive = am != null && am.isMusicActive();
        } catch (Throwable ignore) { }

        // v1.9.141：第一优先 —— MediaSession 里播放器自己报的状态。
        // 汽水音乐这类播放器暂停时不释放 AudioTrack，播放配置照样报 started、isMusicActive 恒 true，
        // 只有它自己上报的 PlaybackState 会在按下暂停那一刻变成 PAUSED。
        if (appCtx != null) {
            sessT += 0.04f;
            if (!sessValid || sessT >= 0.20f) {
                sessT = 0f;
                sessCache = AudioWatchService.queryPlaying(appCtx);
                sessValid = true;
            }
        }
        Boolean bySession = sessCache;
        diagSessionAllowed = bySession != null;
        if (bySession != null) {
            playing = bySession.booleanValue();
            src = "播放器上报";
            diagSessions = 1;
        } else {
            boolean fromConfig = false;
            int total = 0, starts = 0;
            try {
                java.util.List<android.media.AudioPlaybackConfiguration> cfgs = am.getActivePlaybackConfigurations();
                if (cfgs != null && !cfgs.isEmpty()) {
                    boolean hasMedia = false, started = false;
                    for (android.media.AudioPlaybackConfiguration pc : cfgs) {
                        try {
                            android.media.AudioAttributes aa = pc.getAudioAttributes();
                            int usage = aa != null ? aa.getUsage() : -1;
                            if (usage == android.media.AudioAttributes.USAGE_MEDIA
                                    || usage == android.media.AudioAttributes.USAGE_UNKNOWN) {
                                hasMedia = true;
                                total++;
                                int ps = -1;
                                try {
                                    java.lang.reflect.Method m = pc.getClass().getMethod("getPlayerState");
                                    Object v = m.invoke(pc);
                                    if (v instanceof Integer) ps = (Integer) v;
                                } catch (Throwable ignore) { }
                                if (ps == STATE_STARTED) {
                                    started = true;
                                    starts++;
                                }
                            }
                        } catch (Throwable ignore) { }
                    }
                    diagCfgs = total;
                    diagStarted = starts;
                    if (hasMedia) {
                        playing = started;
                        fromConfig = true;
                        src = "播放器状态";
                    }
                }
            } catch (Throwable ignore) { }
            if (!fromConfig) {
                try {
                    playing = am != null && am.isMusicActive();
                } catch (Throwable ignore) { }
            }
        }
        judgeSource = src;

        // v1.9.137 兜底：有真频谱时，能量长期为 0 就按「没放」算
        if (playing && visualizerOk) {
            if (targetL > 0.004f || targetB > 0.004f) {
                silentT = 0f;
            } else {
                silentT += 0.04f;
                if (silentT > 2.5f) playing = false;
            }
        } else {
            silentT = 0f;
        }
        musicPlaying = playing;
        String sig = src + "/" + playing + "/" + diagCfgs + "/" + diagStarted + "/" + diagMusicActive;
        if (!sig.equals(lastSig)) {
            lastSig = sig;
            Logger.i("音频判据 " + src + " playing=" + playing + " 会话n=" + diagSessions
                    + " 配置n=" + diagCfgs + " started=" + diagStarted + " musicActive=" + diagMusicActive);
        }

        if (!playing) {
            // 暂停 / 没在放：能量在 6 帧（约 240ms）内落到底
            targetL = 0f;
            targetB = 0f;
            for (int s = 0; s < BAND_COUNT; s++) bandTarget[s] = 0f;
        } else if (!visualizerOk) {
            // 拿不到频谱：用两条正弦 + 一个衰减脉冲凑一个「像样」的律动
            synthPhase += 0.11f;
            if (synthPhase > 6.283f) synthPhase -= 6.283f;
            float s1 = 0.5f + 0.5f * (float) Math.sin(synthPhase);
            float s2 = 0.5f + 0.5f * (float) Math.sin(synthPhase * 2.3f + 1.1f);
            targetL = 0.30f + 0.42f * s1 * s2;
            targetB = 0.20f + 0.55f * s2;
            // 合成频谱：低频厚、高频薄，再加两层错相的正弦，看着像真的
            for (int s = 0; s < BAND_COUNT; s++) {
                float slope = 1f - 0.88f * s / (float) (BAND_COUNT - 1);
                float w1 = 0.5f + 0.5f * (float) Math.sin(synthPhase * 1.0f + s * 0.42f);
                float w2 = 0.5f + 0.5f * (float) Math.sin(synthPhase * 2.1f + s * 0.9f + 0.7f);
                float e = (0.16f + 0.40f * w1 * 0.7f + 0.22f * w2 * 0.5f) * slope;
                bandTarget[s] = e > 1f ? 1f : e;
            }
        }

        // 快升慢落，避免跟着每一帧抖
        float kL = targetL > envL ? 0.34f : 0.11f;
        float kB = targetB > envB ? 0.34f : 0.11f;
        envL += (targetL - envL) * kL;
        envB += (targetB - envB) * kB;
        if (!playing) {
            envL *= 0.86f;
            envB *= 0.86f;
        }
        if (envL < 0.002f) envL = 0f;
        if (envB < 0.002f) envB = 0f;
        level = envL;
        bass = envB;

        // v1.9.126：频谱柱的 16 段各自平滑，停播时一起落到底
        for (int s = 0; s < BAND_COUNT; s++) {
            float k = bandTarget[s] > bandEnv[s] ? 0.42f : 0.12f;
            bandEnv[s] += (bandTarget[s] - bandEnv[s]) * k;
            if (!playing) bandEnv[s] *= 0.90f;
            if (bandEnv[s] < 0.003f) bandEnv[s] = 0f;
            bands[s] = bandEnv[s];
        }

        // v1.9.180：鼓点 —— 低频（前 3 段）突然抬起来就记一次脉冲，随后 0.9^帧 衰减
        float lowNow = bandEnv[0] * 0.55f + bandEnv[1] * 0.30f + bandEnv[2] * 0.15f;
        if (playing && lowNow > bassPrev * 1.10f + 0.04f && lowNow > 0.28f) {
            beat = 1f;
        }
        bassPrev = bassPrev * 0.82f + lowNow * 0.18f;
        beat *= 0.88f;
        if (beat < 0.01f) beat = 0f;

        // 自检：每 2 秒留一条，真机上能看出「有没有拿到真频谱、能量是不是 0」
        logT += 0.04f;
        if (logT >= 2f) {
            logT = 0f;
            Logger.i("音频能量 L=" + String.format("%.2f", envL) + " B=" + String.format("%.2f", envB)
                    + " 段=" + String.format("%.2f/%.2f/%.2f/%.2f/%.2f/%.2f/%.2f/%.2f",
                    bands[0], bands[1], bands[2], bands[3], bands[4], bands[5], bands[6], bands[7])
                    + " 拍=" + String.format("%.2f", beat)
                    + " 频谱=" + (visualizerOk ? "真" : "合成"));
        }
    }

    /** 给绘制的能量：没开律动时给一个小的固定值，样式本身还能看出个静态样子 */
    public static float drawLevel(boolean pulseOn) {
        if (!pulseOn) return 0.30f;
        float e = level;
        if (e <= 0f) return 0f;
        return e > 1f ? 1f : e;
    }
}
