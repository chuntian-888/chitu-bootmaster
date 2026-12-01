package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 前台服务：按步骤顺序执行整套开机流程 BootReceiver · MainActivity Launcher · ActionService · ProgressOverlay · AmbientGlow
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.bluetooth.BluetoothAdapter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.KeyEvent;
import android.widget.Toast;

import java.util.List;

/**
 * 开机启动执行服务：前台服务 + 顺序执行启动项。
 * 全程在后台线程里按"总延时 → 单项延时 → 拉起 → 间隔"的节奏走，
 * 每一步都写日志，方便回来看是哪一环没起来。
 */
public class BootService extends Service {

    public static final String ACTION_RUN = "com.chitu.bootmaster.action.RUN";
    public static final String EXTRA_SIMULATE = "simulate";
    public static final String EXTRA_SOURCE = "source";
    /** 「打开软件自动跑一次」指定的任务 id，0 / 不带表示按当前任务（合并所有启用任务） */
    public static final String EXTRA_TASK_ID = "taskId";

    private static final int NOTI_ID = 1001;
    private static final String CHANNEL_ID = "chitu_boot";

    private HandlerThread workerThread;
    private Handler worker;
    private PowerManager.WakeLock cpuLock;
    private PowerManager.WakeLock screenLock;
    private Config cfg;
    private boolean simulate;
    private int targetTaskId = 0;
    private volatile boolean stopped;
    /** 用户在悬浮窗上点「停止」：同进程静态置位，sleep 循环 1 秒内就能响应 */
    private static volatile boolean stopFromUser = false;
    private volatile boolean planRunning;
    private ProgressOverlay overlay;
    private AmbientGlow glow;
    private int stepCur = 0;
    private int stepTotal = 1;
    private String stepName = "";
    private String stepNote = "";

    @Override
    public void onCreate() {
        super.onCreate();
        Logger.init(this);
        workerThread = new HandlerThread("chitu-boot");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        simulate = intent != null && intent.getBooleanExtra(EXTRA_SIMULATE, false);
        targetTaskId = intent == null ? 0 : intent.getIntExtra(EXTRA_TASK_ID, 0);
        String source = intent == null ? "unknown" : intent.getStringExtra(EXTRA_SOURCE);
        cfg = Config.load(this);

        startForeground(NOTI_ID, buildNotification(simulate ? "模拟启动中…" : "开机启动待执行…"));

        if (!simulate && !cfg.enabled) {
            Logger.i("总开关关闭，跳过开机启动（来源 " + source + "）");
            stopSelf();
            return START_NOT_STICKY;
        }

        acquireCpuLock();
        final String src = source == null ? "" : source;

        // 上一轮还没跑完就再点一次 → 直接忽略，别让两条流程同时拉应用、抢浮窗
        if (planRunning) {
            Logger.w("已有启动流程在跑，忽略这次重复触发（来源 " + src + "）");
            return START_NOT_STICKY;
        }
        planRunning = true;
        worker.post(new Runnable() {
            @Override
            public void run() {
                try {
                    runPlan(src);
                } catch (Exception e) {
                    Logger.e("启动流程异常中止: " + e);
                } finally {
                    Launcher.dropWindow();
                    planRunning = false;
                }
            }
        });
        return START_NOT_STICKY;
    }

    // ---------------- 主流程 ----------------

    /** 悬浮窗「停止」按钮调用：浮窗和服务在同一进程，直接置位即可，不必 startService */
    public static void requestStop() {
        stopFromUser = true;
    }

    /** 是否已被用户叫停（浮窗用它决定按钮要不要变灰） */
    public static boolean isStopRequested() {
        return stopFromUser;
    }

