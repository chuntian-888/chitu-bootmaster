package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.148 跟着歌换色：切歌就重读封面，不让用户再手动点「取色」
// │ 职责   每 1.5s 问一次当前曲目，歌名/歌手一变就在后台取三色，套给「我的配色」，
// │        并当场推到桌面那盏氛围灯和底部律动条
// │ 上游   App.onCreate（进程起来就常驻）；MainActivity 开关「跟随当前歌曲」
// │ 下游   MediaSession（读 metadata）· PaletteStudio.fromAlbum（取色）
// │        AmbientGlow.applyCustomPalette / MusicWaveOverlay.refreshPalette
// └────────────────────────────────────────────────────────────
// 和 v1.9.146 那个「点一次取一次」的区别：那条路是用户按按钮，取完就完；
// 这里是把取色挂在曲目变化上，汽水音乐自己把封面换成下一首的图，我们跟着换灯色。
// 只在「我的配色」已经存在时才动配置 —— 用户从没挑过配色，不该替他决定颜色。

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

public final class CoverFollower {

    private static final String TAG = "ChituCover";
    /** 轮询间隔：1.5s 够快，又不至于一直打 Binder */
    private static final long INTERVAL_MS = 1500L;
    /** 切歌后等一拍再取色：播放器常常先报歌名、后补封面 */
    private static final long SETTLE_MS = 600L;

    private static final Handler H = new Handler(Looper.getMainLooper());

    private static Context app = null;
    private static boolean running = false;
    /** 开关的缓存：别每 1.5s 读一次 SharedPreferences */
    private static volatile boolean enabled = false;
    /** 正在后台取色，避免叠着起线程 */
    private static volatile boolean busy = false;
    /** 上一次看到的曲目标识 */
    private static String lastKey = "";

    private static final Runnable LOOP = new Runnable() {
        @Override
        public void run() {
            tick();
            H.postDelayed(this, INTERVAL_MS);
        }
    };

    private CoverFollower() {
    }

    /** 进程起来就常驻；幂等 */
    public static void start(Context c) {
        if (c == null) return;
        app = c.getApplicationContext();
        refresh();
        if (running) return;
        running = true;
        H.postDelayed(LOOP, INTERVAL_MS);
    }

    /** 开关 / 配色变化后调用：重新读一次配置，并把当前这首当作新的起点 */
    public static void refresh() {
        Context c = app;
        if (c == null) return;
        try {
            Config cfg = Config.load(c);
            enabled = cfg.followCover;
        } catch (Throwable t) {
            enabled = false;
        }
        lastKey = "";
    }

    /** 手动「从当前歌曲取一次」也走这条：取完顺带把 lastKey 对齐，避免马上又触发一遍 */
    static void markHandled(Context c) {
        lastKey = currentKey(c);
    }

    /** 立刻取一次并套用（开关刚打开、或用户点了「就用这一套」时用）；done 回主线程 */
    public static void pullNow(final Context c, final Runnable done) {
        if (c == null) return;
        final Context ctx = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int[] cs = PaletteStudio.fromAlbum(ctx);
                H.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cs != null) apply(ctx, cs);
                        markHandled(ctx);
                        if (done != null) done.run();
                    }
                });
            }
        }, "chitu-cover-once").start();
    }

    private static void tick() {
        Context c = app;
        if (c == null || !enabled || busy) return;
        // v1.9.169：不再要求「我的配色」已经存在 —— 开关开着就该自己取一套，
        // 否则用户刚从没配过色的状态打开，永远等不到颜色（旧版在这里直接 return，
        // 看上去就是「开着跟歌换色但律动条一动不动」）
        final String key = currentKey(c);
        if (key == null || key.isEmpty() || key.equals(lastKey)) return;
        lastKey = key;
        final Context ctx = c;
        H.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!enabled || !key.equals(currentKey(ctx))) return;
                grab(ctx, key);
            }
        }, SETTLE_MS);
    }

    private static void grab(final Context c, final String key) {
        busy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int[] cs = PaletteStudio.fromAlbum(c);
                H.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (enabled && key.equals(lastKey)) apply(c, cs);
                    }
                });
            }
        }, "chitu-cover").start();
    }

    /** 把取到的三色写进配置并当场换色（不重启、不重建浮窗） */
    private static void apply(Context c, int[] cs) {
        if (cs == null || cs.length < 3) return;
        try {
            String hex = PaletteStudio.toHex(cs);
            Config cfg = Config.load(c);
            // v1.9.169：色值一样但内存里还没有配色时也要套一遍，否则条子拿不到色
            if (hex.equals(cfg.glowCustom) && AmbientGlow.customPalette != null) return;
            cfg.glowCustom = hex;
            cfg.save(c);
            AmbientGlow.setCustomFromHex(hex);
            AmbientGlow.applyCustomPalette(cs);
            MusicWaveOverlay.refreshPalette(c);
            Logger.i("跟着歌换色：" + hex);
        } catch (Throwable t) {
            Logger.w("跟着歌换色失败: " + t);
        }
    }

    /** 当前曲目标识：歌名 + 歌手；拿不到（没授权 / 没歌）返回空串 */
    private static String currentKey(Context c) {
        try {
            ComponentName comp = AudioWatchService.listener;
            if (comp == null) {
                String en = android.provider.Settings.Secure.getString(
                        c.getContentResolver(), "enabled_notification_listeners");
                if (en == null || !en.contains(c.getPackageName())) return "";
                comp = new ComponentName(c.getPackageName(), AudioWatchService.class.getName());
            }
            MediaSessionManager msm =
                    (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return "";
            List<MediaController> list = msm.getActiveSessions(comp);
            if (list == null || list.isEmpty()) return "";
            for (MediaController mc : list) {
                if (mc == null) continue;
                MediaMetadata md;
                try {
                    md = mc.getMetadata();
                } catch (Throwable t) {
                    continue;
                }
                if (md == null) continue;
                String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (title == null) continue;
                return title + "|" + (artist == null ? "" : artist);
            }
        } catch (Throwable ignore) {
            return "";
        }
        return "";
    }
}
