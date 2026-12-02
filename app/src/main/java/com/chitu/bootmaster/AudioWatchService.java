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

import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import java.util.List;

public class AudioWatchService extends NotificationListenerService {

    private static final String TAG = "ChituAudioWatch";

    /** 本服务是否已连上（= 用户已授予通知使用权） */
    static volatile boolean connected = false;
    /** 授权后可用的 listener 组件名，AudioPulse 拿它去 getActiveSessions */
    static volatile ComponentName listener;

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