    private void runPlan(String source) {
        long t0 = System.currentTimeMillis();
        stopFromUser = false;
        log("========== 开机启动流程开始 ==========");
        log("触发来源: " + source + "，模拟模式: " + (simulate ? "是" : "否"));
        log("设备: " + Build.MANUFACTURER + " " + Build.MODEL + "，Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")，CPU ABI: "
                + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "未知"));

        // Android 10+ 后台拉起界面需要「有可见窗口」，这里挂个 1px 悬浮窗全程保底，finish 时释放
        Launcher.holdWindow(this);

        if (cfg.keepScreenOn) holdScreenOn();
        // v1.9.37：唤醒屏幕 / 自动解锁按用户要求下线，不再执行（字段留着兼容老配置）

        applyAudioAndRadio();

        List<Config.Item> plan = targetTaskId > 0 ? cfg.planOfTask(targetTaskId) : cfg.activePlan();
        if (targetTaskId > 0) {
            Config.Task t = cfg.taskById(targetTaskId);
            log("指定任务: " + (t == null ? ("#" + targetTaskId) : t.name) + "（共 " + plan.size() + " 步）");
        }
        int n = Math.max(1, plan.size());
        stepTotal = n;
        if (cfg.progressOverlay) {
            overlay = new ProgressOverlay(this);
            overlay.show();
        }
        // v1.9.111：屏幕氛围灯，四边环流内发光；开关在「高级设置 · 开机附加动作」
        if (cfg.ambientGlow) {
            glow = new AmbientGlow(this);
            glow.show();
        }
        stepCur = 0;
        stepName = "准备启动流程";
        stepNote = "共 " + plan.size() + " 步 · 等待系统就绪";
        setStep(0, n, stepName, stepNote);

        int total = simulate ? 0 : Math.max(0, cfg.globalDelaySec);
        log("等待系统就绪 " + total + " 秒…");
        if (total > 0) {
            sleepSeconds(total, "等待系统就绪");
        }
        if (stopped || stopFromUser) { abort(t0); return; }

        // v1.9.37：自动解锁已下线（不弹解锁页，免得多一个窗口抢焦点）

        log("待执行步骤共 " + plan.size() + " 步");
        int okCount = 0;
        int appCount = 0;
        for (int i = 0; i < plan.size(); i++) {
            if (stopped || stopFromUser) { abort(t0); return; }
            Config.Item it = plan.get(i);
            int d = Math.max(0, it.delaySec);
            stepCur = i + 1;

            // 多套任务拼接时，每套的第一步带着任务名：日志里分个组，进度浮窗也标出来
            if (!android.text.TextUtils.isEmpty(it.group)) {
                log("===== 任务「" + it.group + "」开始 =====");
            }

            if (it.type == Config.TYPE_WAIT) {
                log("[" + (i + 1) + "/" + plan.size() + "] 等待 " + d + " 秒");
                updateNotification("等待 " + d + " 秒（" + (i + 1) + "/" + plan.size() + "）");
                stepName = "等待 " + d + " 秒";
                stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · 延时步骤";
                setStep(stepCur, stepTotal, stepName, stepNote);
                if (d > 0) sleepSeconds(d, "等待步骤");
                continue;
            }

            if (it.type == Config.TYPE_LAUNCHER) {
                log("[" + (i + 1) + "/" + plan.size() + "] 返回主页" + (d > 0 ? "（先等 " + d + " 秒）" : ""));
                updateNotification("返回主页（" + (i + 1) + "/" + plan.size() + "）");
                stepName = "返回主页";
                stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · 回到车机主屏幕";
                setStep(stepCur, stepTotal, stepName, stepNote);
                if (d > 0) sleepSeconds(d, "返回主页");
                if (stopped || stopFromUser) { abort(t0); return; }
                Launcher.goLauncherHome(this);
                continue;
            }

            if (it.type == Config.TYPE_HOME) {
                log("[" + (i + 1) + "/" + plan.size() + "] 返回桌面");
                updateNotification("返回桌面（" + (i + 1) + "/" + plan.size() + "）");
                stepName = "返回桌面";
                stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · 回到桌面";
                setStep(stepCur, stepTotal, stepName, stepNote);
                Launcher.goHome(this);
                continue;
            }

            // v1.9.45：动作类步骤（打开设置 / 音量 / 媒体键 / 提示 / 清理 / 无障碍全局动作 …）
            if (Config.isActionType(it.type)) {
                String at = Config.itemTitle(it);
                log("[" + (i + 1) + "/" + plan.size() + "] " + at + (d > 0 ? "（先等 " + d + " 秒）" : ""));
                updateNotification(at + "（" + (i + 1) + "/" + plan.size() + "）");
                stepName = at;
                stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · 动作";
                setStep(stepCur, stepTotal, stepName, stepNote);
                if (d > 0) {
                    sleepSeconds(d, at);
                }
                if (stopped || stopFromUser) { abort(t0); return; }
                boolean done = runAction(it);
                log((done ? "动作完成: " : "动作未完成: ") + at);
                stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · " + (done ? "已完成" : "未执行");
                setStep(stepCur, stepTotal, stepName, stepNote);
                if (i < plan.size() - 1) {
                    int gap2 = Math.max(0, cfg.launchGapSec);
                    if (gap2 > 0) sleepSeconds(gap2, "动作间隔");
                }
                continue;
            }

            appCount++;
            log("[" + (i + 1) + "/" + plan.size() + "] " + it.label + "（" + it.pkg + "）"
                    + (d > 0 ? " 先等 " + d + " 秒再启动" : " 立即启动"));
            updateNotification("正在启动 " + it.label + "（" + (i + 1) + "/" + plan.size() + "）");
            stepName = "启动 " + it.label;
            stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · "
                    + (d > 0 ? "先等 " + d + " 秒" : "立即拉起");
            setStep(stepCur, stepTotal, stepName, stepNote);
            if (d > 0) {
                sleepSeconds(d, it.label);
            }
            if (stopped || stopFromUser) { abort(t0); return; }

            setStep(stepCur, stepTotal, stepName, "第 " + (i + 1) + "/" + plan.size() + " 步 · 正在拉起");
            boolean ok = launchWithRetry(it);
            if (ok) okCount++;
            stepNote = "第 " + (i + 1) + "/" + plan.size() + " 步 · " + (ok ? "已启动" : "未启动");
            setStep(stepCur, stepTotal, stepName, stepNote);
            if (i < plan.size() - 1) {
                int gap = Math.max(0, cfg.launchGapSec);
                if (gap > 0) sleepSeconds(gap, "启动间隔");
            }
        }

        if (cfg.memCleanOnBoot) {
            int md = Math.max(0, cfg.memCleanDelaySec);
            stepTotal = plan.size() + 1;
            stepCur = plan.size() + 1;
            stepName = "清理内存";
            stepNote = "第 " + stepCur + "/" + stepTotal + " 步 · 收尾";
            setStep(stepCur, stepTotal, stepName, stepNote);
            if (md > 0) sleepSeconds(md, "内存清理等待");
            if (stopped || stopFromUser) { abort(t0); return; }
            updateNotification("正在清理内存");
            log("开始内存清理");
            long before = System.currentTimeMillis();
            MemCleaner.Result r = MemCleaner.clean(this, plan);
            log("内存清理完成：可清理 " + r.candidates + " 个，"
                    + (r.listLimited ? "已下发 " : "清掉 ") + r.killed + " 个"
                    + (r.failed > 0 ? ("，没清掉 " + r.failed + " 个") : "")
                    + "，释放 " + r.freedMb() + " MB，可用 " + r.availAfterMb + " MB / 共 " + r.totalMb + " MB"
                    + (r.listLimited ? "（本机读不到运行状态，无法确认是否真清掉）" : "")
                    + (r.note != null && r.note.length() > 0 ? ("｜" + r.note) : "")
                    + "，耗时 " + ((System.currentTimeMillis() - before) / 1000) + " 秒");
        }

        if (cfg.goHomeAfter) {
            Launcher.goHome(this);
        }
        if (cfg.showSelf) {
            try {
                Intent me = new Intent(this, MainActivity.class);
                me.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT);
                startActivity(me);
                log("已拉起本应用界面");
            } catch (Exception e) {
                log("拉起本应用界面失败: " + e);
            }
        }

        log("流程结束：启动成功 " + okCount + "/" + appCount + "，总耗时 "
                + ((System.currentTimeMillis() - t0) / 1000) + " 秒");
        if (overlay != null) {
            overlay.finish("全部完成 · " + okCount + "/" + appCount,
                    "共 " + stepTotal + " 步 · 耗时 " + ((System.currentTimeMillis() - t0) / 1000) + " 秒");
        }
        if (glow != null) glow.finish(0);
        finish(t0);
    }

    // ---------------- v1.9.45：动作执行 ----------------

    /** 执行一个动作类步骤；返回 true 表示这一动作做成了 */
    private boolean runAction(Config.Item it) {
        try {
            switch (it.type) {
                case Config.TYPE_COMPONENT: {
                    if (android.text.TextUtils.isEmpty(it.pkg) || android.text.TextUtils.isEmpty(it.extra)) {
                        log("这个界面步骤没配全（包名或类名空着）");
                        return false;
                    }
                    Intent i = new Intent();
                    i.setComponent(new ComponentName(it.pkg, it.extra));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return true;
                }
                case Config.TYPE_APPINFO: {
                    if (android.text.TextUtils.isEmpty(it.pkg)) return false;
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + it.pkg));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return true;
                }
                case Config.TYPE_SETTINGS:
                    openSettings(Settings.ACTION_SETTINGS);
                    return true;
                case Config.TYPE_WIFI_SET:
                    openSettings(Settings.ACTION_WIFI_SETTINGS);
                    return true;
                case Config.TYPE_BT_SET:
                    openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
                    return true;
                case Config.TYPE_SOUND_SET:
                    openSettings(Settings.ACTION_SOUND_SETTINGS);
                    return true;
                case Config.TYPE_VOL_UP:
                    volume(AudioManager.ADJUST_RAISE);
                    return true;
                case Config.TYPE_VOL_DOWN:
                    volume(AudioManager.ADJUST_LOWER);
                    return true;
                case Config.TYPE_VOL_MUTE:
                    volume(AudioManager.ADJUST_MUTE);
                    return true;
                case Config.TYPE_MEDIA_PP:
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                    return true;
                case Config.TYPE_MEDIA_NEXT:
                    mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
                    return true;
                case Config.TYPE_MEDIA_PREV:
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                    return true;
                case Config.TYPE_TOAST: {
                    final String msg = android.text.TextUtils.isEmpty(it.extra) ? "开机任务到这里了" : it.extra;
                    new Handler(Looper.getMainLooper()).post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Toast.makeText(BootService.this, msg, Toast.LENGTH_LONG).show();
                            } catch (Exception e) {
                                log("提示没弹出来: " + e);
                            }
                        }
                    });
                    return true;
                }
                case Config.TYPE_VIBRATE: {
                    Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                    if (v == null || !v.hasVibrator()) {
                        log("这台设备没有振动马达");
                        return false;
                    }
                    v.vibrate(300);
                    return true;
                }
                case Config.TYPE_RECENTS:
                    return globalAction(ActionService.G_RECENTS, "最近任务");
                case Config.TYPE_NOTIF:
                    return globalAction(ActionService.G_NOTIF, "通知栏");
                case Config.TYPE_BACK:
                    return globalAction(ActionService.G_BACK, "返回键");
                case Config.TYPE_MEMCLEAN: {
                    MemCleaner.Result r = MemCleaner.clean(this, cfg.activePlan());
                    log("清理完成：可清理 " + r.candidates + " 个，清掉 " + r.killed + " 个，释放 "
                            + r.freedMb() + " MB，可用 " + r.availAfterMb + " MB");
                    return true;
                }
                case Config.TYPE_ENGINEER: {
                    Intent i = new Intent();
                    i.setClassName("com.harman.gwm.hmi.engineermode",
                            "com.harman.gwm.hmi.engineermode.view.activity.MainActivity");
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return true;
                }
                case Config.TYPE_SELF: {
                    Intent i = new Intent(this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT);
                    startActivity(i);
                    return true;
                }
                default:
                    return false;
            }
        } catch (Exception e) {
            log("动作失败: " + e);
            return false;
        }
    }

    private void openSettings(String action) {
        Intent i = new Intent(action);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void volume(int direction) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
    }

    private void mediaKey(int keyCode) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        long now = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    private boolean globalAction(int what, String name) {
        if (!ActionService.ready()) {
            log("无障碍服务没开，「" + name + "」这个动作执行不了");
            return false;
        }
        boolean ok = ActionService.perform(what);
        if (!ok) log("「" + name + "」执行失败");
        return ok;
    }

    private boolean launchWithRetry(Config.Item it) {        int attempts = Math.max(0, cfg.retryCount) + 1;
        for (int a = 1; a <= attempts; a++) {
            if (stopped || stopFromUser) return false;
            boolean ok = Launcher.launch(this, it.pkg, "normal");
            if (ok) {
                log("启动成功: " + it.label + (a > 1 ? "（第 " + a + " 次尝试）" : ""));
                return true;
            }
            log("启动失败: " + it.pkg + "，第 " + a + "/" + attempts + " 次");
            if (a < attempts) {
                sleepSeconds(Math.max(1, cfg.retryGapSec), "重试等待");
            }
        }
        return false;
    }

    private void applyAudioAndRadio() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                if (cfg.muteMedia) {
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
                    log("已静音媒体音量");
                } else if (cfg.mediaVolume >= 0) {
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int v = Math.min(cfg.mediaVolume, max);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    log("媒体音量已设为 " + v + "/" + max);
                }
            }
        } catch (Exception e) {
            log("音量设置失败: " + e);
        }
        try {
            if (cfg.wifiOn) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    boolean ok = wm.setWifiEnabled(true);
                    log("打开 WiFi: " + (ok ? "成功" : "被系统拒绝（Android 10+ 会限制）"));
                }
            }
        } catch (Exception e) {
            log("打开 WiFi 失败: " + e);
        }
        try {
            if (cfg.bluetoothOn) {
                BluetoothAdapter ba = BluetoothAdapter.getDefaultAdapter();
                if (ba != null) {
                    boolean ok = ba.enable();
                    log("打开蓝牙: " + (ok ? "成功" : "被系统拒绝"));
                }
            }
        } catch (Exception e) {
            log("打开蓝牙失败: " + e);
        }
    }

    private void wakeScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "chitu:screen");
            screenLock.acquire(30 * 1000L);
            log("已唤醒屏幕");
        } catch (Exception e) {
            log("唤醒屏幕失败: " + e);
        }
    }

    private void holdScreenOn() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            screenLock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "chitu:screenon");
            screenLock.acquire();
            log("已开启屏幕常亮");
        } catch (Exception e) {
            log("屏幕常亮失败: " + e);
        }
    }

    private void acquireCpuLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "chitu:cpu");
            cpuLock.acquire(10 * 60 * 1000L);
        } catch (Exception ignored) {
        }
    }

    /** 统一入口：没开浮窗或没权限时安静跳过，不影响启动流程 */
    private void setStep(int cur, int total, String name, String note) {
        if (overlay != null) overlay.setStep(cur, total, name, note);
        if (glow != null) glow.setProgress(cur, total);
    }

    private void sleepSeconds(int sec, String tag) {
        long end = System.currentTimeMillis() + sec * 1000L;
        int lastShown = -1;
        while (System.currentTimeMillis() < end && !stopped && !stopFromUser) {
            long left = end - System.currentTimeMillis();
            if (overlay != null && left > 0) {
                int leftSec = (int) ((left + 999) / 1000);
                if (leftSec != lastShown) {
                    lastShown = leftSec;
                    setStep(stepCur, stepTotal, stepName, stepNote + " · 还剩 " + leftSec + " 秒");
                }
            }
            try {
                Thread.sleep(Math.min(left, 1000));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** 用户手动停止：日志记一笔，浮窗变「已停止」，然后照常收尾退场 */
    private void abort(long t0) {
        log("已按悬浮窗「停止」中止，停在第 " + stepCur + "/" + stepTotal + " 步，耗时 "
                + ((System.currentTimeMillis() - t0) / 1000) + " 秒");
        if (overlay != null) {
            overlay.stopped(stepCur, stepTotal);
        }
        if (glow != null) glow.finish(1);
        finish(t0);
    }

    private void finish(long t0) {
        updateNotification("开机启动已完成（" + ((System.currentTimeMillis() - t0) / 1000) + " 秒）");
        releaseLocks();
        if (overlay != null) {
            // 「全部完成」已经在 runPlan 里写上去了，这里留 2 秒让人看见再收服务
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignored) {
            }
        }
        stopSelf();
        Launcher.dropWindow();
        if (overlay != null) overlay.hide();
        if (glow != null) glow.hide();
    }

    private void releaseLocks() {
        try {
            if (cpuLock != null && cpuLock.isHeld()) cpuLock.release();
        } catch (Exception ignored) { }
        try {
            if (screenLock != null && screenLock.isHeld()) screenLock.release();
        } catch (Exception ignored) { }
    }

    @Override
    public void onDestroy() {
        stopped = true;
        releaseLocks();
        if (workerThread != null) workerThread.quitSafely();
        if (overlay != null) overlay.hide();
        if (glow != null) glow.hide();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------- 通知 ----------------

    private void log(String msg) {
        Logger.i(msg);
        updateNotificationTitle(msg);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "开机启动", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("赤兔自启 · 开机启动")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_power_off)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void updateNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTI_ID, buildNotification(text));
        } catch (Exception ignored) {
        }
    }

    private void updateNotificationTitle(String msg) {
        updateNotification(msg);
    }
}
