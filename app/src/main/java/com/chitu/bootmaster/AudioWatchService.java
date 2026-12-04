package com.chitu.bootmaster;

// ┌─ 模块地图 ─────────────────────────────────────────────--
// │ 层     v1.9.141 媒体会话观察器（只为一个事：判断「到底在不在放歌」）
// │ 职责   拿到「通知使用权」后，借这个 listener 去读系统里的 MediaSession，
// │        拿到播放器自己报的 PlaybackState —— 暂停那一刻就变成 PAUSED
// │ 上游   AudioPulse.tick()（每 40ms 问一次）
// │ 下游   MediaSessionManager / MediaController
// └────────────────────────────────────────────────────────
// 为什么需要它：汽水音乐、抖音系以及不少车机播放器「暂停」时并不释放 AudioTrack，
// 系统的播放配置（AudioPlaybackConfiguration）照样报 state:started，
// isMusicActive() 更是恒 true —— 前面两版判据因此在真机上失效。
// 播放器上报给系统的 MediaSession 是它自己的真实状态，这是最不容易误判的信号。

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.List;

public class AudioWatchService extends NotificationListenerService {

    private static final String TAG = "ChituAudioWatch";

    /** 本服务是否已连上（= 用户已授予通知使用权） */
    static volatile boolean connected = false;
    /** 授权后可用的 listener 组件名，AudioPulse 拿它去 getActiveSessions */
    static volatile ComponentName listener;

    /**
     * v1.9.168：最近一条「媒体通知」的大图。
     * 有些车机播放器（含汽水车机版）的 MediaSession 只报标题不报封面，
     * 但它的通知里带着 largeIcon —— 封面取色拿不到时用这张兜底。
     */
    static volatile Bitmap notifArt;
    static volatile long notifArtAt = 0L;
    static volatile String notifArtPkg = null;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || sbn.getNotification() == null) return;
            Notification n = sbn.getNotification();
            if (!isMediaNotification(n)) return;
            Bitmap bm = null;
            try {
                if (n.extras != null) {
                    Object o = n.extras.get(Notification.EXTRA_LARGE_ICON);
                    if (o instanceof Bitmap) bm = (Bitmap) o;
                    if (bm == null) {
                        Object o2 = n.extras.get(Notification.EXTRA_PICTURE);
                        if (o2 instanceof Bitmap) bm = (Bitmap) o2;
                    }
                }
            } catch (Throwable ignore) {
            }
            if (bm == null) {
                try {
                    android.graphics.drawable.Icon ic = n.getLargeIcon();
                    if (ic != null) {
                        bm = drawableToBitmap(ic.loadDrawable(this));
                    }
                } catch (Throwable ignore) {
                }
            }
            if (bm != null) {
                // v1.9.176：汽水这类播放器给的通知大图可能是 640~1080 边长，整张挂在静态字段里
                // 就是 1.6~4.6MB；取色只要缩略图，统一收到 256 边（约 0.26MB）
                bm = shrinkArt(bm, 256);
                if (notifArt != null && !notifArt.isRecycled() && notifArt.sameAs(bm)) {
                    notifArtAt = SystemClock.elapsedRealtime();   // 还是同一张图：只刷新时效，不换引用
                    return;
                }
                notifArt = bm;
                notifArtAt = SystemClock.elapsedRealtime();
                notifArtPkg = sbn.getPackageName();
                Log.i(TAG, "notif art cached from " + notifArtPkg + " " + bm.getWidth() + "x" + bm.getHeight());
            }
        } catch (Throwable ignore) {
        }
    }

    /** 通知是不是「正在放东西」的那一类：带媒体会话 token / 传输控制类目 / 有播放暂停按钮 */    private static boolean isMediaNotification(Notification n) {
        try {
            if (n.extras != null && n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true;
            if (Notification.CATEGORY_TRANSPORT.equals(n.category)) return true;
            if (n.actions != null) {
                for (Notification.Action a : n.actions) {
                    String t = (a == null || a.title == null) ? "" : a.title.toString();
                    if (t.contains("播放") || t.contains("暂停") || t.contains("下一首")
                            || t.equalsIgnoreCase("play") || t.equalsIgnoreCase("pause")) return true;
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    /** 通知大图可能是 Icon 包着的 Drawable，画成 Bitmap 才能算颜色；最长边最多 512 */
    private static Bitmap drawableToBitmap(android.graphics.drawable.Drawable d) {
        try {
            if (d == null) return null;
            int w = d.getIntrinsicWidth();
            int h = d.getIntrinsicHeight();
            if (w <= 0) w = 512;
            if (h <= 0) h = 512;
            // v1.9.176：按最长边 512 画，通知大图再大也不照原尺寸开内存
            float s = 512f / (float) Math.max(w, h);
            if (s < 1f) {
                w = Math.max(1, (int) (w * s));
                h = Math.max(1, (int) (h * s));
            }
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            d.setBounds(0, 0, w, h);
            d.draw(cv);
            return b;
        } catch (Throwable ignore) {
            return null;
        }
    }

    /** 封面只留 maxSide 边长；本来就小就原样返回，不复制 */
    private static Bitmap shrinkArt(Bitmap src, int maxSide) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            int m = Math.max(w, h);
            if (m <= maxSide || m <= 0) return src;
            float s = maxSide / (float) m;
            Bitmap out = Bitmap.createScaledBitmap(src,
                    Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
            return out == null ? src : out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** 最近的通知大图；maxAgeMs 内才算数 */
    static Bitmap recentNotifArt(long maxAgeMs) {
        Bitmap bm = notifArt;
        if (bm == null || bm.isRecycled()) return null;
        if (SystemClock.elapsedRealtime() - notifArtAt > maxAgeMs) return null;
        return bm;
    }

    /** 最近这半小时内有没有可用的通知大图 */
    static Bitmap recentNotifArt() {
        return recentNotifArt(30L * 60L * 1000L);
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        listener = new ComponentName(getPackageName(), AudioWatchService.class.getName());
        Log.i(TAG, "listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        connected = false;
        listener = null;
        Log.i(TAG, "listener disconnected");
    }

    /**
     * 用媒体会话判断「有没有在放」。
     * 返回 null 表示这条路走不通（没授权 / 系统没给会话），交给上层回退。
     */
    static Boolean queryPlaying(Context c) {
        ComponentName comp = listener;
        if (comp == null) {
            // 服务还没连上时，先从系统名单里确认一次，避免等它重连
            String enabled = android.provider.Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            if (enabled == null || !enabled.contains(c.getPackageName())) return null;
            comp = new ComponentName(c.getPackageName(), AudioWatchService.class.getName());
            listener = comp;
        }
        try {
            MediaSessionManager msm =
                    (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            List<MediaController> list = msm.getActiveSessions(comp);
            if (list == null || list.isEmpty()) return null;
            boolean sawState = false;
            boolean anyPlaying = false;
            for (MediaController mc : list) {
                if (mc == null) continue;
                PlaybackState ps;
                try {
                    ps = mc.getPlaybackState();
                } catch (Throwable t) {
                    continue;
                }
                if (ps == null) continue;
                int st = ps.getState();
                if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) {
                    // 缓冲中也算在放（切歌那一下不该闪没）
                    anyPlaying = true;
                }
                if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_PAUSED
                        || st == PlaybackState.STATE_STOPPED || st == PlaybackState.STATE_NONE
                        || st == PlaybackState.STATE_BUFFERING) {
                    sawState = true;
                }
            }
            return sawState ? Boolean.valueOf(anyPlaying) : null;
        } catch (Throwable t) {
            // 未授权时这里是 SecurityException：静默回退
            return null;
        }
    }
}
