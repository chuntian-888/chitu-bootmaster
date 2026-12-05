package com.chitu.bootmaster;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 主界面：左侧导航 + 右侧内容，按 1920x720 设计稿缩放。
 *
 * <h3>区段索引（v1.9.114）</h3>
 * 全文件按功能切成 18 段，每段开头一行 {@code // ═════════ Mxx · ...}。
 * 出问题时：先在日志里拿到 {@code [类.方法:行号]}，再按方法名或区段码 grep 定位。
 * <pre>
 * M01 外壳            onCreate / buildShell / buildSidebar / buildTopBar / navItem / showTab
 * M02 总控台          试跑、选任务、更新提示
 * M03 视图小件        statusRow / pillBtn / offsetInScroll / smallChip
 * M04 任务列表        taskRow / newTaskDialog / renameTaskDialog / deleteTaskConfirm
 * M05 开机自启触发     maybeRunOnAppOpen
 * M06 原厂界面直达     buildVendorShortcutCard / openVendorComponent
 * M07 步骤编辑        buildItems / addStep / stepRow / delayGroup
 * M08 拖动排序        startRowDrag / moveRowDrag / commitRowDrop
 * M09 操作选择弹窗     showNewTaskMenu / renderActionList / renderActionConfig
 * M10 应用选择器      showAppPicker / loadApps / filteredApps
 * M11 高级设置        buildAdvanced / toggle / 氛围灯开关
 * M12 运行日志        buildLogs / 崩溃记录卡片
 * M13 关于            buildAbout / exportConfig
 * M14 通用与启动       save / toast / startBootService
 * M15 快捷应用        buildQuickApps / quickCard / showQuickPicker
 * M16 网络存储        buildNetStore / 网盘登录 / 下载 / 本地文件
 * M17 内存清理        buildMemPage / runClean / showCleanResult
 * M18 权限引导        maybeShowPermGuide / showPermGuide
 * </pre>
 * 分段只动注释、不动逻辑，行号会随版本漂移，以方法名与区段码为准。
 */
public class MainActivity extends Activity {

    /** v1.9.36：主界面只留开机任务自启，其余全部收进「高级设置」
     *  v1.9.46：内存清理按用户要求提回侧边栏，排在「开机启动」下面
     *  v1.9.50：内存清理下面新增「快捷应用」，自选绑定应用做成卡片一点就开 */
    private static final String[] TABS = {"开机启动", "内存清理", "快捷应用", "高级设置", "运行日志", "网络存储", "律动条"};
    /** 侧栏图标字（单字，不依赖图片资源） */
    private static final String[] NAV_ICON = {"启", "清", "快", "设", "志", "盘", "波"};
    /** 侧栏细线条图标类型（Canvas 绘制，替代汉字字形） */
    /** 点「连 ADB」后回到界面用的请求码（读全机进程内存） */
    private static final int REQ_SHIZUKU = 3001;

    private static final int[] NAV_ICON_TYPE = {NavIcon.POWER, NavIcon.CLEAN, NavIcon.DASH, NavIcon.GEAR, NavIcon.LOG, NavIcon.INFO, NavIcon.WAVE};
    /** 竖屏侧边栏用短标签，避免 178 宽的侧栏里被截断 */
    private static final String[] NAV_SHORT = {"启动", "清理", "快捷", "设置", "日志", "网盘", "律动"};
    /** v1.9.105：侧栏显示顺序（位置 → 页面索引）：
     *  开机启动 / 内存清理 / 快捷应用 / 网络存储 / 律动条 / 运行日志 / 高级设置；
     *  页面索引与 TABS 保持不变，只改展示顺序，避免动到各处 showTab(x) 的调用 */
    private static final int[] NAV_ORDER = {0, 1, 2, 5, 6, 4, 3};

    /** 每页副标题 */
    private static final String[] PAGE_SUB = {
            "开机拉起哪些应用、按什么顺序 —— 只留这一件事",
            "实时看占用、一键清后台、定开机自动清理",
            "常用应用绑成卡片，点一下就启动 —— 想绑哪个绑哪个",
            "延时、重试、附加动作、权限自检、设备与备份",
            "每次开机拉起过程的时间线记录",
            "网盘：点「＋ 添加」挑几家，加进来再登录，文件直接下到 Download",
            "底部那排律动条 + 四周那圈氛围灯：样式、配色、外观全在这一页"};

    private Config cfg;
    /** v1.9.118：高级设置里三行氛围灯的取值文本，套用「风格」后要同步刷新，所以提到字段 */
    private TextView glowValTheme, glowValStyle, glowSubStyle, glowValPreset;
    /** v1.9.143：颜色自定义专区的取值文本（当前选中的三色 hex） */
    private TextView glowValCustom;
    // v1.9.134：选「律动 / 律动波」自动开音乐律动时，把这个开关的视觉也同步过来，
    // 否则配置文件里已经 true、界面上还是灰的，看着像没开
    private ToggleView swMusicPulse;
    /** v1.9.155：「律动条」页里的缩小预览，改参数时同步刷新，浮层在本页不显示 */
    private MusicWave wavePrev;
    private MusicWave waveBig;
    private android.app.Dialog waveBigDlg;
    /** v1.9.121：氛围灯实时预览的容器，选配色/样式/风格时整块换掉 */
    private FrameLayout glowPreviewBox;
    private FrameLayout contentBox;
    private LinearLayout content;
    /** 拖拽时承载「浮起来那一行」的顶层容器（和应用界面同一坐标系） */
    private FrameLayout overlayHost;
    /** v1.9.239：最外层容器，小白点挂在这层，切页重建也不受影响 */
    private FrameLayout shellRoot;
    private View whiteDot;
    private boolean whiteDotAdded = false;
    private WindowManager wmDot;
    private WindowManager.LayoutParams wlpDot;
    private LinearLayout brightBar;
    /** 三指调亮度的起手状态 */
    private boolean tripleOn = false;
    private float tripleStartY = 0f;
    private float tripleStartBri = 0.5f;
    private View brightVeil;
    /** 启动序列的行容器 + 行视图（拖动排序不走重建，只挪这些 view） */
    private LinearLayout stepRowsBox;
    private final List<View> stepRows = new ArrayList<>();
    private TextView clockView;
    private TextView pageTitle;
    private TextView pageSub;
    private final List<LinearLayout> navItems = new ArrayList<>();
    /** 侧边栏选中高亮块：同组内滑动、跨组淡入淡出 */
    private View navPill;
    private int navPillIdx = -1;
    private int navRowPx;
    private int navGapPx;
    private int navItemHPx;
    /** 导航分组：0 开机启动/内存清理/快捷应用/律动条，1 高级设置/运行日志。跨组不做长距离滑动 */
    private static final int[] NAV_GROUP = {0, 0, 0, 0, 1, 1, 1};
    private final Handler ui = new Handler();

    private final List<AppEntry> apps = new ArrayList<>();
    private boolean appsLoading = false;
    private boolean appsLoaded = false;
    private boolean showSystem = true;
    private String searchKey = "";
    private int currentTab = 0;
    /** 内存页：「应用占用空间」展开才统计（折叠时一个控件都不建、一次 IPC 都不发） */
    private boolean appStatsOpen = false;
    private LinearLayout appStatsHost;
    private TextView appStatToggle;
    private TextView appStatSub;
    /** 内存页的两个刷新循环：锁屏就撤掉，亮屏再挂回去 */
    private Runnable memLoop;
    private Runnable appLoopR;
    private boolean screenOff = false;

    /** 锁屏就把内存页的刷新全撤掉，亮屏再挂回去：屏幕黑着还每 3 秒算一遍纯属白耗 */
    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context ctx, android.content.Intent it) {
            String a = it == null ? null : it.getAction();
            if (android.content.Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOff = true;
                ui.removeCallbacks(memLoop);
                ui.removeCallbacks(appLoopR);
            } else if (android.content.Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOff = false;
                if (currentTab == 1) {
                    if (memLoop != null) ui.postDelayed(memLoop, 30000);
                    if (appLoopR != null && appStatsOpen) ui.postDelayed(appLoopR, 15000);
                }
            }
        }
    };
    /** 打开中的弹窗栈，提示气泡要挂到最上面那层，否则会被弹窗盖住看不见 */
    private final List<android.app.Dialog> dialogStack = new ArrayList<>();

    static class AppEntry {
        String pkg;
        String label;
        boolean system;
        Drawable icon;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);
        Logger.init(this);
        Shell.init(this);          // 读全机进程内存要用（root 或本机 ADB 自连）
        // v1.9.231：ADB 不预热了——不点「运行中的应用 / 应用占用空间 / 快捷应用」就不去连 5555，
        // 省一条常驻连接和它的收发缓冲；第一次点的时候现场连，页面上有进度提示
        cfg = Config.load(this);
        Skin.apply(cfg);           // v1.9.171：界面皮肤读进静态字段，控件画的时候直接用
        AmbientGlow.setCustomFromHex(cfg.glowCustom);
        // v1.9.125：音乐律动开关跟着配置走，打开就把采样器拉起来（幂等）
        AmbientGlow.pulseEnabled = cfg.musicPulse;
        if (cfg.musicPulse) {
            AudioPulse.start(this);
        }

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        try {
            android.content.IntentFilter sf = new android.content.IntentFilter();
            sf.addAction(android.content.Intent.ACTION_SCREEN_OFF);
            sf.addAction(android.content.Intent.ACTION_SCREEN_ON);
            registerReceiver(screenRx, sf);
        } catch (Throwable e) {
            Logger.e("注册屏幕开关失败: " + e);
        }

        buildShell();
        showTab(0);
        loadApps(null);
        startClock();

        // v1.9.33：打开软件自动执行（开关开了才跑，60 秒内不重复）
        maybeRunOnAppOpen();

        // v1.9.170：没同意过免责声明的新用户，先把声明挡在上面，同意后才放开主界面
        if (!cfg.agreed) showEula();
    }

    /** 权限引导弹窗是否正显示：避免 onResume 反复叠加 */
    private boolean permDialogShowing = false;
    /** 更新内容弹窗是否正显示 */
    private boolean updNoteShowing = false;
    private String lastPermSig = null;

    @Override
    protected void onPause() {
        super.onPause();
        // v1.9.132：退到后台再把底部律动条挂回去
        MusicWaveOverlay.setAppFront(false);   // v1.9.155：退到桌面 / 别处才允许浮层出来
        MusicWaveOverlay.sync(this);
    }

    /** 每次回到界面（含首次安装后第一次打开）都查一遍权限，缺就弹，补齐了自然不再弹 */
    @Override
    protected void onResume() {
        super.onResume();
        // v1.9.132：自己的界面在前台时先收掉底部律动条 —— 它会正好压在这一页的说明文字上
        MusicWaveOverlay.setAppFront(true);
        MusicWaveOverlay.hide();
        getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                // 从系统设置页回来，自检的真假值可能变了，按需重画高级设置页
                if (!permDialogShowing && currentTab == 3 && permSigChanged()) showTab(3);
                if (!permDialogShowing && !eulaShowing) maybeShowPermGuide();
                if (!permDialogShowing && !updNoteShowing && !eulaShowing) maybeShowUpdateNote();
            }
        }, 900);
    }

    /** v1.9.125：录音权限回来了就重试频谱，不走真频谱也能靠合成包络动 */
    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == 8) {
            boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (ok) {
                AudioPulse.retryVisualizer(this);
                toast("录音权限已给：律动走真实频谱");
            } else {
                toast("没给录音权限：律动改用合成包络，暂停照样会停");
            }
        }
        if (req == REQ_SHIZUKU) {
            refreshMemApps();
        }
    }

    private String permSig() {
        return (hasOverlay() ? "1" : "0") + (isIgnoringBattery() ? "1" : "0")
                + (notificationsOn() ? "1" : "0") + (bootAutoStartMarked() ? "1" : "0")
                + (ActionService.ready() ? "1" : "0");
    }

    private boolean permSigChanged() {
        if (lastPermSig == null) {
            lastPermSig = permSig();
            return false;
        }
        String now = permSig();
        if (now.equals(lastPermSig)) return false;
        lastPermSig = now;
        return true;
    }

    // ═════════ M01 · 外壳：创建 / 侧栏 / 顶栏 / 页签切换 ═════════

    private void buildShell() {
        navItems.clear();

        LinearLayout root = Ui.row(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BG);
        root.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));

        root.addView(buildSidebar());

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
        main.addView(buildTopBar());

        final boolean p = Ui.portrait;
        contentBox = new FrameLayout(this);
        contentBox.setPadding(Ui.px(p ? 12 : 10), Ui.px(p ? 10 : 6),
                Ui.px(p ? 12 : 26), Ui.px(p ? 10 : 18));
        main.addView(contentBox, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(main);

        // 外面再套一层 FrameLayout，专门给拖动排序的「浮动行」用：浮动行挂在最上层，
        // 既不参与列表布局，也不会在拖动过程中被重建/卸载（这是之前闪烁的根因）
        FrameLayout shell = new FrameLayout(this);
        shell.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
        shellRoot = shell;
        shell.addView(root, new FrameLayout.LayoutParams(-1, -1));
        overlayHost = new FrameLayout(this);
        shell.addView(overlayHost, new FrameLayout.LayoutParams(-1, -1));
        setContentView(shell);
        Fonts.apply(root);
        // v1.9.239：小白点（记着上次开关和位置）
        applyWhiteDot();
    }

    // ═════════ M01c · 小白点 + 三指调亮度（v1.9.239） ═════════

    private static final String UI_PREF = "chitu_ui";

    private android.content.SharedPreferences uiPref() {
        return getSharedPreferences(UI_PREF, MODE_PRIVATE);
    }

    private boolean prefBool(String k, boolean d) {
        return uiPref().getBoolean(k, d);
    }

    private void putBool(String k, boolean v) {
        uiPref().edit().putBoolean(k, v).apply();
    }

    private int prefInt(String k, int d) {
        return uiPref().getInt(k, d);
    }

    private void putInt(String k, int v) {
        uiPref().edit().putInt(k, v).apply();
    }

    @Override
    protected void onDestroy() {
        removeWhiteDot();
        super.onDestroy();
    }

    /** 按开关状态挂上 / 摘掉小白点 */
    private void applyWhiteDot() {
        if (!prefBool("whiteDot", true)) {
            removeWhiteDot();
            return;
        }
        if (whiteDot != null) return;
        buildWhiteDot();
    }

    /** 摘掉小白点：悬浮窗和页面内的都清干净 */
    private void removeWhiteDot() {
        if (whiteDot != null && wmDot != null) {
            try {
                wmDot.removeView(whiteDot);
            } catch (Throwable ignore) {
            }
        }
        if (whiteDot != null && whiteDot.getParent() instanceof ViewGroup) {
            try {
                ((ViewGroup) whiteDot.getParent()).removeView(whiteDot);
            } catch (Throwable ignore) {
            }
        }
        whiteDot = null;
        whiteDotAdded = false;
    }

    /** 小白点：浮在最上层的窗口，可拖、点一下弹快捷菜单，位置记在本地 */
    private void buildWhiteDot() {
        final int size = Ui.px(120);
        FrameLayout dot = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xF2FFFFFF);
        g.setStroke(Ui.px(3), 0x558B5CF6);
        dot.setBackground(g);
        dot.setElevation(Ui.px(14));

        View core = new View(this);
        GradientDrawable cg = new GradientDrawable();
        cg.setShape(GradientDrawable.OVAL);
        cg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        cg.setGradientRadius(size * 0.45f);
        cg.setColors(new int[]{0xFFA855F7, 0xFF7A5BE0});
        core.setBackground(cg);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams((int) (size * 0.5f), (int) (size * 0.5f));
        clp.gravity = Gravity.CENTER;
        dot.addView(core, clp);
        dot.setAlpha(0.72f);

        boolean canOverlay = true;
        try {
            canOverlay = android.provider.Settings.canDrawOverlays(this);
        } catch (Throwable ignore) {
        }

        final int defX = Math.max(0, Ui.screenW - size - Ui.px(16));
        final int defY = Math.max(0, Math.round(Ui.screenH * 0.70f) - size / 2);
        int px0 = Math.min(Math.max(0, prefInt("whiteDotX", defX)), Math.max(0, Ui.screenW - size));
        int py0 = Math.min(Math.max(0, prefInt("whiteDotY", defY)), Math.max(0, Ui.screenH - size));

        if (!canOverlay || overlayHost == null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.leftMargin = px0;
            lp.topMargin = py0;
            dot.setOnTouchListener(inAppDotTouch(lp, size));
            overlayHost.addView(dot, lp);
            whiteDot = dot;
            whiteDotAdded = true;
            return;
        }

        wmDot = (WindowManager) getSystemService(WINDOW_SERVICE);
        wlpDot = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        wlpDot.gravity = Gravity.TOP | Gravity.START;
        wlpDot.x = px0;
        wlpDot.y = py0;

        dot.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = wlpDot.x;
                        startY = wlpDot.y;
                        moved = false;
                        v.setAlpha(1f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - downX;
                        float my = e.getRawY() - downY;
                        if (Math.abs(mx) > Ui.px(6) || Math.abs(my) > Ui.px(6)) moved = true;
                        wlpDot.x = (int) Math.max(0, Math.min(Ui.screenW - size, startX + mx));
                        wlpDot.y = (int) Math.max(0, Math.min(Ui.screenH - size, startY + my));
                        try {
                            wmDot.updateViewLayout(v, wlpDot);
                        } catch (Throwable ignore) {
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        v.setAlpha(0.72f);
                        if (moved) {
                            putInt("whiteDotX", wlpDot.x);
                            putInt("whiteDotY", wlpDot.y);
                        } else {
                            openDotMenu();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setAlpha(0.72f);
                        return true;
                }
                return false;
            }
        });

        try {
            wmDot.addView(dot, wlpDot);
        } catch (Throwable t) {
            // 系统不让挂悬浮窗，退回到页面最上层
            try {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
                lp.leftMargin = px0;
                lp.topMargin = py0;
                dot.setOnTouchListener(inAppDotTouch(lp, size));
                overlayHost.addView(dot, lp);
            } catch (Throwable ignore) {
            }
        }
        whiteDot = dot;
        whiteDotAdded = true;
    }

    /** 没有悬浮窗权限时的兜底：球挂在页面最上层 */
    private View.OnTouchListener inAppDotTouch(final FrameLayout.LayoutParams lp, final int size) {
        return new View.OnTouchListener() {
            float downX, downY;
            int startLeft, startTop;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startLeft = lp.leftMargin;
                        startTop = lp.topMargin;
                        moved = false;
                        v.setAlpha(1f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - downX;
                        float my = e.getRawY() - downY;
                        if (Math.abs(mx) > Ui.px(6) || Math.abs(my) > Ui.px(6)) moved = true;
                        lp.leftMargin = (int) Math.max(0, Math.min(Ui.screenW - size, startLeft + mx));
                        lp.topMargin = (int) Math.max(0, Math.min(Ui.screenH - size, startTop + my));
                        v.setLayoutParams(lp);
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        v.setAlpha(0.72f);
                        if (moved) {
                            putInt("whiteDotX", lp.leftMargin);
                            putInt("whiteDotY", lp.topMargin);
                        } else {
                            openDotMenu();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setAlpha(0.72f);
                        return true;
                }
                return false;
            }
        };
    }

    /** 点一下小白点：在页面里就把菜单摆在球边上；在桌面就先把自己叫回来 */
    private void openDotMenu() {
        int x = Ui.screenW - Ui.px(140);
        int y = Math.round(Ui.screenH * 0.70f);
        if (wlpDot != null) {
            x = wlpDot.x;
            y = wlpDot.y;
        } else if (whiteDot != null && whiteDot.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) whiteDot.getLayoutParams();
            x = p.leftMargin;
            y = p.topMargin;
        }
        if (!hasWindowFocus()) {
            try {
                android.content.Intent i = new android.content.Intent(this, MainActivity.class);
                i.setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            } catch (Throwable ignore) {
            }
            final int fx = x;
            final int fy = y;
            if (overlayHost != null) {
                overlayHost.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        showDotMenu(fx, fy);
                    }
                }, 500);
            }
            return;
        }
        showDotMenu(x, y);
    }


    /** 小白点点开后的快捷菜单：清后台 / 回桌面 / 亮度± / 收起 */
    private void showDotMenu(final int dotX, final int dotY) {
        if (shellRoot == null) return;
        View old = overlayHost.findViewWithTag("dotmenu");
        if (old != null) {
            overlayHost.removeView(old);
            return;
        }
        final FrameLayout veil = new FrameLayout(this);
        veil.setTag("dotmenu");
        veil.setBackgroundColor(0x4D000000);
        veil.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    overlayHost.removeView(veil);
                } catch (Throwable ignore) {
                }
            }
        });

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable mb = new GradientDrawable();
        mb.setCornerRadius(Ui.px(20));
        mb.setColor(0xF21B1B24);
        mb.setStroke(Ui.px(1), 0x55A855F7);
        menu.setBackground(mb);
        menu.setPadding(Ui.px(10), Ui.px(10), Ui.px(10), Ui.px(10));

        menu.addView(dotItem("清后台", new Runnable() {
            @Override
            public void run() {
                closeDotMenu();
                runClean();
                toast("正在清理后台…");
            }
        }));
        menu.addView(dotItem("回桌面", new Runnable() {
            @Override
            public void run() {
                closeDotMenu();
                try {
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_MAIN);
                    i.addCategory(android.content.Intent.CATEGORY_HOME);
                    i.setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Throwable ignore) {
                }
            }
        }));
        menu.addView(dotItem("亮一点", new Runnable() {
            @Override
            public void run() {
                closeDotMenu();
                adjustBright(0.12f);
            }
        }));
        menu.addView(dotItem("暗一点", new Runnable() {
            @Override
            public void run() {
                closeDotMenu();
                adjustBright(-0.12f);
            }
        }));
        menu.addView(dotItem("收起小白点", new Runnable() {
            @Override
            public void run() {
                closeDotMenu();
                putBool("whiteDot", false);
                applyWhiteDot();
                toast("小白点已收起，可在高级设置里再打开");
            }
        }));

        int w = Ui.px(320);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(w, -2);
        int right = Math.max(Ui.px(8), Ui.screenW - dotX - w - Ui.px(12));
        int x = dotX - w - Ui.px(14);
        if (x < Ui.px(8)) x = Math.min(Ui.screenW - w - Ui.px(8), dotX + Ui.px(70));
        mlp.leftMargin = Math.max(Ui.px(8), x);
        int menuH = Ui.px(84) * 5 + Ui.px(48);
        int y = dotY + Ui.px(60) - menuH / 2;
        y = Math.max(Ui.px(12), Math.min(Math.max(Ui.px(12), Ui.screenH - menuH - Ui.px(12)), y));
        mlp.topMargin = y;
        veil.addView(menu, mlp);
        overlayHost.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    }

    private void closeDotMenu() {
        if (overlayHost == null) return;
        View old = overlayHost.findViewWithTag("dotmenu");
        if (old != null) {
            try {
                overlayHost.removeView(old);
            } catch (Throwable ignore) {
            }
        }
    }

    private TextView dotItem(String label, final Runnable act) {
        TextView t = Ui.text(this, label, 26, Ui.TEXT, false);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(Ui.px(14));
        d.setColor(0x14FFFFFF);
        t.setBackground(d);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.px(12), 0, Ui.px(12), 0);
        t.setMinHeight(Ui.px(84));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.px(84));
        lp.bottomMargin = Ui.px(8);
        t.setLayoutParams(lp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act.run();
            }
        });
        t.setClickable(true);
        return t;
    }

    /** 窗口亮度：只改本 App 这一层，不用系统权限；拿到 WRITE_SETTINGS 时顺带改系统亮度 */
    private void setWindowBright(float b) {
        try {
            if (android.provider.Settings.System.canWrite(this)) {
                android.provider.Settings.System.putInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                        android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                android.provider.Settings.System.putInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS,
                        Math.max(13, Math.min(255, Math.round(b * 255))));
            }
        } catch (Throwable ignore) {
        }
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = Math.max(0.05f, Math.min(1f, b));
            getWindow().setAttributes(lp);
        } catch (Throwable ignore) {
        }
    }

    private float windowBright() {
        try {
            float b = getWindow().getAttributes().screenBrightness;
            return b < 0f ? 0.6f : b;
        } catch (Throwable e) {
            return 0.6f;
        }
    }

    private void adjustBright(float d) {
        float b = Math.max(0.05f, Math.min(1f, windowBright() + d));
        setWindowBright(b);
        showBrightBar(Math.round(b * 100));
        hideBrightBarLater();
    }

    /** 亮度浮条：屏幕中间一根 260dp 的条 + 百分比 */
    private void showBrightBar(int pct) {
        if (overlayHost == null) return;
        if (brightBar == null || brightBar.getParent() == null) {
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.VERTICAL);
            bar.setGravity(Gravity.CENTER_HORIZONTAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.px(22));
            bg.setColor(0xE61B1B24);
            bg.setStroke(Ui.px(1), 0x55A855F7);
            bar.setBackground(bg);
            bar.setPadding(Ui.px(24), Ui.px(18), Ui.px(24), Ui.px(18));

            TextView tv = Ui.text(this, "亮度 60%", 28, Ui.TEXT, true);
            tv.setTag("t");
            tv.setGravity(Gravity.CENTER);
            bar.addView(tv);

            FrameLayout track = new FrameLayout(this);
            GradientDrawable tb = new GradientDrawable();
            tb.setCornerRadius(Ui.px(6));
            tb.setColor(0x33FFFFFF);
            track.setBackground(tb);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.px(460), Ui.px(12));
            tlp.topMargin = Ui.px(12);
            bar.addView(track, tlp);

            View fill = new View(this);
            GradientDrawable fb = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xFF7A5BE0, 0xFFE070A8});
            fb.setCornerRadius(Ui.px(6));
            fill.setBackground(fb);
            fill.setTag("f");
            track.addView(fill, new FrameLayout.LayoutParams(Ui.px(156), -1));

            brightBar = bar;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.CENTER;
            overlayHost.addView(bar, lp);
        }
        TextView tv = (TextView) brightBar.findViewWithTag("t");
        if (tv != null) tv.setText("亮度 " + pct + "%");
        View fill = brightBar.findViewWithTag("f");
        if (fill != null) {
            float ratio = Math.max(0.02f, Math.min(1f, pct / 100f));
            fill.setLayoutParams(new FrameLayout.LayoutParams((int) (Ui.px(460) * ratio), -1));
        }
        brightBar.setVisibility(View.VISIBLE);
    }

    private void hideBrightBarLater() {
        if (brightBar == null) return;
        brightBar.removeCallbacks(hideBrightR);
        brightBar.postDelayed(hideBrightR, 1600);
    }

    private final Runnable hideBrightR = new Runnable() {
        @Override
        public void run() {
            if (brightBar != null) brightBar.setVisibility(View.GONE);
        }
    };

    private float avgTouchY(MotionEvent e) {
        float s = 0;
        int n = e.getPointerCount();
        for (int i = 0; i < n; i++) s += e.getY(i);
        return n > 0 ? s / n : 0;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        int pc = ev.getPointerCount();
        if (prefBool("tripleBright", true)) {
            if (!tripleOn && act == MotionEvent.ACTION_POINTER_DOWN && pc == 3) {
                tripleOn = true;
                tripleStartY = avgTouchY(ev);
                tripleStartBri = windowBright();
                showBrightBar(Math.round(tripleStartBri * 100));
                hideBrightBarLater();
                // 告诉下面的控件：这次按压作废，别顺手触发点击
                try {
                    MotionEvent c = MotionEvent.obtain(ev);
                    c.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(c);
                    c.recycle();
                } catch (Throwable ignore) {
                }
                return true;
            }
            if (tripleOn) {
                if (act == MotionEvent.ACTION_MOVE) {
                    float dy = avgTouchY(ev) - tripleStartY;
                    float b = tripleStartBri - dy / (Math.max(1, Ui.screenH) * 0.55f);
                    b = Math.max(0.05f, Math.min(1f, b));
                    setWindowBright(b);
                    showBrightBar(Math.round(b * 100));
                    hideBrightBarLater();
                    return true;
                }
                if (act == MotionEvent.ACTION_POINTER_UP) return true;
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    tripleOn = false;
                    hideBrightBarLater();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    // ═════════ M01b · 首次使用的免责声明（v1.9.170） ═════════

    /** 声明是否正挡在主界面：挡着时权限引导 / 更新说明都先不弹，免得盖在它上面 */
    private boolean eulaShowing = false;

    /** 声明正文：这一页和高级设置里的「用户协议」读同一份，保证两处一字不差 */
    private static final String EULA_BODY =
            "1、本软件是给车机用的个性化自启 / 桌面工具，所有功能都由你自行设置。"
                    + "因设置不当（例如把本机不兼容的应用设成开机启动）、与其它软件冲突造成的后果，由使用者自行承担。\n\n"
                    + "2、本软件不收集账号，也不上传你的个人数据；所有配置只存在本机。"
                    + "开机自启、悬浮窗、通知使用权、读取播放器通知里的封面这些系统权限由你决定是否开启；"
                    + "不开时对应功能会不可用或效果缺失，这不算软件故障。\n\n"
                    + "3、本软件内含的图标、字体等素材部分来自互联网，如有版权问题请联系删除。\n\n"
                    + "4、软件按现状提供，不承诺绝对不出错；升级或降级前请先记下自己的配置。\n\n"
                    + "5、点「阅读并同意」即表示你已阅读并接受以上条款；不同意请点「立即退出」。";

    /**
     * 铺一层全屏遮罩 + 居中卡片：标题「免责声明」、五条正文、底部「立即退出 / 阅读并同意」。
     * 主界面在底下已经建好但被这层挡住，同意前点不到任何东西 —— 和参考图那种「先读再进」的流程一致。
     */
    private void showEula() {
        if (eulaShowing || overlayHost == null) return;
        eulaShowing = true;

        final FrameLayout veil = new FrameLayout(this);
        veil.setBackgroundColor(0xF2000000);
        veil.setClickable(true);
        veil.setFocusable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.bgStroke(Ui.DIALOG, 30, Ui.LINE_PURPLE, 1));
        card.setPadding(Ui.px(44), Ui.px(32), Ui.px(44), Ui.px(28));

        TextView title = Ui.text(this, "免责声明", 40, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(title);

        TextView sub = Ui.text(this, "首次使用前请先读完；同意之后不再重复提示", 20, Ui.TEXT_SUB, false);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.marginTop(sub, 8);
        card.addView(sub);

        card.addView(Ui.divider(this));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        TextView body = Ui.text(this, EULA_BODY, 22, 0xFFD7D7E2, false);
        body.setLineSpacing(Ui.px(8), 1.0f);
        sv.addView(body);
        card.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        card.addView(Ui.divider(this));

        LinearLayout btnRow = Ui.row(this);
        btnRow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);

        Button quit = Ui.button(this, "立即退出", false);
        Button agree = Ui.button(this, "阅读并同意", true);
        btnRow.addView(quit);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.leftMargin = Ui.px(16);
        btnRow.addView(agree, gap);
        card.addView(btnRow, new LinearLayout.LayoutParams(-1, -2));

        quit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 不同意就退出，什么都不写：下次打开还会先弹这一页
                // 先把桌面那排律动条收掉，别让一个没同意的软件还浮在桌面上
                MusicWaveOverlay.hide();
                finishAffinity();
            }
        });

        agree.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Dlg.confirm(MainActivity.this, "提示", "确认同意此协议开始使用本软件？", "确定", "取消",
                        new Dlg.OnAct() {
                            @Override
                            public void on() {
                                cfg.agreed = true;
                                cfg.save(MainActivity.this);
                                eulaShowing = false;
                                try {
                                    overlayHost.removeView(veil);
                                } catch (Throwable ignore) {
                                }
                                toast("已同意，之后不再提示");
                                maybeShowUpdateNote();
                            }
                        });
            }
        });

        int cw = Math.min(Ui.px(1000), (int) (Ui.screenW * 0.68f));
        int ch = Math.min(Ui.px(670), (int) (Ui.screenH * 0.86f));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cw, ch);
        cp.gravity = Gravity.CENTER;
        veil.addView(card, cp);
        overlayHost.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    }

    /* ============ 侧边栏尺寸规范（设计单位，随屏幕等比缩放） ============
     * 形态：极简悬浮导轨（Icon-only），一块圆角面板浮在页面底色上
     * 留白：导轨左右各 SIDE_PAD，导轨与内容区之间再留 GAP_RAIL
     * 圆角：导轨 R_RAIL = 30，图标按钮正圆（radius 给 999）
     * 间距：组内 GAP_IN = 12，组间 GAP_OUT = 26（组间恒大于组内）
     * 尺寸：行高 ROW_H，图标圆 BUTTON_D
     */
    private static final float SIDE_PAD = 12;      // 导轨左右留白
    private static final float GAP_IN = 10;        // 同组条目间距
    private static final float GAP_OUT = 26;       // 组与组之间
    private static final float R_RAIL = 28;        // 导轨圆角
    private static final float ROW_H = 56;         // 导航行高
    private static final float BUTTON_D = 34;      // 线条图标边长

    /** 左侧导航栏：悬浮导轨 = 品牌圆标 + 6 个图标按钮 + 底部版本 */
    private View buildSidebar() {
        final boolean p = Ui.portrait;

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Ui.BG);
        outer.setPadding(Ui.px(p ? 8 : 20), Ui.px(p ? 16 : 24), Ui.px(p ? 8 : 20), Ui.px(p ? 16 : 24));
        outer.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(p ? 186 : 292), -1));

        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        // 侧栏属于「操作区」：玻璃态也保持 95% 不透明，导航区域不做过度透明（v1.9.173 材质规范）
        android.graphics.drawable.Drawable railBg = Skin.surface(Skin.KIND_BAR, R_RAIL, false);
        rail.setBackground(railBg != null ? railBg : Ui.bgStroke(Ui.SIDE, R_RAIL, Ui.LINE, 1));
        rail.setPadding(Ui.px(10), Ui.px(20), Ui.px(10), Ui.px(18));
        Ui.shadow(rail, railBg != null ? Skin.elevation(Skin.KIND_BAR) : 12);
        outer.addView(rail, new LinearLayout.LayoutParams(-1, -1));

        // —— 品牌：紫青渐变方块 + 白色细线闪电（线稿更克制，不再是一块实心白） ——
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(Ui.gradDiag(new int[]{0xFF5B4AC8, 0xFF2A7E96}, 18));
        Ui.shadow(logoBox, 10);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.px(54), Ui.px(54));
        llp.bottomMargin = Ui.px(p ? 14 : 16);
        logoBox.setLayoutParams(llp);
        // v1.9.153：方块里放一个白色「赤」字，比那颗挤在一起的线稿闪电干净，也认得出是谁
        TextView mark = Ui.text(this, "赤", p ? 24 : 28, 0xFFFFFFFF, true);
        mark.setGravity(Gravity.CENTER);
        mark.setSingleLine(true);
        mark.setIncludeFontPadding(false);
        logoBox.addView(mark, new FrameLayout.LayoutParams(-1, -1));
        rail.addView(logoBox);

        // —— 导航组：外层 FrameLayout，选中高亮块在图标背后滑动 ——
        navRowPx = Ui.px(ROW_H);
        navGapPx = Ui.px(GAP_IN);
        navPillIdx = -1;

        FrameLayout navBox = new FrameLayout(this);
        // v1.9.153：导航组改为吃掉中段全部剩余高度 —— 六项均匀分摊，
        // 把以前压在菜单下面的那片空白变成行间距，行高变大、盲点热区也变大
        navBox.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));

        navPill = new View(this);
        navPill.setBackground(Ui.gradPill(Ui.GRAD_PRIMARY));
        Ui.shadow(navPill, 14);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, Ui.px(52));
        plp.gravity = Gravity.TOP;
        navBox.addView(navPill, plp);

        LinearLayout navCol = new LinearLayout(this);
        navCol.setOrientation(LinearLayout.VERTICAL);
        navCol.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        // 层级要比背后那块高亮胶囊高，否则选中项的图标会被胶囊盖住（elevation 会改变绘制顺序）
        navCol.setElevation(Ui.px(16));
        for (int i = 0; i < TABS.length; i++) {
            navCol.addView(navItem(i));
        }
        navBox.addView(navCol);
        rail.addView(navBox);

        // —— 中段不再留空（v1.9.153）：导航组已经按权重铺满，这里不放弹性空白 ——

        // —— 底部身份卡（v1.9.153 重做）：比侧栏底色亮一档、细边框、星标居中，
        //    版本与平台压到最底一行小灰字，不再用抢眼的紫色胶囊 ——
        LinearLayout brandCard = new LinearLayout(this);
        brandCard.setOrientation(LinearLayout.VERTICAL);
        brandCard.setGravity(Gravity.CENTER_HORIZONTAL);
        brandCard.setBackground(Ui.bgStroke(0xFF1D1D27, 20, 0xFF2B2B38, 1));
        brandCard.setPadding(Ui.px(p ? 12 : 14), Ui.px(p ? 14 : 16),
                Ui.px(p ? 12 : 14), Ui.px(p ? 12 : 14));
        Ui.shadow(brandCard, 10);
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(-1, p ? -2 : Ui.px(94));
        bclp.topMargin = Ui.px(p ? 10 : 12);
        brandCard.setLayoutParams(bclp);

        // v1.9.162：去掉中间那句「开机一把过」，卡只留一个名字 —— 侧栏底部不再抢空间
        View topSpace = new View(this);
        topSpace.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        brandCard.addView(topSpace);

        TextView brandName = Ui.text(this, "赤兔自启", p ? 17 : 20, Ui.TEXT, true);
        brandName.setGravity(Gravity.CENTER);
        brandName.setSingleLine(true);
        brandCard.addView(brandName);

        View botSpace = new View(this);
        botSpace.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        brandCard.addView(botSpace);

        // v1.9.174：版本号要在侧栏一眼看得见 —— 去掉后面「· x86 / ARM」那截，字号 10→14、颜色提亮
        TextView brandVer = Ui.text(this, "v" + BuildConfig.VERSION_NAME, p ? 13 : 15, 0xFFCFCFDE, false);
        brandVer.setGravity(Gravity.CENTER);
        brandVer.setSingleLine(true);
        brandCard.addView(brandVer);
        rail.addView(brandCard);

        // v1.9.165：检查更新单独拎出来，挂在身份卡正下面（原来压在高级设置页底部）
        rail.addView(buildSideUpdateEntry());

        // 导航行高是权重分出来的，布局完才量得到：量到之后把高亮胶囊调到同样的高度
        rail.post(new Runnable() {
            @Override
            public void run() {
                if (navItems.isEmpty()) return;
                navItemHPx = navItems.get(0).getHeight();
                if (navItemHPx <= 0) return;
                FrameLayout.LayoutParams plp2 = (FrameLayout.LayoutParams) navPill.getLayoutParams();
                plp2.height = Math.max(Ui.px(44), navItemHPx - Ui.px(10));
                navPill.setLayoutParams(plp2);
                navPillIdx = -1;
                moveNavPill(navPosOf(currentTab));
            }
        });
        return outer;

    }

    /** 内容区顶栏：当前页名称 + 时钟 chip + 权限 chip（贴在页面底色上，不再单独铺一条色带） */
    private View buildTopBar() {
        final boolean p = Ui.portrait;
        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.BG);
        bar.setPadding(Ui.px(p ? 14 : 28), Ui.px(p ? 14 : 22), Ui.px(p ? 14 : 26), Ui.px(p ? 8 : 12));
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.px(p ? 96 : 108)));

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);
        tb.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        pageTitle = Ui.text(this, TABS[0], p ? 30 : 36, Ui.TEXT, true);
        pageTitle.setSingleLine(true);
        pageTitle.setEllipsize(TextUtils.TruncateAt.END);
        tb.addView(pageTitle);
        pageSub = Ui.text(this, "", p ? 21 : 22, Ui.TEXT_SUB, false);
        if (p) {
            // 竖屏宽度紧，副标题允许两行，别切成「……在…」
            pageSub.setMaxLines(2);
            pageSub.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            pageSub.setSingleLine(true);
            pageSub.setEllipsize(TextUtils.TruncateAt.END);
        }
        Ui.marginTop(pageSub, 7);
        tb.addView(pageSub);
        bar.addView(tb);

        clockView = Ui.text(this, "", p ? 17 : 17, Ui.TEXT_SUB, false);
        clockView.setGravity(Gravity.CENTER);
        clockView.setPadding(Ui.px(18), Ui.px(9), Ui.px(18), Ui.px(9));
        clockView.setBackground(Ui.pill(Ui.CARD, Ui.LINE));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.rightMargin = Ui.px(p ? 8 : 14);
        clockView.setLayoutParams(clp);
        bar.addView(clockView);

        bar.addView(badge());
        return bar;
    }

    /** 一个侧边栏条目：细线条图标 + 全称文字（选中态由背后那块渐变胶囊负责）
     *  @param pos 侧栏里的第几位（0 起），对应页面索引要过 NAV_ORDER 换算 */
    private View navItem(final int pos) {
        final boolean p = Ui.portrait;
        final int idx = NAV_ORDER[pos];

        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setTag(pos);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        item.setLayoutParams(lp);
        item.setPadding(Ui.px(10), 0, Ui.px(8), 0);

        NavIcon icon = new NavIcon(this, NAV_ICON_TYPE[idx]);
        icon.setIconColor(0xFFA6A6B8);
        icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(BUTTON_D), Ui.px(BUTTON_D)));
        item.addView(icon);

        TextView label = Ui.text(this, p ? NAV_SHORT[idx] : TABS[idx], p ? 22 : 26, 0xFFB9B9C8, true);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1f);
        llp.leftMargin = Ui.px(10);
        label.setLayoutParams(llp);
        item.addView(label);

        item.setBackground(Ui.bg(0x00000000, 999));
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTab(idx);
            }
        });
        Ui.press(item);
        navItems.add(item);
        return item;
    }

    /** 页面索引 → 侧栏位置（NAV_ORDER 的反查，找不到时回落到 0） */
    private int navPosOf(int tab) {
        for (int i = 0; i < NAV_ORDER.length; i++) {
            if (NAV_ORDER[i] == tab) return i;
        }
        return 0;
    }

    /** 根据 currentTab 刷新侧边栏选中态：选中行沉到渐变胶囊里，图标与全称一起提亮 */
    private void refreshNav() {
        for (int i = 0; i < navItems.size(); i++) {
            LinearLayout item = navItems.get(i);
            boolean on = NAV_ORDER[i] == currentTab;
            NavIcon icon = (NavIcon) item.getChildAt(0);
            TextView label = (TextView) item.getChildAt(1);
            icon.setIconColor(on ? 0xFFFFFFFF : 0xFFA6A6B8);
            icon.setAlpha(on ? 1f : 0.92f);
            label.setTextColor(on ? 0xFFFFFFFF : 0xFFB9B9C8);
            label.setTypeface(on ? Fonts.bold() : Fonts.regular());
        }
        moveNavPill(navPosOf(currentTab));
        if (pageTitle != null) {
            pageTitle.setText(TABS[currentTab]);
        }
        if (pageSub != null) {
            pageSub.setText(PAGE_SUB[currentTab]);
        }
    }

    private int navPillY(int idx) {
        // v1.9.153：行高由权重均分，量到实测高度后按它定位；量不到之前先用老的行高兜底
        if (navItemHPx > 0) return idx * navItemHPx + Ui.px(5);
        return idx * (navRowPx + navGapPx) + Ui.px((56 - 52) / 2f);
    }

    /**
     * 高亮块动效（对齐 AGENTS.md 的动效规范）：
     * 同分组内切换 → 200ms 平滑滑动；跨分组切换 → 80ms 淡出 + 换位 + 80ms 淡入，
     * 不做长距离滑动扫过无关菜单项。首次布局直接落位，不播动画。
     * @param idx 侧栏位置（0 起，已按 NAV_ORDER 换算过）
     */
    private void moveNavPill(int idx) {
        if (navPill == null) {
            navPillIdx = idx;
            return;
        }
        final int target = navPillY(idx);
        final int from = navPillIdx;
        navPill.animate().cancel();
        if (from < 0 || from == idx) {
            navPill.setY(target);
            navPill.setAlpha(1f);
            navPillIdx = idx;
            return;
        }
        boolean sameGroup = NAV_GROUP[NAV_ORDER[from]] == NAV_GROUP[NAV_ORDER[idx]];
        navPillIdx = idx;
        if (sameGroup) {
            Logger.i("侧栏高亮: 组内滑动 " + TABS[NAV_ORDER[from]] + " → " + TABS[NAV_ORDER[idx]] + "（200ms）");
            navPill.animate().y(target).alpha(1f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            Logger.i("侧栏高亮: 跨组淡入淡出 " + TABS[NAV_ORDER[from]] + " → " + TABS[NAV_ORDER[idx]] + "（80+80ms）");
            navPill.animate().alpha(0f).setDuration(80)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            navPill.setY(target);
                            navPill.animate().alpha(1f).setDuration(80)
                                    .setInterpolator(new DecelerateInterpolator()).start();
                        }
                    }).start();
        }
    }

    private View badge() {
        boolean p = Ui.portrait;
        TextView b = Ui.text(this, "● 普通权限", p ? 16 : 18, Ui.CYAN, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(p ? 14 : 16), Ui.px(9), Ui.px(p ? 14 : 18), Ui.px(9));
        b.setBackground(Ui.pill(Ui.CARD, Ui.LINE));
        return b;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 屏幕旋转 / 分屏变化：重新计算缩放系数并重建外壳，保留当前页签
        Ui.init(this);
        Fonts.init(this);
        buildShell();
        if (currentTab >= 0 && currentTab < TABS.length) {
            showTab(currentTab);
        }
    }

    private void startClock() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (clockView != null) {
                    // 竖屏顶栏宽度紧，只留「时:分」，否则标题会被挤成省略号
                    clockView.setText(DateFormat.format(Ui.portrait ? "HH:mm" : "yyyy-MM-dd  HH:mm:ss",
                            System.currentTimeMillis()));
                }
                ui.postDelayed(this, 1000);
            }
        });
    }

    private void showTab(int idx) {
        currentTab = idx;
        CrashGuard.lastTab = idx;
        refreshNav();
        // 先收键盘、清焦点：直接 removeAllViews 有输入框拿焦点时，部分 ROM 会焦点递归崩掉
        try {
            View cf = getCurrentFocus();
            if (cf != null) cf.clearFocus();
            if (contentBox != null) contentBox.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && contentBox != null) imm.hideSoftInputFromWindow(contentBox.getWindowToken(), 0);
        } catch (Throwable ignore) {
        }
        contentBox.removeAllViews();
        View page;
        switch (idx) {
            case 1:
                page = buildMemPage();
                break;
            case 2:
                // v1.9.231：进快捷应用页才扫全机应用列表
                if (!appsLoaded) loadApps(null);
                page = buildQuickApps();
                break;
            case 3:
                page = buildSettings();
                break;
            case 4:
                page = buildLogs();
                break;
            case 5:
                page = buildNetStore();
                break;
            case 6:
                page = buildWavePage();
                break;
            default:
                // v1.9.231：首页要显应用名和图标，第一次进来时才扫全机应用
                if (!appsLoaded) loadApps(null);
                page = buildItems();
                break;
        }
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(page, new FrameLayout.LayoutParams(-1, -2));
        contentBox.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        contentSv = sv;
        Fonts.apply(sv);

        // 切页时内容区淡入 + 轻微上移，别硬切
        sv.setAlpha(0f);
        sv.setTranslationY(Ui.px(14));
        sv.animate().alpha(1f).translationY(0)
                .setDuration(210)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .start();
    }

    // ═════════ M02 · 总控台：试跑 / 选任务 / 更新提示 ═════════

    /** 高级设置里的「自检与调试」一段：手动触发 + 权限自检 + 实际执行序列预览 */
    private LinearLayout buildDebugAndCheck() {
        LinearLayout page = page();

        LinearLayout c1 = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));
        c1.addView(Ui.text(this, "手动触发一次", 30, Ui.TEXT, true));
        TextView dd = Ui.text(this, "两个按钮跑的是同一套服务，只是触发来源不同，用来马上验证开机流程对不对。", 22, 0xFFB9B9C8, false);
        Ui.marginTop(dd, 8);
        c1.addView(dd);

        LinearLayout btns = Ui.row(this);
        btns.setOrientation(Ui.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
        blp.topMargin = Ui.px(14);
        Button sim = Ui.button(this, Ui.portrait ? "模拟开机启动" : "模拟开机启动（调试用）", true);
        sim.setLayoutParams(blp);
        sim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startBootService(true);
            }
        });
        btns.addView(sim);

        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
        blp2.topMargin = Ui.px(14);
        if (!Ui.portrait) blp2.leftMargin = Ui.px(16);
        Button real = Ui.button(this, Ui.portrait ? "立即执行一次" : "立即执行一次（真实流程）", false);
        real.setLayoutParams(blp2);
        real.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 总开关关着的时候服务会直接跳过，点按钮看起来毫无反应，这里先说清楚
                if (!cfg.enabled) {
                    toast("总开关现在是关的，先回「开机启动」页打开开机自启总开关");
                    return;
                }
                startBootService(false);
            }
        });
        btns.addView(real);
        c1.addView(btns);

        // 状态卡片
        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(18);
        c2.setLayoutParams(c2lp);
        page.addView(c2);
        c2.addView(Ui.text(this, "权限与自检", 30, Ui.TEXT, true));
        c2.addView(Ui.divider(this));
        c2.addView(statusRow("开机广播接收", "已注册（普通开机 + 快速开机）", Ui.OK, null));
        c2.addView(statusRow("开机自启白名单", bootAutoStartMarked() ? "已引导过（建议在系统里再核一眼）" : "未确认（系统可能拦后台自启）",
                bootAutoStartMarked() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        openAutoStartSettings();
                    }
                }));
        c2.addView(statusRow("悬浮窗权限", hasOverlay() ? "已授权" : "未授权（后台拉起应用更容易成功）",
                hasOverlay() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        requestOverlay();
                    }
                }));
        c2.addView(statusRow("电池优化白名单", isIgnoringBattery() ? "已加入" : "未加入（建议加入，避免服务被冻结）",
                isIgnoringBattery() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        requestIgnoreBattery();
                    }
                }));
        c2.addView(statusRow("通知权限", notificationsOn() ? "已开启" : "未开启（前台服务需要通知）",
                notificationsOn() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        openNotificationSettings();
                    }
                }));
        // v1.9.38：USB 调试（ADB）开关 —— 只能读状态 + 一键跳开发者选项，第三方 App 改不了它
        c2.addView(statusRow("USB 调试（ADB）", adbEnabled() ? "已开启（能装包、能抓日志）" : "未开启（装包 / 调试都要它）",
                adbEnabled() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        showAdbDialog();
                    }
                }));

        // 无障碍服务已挪到本页最上面（v1.9.55），这里不再重复放

        // 已选启动项摘要
        LinearLayout c3 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c3lp = new LinearLayout.LayoutParams(-1, -2);
        c3lp.topMargin = Ui.px(18);
        c3.setLayoutParams(c3lp);
        page.addView(c3);
        List<Config.Item> plan = cfg.activePlan();
        c3.addView(Ui.text(this, "开机实际执行的序列（共 " + plan.size() + " 项）", 30, Ui.TEXT, true));
        c3.addView(Ui.divider(this));
        if (plan.isEmpty()) {
            c3.addView(Ui.text(this, "还没有编排步骤，回「开机启动」页点「＋ 添加一步」。", 22, Ui.TEXT_SUB, false));
        } else {
            int idx = 1;
            int t = 0;
            int appSteps = 0;
            for (Config.Item it : plan) {
                String txt;
                if (it.type == Config.TYPE_APP) {
                    txt = idx + ".  " + it.label + "    +" + it.delaySec + " 秒";
                    appSteps++;
                } else if (it.type == Config.TYPE_HOME) {
                    txt = idx + ".  返回桌面";
                } else {
                    txt = idx + ".  " + Config.itemTitle(it)
                            + (it.delaySec > 0 ? "    +" + it.delaySec + " 秒" : "");
                }
                TextView line = Ui.text(this, txt, 22, Ui.TEXT, false);
                line.setPadding(0, Ui.px(8), 0, Ui.px(8));
                c3.addView(line);
                idx++;
                t += it.delaySec;
            }
            c3.addView(Ui.text(this, "预计最后一步执行时间：开机后约 "
                    + (cfg.globalDelaySec + t + cfg.launchGapSec * Math.max(0, appSteps - 1)) + " 秒", 17, Ui.TEXT_SUB, false));
        }
        return page;
    }

    /** 高级设置：原来分散在总控台 / 内存清理 / 关于页的东西，按组全部收进这一页 */
    private LinearLayout buildSettings() {
        LinearLayout page = page();

        // ⓪ 快捷手势（v1.9.239）：小白点 + 三指调亮度，车机上最常用的两个手势，放最上面
        page.addView(sectionLabel("快捷手势"));
        page.addView(buildGestureCard());

        // ① 无障碍服务（v1.9.55 置顶）：动作清单里的返回键 / 最近任务 / 通知栏都靠它，最常用的开关放最上面
        page.addView(sectionLabel("无障碍服务"));
        page.addView(buildA11yTopCard());

        // ①.5 界面皮肤（v1.9.172）：磨砂玻璃 / 毛玻璃 / 主按钮柔光，改完当场生效
        page.addView(sectionLabel("界面皮肤"));
        page.addView(buildSkinCard());

        // ② 打开软件自动执行（v1.9.63 提到第 2 项）：点开桌面图标就要跑的那一套，比开机参数更常用
        page.addView(sectionLabel("打开软件自动执行"));
        page.addView(buildAppOpenCard());

        // ③ 开机自启：总开关 + 全部时间参数 + 附加动作（原来散成 3 张卡，v1.9.49 合成 2 张）
        page.addView(sectionLabel("开机自启与延时"));
        page.addView(buildAdvanced());

        // ④ 自检：手动触发 + 权限状态 + 执行序列
        page.addView(sectionLabel("自检与调试"));
        page.addView(buildDebugAndCheck());

        // ⑤ 厂商入口：工程模式 / 图库 / 记录仪 等原厂页直达
        page.addView(sectionLabel("车机厂商入口"));
        buildVendorPage(page);

        // ⑥ 设备信息与备份
        page.addView(sectionLabel("设备与备份"));
        page.addView(buildAbout());

        // ⑦ 版本与更新：v1.9.165 从这一页拎走，挂到侧栏底部「赤兔自启」卡下面
        autoUpdateCheck();   // v1.9.161：进这一页才顺手查一次，12 小时内不重复查
        return page;
    }

    /**
     * v1.9.172：界面皮肤。
     * 三样：磨砂玻璃卡 / 毛玻璃卡（两者互斥）、主按钮柔光。
     * 开关形态只留胶囊，另外两种试过就撤了。
     */
    private LinearLayout buildSkinCard() {
        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        c.addView(Ui.text(this, "卡片 / 主按钮", 28, Ui.TEXT, true));
        TextView sub = Ui.text(this, "卡片底和主按钮的样式，勾上当场生效。默认还是原来那张不透明深灰卡，三个卡面只能挑一个", 21, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 6);
        c.addView(sub);

        c.addView(toggle("磨砂玻璃卡片",
                "半透深色底 + 顶部一道柔光 + 斜向反光，几乎不带颜色，最贴近原来那张灰卡的观感",
                cfg.skinGlass, new OnToggle() {
                    @Override
                    public void onToggle(boolean v) {
                        cfg.skinGlass = v;
                        if (v) { cfg.skinFrost = false; cfg.skinLiquid = false; }   // 三个卡面互斥
                        save();
                        Skin.apply(cfg);
                        rebuildSettings();
                    }
                }));
        c.addView(toggle("毛玻璃卡片",
                "冷蓝紫雾面 + 两团环境光斑 + 细颗粒 + 冷白亮边，雾感是静态画出来的，不掉帧",
                cfg.skinFrost, new OnToggle() {
                    @Override
                    public void onToggle(boolean v) {
                        cfg.skinFrost = v;
                        if (v) { cfg.skinGlass = false; cfg.skinLiquid = false; }
                        save();
                        Skin.apply(cfg);
                        rebuildSettings();
                    }
                }));
        c.addView(toggle("液态玻璃卡片",
                "卡面像压着一层液体：顶部一道液面高光、两侧各一道折射亮带、底部一层厚度阴影，外亮内暗描边锁边；只作用于卡片，不做流动动效",
                cfg.skinLiquid, new OnToggle() {
                    @Override
                    public void onToggle(boolean v) {
                        cfg.skinLiquid = v;
                        if (v) { cfg.skinGlass = false; cfg.skinFrost = false; }
                        save();
                        Skin.apply(cfg);
                        rebuildSettings();
                    }
                }));

        c.addView(Ui.divider(this));
        c.addView(toggle("主按钮柔光",
                "主按钮外面套两圈紫粉光晕，按钮本体往内收一点；次要按钮不动",
                cfg.skinGlow, new OnToggle() {
                    @Override
                    public void onToggle(boolean v) {
                        cfg.skinGlow = v;
                        save();
                        Skin.apply(cfg);
                        rebuildSettings();
                    }
                }));

        LinearLayout brow = Ui.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.px(16);
        c.addView(brow, blp);
        Button pb = Ui.button(this, "主按钮预览", true);
        pb.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(300), Ui.px(76)));
        brow.addView(pb);
        Button sb = Ui.button(this, "次按钮对照", false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.px(320), Ui.px(76));
        slp.leftMargin = Ui.px(16);
        sb.setLayoutParams(slp);
        brow.addView(sb);
        return c;
    }

    /** 换皮肤后重建高级设置页（要在回调之后发，免得把正在点的控件从树上拆掉） */
    private void rebuildSettings() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                showTab(3);
            }
        });
    }

    /** v1.9.161：打开高级设置时静默查一次更新（12 小时一次），结果记进配置下次显示 */
    private void autoUpdateCheck() {
        long now = System.currentTimeMillis();
        if (now - cfg.updateCheckedAt < 12L * 3600L * 1000L) return;
        cfg.updateCheckedAt = now;
        save();
        Updater.check(this, new Updater.Cb() {
            @Override
            public void done(Updater.Info info) {
                boolean has = info.version != null && !info.version.isEmpty()
                        && Updater.newer(info.version, BuildConfig.VERSION_NAME);
                String old = cfg.updateNewest == null ? "" : cfg.updateNewest;
                cfg.updateNewest = has ? info.version : "";
                if (has) {
                    save();
                    toast("发现新版本 v" + info.version + "，高级设置里点「检查更新」就能直接升级");
                } else if (!old.isEmpty()) {
                    save();
                }
                Logger.i("更新检查（自动）：本地 " + BuildConfig.VERSION_NAME
                        + " / 线上 " + (info.version.isEmpty() ? "取不到" : info.version)
                        + " / " + (has ? "有新版" : "已最新") + " / " + info.source);
            }
        });
    }

    /** v1.9.165：检查更新从高级设置页底拎出来，单独挂在侧栏「赤兔自启」身份卡下面 ——
      * 按钮上就是它干的事，点一下开窗并立刻查；查到新版文字变「升级到 vX」 */
    private TextView sideUpdateBtn;

    private View buildSideUpdateEntry() {
        final boolean p = Ui.portrait;
        boolean hasHint = cfg.updateNewest != null && !cfg.updateNewest.isEmpty()
                && Updater.newer(cfg.updateNewest, BuildConfig.VERSION_NAME);

        sideUpdateBtn = Ui.text(this, hasHint ? "升级到 v" + cfg.updateNewest : "检查更新",
                p ? 15 : 17, hasHint ? 0xFF211E14 : 0xFFE7DCFF, true);
        sideUpdateBtn.setGravity(Gravity.CENTER);
        sideUpdateBtn.setSingleLine(true);
        sideUpdateBtn.setBackground(Ui.pill(hasHint ? 0xFFE9C46A : 0x1F8B5CF6,
                hasHint ? 0x00FFFFFF : 0x598B5CF6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.px(p ? 38 : 46));
        lp.topMargin = Ui.px(8);
        sideUpdateBtn.setLayoutParams(lp);
        sideUpdateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUpdateWindow(true);
            }
        });
        return sideUpdateBtn;
    }

    /** 查完更新后，侧栏那个按钮的文字与配色跟着变，不用重启应用 */
    private void updateSideUpdateBtn() {
        if (sideUpdateBtn == null) return;
        final boolean p = Ui.portrait;
        boolean hasHint = cfg.updateNewest != null && !cfg.updateNewest.isEmpty()
                && Updater.newer(cfg.updateNewest, BuildConfig.VERSION_NAME);
        sideUpdateBtn.setText(hasHint ? "升级到 v" + cfg.updateNewest : "检查更新");
        sideUpdateBtn.setTextColor(hasHint ? 0xFF211E14 : 0xFFE7DCFF);
        sideUpdateBtn.setBackground(Ui.pill(hasHint ? 0xFFE9C46A : 0x1F8B5CF6,
                hasHint ? 0x00FFFFFF : 0x598B5CF6));
    }

    private android.app.Dialog updateWin;
    private LinearLayout updateWinBody;

    /** v1.9.162：版本与更新窗口 —— 当前版本、说明、检查按钮都在里面，查完就地出结果
     *  v1.9.164：autoCheck=true 时窗口一出来就自己查，省掉「打开 → 再点检查更新」那一步 */
    private void showUpdateWindow() {
        showUpdateWindow(false);
    }

    private void showUpdateWindow(final boolean autoCheck) {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.px(34), Ui.px(30), Ui.px(34), Ui.px(26));
        wrap.setBackground(Ui.bgStroke(0xF214141C, 22, 0x33FFFFFF, 1));
        wrap.setMinimumHeight(Ui.px(240));

        updateWinBody = new LinearLayout(this);
        updateWinBody.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(updateWinBody);
        updateWin = d;

        if (autoCheck) {
            renderChecking();
        } else {
            renderUpdateWin(null);
        }

        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.62f), -2);
            w.setGravity(Gravity.CENTER);
        }
        d.show();
        if (autoCheck) checkUpdateInWin(null);
    }

    /** v1.9.164：进窗口即查时的过场 —— 标题直接写「正在检查更新」，下面一个按不动的按钮 */
    private void renderChecking() {
        if (updateWinBody == null) return;
        updateWinBody.removeAllViews();
        updateWinBody.addView(Ui.text(this, "正在检查更新", 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, "先问 GitHub 要最新版本号，取不到就换备用线路",
                19, 0xFF9A9AAB, false);
        Ui.marginTop(sub, 6);
        updateWinBody.addView(sub);

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.px(20);
        TextView wait = decoBtn("检查中…", 0x1FFFFFFF, 0x33FFFFFF, 0xFF9A9AAB,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                    }
                });
        wait.setEnabled(false);
        bar.addView(wait);
        bar.addView(decoBtn("关闭", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateWin != null) updateWin.dismiss();
            }
        }));
        updateWinBody.addView(bar, blp);
    }

    /** info 为空 = 还没查（初始态）；有值 = 当场查回来的结果 */
    private void renderUpdateWin(Updater.Info info) {
        if (updateWinBody == null) return;
        // v1.9.163：这一版正在应用内下载 / 已下好 / 下失败了，窗口就地切成下载界面，不再弹通知栏
        if (info != null && dlInfo != null && dlState != 0
                && info.version != null && info.version.equals(dlInfo.version)) {
            if (dlState == 1) {
                renderDlRunning(dlInfo);
                return;
            }
            if (dlState == 2) {
                renderDlDone(dlInfo);
                return;
            }
            renderDlFailed(dlInfo);
            return;
        }
        updateWinBody.removeAllViews();

        final boolean hasNew = info != null && info.version != null && !info.version.isEmpty()
                && Updater.newer(info.version, BuildConfig.VERSION_NAME);
        final boolean failed = info != null && (info.version == null || info.version.isEmpty());

        String title;
        String sub;
        if (info == null) {
            title = "版本与更新";
            sub = "赤兔自启 v" + BuildConfig.VERSION_NAME;
        } else if (failed) {
            title = "检查更新失败";
            sub = info.error;
        } else if (hasNew) {
            title = "发现新版本 v" + info.version;
            sub = "当前 v" + BuildConfig.VERSION_NAME + " → 可升级到 v" + info.version
                    + (info.source.isEmpty() ? "" : " · 来源 " + info.source);
        } else {
            title = "已是最新 v" + BuildConfig.VERSION_NAME;
            sub = "当前 v" + BuildConfig.VERSION_NAME + (info.source.isEmpty() ? "" : " · 来源 " + info.source);
        }

        updateWinBody.addView(Ui.text(this, title, 30, Ui.TEXT, true));
        TextView subTv = Ui.text(this, sub, 19, failed ? 0xFFE38B8B : 0xFFB9B9C8, false);
        Ui.marginTop(subTv, 6);
        updateWinBody.addView(subTv);

        if (info == null) {
            TextView desc = Ui.text(this, "发布在 GitHub 与蓝奏云。检查更新只读公开的版本号，"
                    + "不需要登录，也不上传设备数据；一条线路不通会自动换备用线路。",
                    19, 0xFF9A9AAB, false);
            desc.setLineSpacing(Ui.px(6), 1f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
            dlp.topMargin = Ui.px(14);
            updateWinBody.addView(desc, dlp);

            boolean hint = cfg.updateNewest != null && !cfg.updateNewest.isEmpty()
                    && Updater.newer(cfg.updateNewest, BuildConfig.VERSION_NAME);
            TextView st = Ui.text(this, hint
                            ? "上次自动检查发现 v" + cfg.updateNewest + "，点「下载并安装」直接升级"
                            : "还没查过更新，点下面查一下",
                    19, hint ? 0xFFE9C46A : 0xFF6E6E80, false);
            Ui.marginTop(st, 12);
            updateWinBody.addView(st);
        }

        if (hasNew && info.notes != null && !info.notes.isEmpty()) {
            TextView body = Ui.text(this, trim(info.notes, 900), 19, 0xFFC9C9D6, false);
            body.setLineSpacing(Ui.px(5), 1f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = Ui.px(14);
            updateWinBody.addView(body, blp);
        }

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
        blp2.topMargin = Ui.px(20);
        if (info == null) {
            final TextView check = decoBtn("检查更新", 0x338B5CF6, 0xFF8B5CF6, 0xFFE7DCFF,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            checkUpdateInWin((TextView) v);
                        }
                    });
            bar.addView(check);
        } else if (failed) {
            bar.addView(decoBtn("打开下载页", 0x1F8B5CF6, 0x598B5CF6, 0xFFC9B6FF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(Updater.PAGE);
                }
            }));
            final TextView again = decoBtn("再查一次", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            checkUpdateInWin((TextView) v);
                        }
                    });
            bar.addView(again);
        } else if (hasNew) {
            bar.addView(decoBtn("下载并安装", 0x338B5CF6, 0xFF8B5CF6, 0xFFE7DCFF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startInAppDownload(info);
                }
            }));
            final String lz = info.lanzou != null && !info.lanzou.isEmpty() ? info.lanzou : Updater.LANZOU_HOME;
            bar.addView(decoBtn("蓝奏备用", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(lz);
                }
            }));
        } else {
            bar.addView(decoBtn("打开下载页", 0x1F8B5CF6, 0x598B5CF6, 0xFFC9B6FF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(Updater.PAGE);
                }
            }));
            final TextView again = decoBtn("再查一次", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            checkUpdateInWin((TextView) v);
                        }
                    });
            bar.addView(again);
        }
        bar.addView(decoBtn("关闭", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateWin != null) updateWin.dismiss();
            }
        }));
        updateWinBody.addView(bar, blp2);
    }

    /** 窗口里的检查：查完就地重绘这一页，结果同时写进配置，下次进设置页仍能看到
     *  v1.9.164：btn 为 null 表示从入口一进来就自动查，用「正在检查更新」过场代替按钮置灰 */
    private void checkUpdateInWin(final TextView btn) {
        if (btn != null) {
            btn.setEnabled(false);
            btn.setText("检查中…");
        } else {
            renderChecking();
        }
        Updater.check(this, new Updater.Cb() {
            @Override
            public void done(Updater.Info info) {
                boolean has = info.version != null && !info.version.isEmpty()
                        && Updater.newer(info.version, BuildConfig.VERSION_NAME);
                cfg.updateCheckedAt = System.currentTimeMillis();
                cfg.updateNewest = has ? info.version : "";
                save();
                renderUpdateWin(info);
                // v1.9.165：查完把侧栏那个按钮也刷一遍，免得窗口里已是新版、侧栏还写着「检查更新」
                updateSideUpdateBtn();
            }
        });
    }

    /** v1.9.164：入口行现建现换 —— 查完更新后，标签与副文案跟着变 */

    // ===================== v1.9.163：应用内下载（不再扔给通知栏） =====================
    private Updater.Info dlInfo;
    private java.io.File dlApk;
    private int dlState;          // 0 没下 / 1 下载中 / 2 下好了 / 3 失败
    private int dlPct = -1;
    private long dlGot, dlTotal;
    private String dlErr = "";
    private DlBar dlBar;
    private TextView dlText;
    private boolean dlCancel;

    /** 点「下载并安装」：就在这个窗口里起进度条，下完变成「立即安装」 */
    private void startInAppDownload(final Updater.Info info) {
        if (info == null) return;
        if (info.apkUrl == null || info.apkUrl.isEmpty()) {
            toast("这版没拿到 APK 直链，用「蓝奏备用」");
            return;
        }
        java.io.File dir = getExternalFilesDir(null);
        if (dir == null) dir = getFilesDir();
        java.io.File sub = new java.io.File(dir, "update");
        sub.mkdirs();
        dlApk = new java.io.File(sub, "chitu_v" + info.version + ".apk");
        dlInfo = info;
        dlState = 1;
        dlPct = -1;
        dlGot = 0;
        dlTotal = 0;
        dlErr = "";
        dlCancel = false;
        renderUpdateWin(info);
        Updater.download(info.apkUrl, dlApk, info.apkSize, new Updater.Dl() {
            @Override
            public void step(int pct, long got, long total) {
                if (dlCancel) return;
                dlPct = pct;
                dlGot = got;
                dlTotal = total;
                if (dlBar != null) {
                    dlBar.setIndeterminate(pct < 0);
                    if (pct >= 0) dlBar.setPct(pct);
                }
                if (dlText != null) dlText.setText(dlLine(pct, got, total));
            }

            @Override
            public void ok(java.io.File apk) {
                if (dlCancel) {
                    dlState = 0;
                    return;
                }
                dlState = 2;
                dlPct = 100;
                dlBar = null;
                dlText = null;
                renderUpdateWin(dlInfo);
                toast(updateWin != null && updateWin.isShowing()
                        ? "v" + dlInfo.version + " 下好了，点「立即安装」"
                        : "v" + dlInfo.version + " 下好了，进「版本与更新」点安装");
            }

            @Override
            public void fail(String msg) {
                if (dlCancel) return;
                dlState = 3;
                dlErr = msg;
                dlBar = null;
                dlText = null;
                renderUpdateWin(dlInfo);
            }
        });
    }

    private String dlLine(int pct, long got, long total) {
        String p = pct < 0 ? "下载中" : (pct + "%");
        if (total > 0) return p + "  ·  " + mb(got) + " / " + mb(total);
        return p + "  ·  " + mb(got);
    }

    private String mb(long b) {
        if (b >= 1048576L) return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(java.util.Locale.US, "%d KB", Math.max(1, b / 1024));
    }

    /** 下载中：进度条 + 字节数 + 取消 */
    private void renderDlRunning(final Updater.Info info) {
        updateWinBody.removeAllViews();
        updateWinBody.addView(Ui.text(this, "正在下载 v" + info.version, 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, "走 GitHub 直链，下完就在这个窗口里点安装，不经过通知栏", 18, 0xFF9A9AAB, false);
        Ui.marginTop(sub, 6);
        updateWinBody.addView(sub);

        dlBar = new DlBar(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.px(14));
        blp.topMargin = Ui.px(20);
        dlBar.setIndeterminate(dlPct < 0);
        if (dlPct >= 0) dlBar.setPct(dlPct);
        updateWinBody.addView(dlBar, blp);

        dlText = Ui.text(this, dlLine(dlPct, dlGot, dlTotal), 19, 0xFFC9C9D6, false);
        Ui.marginTop(dlText, 10);
        updateWinBody.addView(dlText);

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
        blp2.topMargin = Ui.px(20);
        bar.addView(decoBtn("取消下载", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlCancel = true;
                dlState = 0;
                dlBar = null;
                dlText = null;
                renderUpdateWin(dlInfo);
            }
        }));
        bar.addView(decoBtn("关窗口", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateWin != null) updateWin.dismiss();
            }
        }));
        updateWinBody.addView(bar, blp2);
    }

    /** 下好了：直接点安装 */
    private void renderDlDone(final Updater.Info info) {
        updateWinBody.removeAllViews();
        updateWinBody.addView(Ui.text(this, "下载完成 v" + info.version, 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, "点「立即安装」交给系统安装器；装完重开应用就是新版", 18, 0xFF9A9AAB, false);
        Ui.marginTop(sub, 6);
        updateWinBody.addView(sub);

        TextView path = Ui.text(this, dlApk == null ? "" : ("已存到应用目录 update/ · " + mb(dlApk.length()) + " · " + dlApk.getName()),
                18, 0xFF6E6E80, false);
        Ui.marginTop(path, 10);
        updateWinBody.addView(path);

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
        blp2.topMargin = Ui.px(20);
        bar.addView(decoBtn("立即安装", 0x338B5CF6, 0xFF8B5CF6, 0xFFE7DCFF, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                installApk(dlApk);
            }
        }));
        final String lz = info.lanzou != null && !info.lanzou.isEmpty() ? info.lanzou : Updater.LANZOU_HOME;
        bar.addView(decoBtn("蓝奏备用", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(lz);
            }
        }));
        bar.addView(decoBtn("关闭", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateWin != null) updateWin.dismiss();
            }
        }));
        updateWinBody.addView(bar, blp2);
    }

    /** 下失败：把原因写清楚，能重试 */
    private void renderDlFailed(final Updater.Info info) {
        updateWinBody.removeAllViews();
        updateWinBody.addView(Ui.text(this, "下载失败", 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, dlErr, 18, 0xFFE38B8B, false);
        Ui.marginTop(sub, 6);
        updateWinBody.addView(sub);
        TextView tip = Ui.text(this, "车机网络常卡在 GitHub 的下载域名上，可以直接走蓝奏那边下", 18, 0xFF6E6E80, false);
        Ui.marginTop(tip, 10);
        updateWinBody.addView(tip);

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
        blp2.topMargin = Ui.px(20);
        bar.addView(decoBtn("重试", 0x338B5CF6, 0xFF8B5CF6, 0xFFE7DCFF, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startInAppDownload(info);
            }
        }));
        final String lz = info.lanzou != null && !info.lanzou.isEmpty() ? info.lanzou : Updater.LANZOU_HOME;
        bar.addView(decoBtn("蓝奏备用", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(lz);
            }
        }));
        bar.addView(decoBtn("关闭", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (updateWin != null) updateWin.dismiss();
            }
        }));
        updateWinBody.addView(bar, blp2);
    }

    /** 递给系统安装器：复用 v1.9.70 的那个 installApk（内含「安装未知应用」权限检查） */

    /** 自绘进度条：深槽 + 紫→青渐变填充，圆头；总长拿不到时走跑马灯 */
    static class DlBar extends View {
        private int pct = 0;
        private boolean indet = false;

        DlBar(android.content.Context c) {
            super(c);
        }

        void setPct(int p) {
            if (p == pct) return;
            pct = p;
            invalidate();
        }

        void setIndeterminate(boolean b) {
            if (b == indet) return;
            indet = b;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFF23232F);
            cv.drawRoundRect(new android.graphics.RectF(0, 0, w, h), r, r, p);
            if (indet) {
                // v1.9.163：302 之后常拿不到总长，就画一段来回跑的光带，别让人对着空槽干等
                float bw = w * 0.34f;
                float phase = (System.currentTimeMillis() % 1500L) / 1500f;
                float left = -bw + (w + bw) * phase;
                android.graphics.LinearGradient lg = new android.graphics.LinearGradient(
                        left, 0, left + bw, 0,
                        new int[]{0x007C5CFF, 0xFF8B5CF6, 0xFF35E3FF, 0x0035E3FF},
                        new float[]{0f, 0.35f, 0.7f, 1f},
                        android.graphics.Shader.TileMode.CLAMP);
                p.setShader(lg);
                cv.save();
                cv.clipRect(0, 0, w, h);
                cv.drawRoundRect(new android.graphics.RectF(left, 0, left + bw, h), r, r, p);
                cv.restore();
                postInvalidateOnAnimation();
                return;
            }
            int f = Math.max(0, Math.min(100, pct));
            if (f <= 0) return;
            float fw = Math.max(h, w * f / 100f);
            android.graphics.LinearGradient lg = new android.graphics.LinearGradient(
                    0, 0, Math.max(1, w), 0,
                    new int[]{0xFF7C5CFF, 0xFF8B5CF6, 0xFF35E3FF},
                    new float[]{0f, 0.55f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
            p.setShader(lg);
            cv.drawRoundRect(new android.graphics.RectF(0, 0, fw, h), r, r, p);
        }
    }

    private void checkUpdate(final TextView btn) {
        final String old = btn.getText().toString();
        btn.setEnabled(false);
        btn.setText("检查中…");
        Updater.check(this, new Updater.Cb() {
            @Override
            public void done(Updater.Info info) {
                btn.setEnabled(true);
                btn.setText(old);
                showUpdateDialog(info);
            }
        });
    }

    private void showUpdateDialog(final Updater.Info info) {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.px(28), Ui.px(24), Ui.px(28), Ui.px(20));
        wrap.setBackground(Ui.bgStroke(0xF214141C, 22, 0x33FFFFFF, 1));

        boolean hasNew = info.version != null && !info.version.isEmpty()
                && Updater.newer(info.version, BuildConfig.VERSION_NAME);
        boolean failed = info.version == null || info.version.isEmpty();

        LinearLayout hb = new LinearLayout(this);
        hb.setOrientation(LinearLayout.VERTICAL);
        String title = failed ? "检查更新失败"
                : (hasNew ? "发现新版本 v" + info.version : "已是最新 v" + BuildConfig.VERSION_NAME);
        hb.addView(Ui.text(this, title, 28, Ui.TEXT, true));
        TextView sub = Ui.text(this, failed ? info.error
                : ("当前 v" + BuildConfig.VERSION_NAME + (hasNew ? " → 可升级到 v" + info.version : "")
                + (info.source.isEmpty() ? "" : " · 来源 " + info.source)),
                18, failed ? 0xFFE38B8B : 0xFFB9B9C8, false);
        Ui.marginTop(sub, 6);
        hb.addView(sub);
        wrap.addView(hb);

        if (hasNew && info.notes != null && !info.notes.isEmpty()) {
            TextView body = Ui.text(this, trim(info.notes, 900), 19, 0xFFC9C9D6, false);
            body.setLineSpacing(Ui.px(5), 1f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = Ui.px(14);
            wrap.addView(body, blp);
        }

        LinearLayout bar = Ui.row(this);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
        blp2.topMargin = Ui.px(20);
        if (failed) {
            bar.addView(decoBtn("打开下载页", 0x1F8B5CF6, 0x598B5CF6, 0xFFC9B6FF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(Updater.PAGE);
                    d.dismiss();
                }
            }));
        } else if (hasNew) {
            bar.addView(decoBtn("下载并安装", 0x338B5CF6, 0xFF8B5CF6, 0xFFE7DCFF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startApkDownload(info.version, info.apkUrl);
                    d.dismiss();
                }
            }));
            final String lz = info.lanzou != null && !info.lanzou.isEmpty() ? info.lanzou : Updater.LANZOU_HOME;
            bar.addView(decoBtn("蓝奏备用", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(lz);
                    d.dismiss();
                }
            }));
        } else {
            bar.addView(decoBtn("打开下载页", 0x1F8B5CF6, 0x598B5CF6, 0xFFC9B6FF, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrl(Updater.PAGE);
                    d.dismiss();
                }
            }));
        }
        bar.addView(decoBtn("关闭", 0x1FFFFFFF, 0x33FFFFFF, 0xFFC9C9D6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        }));
        wrap.addView(bar, blp2);

        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.8f), -2);
            w.setGravity(Gravity.CENTER);
        }
        d.show();
    }

    /** 小按钮：圆角胶囊，左边留一点空隙 */
    private TextView decoBtn(String label, int fill, int stroke, int color, View.OnClickListener l) {
        TextView t = Ui.text(this, label, 20, color, true);
        t.setBackground(Ui.pill(fill, stroke));
        t.setPadding(Ui.px(24), Ui.px(12), Ui.px(24), Ui.px(12));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.px(12);
        t.setLayoutParams(lp);
        return t;
    }

    private String trim(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", "");
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    private void openUrl(String url) {
        try {
            Intent it = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
        } catch (Throwable e) {
            toast("没有能打开链接的应用：" + e.getMessage());
        }
    }

    /** 交给系统下载管理器；文件名以 .apk 结尾，下完 ApkInstallReceiver 会自动发安装通知 */
    private void startApkDownload(String version, String url) {
        if (url == null || url.isEmpty()) {
            toast("这版没拿到 APK 直链，用下方的蓝奏备用");
            return;
        }
        try {
            android.app.DownloadManager dm =
                    (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            String name = "chitu_v" + version + ".apk";
            android.app.DownloadManager.Request req =
                    new android.app.DownloadManager.Request(android.net.Uri.parse(url));
            req.setTitle(name);
            req.setDescription("赤兔自启 v" + version);
            req.setMimeType("application/vnd.android.package-archive");
            req.setNotificationVisibility(
                    android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name);
            dm.enqueue(req);
            toast("已开始下载 " + name + "，下完点通知栏即可安装");
        } catch (Throwable e) {
            toast("下载失败：" + e.getMessage());
        }
    }

    /** 打开软件自动跑：实际生效的任务 id（-1 = 全部启用任务合并，0 = 跟随当前任务） */
    private int openRunTaskId() {
        if (cfg.openRunTaskId == -1) return -1;
        if (cfg.openRunTaskId > 0 && cfg.taskById(cfg.openRunTaskId) != null) return cfg.openRunTaskId;
        return cfg.currentTaskId;
    }

    private String curOpenTaskName() {
        if (cfg.openRunTaskId == -1) return "全部启用任务";
        Config.Task t = cfg.taskById(openRunTaskId());
        return t == null ? cfg.currentTaskName() : t.name;
    }

    /** 单选弹窗重绘：选中行描边+填充、单选圆点填充、右侧「当前」标签 */
    private void paintPickerRows(int sel, LinearLayout[] rows, View[] dots, TextView[] badges) {
        for (int k = 0; k < rows.length; k++) {
            boolean on = k == sel;
            rows[k].setBackground(on
                    ? Ui.bgStroke(0xFF2C2547, 22, 0x668B5CF6, 1.2f)
                    : Ui.bgStroke(0xFF232330, 22, 0x1CFFFFFF, 1f));
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            if (on) {
                g.setColor(Ui.ACCENT);
                g.setStroke(Ui.px(2), Ui.ACCENT);
            } else {
                g.setColor(0x00000000);
                g.setStroke(Ui.px(2), 0x59FFFFFF);
            }
            dots[k].setBackground(g);
            badges[k].setVisibility(on ? View.VISIBLE : View.GONE);
        }
    }

    /** 选一套「打开软件自动跑一次」要跑的任务（自绘 M3 单选弹窗） */
    private void pickOpenTask() {
        cfg.ensureTasks();
        final java.util.ArrayList<Config.Task> ts = new java.util.ArrayList<>();
        ts.addAll(cfg.tasks);
        int curSel;
        if (cfg.openRunTaskId == -1) {
            curSel = 0;
        } else {
            int cur = openRunTaskId();
            curSel = 0;
            for (int i = 0; i < ts.size(); i++) {
                if (ts.get(i).id == cur) {
                    curSel = i + 1;
                    break;
                }
            }
        }
        final int[] sel = {curSel};

        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.bgStroke(Ui.DIALOG, 34, Ui.LINE_PURPLE, 1.2f));
        root.setPadding(Ui.px(38), Ui.px(32), Ui.px(38), Ui.px(22));

        root.addView(Ui.text(this, "打开软件时跑哪套任务", 34, Ui.TEXT, true));
        TextView sub = Ui.text(this, "点一下即生效，下次打开软件就按这套跑", 21, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 10);
        root.addView(sub);

        final int n = ts.size() + 1;
        final LinearLayout[] rows = new LinearLayout[n];
        final View[] dots = new View[n];
        final TextView[] badges = new TextView[n];

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Ui.marginTop(list, 24);
        root.addView(list);

        for (int i = 0; i < n; i++) {
            String title;
            String desc;
            if (i == 0) {
                title = "全部启用的任务";
                desc = "合并按顺序跑";
            } else {
                Config.Task t = ts.get(i - 1);
                title = t.name;
                desc = cfg.stepCountOfTask(t.id) + " 步" + (t.enabled ? "" : " · 未启用");
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.px(24), Ui.px(20), Ui.px(22), Ui.px(20));

            View dot = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40));
            dlp.rightMargin = Ui.px(20);
            row.addView(dot, dlp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            col.addView(Ui.text(this, title, 26, Ui.TEXT, true));
            TextView d = Ui.text(this, desc, 19, Ui.TEXT_SUB, false);
            Ui.marginTop(d, 8);
            col.addView(d);

            TextView badge = Ui.text(this, "当前", 18, Ui.ACCENT, true);
            badge.setPadding(Ui.px(16), Ui.px(6), Ui.px(16), Ui.px(6));
            row.addView(badge);

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = Ui.px(14);
            list.addView(row, rlp);

            rows[i] = row;
            dots[i] = dot;
            badges[i] = badge;

            final int which = i;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sel[0] = which;
                    paintPickerRows(sel[0], rows, dots, badges);
                    if (which == 0) {
                        cfg.openRunTaskId = -1;
                    } else {
                        cfg.openRunTaskId = ts.get(which - 1).id;
                    }
                    save();
                    dlg.dismiss();
                    toast("已选「" + curOpenTaskName() + "」，以后打开软件就跑这套");
                    showTab(3);
                }
            });
        }
        paintPickerRows(curSel, rows, dots, badges);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        Ui.marginTop(foot, 10);
        TextView cancel = Ui.text(this, "取消", 23, Ui.TEXT_SUB, false);
        cancel.setPadding(Ui.px(26), Ui.px(14), Ui.px(26), Ui.px(14));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        foot.addView(cancel);
        root.addView(foot);

        dlg.setContentView(root);
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.setLayout(Ui.px(900), WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    /** 高级设置置顶卡：无障碍服务开关（只看状态 + 一键跳系统无障碍列表） */    private LinearLayout buildA11yTopCard() {
        final boolean on = ActionService.ready();

        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);

        LinearLayout titleRow = Ui.row(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, "无障碍服务", 30, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = Ui.text(this, on ? "已开启" : "未开启", 18,
                on ? Ui.OK : 0xFFFBBF24, true);
        badge.setPadding(Ui.px(16), Ui.px(8), Ui.px(16), Ui.px(8));
        badge.setBackground(on ? Ui.pill(0x1A34D399, 0x3334D399) : Ui.pill(0x1AFBBF24, 0x33FBBF24));
        titleRow.addView(badge);
        c.addView(titleRow);

        TextView st = Ui.text(this,
                on ? "已开启 · 返回键 / 最近任务 / 通知栏三类动作都能用"
                        : "未开启 · 返回键 / 最近任务 / 通知栏这三类动作执行不了",
                22, on ? Ui.OK : 0xFFFFB74D, false);
        Ui.marginTop(st, 18);
        st.setLineSpacing(Ui.px(6), 1f);
        c.addView(st);

        // 系统当前启用了哪些无障碍服务：按键映射/自动化脚本类工具全靠这一项活着，
        // 在这里能一眼看出它们还在不在，省得装完说不清是谁的问题。
        c.addView(Ui.divider(this));
        TextView other = Ui.text(this, a11yListText(), 20, 0xFFB9B9C6, false);
        Ui.marginTop(other, 16);
        other.setLineSpacing(Ui.px(6), 1f);
        c.addView(other);

        TextView tip = Ui.text(this, "只用来按返回键 / 打开最近任务 / 拉通知栏，不读取屏幕内容。"
                + "系统无障碍列表里找到「赤兔自启」把开关打开就行。", 19, 0xFF8A8A9B, false);
        Ui.marginTop(tip, 14);
        tip.setLineSpacing(Ui.px(6), 1f);
        c.addView(tip);
        c.addView(Ui.divider(this));

        Button go = Ui.button(this, on ? "打开无障碍列表（改开关）" : "打开无障碍开关", true);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, Ui.px(72));
        glp.topMargin = Ui.px(14);
        go.setLayoutParams(glp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAccessibilitySettings();
            }
        });
        c.addView(go);
        return c;
    }

    /** 读出系统里所有已启用的无障碍服务，按包名列出来 */
    private String a11yListText() {
        java.util.List<String> pkgs = new java.util.ArrayList<>();
        java.util.List<String> myself = new java.util.ArrayList<>();
        try {
            String v = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (v != null) {
                for (String s : v.split(":")) {
                    String t = s == null ? "" : s.trim();
                    if (t.length() == 0) continue;
                    int i = t.indexOf('/');
                    String p = i > 0 ? t.substring(0, i) : t;
                    if (p.length() == 0) continue;
                    if (p.equals(getPackageName())) {
                        if (!myself.contains("赤兔自启")) myself.add("赤兔自启");
                    } else if (!pkgs.contains(p)) {
                        pkgs.add(p);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        java.util.List<String> all = new java.util.ArrayList<>();
        all.addAll(myself);
        all.addAll(pkgs);
        if (all.isEmpty()) {
            return "系统里现在一个无障碍服务都没启用。"
                    + "按键映射、自动化脚本这类工具大多要靠无障碍常驻，如果它原来是靠这个工作的，去系统无障碍列表重新打开就行。";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("系统里共启用 ").append(all.size()).append(" 个无障碍服务：");
        for (int i = 0; i < all.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(all.get(i));
        }
        if (pkgs.isEmpty()) {
            sb.append("。没有别的无障碍工具在跑——如果你装了按键映射/脚本类工具，它现在没开。");
        } else {
            sb.append("。后面这些是外部工具，正在运行；如果映射突然失效，先确认它们还在这个名单里。");
        }
        return sb.toString();
    }


    private void openAccessibilitySettings() {
        if (startActSafe(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
            toast("在无障碍列表里找到「赤兔自启」打开开关");
            return;
        }
        if (startActSafe(explicitAct("com.android.settings",
                "com.android.settings.Settings$AccessibilitySettingsActivity"))) {
            toast("在无障碍列表里找到「赤兔自启」打开开关");
            return;
        }
        if (startActSafe(explicitAct("com.android.settings",
                "com.android.settings.accessibility.AccessibilitySettings"))){
            toast("在无障碍列表里找到「赤兔自启」打开开关");
            return;
        }
        if (startActSafe(new Intent(Settings.ACTION_SETTINGS))) {
            toast("已打开系统设置，请手动进「无障碍」找到「赤兔自启」");
            return;
        }
        toast("这台车机没开放无障碍设置页入口");
    }

    private Intent explicitAct(String pkg, String cls) {
        Intent i = new Intent();
        i.setComponent(new android.content.ComponentName(pkg, cls));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    private boolean startActSafe(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /* ================= 更新内容弹窗（v1.9.56） =================
     * 每个版本装上去第一次打开时自动弹一次，列清楚这次改了什么；
     * 下面还能往前翻几个版本，知道自己上次用的是哪一版。
     * 以后每出一版，在 UPDATE_LOG 最前面加一条即可，条目内用 \n 分行。
     */
    private static final String[][] UPDATE_LOG = {
        {"1.9.239", "照抖音那条教程，把「小白点」和「三指调亮度」也做进来了。\n"
                + "· 小白点：一个能拖的白球，拖到哪儿下次就还在哪儿；点一下弹五项 —— 清后台、回桌面、亮一点、暗一点、收起小白点\n"
                + "· 三指调亮度：任意页面三根手指上下滑，亮度 5% ~ 100%，屏幕中间冒一条「亮度 xx%」浮条，松手 1.6 秒自己消失\n"
                + "· 三指不给底下的按钮背锅：三根手指落下那一刻就把这次的点击作废，不会顺手点开别的东西\n"
                + "· 高级设置最上面多一张「快捷手势」卡：小白点、三指调亮度两个开关，外加「改系统亮度」的授权入口\n"
                + "· 允许修改系统设置之后，三指调的是整机亮度，回桌面也保持；不允许就只改本 App 的显示亮度"},
{"1.9.238", "把「独占」这词换成说人话的了。\n"
                    + "· 球下面那行现在写「自己独用 84 MB」，意思是这块内存只有我在用，别的 App 蹭不到\n"
                    + "· 圈里那个 114 MB 是全部算在我头上的量，里面有一部分是跟系统共用的库（所有 App 都要摊一份）\n"
                    + "· 所以 114 MB = 84 MB 自己独用 + 约 30 MB 跟别人分摊的公共库"},
{"1.9.237", "右边那个环，以前几乎看不见弧，这回能看懂了。\n"
                    + "· 原来按「本机占总量」算只有 3%，弧短到顶上一个点，看着像坏了\n"
                    + "· 现在改成「本机占已用内存」的比例：自己 109 MB、整机已用 1.0 GB，就是 11%，弧明显能看见\n"
                    + "· 圈里那行小小字直接写「占已用 11%」，不用猜这个弧是什么口径\n"
                    + "· 「独占 83 MB」挪到球下面一行，跟左边「累计清理」对齐"},
{"1.9.236", "工具菜单里重复的三项删了。\n"
                    + "· 删「扫描后台」：页面下面本来就有「扫描后台明细（只看不清）」按钮，同样的活干两遍\n"
                    + "· 删「启动清理」：页面下面就是「开机自动清理」卡，开关在那儿，菜单里再放一个是多此一举\n"
                    + "· 删「清理设置」：开机清理几秒就在同一张卡里，点了也只是滚下去，没意义\n"
                    + "· 菜单剩五项：运行中的应用、应用占用空间、深度清理、本机缓存、清理记录"},
{"1.9.235", "整张卡就三个球了：整机、可用、本机。\n"
                    + "· 左边球不变（整机已用多少），「累计清理 19 次」挪到这个球正下方一点点，当注脚\n"
                    + "· 中间换成「可用内存」球：圈里写可用多少，下面一行「总量 3.8 GB」，环按「可用占总量的比例」走，看得见还剩多少\n"
                    + "· 原来那个「可用 2.9 GB · 总量 3.8 GB」胶囊撤了，字都进圈里了，不再跟三个球重复\n"
                    + "· 「本次清理」小圈也撤了——这次清掉几个，下面「一键清理」卡里写得更清楚（「清理完成：已下发 15 个」）\n"
                    + "· 球下面那行小字改成「每 30 秒刷新 · 03:19:50」，秒数一直跳"},
{"1.9.234", "卡上四个数，现在全在圆圈里。\n"
                    + "· 「累计清理」「本次清理」不再是一行裸数字，各套一个紫色描边圆圈，圈里放大字、圈下写标签，跟左右两个环一个调性\n"
                    + "· 这两个圈只是圆形容器，不带进度弧，不会假装「17 次占了百分之几」\n"
                    + "· 右侧「赤兔自启」环的底圈提亮了一档，本机占比小的时候也看得出那儿有个圈\n"
                    + "· 右边那个数从 36 号缩到 30 号，不再贴着环边"},
{"1.9.233", "「本次清理」和「可清理」这两格，这回真的是活的。\n"
                    + "· 「本次清理」以前显示的是上一次清理留下的旧数字（所以你一直看到 15 个没变，其实这一次没清过）。现在只认这一次开机：没清就写「待清」，清完立刻变成这次的个数\n"
                    + "· 「可清理」以前一直是「待扫描」，不点扫描就永远空着。现在进页面 1 秒多就自己静默扫一遍，几秒内填成「N 个」；点它照样打开逐条明细\n"
                    + "· 胶囊下面多了一行小字「每 30 秒自动刷新 · 上次 03:12:05」，秒数一直在跳，一眼能看出上面的可用/总量确实在刷\n"
                    + "· 顺手修了一处错配：清「本机缓存」时不再往「本次清理」那格塞字节数（单位都不对）"},
{"1.9.232", "内存占用卡右边那块，改成跟左边同一个环了。\n"
                    + "· 以前右边是「赤兔自启 / 110 MB / 本机占用 · 独占 85 MB」一坨字，跟左边的环完全不搭\n"
                    + "· 现在它是一个跟左边同尺寸、同线宽、同渐变的环，上面标「赤兔自启」，环中间写本机吃多少，下面一行是「独占 xx MB」\n"
                    + "· 两个环同一个基准，都按「占总量 3.8 GB」算：左边整机已用 24%，右边自己 3% 左右，比例一眼能对上\n"
                    + "· 30 秒轻刷一次，跟左边一起动"},
{"1.9.231", "没点到的板块，这回是真不干活了。\n"
                    + "· ADB 不再开机预热：不点「运行中的应用 / 应用占用空间」就不去连 5555，省一条常驻连接和它的收发缓冲；第一次点时现场连\n"
                    + "· 全机应用列表改成就近读：进「开机启动 / 快捷应用」时才扫，别处不再提前把几十个包和图标全装进来\n"
                    + "· 内存页、网络存储、律动条本来就只在点进去时构建，切走即拆\n"
                    + "· 顺手把这 100 来兆拆清楚了：40 个应用的图标约 6 MB（列表要显示图标就跑不掉），系统和公共库 libhwui / libc / ART 约 70 MB（所有 App 都摊）"},
{"1.9.230", "把 100 来兆这个数拆开看，顺便试了后台省内存。\n"
                    + "· 试过退到后台就把内存页整页拆掉：拆是拆了，可 View 被系统那边的引用拖着不回收，实测只省 1 MB 上下，还把回前台的逻辑弄复杂了，这条撤了\n"
                    + "· 这版功能跟 1.9.229 一模一样，没别的改动\n"
                    + "· 只把话说清楚：本机占用里约 46 MB 是系统共享代码（libhwui / libc / ART，装什么 App 都摊这些），约 26 MB 是系统库，真正自己独占的是卡片上那行「独占」"},
{"1.9.229", "「运行中的应用」和「应用占用空间」也收进工具菜单了。\n"
                    + "· 页面上不再摆这两张卡，工具菜单里多了两项：「运行中的应用」看谁在吃内存、「应用占用空间」看谁占盘多\n"
                    + "· 平时一次都不扫：点开才挂到界面上、才去读一次，关掉就摘下来\n"
                    + "· 弹层里照样有 ↻ / 全部结束 / 展开，跟原来一样用\n"
                    + "· 页面只剩：内存占用 → 常用工具 → 内存分析 → 一键清理，一屏能看完"},
{"1.9.228", "这回是冲着省内存来的：不再一直实时加载，工具也收起来了。\n"
                    + "· 应用列表不再每 5 秒重读一遍 dumpsys、把十几行 View 拆了重建——这一步最吃内存和 CPU。现在进页面读一次，想更新点右上角 ↻\n"
                    + "· 环形那几个数字改成 30 秒轻刷一次（只读 /proc/meminfo 和本机 PSS），不再是 5 秒\n"
                    + "· 「常用工具」六格不再常驻铺一屏，收进一个「打开工具菜单」选择框：深度清理 / 扫描后台 / 本机缓存 / 启动清理 / 清理记录 / 清理设置，点一个执行完自动关\n"
                    + "· 清理时照旧连自己一起收：清缓存 + 两轮 GC，再重新量一遍本机占用"},
{"1.9.227", "「内存占用」卡重排了一遍，按钮也回下面去了。\n"
                    + "· 上面这张只放数据：环形 + 「累计清理 / 本次清理」两列横排居中 + 可用/总量胶囊 + 最右「赤兔自启 · 本机占用」，中间不再空一大块\n"
                    + "· 「↻」「全部结束」「收起」收回「运行中的应用」标题行右侧，跟列表在一张卡上\n"
                    + "· 列表里还是只有其他应用，本机不再重复列一行"},
{"1.9.226", "本机占用那块上提了，清理也会连自己一起收。\n"
                    + "· 「赤兔自启 / 本机占用」和它那排按钮（↻ / 全部结束 / 收起）一起挪到最上面「内存占用」卡里，下面「运行中的应用」只剩其他应用，不再重复列一遍自己\n"
                    + "· 「● 实时」那类标签去掉了，卡里就写「每 5 秒自动刷新」——反正都是实时的，不用挨个标\n"
                    + "· 清理时会顺手把自己也收一收：清两轮自己的缓存、跑两次 GC，再把本机占用重新量一遍\n"
                    + "· 清理结果那行会写「本机省 xx MB」，能收多少算多少，收不动的部分（已经映射的图形内存）收不掉"},
{"1.9.225", "卡片最右那块「赤兔自启 / 本机占用」的数字口径统一了。\n"
                    + "· 之前它读的是进程自己的 quick 统计，跟下面列表里本机那一行差二十来兆，两个数对不上\n"
                    + "· 现在直接拿列表那一份 PSS，卡片最右写多少、列表本机那行就是多少"},
{"1.9.224", "「内存占用」卡右边空着的地方用上了。\n"
                    + "· 环形和累计/本次/可用照旧在左边，卡片最右加了一块「赤兔自启 / 本机占用 / xx MB」\n"
                    + "· 这个数是赤兔自启自己这一秒吃多少内存，跟下面列表里本机那一行同一个口径（PSS），跟着 5 秒一起刷\n"
                    + "· 不用再往下滑去找自己占多少了"},
{"1.9.223", "内存页最上面两张换了个位置。\n"
                    + "· 第一张改成「内存占用」那个环形总览（42%、已用多少、可用多少、累计/本次清理）\n"
                    + "· 「常用工具」六格退到第二张，还是点一下直接执行\n"
                    + "· 再往下才是「内存分析」「运行中的应用」这些，顺序没动"},
{"1.9.222", "「收起」只收下面的应用列表了。\n"
                    + "· 之前点收起是整张卡全藏，本机（赤兔自启）那一行也跟着没了，等于收起以后什么也看不见\n"
                    + "· 现在收起只把「其它应用 · 共 N 个」那一段收走，本机那一框和下面一排按钮（● 实时 / ↻ / 全部结束 / 收起）一直留着\n"
                    + "· 收起以后按钮变成「展开」，再点一下下面的列表回来，不用再往上找入口"},
{"1.9.217", "内存页两处挪位。\n"
                    + "· 「常用工具」六格（深度清理 / 扫描后台 / 本机缓存 / 启动清理 / 清理记录 / 清理设置）提到最上面，进页面第一眼就能点\n"
                    + "· 「运行中的应用」里，本机（赤兔自启自己）单独拎出来放在列表最上面，用一圈淡紫描边框住、标「本机 · 就是它自己」，下面才是「其他应用」\n"
                    + "· 本机那一行照旧不给「结束」，只显示「自己」"},
{"1.9.215", "节奏换成第一版律动条那一套了。\n"
                    + "第一版是「随机基线 + 两条正弦」：每根条在创建时就分到自己的频率和相位，所以整屏是一根一根各自起伏，不会同起同落。\n"
                    + "幅度跟着高度档位走，直接铺满容器——低档也能占到十来二十像素到九十多像素，三种形态（柱状 / 波形带 / 峰林）共用这一份信号，一起动。"},
{"1.9.214", "律动条「看着不动」修好了。\n"
                    + "原因不是节奏没了，是幅度全被压在容器底下：以前常态上限只给到容器高的三成（低档）、五成（中档），合成节奏又很少贴顶，结果一排条只有十几像素高，远看就是一条贴着底边的细纹，三种形态都一样。\n"
                    + "现在三档都按容器顶算（88% / 94% / 98%），条高在容器里能拉开一整段；档位之间照样差三倍——低 14%、中 33%、高 50% 屏高。\n"
                    + "顺带把节奏改成鼓点：0.62 秒一拍，拍头冲顶、拍尾落回，相邻频段错半拍，所以是一根根各自跳，不是整排一起平移。"},
{"1.9.209", "「形态」那三张图删了，只留纯文字。\n"
                    + "柱状 / 波形带 / 峰林 现在就是三个写着字的方块，选中的那个描紫边、字变亮，没选的是灰字。\n"
                    + "位置在「律动条」页和高级设置里的「律动条外观」两处，一起改的。"},
{"1.9.208", "律动条彻底跟音乐脱钩了，改全自动。\n"
                    + "代码里对音频信号的那点读取（有没有歌、16 段频谱、鼓点强弱）已经删干净，律动条只剩一个信号源：自己合成的节奏。\n"
                    + "所以不会再出现「放歌时不动、停歌后突然隐身」这类怪现象，插不插 U 盘、放不放歌都一个样。\n"
                    + "节奏重做了一遍：一道从左往右推的慢扫，段与段之间错开相位，低频那段起伏最猛，远远看是一排连续的光条在走，而不是一根贴底的细白线。"},
{"1.9.207", "律动条不再读音乐节奏了。\n"
                    + "车机上这套信号（通知使用权、播放器上报、系统标记、录音频谱）基本读不出来：读不到就整排隐身，读歪了就按错的拍子跳，后面全是说不清的 bug。\n"
                    + "现在节奏是自带的——本地合成，不看有没有歌，没放歌也一直在动，不会突然消失。\n"
                    + "顺带把这几处跟着改了：开关不再申请录音权限、不再启动音频采集；「音乐频率」改名「频谱层次」（开=每根条按位置各有高低，关=整排一起起落）；设置页和高级设置里的说明都改成「只管氛围灯」，不再指着底部条。"},
{"1.9.206", "「运行中的应用」这张卡能收起来了。\n"
                    + "标题右边加了「收起」：点一下，下面的四格水位、应用列表、说明全收走，只剩一行标题；按钮变成「展开」，点一下整张卡回来，数据当场重读一遍。\n"
                    + "收起时「● 实时」「全部结束」「↻」也一起藏起来，卡面干净；收起状态记在配置里，下次进来还是收着的，而且收起时后台不再每 5 秒读一遍，省 CPU。\n"
                    + "上一版试着给自己那行加了个「收起来」，点了是把自己整个退到桌面，看着就像闪退——那个已经撤掉，自己那行恢复成灰的「自己」。"},
{"1.9.204", "「直连 ADB」按真车的实际流程重做了一遍。\n"
                    + "模拟器一开机就带着调试口，车机不是：真车必须先进工程模式把 ADB 打开，App 才连得上自己。\n"
                    + "所以现在点这张卡连不上时，不再只弹一句「连不上」，而是弹一屏说明：路径（工程模式 → 第 20 页 → ADB Enable/Disable → 启用ADB）和打开后回来怎么点，都写清楚。\n"
                    + "弹窗右下角有个「去工程模式」按钮，真车上直接跳到工程模式包，不用自己翻菜单；本机没有这个包（模拟器）就退到系统设置，按钮文字也相应变成「去设置看看」。\n"
                    + "卡片副标题未连时写「未连 · 点一下重连」，连上写成「已连 · 127.0.0.1:端口」。"},
{"1.9.203", "「快捷应用」里多了个内置的「直连 ADB」。\n"
                    + "「＋ 绑定应用」弹窗的第一行就是它，不在应用列表里瞎找；点「＋ 绑定」就绑成一张卡片。\n"
                    + "卡片副标题直接显示「已连 · 127.0.0.1:5555」还是没连上；点一下卡片就重连一次车机 ADB，连上会提示「ADB 连上了」。\n"
                    + "它不是应用，点它不是开软件，只是把内存页要用的 ADB 通道重新握一次手；不想留着就点右上角 × 解绑。"},
{"1.9.202", "「内存清理」页的「运行中的应用」补齐了：每个正在跑的应用一行，右边是它此刻实际占多少内存，再右边直接一个「结束」，点了就把它停掉。\n"
                    + "标题右边加了「全部结束」：只清第三方后台，自己和系统应用跳过，不会把车机界面搞黑。\n"
                    + "每 5 秒自己刷一遍，右上 ↻ 可以立刻重读，底下能展开看全部；展开时暂停自动刷，省 CPU。\n"
                    + "读的是系统自己那份内存账，走车机本机的 ADB（工程模式里「启用ADB」那个），不 root、不装任何授权工具；第一次连会弹一次「允许调试」，点允许以后就不用再管。"},
{"1.9.199", "按「没打开就不算」重做了内存页的开销。\n"
                    + "· 「应用占用空间」默认折叠：折叠时一个控件都不建、一次应用查询都不发，点「展开」才开始统计，展开着才每 15 秒刷一次\n"
                    + "· 展开后表头最左边多了一个「↻」，点了立刻重扫；「收起」当场把列表和控件全放掉\n"
                    + "· 内存页的两个刷新循环加了锁屏暂停：屏幕黑着就撤掉，亮屏回来自己挂回去\n"
                    + "· 律动条、音频采集本来就是开关不开不启动，这次没动\n"
                    + "· 上面两个数字（内存占用环、当前内存占用）照旧实时"},
{"1.9.198", "「本应用占用」这个数改成跟系统对得上的口径。\n"
                    + "· 之前读的是系统的 getTotalPss，在这台模拟器/部分 ROM 上会虚高（显示 134 MB，实际 105 MB）\n"
                    + "· 现在直接读内核的 /proc/self/smaps_rollup，跟 dumpsys meminfo 的数一致，老内核没有这个文件就退回逐段汇总 smaps\n"
                    + "· 读不到才用系统那个数兜底，不会显示 0\n"
                    + "· 其余功能没动"},
{"1.9.197", "内存页那行只留本应用自己的数。\n"
                    + "· 之前后面挂一句「其他应用的内存明细系统不给」，读着像在辩解，现在删掉\n"
                    + "· 整行就一句「本应用占用 131 MB」，数字亮青加粗放大，跟着 3 秒刷新变\n"
                    + "· 四格整机水位照旧，功能没动"},
{"1.9.196", "内存页那行数字标清楚了。\n"
                    + "· 130 MB 是赤兔自启自己占的 RAM，不是整机已用内存；整机已用看这张卡第一格「已用」\n"
                    + "· 这行数字换成亮青色、加粗、放大一档，跟旁边的灰字一眼分开\n"
                    + "· 文案改成「本应用此刻 130 MB · 其他应用的内存明细系统不给」，不会再被当成系统占用\n"
                    + "· 其他功能没动"},
{"1.9.195", "界面上的说明文字全部改成看得懂的话，不再写技术黑话。\n"
                    + "· 「当前内存占用」副标题：整机四个水位 · 直接读 /proc/meminfo → 整机内存水位 · 每 3 秒刷新\n"
                    + "· 卡片里那行：赤兔自启此刻 130 MB · 其他应用的内存明细系统不给，只列得出自己（去掉了 Android 8+、root 这些词）\n"
                    + "· 毛玻璃 / 液态玻璃 / 主按钮柔光三张卡的说明，去掉 RenderEffect、API 31、离屏、像素值这些，只留看到的效果\n"
                    + "· 检查更新：GitHub API、jsDelivr、version.json 改成「先问 GitHub 要版本号，取不到就换备用线路」\n"
                    + "· 清理明细里的「本机读不到运行状态（Android 8+ 限制）」改成「读不到运行状态」\n"
                    + "· 开机广播状态：BOOT_COMPLETED / QUICKBOOT 改成「普通开机 + 快速开机」；开机 WiFi 的说明也一并收短\n"
                    + "· 功能一行没动，只改文字"},
{"1.9.194", "打包只留 32 位，跟车机对上。\n"
                    + "· 以前 ndk 里顺手带了 x86_64 和 arm64-v8a，出来四个 ABI 各一份 libglowcore.so，64 位那两份车机根本用不上\n"
                    + "· 现在只打 x86（车机 Intel 32 位）+ armeabi-v7a（方便手机调试），64 位一律不进包\n"
                    + "· 少两份 so，包体更小；以后加 native 代码也不会再偷偷带进 64 位\n"
                    + "· 功能没有任何变化，装上去照常用"},
{"1.9.193", "「当前内存占用」不再单独摆一行自己，看着别扭的问题解决。\n"
                    + "· 以前卡里只有「赤兔自启 66 MB」一行加一句解释，容易看成一张没数据坏掉的表\n"
                    + "· 现在不摆表了，直接用一句话说清：赤兔自启此刻多少 MB，别的应用系统不开放（Android 8+ 限制，要 root）\n"
                    + "· 四个水位（已用 / 可用 / 缓存 / 交换）照旧，副标题改成「整机四个水位」，一看就知道这张卡管的是整机\n"
                    + "· 真要是哪天能读到全量（root 后），列表会自动回来，不用改界面"},
{"1.9.192", "「应用占用空间」里能看见赤兔自启自己了。\n"
                    + "· 赤兔自启固定排第一行，包名后标「本应用」，不再因为体积小被挤到 15 名之外\n"
                    + "· 自己这一行也照常跟着排序显示四列数值，参与底部合计\n"
                    + "· 排序、实时刷新、手动重算的规则不变"},
{"1.9.191", "「应用占用空间」改成实时加载。\n"
                    + "· 进页面先算一次，之后每 5 秒静默刷新：装了、删了应用，或某个应用缓存涨了，数字自己会变\n"
                    + "· 数字没变就不重建列表，不会每隔 5 秒把整张表闪一下\n"
                    + "· 排序保持你点的那一列，自动刷新不会把顺序打回「总占用」\n"
                    + "· 手动「重算」还在，随时能立刻重扫一遍\n"
                    + "· 切到别的页就停，不白耗电"},
{"1.9.190", "内存页这两张卡定稿，顺手把版本底盘改回原样。\n"
                    + "· 「当前内存占用」：系统四个水位 + 本应用自己那一行，底下照实写明「这台 ROM 只肯给本应用自己的内存」\n"
                    + "· 「应用占用空间」：APK / 缓存 / 数据 / 总占用 四列，点表头换排序，右上「重算」重扫\n"
                    + "· 1.9.188、1.9.189 为了试旧兼容分支把 targetSdk 降到 25，实测没用，现在改回 26，免得车机上出现没必要的旧版兼容行为\n"
                    + "· 逐应用的内存读数（每台应用各占多少 RAM）受 Android 8+ 系统限制，普通权限读不到别人，这次不做"},
{"1.9.189", "内存清理页新增「应用占用空间」：每个应用占了多大，四列一眼看全。\n"
                    + "· 四列：应用（APK 本体）/ 缓存 / 数据 / 总占用，跟系统「应用占用空间」一个口径\n"
                    + "· 每行带应用图标 + 名字 + 包名；按总占用从大到小排，最多列 15 个，底下写清一共多少个、合计多少\n"
                    + "· 点表头任意一列就按那列排，再点一次反向；换列只看排序，不重扫，点了就出结果\n"
                    + "· 右上「重算」重新扫一遍\n"
                    + "· 数据走系统 StorageStats；Android 8+ 要求「使用情况访问权限」，没开时卡里直接给一个按钮，点了跳到系统那个开关页\n"
                    + "· 手机/车机上这权限在「设置 → 应用 → 特殊权限 → 使用情况访问」里，开一次以后一直有效"},
{"1.9.188", "内存清理页新增「当前内存占用」：每个应用此刻吃了多少 RAM。\n"
                    + "· 第一排四个水位：已用 / 可用 / 缓存 / 交换，直接读 /proc/meminfo，和上面那个环形是两套数，一个是应用侧一个是系统侧\n"
                    + "· 下面按内存从高到低列应用，最多 12 个，每个带一条占比细条；同一个应用的多个进程会并成一行，标 ×N 个进程\n"
                    + "· 数值口径：先问系统 getProcessMemoryInfo 的 PSS，读不到再退 /proc/<pid>/statm 的 RSS，两个都拿不到就显示「—」，不编数字\n"
                    + "· 每 3 秒跟着上面的环形一起刷，切到别的页就停，不白跑\n"
                    + "· Android 8+ 的 ROM 大多只肯给本应用自己的内存，遇到这种机器，卡片底下会直接写明限制，能读到几个就列几个"},
{"1.9.187", "柱顶那个白方框去掉了。\n"
                    + "· 以前柱顶是一块 0.9 柱宽、最高 8px 的实心白方块，正好盖在柱顶上，远看每根柱都顶着一个白色方框\n"
                    + "· 现在换成一根细胶囊：半柱宽、最多 2px 厚，压在圆角里面\n"
                    + "· 柱子的圆角半径放到半宽，高柱的顶真正收成半圆，不再是方的"},
{"1.9.186", "律动条不再挤在左下角。\n"
                    + "· 车机上高频段的能量天生比低频低四五倍，线性铺开之后右边大半截几乎贴底，远远看整条就像只活在左下角\n"
                    + "· 现在按横向位置给高频一路抬升，最右端抬到 2 倍左右，整条从左到右都有东西，才是「横贯屏幕」的一条\n"
                    + "· 三种形态一起生效，柱状/峰林/波形带的右半截都会跟着动起来"},
{"1.9.185", "把律动条的“节奏”整个重做了一遍，三种形态一起受益。\n"
                    + "· 以前每根条各有各的随机呼吸、还会随机冒出几根冲刺柱 —— 那是“抖”，听着音乐看着却像乱跳；随机呼吸和冲刺都去掉了\n"
                    + "· 新增节拍包络：鼓点一到整排一起抬一下，220ms 慢慢落回，这才是跟着拍子走\n"
                    + "· 起落时间改成 45ms 上 / 300ms 下，并且右边落得比左边慢一点，能量看着是从左往右淌过去的\n"
                    + "· 加了自动增益：车机上频谱幅值常常只有两三成，以前一排柱子矮得看不出高低；现在按当前最高那根把整排顶到七成，高低差一起被放大\n"
                    + "· 每根条带一个平滑的个性权重，一排看过去像一根一根，不再是一整块布一起抽\n"
                    + "· 频谱做了动态压缩（0.65 次幂），弱频段不再塌到 0，整排是一条连续的起伏，不再断成几截\n"
                    + "· 波形带的曲线加了慢包络托底，段与段之间不会拍扁贴在基线上\n"
                    + "· 波形带主芯改成固定冷白（原来整条跟专辑色，封面偏暗时线就隐进桌面看不见）"},
{"1.9.184", "给音乐频率加了个开关，柱状也再抬了一档。\n"
                    + "· 律动条页「形态」下面新增「音乐频率」开关：开 = 16 段频谱各跳各的，低频那块最猛，看着像仪表\n"
                    + "· 关 = 不分频段，整排跟着整体音量一起高、一起低，不再随机冲刺出尖柱，看着更安静\n"
                    + "· 开关当场生效，不用重启，状态也一起记在配置里\n"
                    + "· 柱状按当前高度档加了增益，常态能到七八成高，不再是一排小牙签；高的才走到黄、红"},
{"1.9.183", "柱状形态跟着改了一版，形态选择也换成看得见的卡片。\n"
                    + "· 柱状以前是「底灰蓝 / 中亮蓝 / 顶纯白」三段拼的白条，贴在深色桌面上就是一排死白的柱子，跟旁边的峰林根本不像一套东西\n"
                    + "· 现在整根柱走同一条竖向色带：底部深青 → 亮青 → 黄绿 → 黄 → 顶红，柱顶压一道细白线，矮条只到青绿、高条才发红\n"
                    + "· 柱身改成圆角，不再是硬邦邦的方头\n"
                    + "· 形态选择从三个文字胶囊改成三张卡片，每张直接画出这一形态长什么样，选之前就能看出区别\n"
                    + "· 选了「跟随专辑封面」时，柱状和峰林都固定用频谱色（封面色经常是浅灰/白，拿来画柱子就是一排白条），专辑色只给波形带那条丝带"},
{"1.9.182", "律动条多了一种形态：「峰林」，照着 X4 音乐频谱显示器做的。\n"
                    + "· 一片连着的实心山形峰群，不再是一根根分开的柱；鼓点一起就是一座座尖峰窜上来\n"
                    + "· 竖向一条频谱色带：底深青 → 亮青 → 绿 → 黄 → 顶红，峰越高越往红走\n"
                    + "· 顶边压一道亮白线，但每根峰都看得出轮廓\n"
                    + "· 峰顶上方飘着白色峰值点，冲上去后慢慢往下掉\n"
                    + "· 基线下面有淡倒影，像放在一块黑玻璃上\n"
                    + "· 右侧高频自然收低，整排是「一头高一头低」的频谱感，不是等高等高的墙\n"
                    + "· 这一形态固定用青色灯带，不跟专辑封面走，免得变成一条粉色山"},
{"1.9.181", "启动编排加了个「全部加入」，调车机拉应用不用一个个点了。\n"
                    + "· 选择应用弹层里，搜索框下面多了「＋ 全部加入 N」，N 是当前筛选里还没进序列的个数\n"
                    + "· 点一下就把这 N 个应用一次写进序列，已在序列里的自动跳过，不会重复\n"
                    + "· 右边胶囊切「含系统应用」后，车机自带的导航、音乐、设置也能一起灌进来\n"
                    + "· 灌完自动回列表，序列从头到尾就是全部应用，可以直接「试跑一次」看车机撑不撑得住\n"
                    + "· 每次加完会提示「已加入 N 个应用，序列共 M 步」，数了就能核对。"},
{"1.9.180", "律动条以前是自己晃，不是跟歌走。这版改成真跟音乐。\n"
                    + "· 频谱是真的：给了录音权限就从系统音频输出抓 FFT，16 段各管一个频段\n"
                    + "· 每根条（或波形带上的每个点）的高度直接由那一段的能量决定，不再用随机数 + 正弦凑\n"
                    + "· 幅度按整体峰值自适应：小声也能摆起来，大声也不会顶成一条直边\n"
                    + "· 起 30ms、落 240ms —— 鼓点一打就冲上去，落得快才有一下一下的感觉\n"
                    + "· 低频猛地抬起来时打一个「拍」脉冲，整排跟着抬一下\n"
                    + "· 有歌的时候，外观点里的预览块和放大窗也走真实频谱，不再用演示信号骗人\n"
                    + "· 没给录音权限还是老样子：按「有没有在放歌」合成律动，暂停会停，但跟不了节奏。"},
{"1.9.179", "白名单只列你自己装的应用，系统的一概不显示。\n"
                    + "· 之前列表里混着一堆 com.android.xxx（备用确认、运营商配置、权限帮助之类），翻起来费劲，现在按「系统预装 / 系统域包名 / 没有显示名」三条滤掉\n"
                    + "· 已经塞进白名单的系统件会自动清一次，白名单里只剩你装的那几个\n"
                    + "· 全盘扫描范围没变，系统应用照样在扫描明细里按清单下发清理，只是不再出现在白名单界面\n"
                    + "· 本机缓存那格不再卡在「计算中…」。"},
{"1.9.178", "内存清理改成全盘扫描 + 白名单。\n"
                    + "· 以前只扫「有桌面入口 + 系统预装」，现在把装过的应用全摆出来（纯框架件除外），慢一点但不会漏\n"
                    + "· 新增「清理白名单」卡：点「管理」进去，一行一个应用，点一下在「保护中 / 可清理」之间切\n"
                    + "· 白名单里的应用，全盘扫到也不下发清理指令；升级后第一次打开会自动把你已装的第三方应用都放进去，之后自己加减\n"
                    + "· 车机原厂那套（哈曼 HMI、车辆设置）固定保护，明细里标「跳过 · 车机原厂」\n"
                    + "· 清理设置那格点了直接滚到本页的开机清理卡，不再跳去高级设置；滑杆进度条也修亮了。"},
{"1.9.177", "内存清理页照着你给的那套布局重做了：大环形 + 分段数值 + 工具格。\n"
                    + "· 顶部换成环形进度：紫粉渐变弧 + 弧头亮点，中心是大号百分比，下面一行「已用 x GB」\n"
                    + "· 右边两笔账：累计清理（装到现在一共清出多少，跨版本累加）、本次清理（这一次释放多少）\n"
                    + "· 下面挂一条「可用 · 总量」胶囊，不用再在三格里找\n"
                    + "· 新增「内存分析」三格：已用内存 / 运行进程数 / 可清理数（点可清理那格直接扫）\n"
                    + "· 新增「常用工具」六格：深度清理（连清两轮 + 清自己缓存）、扫描后台、本机缓存（点击就清）、启动清理开关、清理记录、清理设置\n"
                    + "· 一键清理、开机自动清理、等待秒数都保留，位置下移\n"
                    + "· 所有数字都是真读的：没有可清的应用就显示 0，不会凑数。"},
{"1.9.176", "音乐联动只留缩略图，不再把整张封面挂内存里。\n"
                    + "· 汽水音乐这类播放器的通知大图常见 640~1080 边长，之前是整张缓存在静态字段里（1.6~4.6MB），现在统一收到 256 边（约 0.26MB），取色调色板完全够用\n"
                    + "· 同一张封面反复刷新时不再重新分配位图，只刷新时效，避免通知频繁更新带来抖动\n"
                    + "· 封面取色本来就缩到 48×48 再统计，这次把「存着的那张」也一起收了口径\n"
                    + "· 其余功能一个没动。"},
{"1.9.175", "液态玻璃上卡片；顺手按车机芯片（Atom x5-E3940 / HD Graphics 500，12 EU）把渲染重调了一遍。\n"
                    + "· 新增第三档卡面「液态玻璃卡」：顶部一枚压扁的液面高光、左右侧壁各一道折射亮带、底部一道厚度内阴影，外亮内暗双描边把边界卡死；和磨砂 / 毛玻璃三选一\n"
                    + "· 液态只上卡片：侧栏和弹窗仍是稳的磨砂参数，不做流动动效、不跑实时模糊\n"
                    + "· 玻璃底改成离屏烘一次、每帧只贴一张图：原来一张卡叠 6~8 层半透明，三张卡一帧要压约 5.8 GB/s 显存带宽，现在约 0.7 GB/s，在老核显上滚列表和拖滑块不再抢带宽\n"
                    + "· 液面高光 / 侧壁折射 / 底部阴影改成只在边缘窄条里混合，重建时填充面积降到原来三分之一\n"
                    + "· 缓存有 40MB 总预算、单块 1.6M 像素上限，超了就退回实时绘制，不会把车机内存和显存吃掉\n"
                    + "· 侧栏底部「赤兔自启」卡：版本号字号 10→15、颜色从暗灰提到浅灰白，原来那行「· x86 / ARM」去掉，只留 v1.9.175\n"
                    + "· 检查更新窗口的副标题同步去掉「· x86 / ARM 通用」；平台信息仍在高级设置的「应用版本」里，装机照样能核对\n"
                    + "· 其余功能一个没动。"},
{"1.9.173", "界面材质按规范重排，不再一套透明参数套所有地方。\n"
                    + "· 透明度分层：页面底不透明 → 卡片 88~90% → 侧栏 / 底部栏 95% → 弹窗 98% → 按钮始终不透明。越靠上层越实，文字和图标压在深色页面上也读得清\n"
                    + "· 颗粒只给卡片：卡片面积小，颗粒让雾面成立；侧栏和弹窗是大面积，加颗粒会显脏，一律不加\n"
                    + "· 边界：每层都有 1~1.2px 冷白描边 + 分层阴影（卡片 10 / 强调卡 12 / 操作区 8 / 弹窗 14），卡片不再和背景糊在一起\n"
                    + "· 侧栏、弹窗、卡片各用各的档位，同一类组件永远同一组数值；强调卡保留紫描边区分主次\n"
                    + "· 按钮不做玻璃：主按钮还是不透明渐变，柔光开关照旧；次按钮实色，点击区一眼能认出\n"
                    + "· 仍然不跑实时模糊（Android 8.1 没有 RenderEffect），材质全靠画，滚动不掉帧\n"
                    + "· 其余功能一个没动。"},
{"1.9.172", "「界面皮肤」收口：开关只留胶囊，卡片多了个真正的毛玻璃。\n"
                    + "· 开关形态撤回「细杆」「拨块」两种，只保留原来的胶囊 —— 车机上还是胶囊最稳，触控区也最清楚\n"
                    + "· 新增「毛玻璃卡片」：半透冷蓝底 + 左上冰蓝大反射 + 右上紫调反射 + 细颗粒散射 + 冷白亮边，玻璃的散射感出来了，不再是灰扑扑一片黑白\n"
                    + "· 「磨砂玻璃卡片」保留原样：半透深底 + 顶部一道柔光 + 斜向反光，几乎不带颜色\n"
                    + "· 两个卡面开关互斥：开了毛玻璃会自动关掉磨砂，反之亦然；都关就是原来的不透明深灰卡\n"
                    + "· 主按钮柔光不动，说明文案里的内缩量改成实际值 6 像素\n"
                    + "· 毛玻璃不用实时背景模糊（Android 8.1 不支持，RenderEffect 要 API 31），全部画出来，不跑离屏\n"
                    + "· 其余功能一个没动。"},
{"1.9.171", "加了「界面皮肤」—— 开关、卡片、主按钮三样都能换个样子，默认还是原来的。\n"
                    + "· 开关形态三选：「胶囊」是原来的；「细杆」是一根细横杆 + 压在上面的圆钮，开了杆子从紫到粉、钮外一圈紫光；「拨块」是小圆角方轨道 + 竖条滑块，开了整条轨道从紫到粉渐变\n"
                    + "· 「磨砂玻璃卡片」：卡片底换成半透明玻璃，上亮下暗 + 顶部一道高光 + 斜向反光，深色桌面上更贴；纯渐变画出来，不用实时模糊，不额外吃性能\n"
                    + "· 「主按钮柔光」：主按钮外面套两圈紫粉光晕（Android 8.1 画不到视图外面，这圈光是按钮矩形里让出来的，按钮往内让 9 像素），次要按钮不动\n"
                    + "· 入口在「高级设置」页第二段「界面皮肤」，卡里就有一排预览：三种开关并排摆着，开/关两态一起看，换完当场生效\n"
                    + "· 三样各管各的，可以只换一个；全切回默认就是原来的样子。开关形态对所有页面（开机启动 / 律动条 / 高级设置）一起生效\n"
                    + "· 其余功能一个没动。"},
{"1.9.170", "第一次打开先读免责声明，同意后才进主界面。\n"
                    + "· 新装或清过数据的，首屏是一张全屏声明卡：标题「免责声明」、五条正文（个性化工具 / 不收集账号不上传数据 / 素材来源 / 按现状提供 / 同意即生效），底下「立即退出」「阅读并同意」两颗按钮\n"
                    + "· 点「阅读并同意」会再弹一次「确认同意此协议开始使用本软件？」，选「确定」才写进配置，之后不再重复提示；选「取消」停在这一页\n"
                    + "· 点「立即退出」不写任何配置，顺手把桌面上那排律动条收掉，下次打开照样先弹\n"
                    + "· 声明挡着的时候，权限引导和更新说明都先不弹，免得盖在它上面\n"
                    + "· 「高级设置」页底多一张「用户协议与免责声明」，显示「已同意 / 未同意」，点开随时能再翻一遍\n"
                    + "· 老用户升级上来同样会看到一次（本次新增），看过一次就记住；其余功能一个没动。"},
{"1.9.169", "律动条现在真的跟专辑封面换色了 —— 以前取到色也像一排白条。\n"
                    + "· 修掉「取到色看不出」：柱状的三段以前被灰蓝/亮蓝冲淡（78%/86%）、顶段还是纯白，深色桌面上几乎看不出专辑色；现在底段压暗、中段本色、顶段略提亮，三段全用封面颜色\n"
                    + "· 「跟着当前歌曲换色」开着时，律动条不再要求配色必须停在「我的配色」：从预设切回别的配色后它照样跟着专辑变，不再和四周氛围灯对不上\n"
                    + "· 平滑升级：没取过封面色的（比如刚装、还没开过跟歌换色）仍是原来的冷白，观感不变\n"
                    + "· 顺带修掉一处「开了没反应」：以前内存里还没有一组配色时，跟歌换色的轮询直接跳过，永远等不到第一次取色；现在开关一开就会取\n"
                    + "· 「律动条外观」副标题补一句「颜色自动跟当前歌曲封面走，不用手调」\n"
                    + "· 其余功能一个没动。"},
{"1.9.168", "车机上取不到封面，多半是那个播放器的媒体会话只报标题、不报封面。这次加了一条兜底。\n"
                    + "· 新增：通知监听顺手把「媒体通知里的大图」留下来（带封面图的通知才收），封面取色时会话里没图就用它顶上\n"
                    + "· 会话压根没暴露、但通知里还留着刚放那首的大图时，也按它取（只认 5 分钟内的，免得拿到很久以前的旧图）\n"
                    + "· 专区里的自查行同时说明用的是哪种来源：会话封面 有 / 没带（有通知大图可顶）\n"
                    + "· 「跟着当前歌曲换色」走同一套取色，之前取不到封面就只能干看着，这次也一样能跟上\n"
                    + "· 其余功能一个没动。"},
{"1.9.167", "「从专辑封面取色」以前取不到只会甩一句含糊的提示，这次把卡在哪说清楚。\n"
                    + "· 「颜色自定义专区」里多一行自查：「通知使用权 有/没有 · 在放「歌名」· 封面 有/没带」，点一下重新查，旁边一颗「去开」直接跳系统「通知使用权」页\n"
                    + "· 取不到色时分因提示：没给通知使用权 / 系统里没在放音乐 / 这个播放器没带封面图，三种情况三句话，不再一律说「读不到封面」\n"
                    + "· 「跟着当前歌曲换色」打开时，如果配色还不是「我的配色」，现在会自动按当前这首取一套色并切过去，「我的配色」拍子当场变；取不到就把开关弹回关闭并说明原因，不再留个开着却没效果的开关\n"
                    + "· 律动条页副标题改成「底部那排律动条 + 四周那圈氛围灯」，跟现在页里的内容对上\n"
                    + "· 其余功能一个没动。"},
{"1.9.166", "四周氛围灯整块搬进「律动条」页，开机那一刻照旧亮。\n"
                    + "· 「高级设置 → 开机附加动作」里那串氛围灯项（总开关 / 效果预览 / 风格 / 配色 / 颜色自定义专区 / 跟着当前歌曲换色 / 样式 / 方向与厚度 / 预览效果 / 音乐律动 / 播放状态识别）整块搬到侧栏「律动条」页，紧跟在「底部律动条」下面\n"
                    + "· 高级设置页原位只留一行灰字「氛围灯那几项已搬到「律动条」页（侧栏第 5 项）」，不再重复一遍\n"
                    + "· 逻辑一行没改：开机启动那一刻四边照旧缓缓亮起、做完淡出；「点亮」试看 8 秒、效果预览跟着改、音乐律动照旧吃音频，全在律动条页里\n"
                    + "· 跳页只换挂载的页面，配置和开关状态都不动，车机上原来的设置照旧生效\n"
                    + "· 其余功能一个没动。"},
{"1.9.165", "「检查更新」从高级设置页底拎出来，单独挂在侧栏「赤兔自启」卡下面。\n"
                    + "· 侧栏最底部、身份卡正下方多了一颗独立按钮，文案就是它干的事：「检查更新」，不再和「版本与更新」那行挤在高级设置页底部\n"
                    + "· 点一下直接弹窗口并立刻开查（先「正在检查更新」过场：主路读 GitHub API，超时或被限速就改读 jsDelivr 的 version.json）\n"
                    + "· 查到有新版，这颗按钮当场变「升级到 vX」、底色由紫转暖橙，不用退出重进；已是最新就保持「检查更新」\n"
                    + "· 高级设置页底原来那行「版本与更新 + 检查更新」整行撤掉，页里到「设备与备份」就结束，少一处重复入口\n"
                    + "· 七项导航随剩余高度自动均分，行高由约 82 收到约 74，仍铺满不留空\n"
                    + "· 其余功能一个没动。"},
{"1.9.164", "入口行那个「打开」改成「检查更新」，点一下就查。\n"
                    + "· 高级设置页底部那行从「检查新版本 + 打开」改成「版本与更新 + 检查更新」，胶囊上的字就是它能干的事\n"
                    + "· 点「检查更新」直接弹窗口并立刻开始查（标题先写「正在检查更新」），不用再在窗口里点第二次\n"
                    + "· 查到有新版，胶囊就地变「升级到 vX」；查完还会把入口行的标签与副文案一起刷新，不用退出重进\n"
                    + "· 其余功能一个没动。"},
{"1.9.163", "下载不再扔通知栏：进度条和安装都在 APP 里。\n"
                    + "· 「下载并安装」不再交给系统 DownloadManager，窗口就地切成下载态：标题「正在下载 vX」+「走 GitHub 直链，下完就在这个窗口里点安装，不经过通知栏」\n"
                    + "· 窗口里一条 14dp 圆头进度条（紫→青渐变），旁边实时写「42% · 120 KB / 341 KB」；拿不到总长时自动改用来回跑的渐变光带\n"
                    + "· 总长兜底：先取 GitHub 附件的 size 字段填进分母，异常时回落 version.json 的 size\n"
                    + "· 下完就地变「下载完成 vX」：写出已存路径与体积，给「立即安装 / 蓝奏备用 / 关闭」；「立即安装」走 ApkProvider 交给系统安装器，重开即新版\n"
                    + "· 下载中可以取消（删掉半截 .part）；失败写明原因（HTTP 码 / 超时 / 落盘失败），给「重试 / 蓝奏备用」\n"
                    + "· 顺手删掉高级设置页底那句重复小字「赤兔自启 vX · 纯 Java 实现 · 无第三方依赖 · 适配 Android 5.0+…」，版本号在设备信息里已有\n"
                    + "· 其余功能一个没动。"},
{"1.9.162", "两处收窄：侧栏那张卡去掉一句，更新检查搬进独立窗口。\n"
                    + "· 侧栏底部身份卡删掉中间那句「开机一把过」，只留「赤兔自启」+ 底下一行「v1.9.162 · x86 / ARM」；卡片固定高从 168 收到 94，高度随字号自适应\n"
                    + "· 「版本与更新」从高级设置页底的一大张卡，收成一行入口（显示当前版本，有新版变「升级到 vX」），点开是独立圆角窗口\n"
                    + "· 窗口里一次看全：版本号、平台、说明、上次自动检查结果；点「检查更新」就地出结果（最新 / 有新版 / 失败三态），有新版直接给「下载并安装 / 蓝奏备用」\n"
                    + "· 自动检查照旧（进设置页静默一次、12 小时不重复），查到新版只把入口行标橙，不再往页面里堆大段文字\n"
                    + "· 其余功能一个没动。"},
{"1.9.161", "检查更新改成顺手自动查一次，不用每次手动点。\n"
                    + "· 进「高级设置」时后台静默查一次，12 小时内不重复查；查到有新版就 toast 提示，并把结果记进配置\n"
                    + "· 下次打开这一页，「版本与更新」卡片会直接写着「上次自动检查发现 vX，点右侧直接升级」，按钮也变成「升级到 vX」\n"
                    + "· 自动检查同样走 GitHub API，失败就退回 jsDelivr，两条都不通就静默失败，不打扰\n"
                    + "· 手动点按钮行为不变：当场重查，弹窗给下载 / 蓝奏两个出口\n"
                    + "· 其余功能一个没动。"},

{"1.9.160", "加了「检查更新」——没有服务器也能查，直接拿 GitHub 的发布页当版本接口。\n"
                    + "· 高级设置最底下多一张「版本与更新」卡，写着当前版本，点右边「检查更新」当场查\n"
                    + "· 主路读 api.github.com 上 chitu-bootmaster-releases 的最新 Release，拿 tag、更新说明和 APK 附件地址；匿名可用，一天查几次远没到 60 次/小时的上限\n"
                    + "· GitHub 不通或被限速时，自动退回 jsDelivr 上的 version.json（CDN 加速，国内一般比 api.github.com 顺）\n"
                    + "· 有新版弹窗显示版本号、当前版本、更新说明和来源，两个按钮：「下载并安装」走系统下载管理器（下完通知栏点一下就进安装界面）、「蓝奏备用」直接开蓝奏云\n"
                    + "· 已是最新就明说「已是最新」，失败也把原因摊开写清楚，并给一个「打开下载页」的退路\n"
                    + "· 不登录、不要 token、不上传任何设备信息；其余功能一个没动。"},

{"1.9.159", "以前没放歌的时候，律动条整块是隐身的，预览也跟着躺平，调参数根本看不出效果。这版让调试用的预览自己动起来。\n"
                    + "· 预览块和「放大查看」窗口改用一条演示信号（16 段合成频谱，低频高高频低，外面套 2.4 秒一拍的包络），跟真实频谱走同一套物理：同样有呼吸、有冲刺、有峰值残影\n"
                    + "· 所以没开音乐也能调：改密度、条宽、高度、形态，预览当场都在动，形状差别看得清\n"
                    + "· 桌面那条真律动条还是老老实实跟播放器走 —— 没歌就隐身，不拿演示信号骗人\n"
                    + "· 预览下面那行字改成「用演示信号一直在动，没放歌也能调」\n"
                    + "· 其余功能一个没动。"},

{"1.9.158", "律动条这一页的预览改到看得清了，侧栏底部那张身份卡也收了。\n"
                    + "· 页内预览块加高（低/中/高三档分别约 76/133/184dp，原来最高只有 134dp），丝带的雾、竖梳纹、辉光在这个尺寸里能看出层次，不再是一条线\n"
                    + "· 预览那行右边加了「放大查看 ›」，点开是一个占屏宽 86% 的大窗口：按当前高度档位放大到接近真实的厚度，标题下面实时显示当前这套参数，改哪一组窗口里当场跟着变\n"
                    + "· 放大窗口最厚不超过 340dp，不会顶出屏幕\n"
                    + "· 侧栏底部身份卡从固定 236 收到 168，「赤兔自启」28→22、「开机一把过」24→17、版本号 13→11、平台 12→10，内边距一并收窄，给上面七项导航让出空间\n"
                    + "· 页内底部说明把配色的说法改准：颜色跟当前歌曲的专辑封面走，关掉「跟随专辑封面」才用「我的配色」\n"
                    + "· 其余功能一个没动。"},

{"1.9.157", "波形带的颜色来源没问题，是专辑封面这一条，只是封面暗的时候丝带会跟着发闷，这版把亮度补上了。\n"
                    + "· 颜色照旧：开「跟随专辑封面」就取当前这首歌封面的三色，关着就用「我的配色」，都没设才是默认紫→品红→青\n"
                    + "· 新增一道提亮：三色先抬到能发光的亮度（HSV 明度不低于 0.88），灰白封面也给补到 0.62 饱和，所以还是那首歌的色，但不会糊成一条脏线\n"
                    + "· 只动波形带自己的取色，氛围灯和柱状的配色规则没碰\n"
                    + "· 其余功能一个没动。"},

{"1.9.156", "波形带换成发光丝带线，照你给的三张参考图做的。\n"
                    + "· 以前是三段实心色块叠出来的带子；现在不填实心，改成一根横向紫→品红→青渐变的细线，外面套四层由宽到窄的辉光\n"
                    + "· 线下面压一层很淡的雾（从上往下淡出），再补一层细竖梳纹，就是参考图中间那种细密纹理\n"
                    + "· 主线之外再加两条错开半拍的副线，看起来是一束光，而不是孤零零一根\n"
                    + "· 起伏幅度放大到容器的 58%，比上一版那条扁带更有浪感\n"
                    + "· 颜色跟配色走：开「跟随专辑封面」就是当前这首歌封面的三色，关着用「我的配色」，都没设才是默认的紫→品红→青\n"
                    + "· 其余功能一个没动。"},

{"1.9.155", "波形带重做：不再是一整面白墙，改成贴底的一条细波浪带。\n"
                    + "· 原来波形带是「每根条顶连线 + 从条顶一直实心填到屏幕底」，高度开「高」时整块白色铺到半屏，桌面图标全压在底下，看着像一摊雪\n"
                    + "· 现在改成一条等厚的丝带：带厚固定，只随音量在底部上下起伏；「高」档的起伏幅度也只到屏幕下半截，不盖图标\n"
                    + "· 三段配色重新分：底段灰蓝更薄、中段亮蓝、顶段只留一道细白边（20%），不再是三层大色块叠在一起\n"
                    + "· 顶边多做一遍平滑，浪峰不再一颗颗圆鼓包\n"
                    + "· 顺手修了个遮挡：以前在这个 app 自己的界面里点任何一组外观，底部条都会重新挂回屏幕最上层，正好压在这一页的字上；现在前台一律不收，退到桌面才出来\n"
                    + "· 怕调完看不见效果，在「律动条」页的卡片里加了一块缩小预览，改哪组这块当场跟着变，高度档位也跟着变\n"
                    + "· 其余功能一个没动。"},

{"1.9.154", "律动条从高级设置里拎出来，单开一页。\n"
                    + "· 侧栏在「网络存储」下面多了一项「律动条」，图标是一排高低不齐的频谱竖条\n"
                    + "· 新页面最上面是「底部律动条」总开关，开着就是屏幕上那排条，关掉整排消失，和四周氛围灯互不影响\n"
                    + "· 下面「律动条外观」还是原来那六样，一页全摆开：贴哪边、长度、高度、密度、条宽、形态（柱状 / 波形带），点一下当场生效\n"
                    + "· 高级设置里去掉了重复的那两行，以后只在这页调，不用再往回翻\n"
                    + "· 其余功能一个没动。"},

{"1.9.153", "左侧栏重排：菜单吃掉空白、底卡加厚、品牌标换线稿。\n"
                    + "· 六个菜单项不再挤在顶部，行高按剩余空间均分铺满，下面那片大空白变成行间距；行高变大，车上盲点的热区也变大\n"
                    + "· 底部「赤兔自启」卡片加高到贴住侧栏底部（留安全边距），标题放大，中间一句大字「开机一把过」，版本号与「x86 / ARM 通用」压到卡片最底一行、字号缩小颜色调暗\n"
                    + "· 版本号那枚紫色胶囊去掉，改成普通灰字，不再抢视线\n"
                    + "· 卡片底色比侧栏底色亮一档，配一圈细深灰边框，不再和背景糊成一片\n"
                    + "· 左上角品牌方块里的实心闪电换成细线轮廓闪电，渐变也收了饱和度，不再一块亮蓝压在顶上\n"
                    + "· 功能一个没动。"},

{"1.9.152", "律动条多了一种形态：波形带。\n"
                    + "· 以前只有柱状 —— 一根根分开的条；现在「律动条外观」里多了第六段「形态」，可切「柱状 / 波形带」\n"
                    + "· 波形带是把每根条的顶用平滑曲线连起来，下面整片填充，顶部随音量起伏成一条波浪，不再有缝\n"
                    + "· 填充沿用三段配色：底部灰蓝、中部亮蓝、顶部纯白，跟着封面取色时一样按取到的三种颜色走\n"
                    + "· 切换当场生效，不用重进 app；高度三档、密度、条宽、长度、贴哪边这些跟形态互不影响\n"
                    + "· 其余功能一个没动。"},

{"1.9.151", "律动条高度三档重做，「高」能真正顶到屏幕一半了。\n"
                    + "· 以前「厚度」三档是屏高 8% / 14% / 20%，而且被 240px 卡死，900px 高的屏最多只到 27%，怎么点都到不了半屏\n"
                    + "· 现在改名叫「高度」，三档：低 14% / 中 33% / 高 50%，上限放开到 55%，不再有 240px 的夹子\n"
                    + "· 「高」档的常态也一起抬起来 —— 一排条齐刷刷占到屏幕中线附近，零星几根冲刺时顶到 50%，不再是一排贴着底边的矮桩\n"
                    + "· 顺手修了个底层的坑：浮层原来按竖屏尺寸算（900×1600），50% 被当成 800px，几乎铺满整屏；现在按横屏的长边/短边算，50% 就是 450px\n"
                    + "· 低档还是原来的样子，没动；中档夹在中间，约到屏幕三分之一\n"
                    + "· 每根条改成分三段配色：底部灰蓝、中部亮蓝、顶部纯白，矮条也能一眼看出三层（跟着封面取色时，三段按取到的三种颜色走）\n"
                    + "· 密度、条宽、长度、贴哪边全没变。"},

{"1.9.150", "把设置页那些看不懂的说法全换成大白话，功能一个没动。\n"
                    + "· 「音频判据」改名「播放状态识别」—— 这个名词以前没人看得懂；副标题直说「底部条停不下来、暂停了还在跳？点开看它靠什么判断你在放歌」\n"
                    + "· 里面那堆技术词也翻了：系统标志 / 媒体会话 / 播放配置 → 系统标记 / 播放器上报 / 播放器状态；STARTED 几条 → 真的在出声几个\n"
                    + "· 「试看 8 秒」改名「预览效果」，副标题改成「在真实屏幕上亮一圈，8 秒后自动收起」\n"
                    + "· 氛围灯配色 / 氛围灯样式 / 颜色自定义专区 / 跟着当前歌曲换色 / 音乐律动 / 底部律动条 / 方向与厚度，七条副标题全部重写，改成「这条管什么、开了会怎样」\n"
                    + "· 「音乐律动」和「底部律动条」以前看不出区别，现在各自写明：一个管四周那圈灯，一个管屏幕最下沿那排条，互不影响\n"
                    + "· 「律动条外观」右边胶囊从「底部 · 全宽 · 厚 · 中/中」改成「贴底 · 满宽 · 中厚 · 标准 · 中条」，每段都带名词，不再有斜杠\n"
                    + "· 密度三档不再写死「约 60 / 94 / 133 根」（那是 1600 宽屏的数），改成「稀疏 · 缝宽 / 标准 · 默认 / 密排 · 缝窄」—— 换车机、改长度都不会对不上\n"
                    + "· 弹窗五段标题改成「贴哪边 / 长度（占屏宽）/ 厚度（占屏高）/ 密度（一排排几根）/ 条宽（每根多粗）」\n"
                    + "· 色调、布局、功能项一个没改，只是把说明文字说成人话。"},

{"1.9.149", "律动条的密度和条宽也能调了，以前只有位置、长度、厚度三段。\n"
                    + "· 「律动条外观」多了两段：密度 · 条间距（疏约 60 根 / 标准约 94 根 / 密约 133 根，按 1600 宽屏算）、条宽（细 / 中 / 粗）\n"
                    + "· 间距没有单独一项 —— 条数定了节距，条宽占了节距的一部分，剩下的才是缝。所以调「密 + 粗」是几乎连成一条带，调「疏 + 细」是一根根分开的针\n"
                    + "· 改完当场重算条数和条宽，不拆浮层、不重建 View；底色光晕、顶部胶囊半径都跟着条宽一起缩\n"
                    + "· 默认还是标准密 + 中宽，跟上一版的观感一样，不动设置的人看不出差别\n"
                    + "· 行右边那颗胶囊现在会显示「底部 · 全宽 · 中 · 标准密 · 中宽」，调完立刻变\n"},
{"1.9.148", "跟着歌换色：切下一首，灯自己就变了，不用再点「从专辑封面取色」。\n"
                    + "· 设置页「颜色自定义专区」下面多了一个开关「跟着当前歌曲换色」，打开就行，不用手动点取色\n"
                    + "· 每 1.5 秒问一次系统「现在放的是哪首」，歌名或歌手一变就去读新封面；切歌那一下会等 600ms，等播放器把封面补上再取\n"
                    + "· 取色规则还是 12 个色相桶取前三、饱和与亮度托一档，一首歌一套三色，跟手动点出来的完全一样\n"
                    + "· 只改「我的配色」这三色，不动你现在选的配色和样式；没挑过「我的配色」的人不会被强行塞颜色\n"
                    + "· 换色当场生效：桌面上已经挂着的那盏氛围灯、底部律动条一起换，不用重启 App、不用重开浮窗\n"
                    + "· 手动在探索 / 收藏 / 手动调色 / 封面取色里挑的色会先留住，等下一首再接管\n"
                    + "· 后台每 1.5 秒一次 Binder 查询，没开这个开关就整段跳过\n"},
{"1.9.147", "图标换成「白车 + 蓝天」：车还是那台赤兔，只把底换了。\n"
                    + "· 底子从原来的深蓝黑柔光改成从上到下的蓝天渐变：顶上深蓝 #093468，中间 #2575B7，底下浅蓝 #70B6E6\n"
                    + "· 车按画板 78% 摆正居中，前脸朝左、原车的黑白轮毂和格栅一块没动\n"
                    + "· 车机桌面会把图标压成灰度，所以底色没敢用太浅的天蓝，中间那段压在中灰，白车轮廓还立得住\n"
                    + "· 自适应图标的前景、单色层、旧包兼容用的方图三套同步，圆角和方图都不会露出旧底\n"
                    + "· 48 像素缩略下也能认出是一台 SUV，不至于糊成一块白斑\n"},
{"1.9.146", "「我的配色」现在一路管到底：氛围灯、音乐律动、底部律动条用同一套三色。\n"
                    + "· 以前从专辑封面取到的颜色只喂给氛围灯，底部那排频谱条是写死的冷白，两边各走各的\n"
                    + "· 现在切到「我的配色」，这排条按横向位置在三个颜色里过渡：左端第 1 色、正中第 2 色、右端第 3 色\n"
                    + "· 基线那条亮芯跟着配色走，但掺了四成白，保住原来那条细亮线，不至于糊成一片\n"
                    + "· 探索 / 收藏 / 手动调色 / 从专辑封面取色，四条入口套用后都立刻换色，不用重启 App\n"
                    + "· 选回其余 7 套预设时，这排条自动退回原来的冷白\n"
                    + "· 条子本身的粗细、位置、长度、透明度、暂停隐身逻辑一概没动\n"},
{"1.9.145", "图标重新做了一版：还是那台赤兔，只把背景换成深蓝黑的柔光底。\n"
                    + "· 车形原样保留，先把车抠成独立图层，再按 71% 的画板比例重新排布，四周留白均匀，小格子里不顶边、不切轮子\n"
                    + "· 背景是一层很淡的径向光：中间偏上一点亮，往四角沉下去；落在车机黑底桌面上像车被灯打亮，不像贴了张灰照片\n"
                    + "· 整张只用深底 + 白车两级明暗，转灰度反而更清楚：黑车顶、白车身、黑轮毂，轮廓都在\n"
                    + "· 自适应图标三件套齐了：背景走 XML 径向渐变（矢量，不占体积），前景是透明车图层，Android 13+ 的单色层给了一份白色车形剪影\n"
                    + "· 前景压成 WebP（432 那张 83KB → 9.6KB），旧的落地图标改用 JPEG，五档密度合计 45KB，比上一版还小\n"},
            {"1.9.144", "换了 App 图标：原来那张白车照片缩到车机尺寸、再被转成黑白，只剩一团灰。\n"
                    + "· 新图标只有一个白环 + 一道闪电：不靠颜色、不靠渐变，转灰度、贴在黑底车机桌面上照样清楚\n"
                    + "· 深底自带，不再靠透明背景；自适应图标补了单色层，Android 13+ 的「主题图标」直接拿它去上色\n"
                    + "· 同一套图形导了 5 档密度（48 / 72 / 96 / 144 / 192），车机那种小格子也不再糊\n"},
            {"1.9.143", "这一版加了「颜色自定义专区」：氛围灯第 8 套配色，你自己挑。\n"
                    + "· 入口在「高级设置 · 外观」组，紧跟在「氛围灯配色」下面，一行点开就是色板页\n"
                    + "· 14 套三色现成配色：黑卡 + 三颗扣在一起的圆点，右边 ＋ 收进收藏；每页 8 套，下方「上一组 / 下一组」翻页，一屏看全不用滚\n"
                    + "· 收藏页：点卡片直接套用，✕ 移除；最多 24 套，写进配置，重启还在\n"
                    + "· 「从专辑封面取色」：读正在播放那首歌的封面，量化成 12 个色相桶取前三，再把饱和、亮度托一下，取完先给你看一眼三颗再决定用不用\n"
                    + "· 「手动调色」：12 色相 × 4 档明度，点 3 下依次定第 1/2/3 个颜色，饱和度压在 0.30~0.56，不出霓虹\n"
                    + "· 选中即生效：写进「氛围灯配色 · 我的配色」，预览立刻换，原来那 7 套一点没动\n"
                    + "· 顺带修了个老毛病：弹窗「内容超过一屏就内部滚动」其实一直没真生效（量宽度时窗口还没排版就返回了），长列表不会再顶到按钮上\n"},
            {"1.9.142", "核心是两件：让「暂停」真的停，让条长得像样。\n"
                    + "· 修根：上一版加的「媒体会话」判据其实一直没生效（上下文没赋值，永远查不到会话），所以汽水一暂停还是跳；现在补上了，实测暂停 0.7 秒判据就转 false、0.3 秒隐没\n"
                    + "· 判据改成 200ms 一问并缓存，不再每 40ms 打一次 Binder，车机上更省更稳\n"
                    + "· 观感重做：灰光晕、峰值残影、顶端光团全部删掉 —— 它们贴在深色桌面上就是一个一个灰方块，正是你说的「大方框」\n"
                    + "· 现在是干净的冷白胶囊：节距 17px、1600 的屏约 94 根、条宽 5px，从最左铺到最右，底对齐\n"
                    + "· 底部整块柔光和灰横带删掉，基线收成 1px 淡白线，不再糊成一条框\n"
                    + "· 日志：判据变化、条显示 / 隐身都写一行，真机「运行日志」里能直接看\n"},            {"1.9.141", "这一版专治三件事：条要铺满、条要圆角、暂停要真的停。\n"
                    + "· 铺满整条底边：不再封在中间 780px（那就是左右两头空着的原因），条数按屏宽算，1600 的屏约 145 根、900 的屏约 82 根\n"
                    + "· 圆角：条不再是大方框，按真实高度画圆角，头顶是半个胶囊；矮条半径自动收，不会糊成椭圆\n"
                    + "· 暂停真停：加了一层「媒体会话」判据 —— 播放器自己上报的状态，按下暂停那一刻就是 PAUSED；要给它「通知使用权」才生效，设置页新增「音频判据」一行自查\n"
                    + "· 判据顺序：媒体会话 → 播放配置 → 系统标志，哪层能用用哪层；没有媒体会话才回退，不会因为换判据就永远不动\n"
                    + "· 顺手收紧：没歌 0.30 秒就开始淡、0.16 秒淡完，淡完连基线都不画"},            {"1.9.140", "「试看 8 秒」挪了位置：从页面底部的「跟音乐」组里提上来，放进「外观」组末尾，紧跟在「方向与厚度」下面。\n"
                    + "· 改完风格 / 配色 / 样式 / 厚度，手指不用再往下拉一屏，抬眼就是「点亮」按钮\n"
                    + "· 上下留白按外观组统一成 12，和其他四行对齐，不再像夹在中间的一行\n"
                    + "· 功能一点没动：点亮当前屏幕一整圈、8 秒后淡出；连续点也不会互相把灯掐掉"},            {"1.9.139", "底部律动条按你给的那份参考重画：条距压紧、条数加上去，整排才连成一条带，而不是一根根孤立的针。\n"
                    + "· 48 根加到 80 根，节距 16px 收到 9.75px，条宽 3px、缝 6.7px，密度接近你发的 HTML\n"
                    + "· 常态压到 2.5%~11%，只有零星单根冲刺（最多同时 3 根），整体低伏、零星跳\n"
                    + "· 柔光加强：每条散到条宽 4 倍多、透明度提高，矮条也有棉絮似的边，不再是一排小点\n"
                    + "· 顺手减负：去掉重复的雾层和条身外圈，80 根比 48 根还省，稳定 5ms 一帧\n"
                    + "· 暂停依旧 0.45 秒后整块淡出、连基线都不画，隐身不变"},
            {"1.9.138", "暂停后律动条还在跳，上一版没根治。真因是「有没有歌」这个判据本身不准：播放器按暂停时通常不释放音频轨，系统照样报告有歌在放，于是它一直按有歌在画。\n"
                    + "· 判据换成播放器的真实状态：只有状态是「正在播放」才认作有歌，处于暂停 / 停止的一律不算\n"
                    + "· 读不到播放器状态时（老系统或权限受限）自动退回旧判断，不会因为换判据就永远不动\n"
                    + "· 认作没歌之后：0.45 秒宽限，随后目标高度归零、0.2 秒整块淡出，淡完连基线都不画，屏底干干净净\n"
                    + "· 恢复播放立刻淡回来，切歌、暂停再播都不会闪断"},
            {"1.9.137", "暂停后那排律动条还在慢慢上下起伏，看着像根本没停。原因是「常态呼吸」一直在跑，它压根没判断有没有歌：\n"
                    + "· 没在放歌就不再呼吸：留 0.9 秒宽限（暂停、切歌不会立刻闪断），过了就把整排目标高度压到 0\n"
                    + "· 整块一起淡：0.16 秒淡入、0.26 秒淡出，淡完连基线都不画，屏底干干净净，也就是你要的隐身\n"
                    + "· 淡完就停重绘，手机和车机都省一点电\n"
                    + "· 补一层判据兜底：少数系统 isMusicActive 恒为 true，那就看频谱能量，连着 2.5 秒一点动静没有也按「没放」算\n"
                    + "· 恢复播放立刻淡回来，不用重启 app\n"
                    + "· 顺带：安装包仍是 x86 / ARM 通用，车机和手机都能装"},
            {"1.9.136", "手机装不上，提示「应用与您的手机不兼容」：之前只打了 x86 一种架构，ARM 手机一看指令集对不上就直接拒装。\n"
                    + "· 安装包现在同时带 x86 / x86_64 / armeabi-v7a / arm64-v8a 四套原生库，车机、手机、模拟器一个包通吃\n"
                    + "· 原生库只有 4~5 KB，四套加起来才多 7 KB，体积没受影响\n"
                    + "· 车机侧行为和上一版完全一致，不用重装\n"
                    + "· 装到手机上首次要授「显示在其他应用上层」，权限弹窗点允许即可"},
            {"1.9.135", "底部那排律动条整个重画了一遍，之前 30 根粗细一样的柱子看着发木：\n"
                    + "· 条数 30 → 48，节距从 26px 收到 16px，靠密度出「一排细光条」的面，不再是一根根柱子\n"
                    + "· 每根条从「整根均匀渐变」改成「顶部亮白、往下渐隐的半透明」，顶端不再顶着一颗方头\n"
                    + "· 条与条之间加了一层横向柔光雾，细线才连成一条会起伏的光带，否则就是 48 根针\n"
                    + "· 新增峰值残影：冲到顶之后留一条更亮的细线慢慢往下淌，电平表那个味儿\n"
                    + "· 呼吸相位改成「随位置线性偏移」的行波，整排是同一道波推过去，不再各抖各的\n"
                    + "· 冲刺概率提高一倍多、常态高度拉开到 5%~27%，有起伏才有节奏\n"
                    + "· 基线和底光跟着整体能量呼吸：音乐一响，底座先亮起来"},
            {"1.9.134", "氛围灯这一整段重排了一次，之前一屏 9 行长说明确实太挤：\n"
                    + "· 「绕行方向」和「线条厚度」合成一行「方向与厚度」，点开里面是方向两档 + 一条滑条；行尾直接显示「顺 · 50%」\n"
                    + "· 前面加了「外观」「跟音乐」两个小分组标题，一眼能看出哪几行是挑样子、哪几行是跟音乐有关\n"
                    + "· 每行的说明压到一行短句（原来最长的一条有 80 个字），意思没丢：跑圈是什么、律动停了会怎样，点开列表里还是一条条写着\n"
                    + "· 「音乐律动条」改名「底部律动条」，跟下面那行「律动条外观」正好接得上\n"
                    + "· 功能没删：风格 4 套、配色 7 套、样式 23 种、方向两档、厚度 40~220%、音乐律动、底部律动条、外观、试看 8 秒，一个不少"},
            {"1.9.133", "音乐律动这条链路修通了，之前「选了律动样式却不动」和「开了开关灯反而没了」两个坑一起补上：\n"
                    + "· 选「律动 / 律动波」会自动打开「音乐律动」，不用你再去找那个开关\n"
                    + "· 判不到在放歌时不再整圈熄灭——车机把音频走独立功放时 isMusicActive 可能是恒 false，那样开开关等于把灯关死。现在只收敛成一条静止的淡光（约三成亮度、几乎不走）\n"
                    + "· 放歌时亮度抬 22%、速度翻倍（0.020 → 0.042），静止态只有 18% 速度，两边的差别一眼能看出来\n"
                    + "· 律动样式在静止时也留一排很短的块，不会在暂停那一刻变成一片空白\n"
                    + "· 判据加了兜底：isMusicActive 报不准但有能量时，按「在放歌」算"},
            {"1.9.132", "氛围灯这轮的几件事都落在明面上了：\n"
                    + "· 样式备注全部改成大白话，每条前面先标清楚是「绕屏一圈」「单边往复」还是「跟音乐」\n"
                    + "· 围着屏幕转一圈的那个叫「跑圈」，备注直接写成【绕屏一圈 · 你要的就是这个】一整条实线贴四边绕一圈\n"
                    + "· 样式列表的缩略图原来几乎全黑 —— 光带正好压在圆角上被裁掉了，现在往里收 6px、线也加粗，一圈光看得见\n"
                    + "· 打开「音乐律动」后，没在放歌的时候整圈淡到看不见（约半秒），一按播放自己亮回来\n"
                    + "· 修掉一个老 bug：音乐律动开关原来只在点它那一下赋值，冷启动/开进服务时其实没生效\n"
                    + "· 本应用在前台时自动收掉底部的律动条，不再压住设置页的说明文字"},
            {"1.9.131", "氛围灯「绕屏一圈」这条线按参考 App 补了细节，现在能真正调了：\n"
                    + "· 绕行方向：顺时针 / 逆时针两档，所有绕着边跑的样式都跟着掉头\n"
                    + "· 线条厚度：40%~220% 连续滑条，线宽和外圈光晕一起变，亮度不变\n"
                    + "· 线 / 点 / 刻度类样式底下加了一层贴边柔光，线像灯管而不是贴纸\n"
                    + "· 「彗星」的拖尾拉长了一档：亮头之后急降，远段留一条淡长尾，更像参考里那个「追逐」\n"
                    + "· 设置里位置就在「氛围灯样式」下面两行，改完上面的预览立刻变"},
            {"1.9.130", "底部那排律动条重做了，现在是一排 30 根冷白细光条，贴着一根不动的基线呼吸。\n"
                    + "· 观感：常态只有 2.5%~11% 高，两根不同频率的正弦让它慢慢游走，像电平表待机\n"
                    + "· 冲刺：每根自己随机抽，冲上去 0.55~0.97 高，顶上咬住 70~220ms 再慢慢淌下来，落完冷却 0.5~2.2s\n"
                    + "· 同时最多 3 根冲，不是全场齐跳，所以节奏有起伏\n"
                    + "· 条后面跟一团柔光，落后实条一拍，短条几乎不留光、长条顶上一团光晕\n"
                    + "· 整个只改 scaleY，一条渲染循环统一驱动，不占额外线程\n"},
            {"1.9.129", "「媒体音量」那个滑条以前只把数存下来、等开机流程才执行一次，所以你拖着它当然不动。改成拖哪就是哪：\n"
                    + "· 条一动就直接改系统媒体流，正在放的歌当场变大小声\n"
                    + "· 上限不再写死 15，按系统 getStreamMaxVolume 取（车机常见 30/40）\n"
                    + "· 最左 -1 仍是「不碰系统音量」，那一档只记着、不动手\n"
                    + "· 下面多一行「当前系统媒体音量 x/y」，点一下就读一次\n"
                    + "· 只改系统媒体流；车机若把音量固定在功放/sound system 上，这里改了也不动，那种得用车机自己的音量旋钮"},
            {"1.9.128", "氛围灯加了「波浪」这一类，就是参考 App 里「波浪」那一栏的样子：\n"
                    + "· 波浪：一条正弦线贴着四边走，像心电图贴着边爬\n"
                    + "· 波浪 · 双：两条反相的波线叠在一起，中间留一道缝\n"
                    + "· 波浪 · 上下：只在上下两条边起波，左右留空，最克制\n"
                    + "· 摆幅直接吃音乐能量：响的时候起得高、跑得快，静音时贴着边几乎拉直（配合「音乐律动」开关）\n"
                    + "· 样式列表改成四组：流光·柔光 / 线点刻度 / 音乐律动 / 波浪，好找一点"},
            {"1.9.127", "律动条能调外观了：\n"
                    + "· 位置：贴底边 / 贴顶边\n"
                    + "· 长度：60% / 80% / 全宽 —— 不满宽时居中，柱子粗细和疏密不变\n"
                    + "· 厚度：薄 / 中 / 厚（屏高 8% / 14% / 20%，夹在 40~240px）\n"
                    + "· 改完立刻生效，不用重启、不用重开浮层\n"
                    + "· 默认还是贴底、全宽、中，跟上一版看着一模一样"},
            {"1.9.126", "加了屏幕底部那排频谱柱：\n"
                    + "· 就是桌面最下沿那一排细竖条，播歌时随音乐高低摆，暂停就落回一条几乎看不见的线\n"
                    + "· 它跟四边那圈氛围灯不是一回事：这是常驻的，只要本应用在运行就一直挂在那儿，不占焦点、不挡点击\n"
                    + "· 按 16 段频谱驱动，低频厚、高频薄，相邻柱错半个相位，看着像一排而不是一整块\n"
                    + "· 30fps 重绘，静音时整条压到 2.5px 高、透明度降到 22，看着就是停了\n"
                    + "· 高级设置里单独一个开关「音乐律动条」，关掉就撤掉浮层，默认开着"},
            {"1.9.125", "氛围灯加了「音乐律动」：\n"
                    + "· 新增一个独立开关「音乐律动」：播歌时灯跟着节奏跳，暂停就停；跟另外 18 种样式互不影响，开关关掉照常用\n"
                    + "· 新增两种样式：律动（跑马线跟着能量跑，响的时候块更长更亮、也跑得更快）、律动波（整圈柔光随低频起伏，安静时只剩一条微光线）\n"
                    + "· 真实频谱要录音权限；不给也行 —— 用系统「有没有在放歌」合成一套包络，暂停一样会停，不会亮着不动\n"
                    + "· 采样 8000Hz、40ms 一次，快升慢落（约 250ms 落下），不会跟着每一帧抖成闪烁\n"
                    + "· 车机若把音频走独立功放、Android 混音里没数据，会自动退到合成包络，界面不会卡住"},
            {"1.9.124", "设置页那块氛围灯预览缩小了：\n"
                    + "· 以前宽度铺满整个内容区，高度按 16:9 顶到 358px，一块黑屏占掉半屏，看着压人\n"
                    + "· 现在最多占内容区宽度的 52%，整体居中摆，四周留白，像一块挂在墙上的小屏\n"
                    + "· 另外加了高度上限：不超过屏高的 30%。之前只在窄屏上算，12.3 寸 1920×720 上车机按满宽算会到 843px，直接顶出屏幕\n"
                    + "· 比例仍是严格 16:9，灯带厚度跟着尺寸自适应，跑马线的块不会因为变小就连成一条\n"
                    + "· 顺带修了更新弹窗的排版：以前每条正文自己带「· 」，外面又补一个，渲染成「· · 」，现在不再重复"},
            {"1.9.123", "氛围灯新增「跑马线」：\n"
                    + "· 照 Muviz Edge 的默认灯效做的：一圈等距短色块，整列块沿边框滚动\n"
                    + "· 每块颜色固定（按块序号取配色），块与块之间留 22% 的断口，滚起来才有「跑马灯」的断续感\n"
                    + "· 厚度比「跑圈」薄一档，拐角处自动拆成两笔，不会切进屏幕里\n"
                    + "· 顺手修了两处：周长参数改成按弧长等分（以前每边各占 1/4，长短边不同的屏上段长差 2.7 倍）；预览框改成按 16:9 自适应，四边都看得见\n"
                    + "· 上一批的「跑圈」保留：它是一条连续色带在流动，这个是碎块在滚，两种都在"},
            {"1.9.122", "氛围灯加了「线 / 点」类样式（第一批）：\n"
                    + "· 新增 6 种走法：虚线框 · 四段断口 · 刻度阵列 · 圆点绕圈 · 粒子点 · 跑圈\n"
                    + "· 这几种不再靠「贴边一层光带」，改成把屏幕一圈当成一条闭合路径，按周长参数化摆线、摆点\n"
                    + "· 虚线框断口会自己往前走；刻度阵列长短随波纹起伏；圆点绕圈像跑道灯；粒子点大小交替\n"
                    + "· 缩略图和效果预览照旧，选之前就能看见\n"
                    + "· 下一批：波浪类（S 形摆线 / 粗波浪 / 上下切片）+ 粒子飘散"},
            {"1.9.121", "高级设置里的氛围灯加了实时预览：\n"
                    + "· 三行（风格 / 配色 / 样式）上面多了一块长条预览，和全屏那盏走同一条绘制链，30fps 实时在跑\n"
                    + "· 改配色、改样式、套风格，这块立刻跟着变，不用点「试看 8 秒」、更不用等开机\n"
                    + "· 配色列表每行前面加了一条四色渐变块，7 套配色扫一眼就能挑\n"
                    + "· 样式列表每行前面加了 128 × 60 的迷你预览，11 种长什么样直接看，不用一个个点进去试\n"
                    + "· 预览只在页面可见时才刷新，切到别的页自动停；「试看 8 秒」保留，用来在真实全屏上看一圈"},
            {"1.9.120", "进度浮窗的停止按钮改成完整的两个字「停止」：\n"
                    + "· 上一版是 44px 圆里塞一个「停」字，只有一个字、得靠颜色猜它干什么\n"
                    + "· 现在做成 96 × 44 的胶囊，横排「停止」两字、加 0.06 字距，一眼看清\n"
                    + "· 底色从 33% 提实到 60% 红、描边从 50% 提亮到 70%，深色卡上更跳\n"
                    + "· 位置仍在第一行最左端（驾驶位一侧），点下去照样当场中断\n"
                    + "· 实测：第 1 步点「停止」，标题转「已停止」、计数停在 1/14，后续 13 步不再执行"},
            {"1.9.119", "启动进度浮窗改成面向主驾驶：\n"
                    + "· 「停」按钮从标题行最右端挪到最左端，主驾一伸手就够得到，不用越过整块屏\n"
                    + "· 按钮直径 36 → 44，红底红边的圆形，开着车盲按也不容易点空\n"
                    + "· 整条浮窗默认不再水平居中，改成贴屏幕左上角（驾驶位一侧），距左 24、让开状态栏\n"
                    + "· 位置记忆键升级到 pos_v7，老位置失效一次、回到新默认，之后拖动仍然记得\n"
                    + "· 实测：第 1 步时点「停」，标题变「已停止」、副标题变「手动中止 · 后续步骤不再执行」，流程当真不往下走"},
            {"1.9.118", "氛围灯按「低饱和 + 柔边 + 少撞色 + 有层次」整体重做，并把两行改成点开选：\n"
                    + "· 配色 3 → 7 套，全部同色系低饱和：极光 / 霓虹 / 单色紫 / 雾蓝 / 冷白 / 紫蓝 / 蓝紫青绿\n"
                    + "· 色板不再顶满饱和度，压到 0.52 上限、0.22 下限，深底上不再出刺眼霓虹\n"
                    + "· 样式 7 → 11 种，新增柔焦（整圈雾光无硬边）/ 流光（贴边一条细亮线）/ 四角（四角向边中衰减）/ 上下（上下为主、左右极淡）\n"
                    + "· 光带深度收到屏高 7.6% 的宽雾面，灯芯降到 2px、不再过曝成白边\n"
                    + "· 叠层从 10 加到 12：每层基准 alpha 0.20、按 t^1.35 递增到芯层 0.52，衰减连续、没有亮度台阶\n"
                    + "· 新增「氛围灯风格」一行：磨砂柔焦 / 线性流光 / 四角微光 / 上下呼吸，点一下同时套好配色和样式\n"
                    + "· 「氛围灯配色」「氛围灯样式」两行不再点一下循环换一档，改成点开一张列表，每项带一句说明\n"
                    + "· 单独改配色或样式后，风格 pill 自动变「自定义」，不会再假显示某个预设\n"
                    + "· 设置页滑 6 次：462 帧、Janky 0%、50th 5ms、99th 13ms；包体不变 460,452 字节"},
            {"1.9.117", "氛围灯整体重做画法，解决上一版「一圈灰雾、像贴了几条色带」的问题：\n"
                    + "· 改用 ADD 混合叠加：光往画面上「加」而不是盖住，半透明色压在暗底上不再被稀释成灰\n"
                    + "· 一条灯由 10 层递窄的光叠出来，沿径向连续衰减，4 层时那种亮度台阶消失\n"
                    + "· 最内侧 3~4px 灯芯掺白过曝，边缘是一条真正的亮线，不再是一块宽色带\n"
                    + "· 宽度收到屏高 4.8%（1600×900 上约 43px），只贴边、不压内容\n"
                    + "· 三套配色全改成同色系小幅渐变，不再是紫蓝青粉四个撞色分给四条边\n"
                    + "· 色板统一顶满饱和度并保住明度，避免「一提亮就发白」\n"
                    + "· 环流 / 彩虹加了沿周长移动的亮度峰，静态截图也看得出在跑\n"
                    + "· 修掉彩虹样式的色相 bug：HSVToColor 的色相要 0~360 度，之前按 0~1 传，整圈挤在红色\n"
                    + "· 彗星 / 双追的拖尾收紧（指数 13 → 26），不再占掉大半条边\n"
                    + "· 设置页来回滑 6 次：466 帧、Janky 0.21%、50th 5ms、99th 7ms；包体不变 456,356 字节"},
            {"1.9.116", "氛围灯从「只有一种环流」扩成 7 种样式，配色仍独立可选（7 × 3 = 21 种搭法）：\n"
                    + "· 环流：多色渐变沿边框匀速绕行，最稳的一种（v1.9.112 的老样子）\n"
                    + "· 彗星：一个亮头带长拖尾绕圈跑，其余段几乎熄灭，对比最强\n"
                    + "· 双追：两个亮头相隔半圈同向追，一紫一青，交错时最亮\n"
                    + "· 镜面：每条边独立，光点从四角向边中往复，左右上下全对称\n"
                    + "· 彩虹：整圈连续色相循环，像一条 RGB 灯带\n"
                    + "· 呼吸：整圈单色，随呼吸整体明暗，最安静也最省电\n"
                    + "· 电子流：短光条阵列沿边框流动，像数据包在跑\n"
                    + "· 画法重做：贴边一条 4px 高亮细线（灯管本体）+ 内层向内淡出的柔光，光带深度压到屏高 5.5%，不再像一层滤镜\n"
                    + "· 设置页新增「氛围灯样式」一行，点一下换一档，副标题跟着换说明\n"
                    + "· 新增「试看 8 秒」：不用跑整条开机流程，当场点亮一圈挑样式\n"
                    + "· 修掉「连续试看时，前一张的 8 秒定时器把后一张掐掉」的 bug\n"
                    + "· 设置页来回滑 6 次：547 帧、Janky 0%、50th 5ms"},
            {"1.9.115", "上一版为了演示混合架构引入 Kotlin，代价是整份 kotlin-stdlib 进了包：包体从 0.44 MB 涨到 1.01 MB，"
                    + "dex 里 1409 个类有 988 个是没怎么用到的 kotlin.。这一版把 Kotlin 撤掉，回到纯 Java 主干：\n"
                    + "· 氛围灯计算层 GlowCore 由 .kt 改写为 .java，逻辑与 JNI 出口一字不差\n"
                    + "· C++ 那层保留（libglowcore.so 只有 4 KB，几乎不占，将来真要下沉计算直接用）\n"
                    + "· 包体 1.01 MB → 0.44 MB，dex 2.44 MB → 0.42 MB\n"
                    + "· 界面、流程、日志坐标、崩溃记录、区段地图全部照旧；同条件实测帧时间与上一版一致\n"
                    + "· 内存只省几 MB（Kotlin 常驻开销本来就有限），真正影响数字的是系统给包的编译模式"},
            {"1.9.114", "代码到了 1.4 万行，这一版专门做「出事能找到」的坐标系统，功能一处没加：\n"
                    + "· 每条日志前面自动带出处，格式 [类名.方法名:行号]，出问题拿这一行就能跳到代码\n"
                    + "· 新增崩溃守门人：闪退前会把版本、机型、ABI、线程、当时停在哪一页、完整堆栈、最后 60 行日志\n"
                    + "  全部写进 crash_log.txt，日志页最上面有「崩溃记录」卡片，可一键复制全文\n"
                    + "· 主界面按功能切成 18 段（M01 外壳 … M18 权限引导），每段开头有标尺，文件头有索引表\n"
                    + "· 每个源文件开头加了「模块地图」注释：属于哪一层、干什么、被谁调、调谁\n"
                    + "· 仓库新增 docs/架构与排障.md：分层图、五条主链路、症状→定位表、加功能该放哪\n"
                    + "排序、改动同步清单。以后报问题直接说现象，按表查就行"},
            {"1.9.113", "整体架构换成了「Java + Kotlin + 少量 C/C++ 原生库」这一套标准组合（界面和流程仍走 Java，老代码一行没重写）：\n"
                    + "· Kotlin 层 GlowCore：氛围灯的计算与配色预设，并负责加载原生库\n"
                    + "· C++ 层 libglowcore.so（JNI）：把每帧几十次的沿边取色、呼吸波形搬到原生侧，一次调用算完整条边\n"
                    + "· 原生库加载失败会自动回退到 Kotlin 实现，车机上不会因此白屏\n"
                    + "代价：多了 kotlin-stdlib 和 20KB 的 .so，包体 0.43 MB → 1.01 MB。\n"
                    + "日志里能看到「计算层 glowcore 1.0 (x86, -Os)」就说明 C++ 那层生效了"},
            {"1.9.112", "氛围灯照 Muviz Edge 的做法重做了一版：\n"
                    + "· 不再是单色呼吸，改成沿屏幕周长铺一条多色光带，紫→蓝→青→粉循环，颜色一直在沿边绕行\n"
                    + "· 每条边拆成内外两层，外浓内淡，做出真正向屏幕里淡出的柔光，不再是硬边\n"
                    + "· 检测系统有没有在放音乐，放歌时环流更快、亮度略抬\n"
                    + "· 新增「氛围灯配色」一项，点一下换一档：极光 / 霓虹 / 单色紫"},
            {"1.9.111", "新增「启动过程氛围灯」。屏幕四边内发光，颜色沿边慢慢流动（紫→品红→紫），"
                    + "启动到第几步就亮一点点，全部完成时转青绿闪一下再淡出，手动中止时转红淡出。"
                    + "开关在「高级设置 · 开机附加动作」第二项，默认开着；用的是悬浮窗那一套权限，不抢点击"},
            {"1.9.110", "侧栏底部重做。原来中间一枚半透明大闪电 + 一条短渐变线 + 一句「开机一把过」各飘各的，底边又单独摆版本号，看着散、空、乱；"
                    + "现在中间只留空，底部收成一张「身份卡」：赤兔自启 → 开机一把过 → 紫色渐变细线 → 版本胶囊 → x86 / ARM 通用，"
                    + "20dp 圆角 + 白描边 + 阴影，一整块浮在导轨上"},
            {"1.9.109", "「开机附加动作」顺序按你说的调了：「启动进度浮窗」从第 5 项提到这一组第一项，进去就能看到它开没开；"
                    + "后面依次是 启动完成后回到桌面、屏幕常亮、静音媒体音量、打开 WiFi、打开蓝牙、启动后显示本应用界面，"
                    + "媒体音量滑条仍在最底。开关本身一个没动，只换了排列位置"},
            {"1.9.108", "「选择操作」弹窗重排：最常用的两项提到最前面——「启动应用」第 1 行、「等待 N 秒」第 2 行，\n"
                    + "新加一个「常用」分组，进弹窗不用滚动就能点到；打开指定界面、应用信息页、最近任务等往后挪一层，\n"
                    + "系统设置、声音、媒体键、提示、清理这类低频动作全部排到列表下面"},
            {"1.9.107", "进度浮窗右上角加了「停」按钮：开机任务跑到一半想收手，点一下就行——"
                    + "正在等的延时秒数 1 秒内断掉，后面的步骤全部不再执行\n"
                    + "点下去按钮变暗显示「…」、标题改「正在停止」；真停下后浮窗换成橙红「停」徽章 +「已停止」，"
                    + "写「手动中止 · 后续步骤不再执行」，进度条停在第几步就停在哪，1.8 秒后收起\n"
                    + "日志记「已按悬浮窗「停止」中止，停在第 x/y 步」；实测第 1 步点停，1 秒内结束，后面的相机/图库都没再拉起"},
            {"1.9.106", "字体改用系统自带，删掉内置 9.4MB 等线：包体 10.29MB → 0.42MB（439,904 字节），"
                    + "功能一个没少，只是不再内置字体资源\n"
                    + "运行日志落盘上限 5MB，超了自动裁到最近 1500 行；日志页新增「日志文件 X ／ 上限 5 MB」体积提示"},
            {"1.9.100", "蓝奏云页顶栏加了「上传」按钮：以前这页只能看、只能下，想传个包上去根本没入口；"
                    + "现在点「上传」挑一个本机文件（apk 也行），直接传进当前所在的文件夹，传完自动刷新列表\n"
                    + "上传走的是 App 自己登录的那套会话（就是网页登录时存下来的 Cookie），不用再单独登录一次\n"
                    + "实测 13.0M 的 apk 十秒内传完，返回「上传成功」并出现在列表里"},
            {"1.9.98", "蓝奏云下载真正修好了：以前是自己拼接口去拿直链，最后一步老被蓝奏云判「签名错误」，"
                    + "下载点下去只有红字；现在改成跟车机管家一样——用 App 身份过它的验证页（关键是要带上同一个会话 Cookie，"
                    + "不带就被它当成爬虫回 400），让网页自己跳到真链，再由我们的下载器接住\n"
                    + "实测点了「下载」30 秒内把 13.0M 的 apk 真正落到 Download，下完直接弹安装，不再卡「准备中」\n"
                    + "顺手把网络层的 Cookie 会话打通（一次会话内自动续用），后面别的网盘接口也能沾光"},
            {"1.9.90", "蓝奏云下 apk 又修了一版：以前只用分享链接自己那条域名去下，那条域名被拦就"
                    + "直接下不了；现在会拿着同一个文件，自动换蓝奏云的另外几条线路重试（lanzouj / lanzouo / lanzoue 等）\n"
                    + "换线的时候弹窗会写「换个线路再试（2/6）」，哪条通了就接着下，全都不通才报失败\n"
                    + "每条线路最多等 7 秒，不会再无限卡「准备中」"},
            {"1.9.89", "修「蓝奏云下载一直卡在准备中」：以前点文件下载，如果蓝奏云不给直链，进度条就"
                    + "永远停在「准备中…」，只能点取消，谁也看不出出了什么事\n"
                    + "现在页面一露「非会员不在支持分享apk文件」这类拦人提示，弹窗立刻变红字说清楚："
                    + "蓝奏云不给下，原因是什么，该换网盘还是从电脑拷过去\n"
                    + "实在拿不到直链的，16 秒一到也会自己收场、按钮变「关闭」，不再无限转圈"},
            {"1.9.88", "「本地」卡里加了一个「清网页缓存」按钮，按钮上直接写着当前占多少"
                    + "（登录蓝奏云、逛网盘目录攒下的网页图片/视频缓存，实测约 20 MB）\n"
                    + "点一下就把 cache/WebView 整个清掉，弹一句「清掉 XX MB」，页面自动刷新\n"
                    + "只动缓存：Cookie / 登录态、云端文件、Download 里的文件都不碰，清完照样能直接进蓝奏云目录"},
            {"1.9.87", "修「试跑一次」跑错任务：以前在任务2（或新建的空任务）里点试跑，跑的却是"
                    + "「所有开关打开的任务合并」那一套，结果任务一的 14 步（相机、图库…）真的被拉起来了。"
                    + "现在只跑当前正在编辑的这套任务，几套就是几套\n"
                    + "「导出日志」不再只闪一句 toast：改成弹窗把完整路径摊出来（内部存储/ChituBoot/xxx.txt），"
                    + "带「复制路径」，不会再出现「导出了但不知道存哪」"},
            {"1.9.86", "「本地」卡上直接把完整路径摊出来：/storage/emulated/0/Download，点一下这行还能复制到剪贴板，"
                    + "不用再点开列表才知道文件存哪\n"
                    + "看 Download 目录 / 内部存储 / U盘 的列表里，每个文件右边都多了「✕」删除按钮\n"
                    + "点「✕」先问一句「删掉这个文件？」，确认才真删，删完自动把目录重开一次\n"
                    + "目录不在这删（不给文件夹加 ✕），免得一下把里面的东西全带走"},
            {"1.9.85", "网盘列表每行右侧加了「✕」删除按钮，不用再靠长按猜\n"
                    + "点「✕」出来两个删法：\n"
                    + "· 仅移出列表 —— 登录态和云盘文件都不动，加回来不用重新登录\n"
                    + "· 删除账号 —— 连这台车上存的登录态一起清（Cookie / token 全删，WebView 里该站点 Cookie 也置过期），"
                    + "下次进来要重新登录\n"
                    + "删账号只动本机的登录信息，云端文件一个不碰"},
            {"1.9.84", "修「移除网盘」删错家的 bug：在网盘列表长按 A 移除，结果消失的却是 B，反而只留下 A\n"
                    + "原因是一行判断写反了（k.equals(key) == on），移除时把「不等于这个名字」的项全部跳过，"
                    + "等于只保留被删的那家、把别家清空\n"
                    + "改成等于目标的一律跳过、其它原样保留，添加也走同一条路（不会重复）\n"
                    + "登录态和云盘里的文件都不动，只是列表这一行的增删"},
            {"1.9.83", "上一版（1.9.82）把整站配色改成蓝系是改过头了：只该动「网络存储」那一页，却动了全局。\n"
                    + "这一版把颜色全部还原成原来的紫粉方案：底色 #0F0F13、卡片 #1A1A22、主渐变 紫 → 粉（#7C3AED → #EC4899），"
                    + "导航胶囊、按钮、弹窗标题条、进度条、滑杆、Toast 一并回到原样\n"
                    + "所有页面的布局、文字、功能一个字没动，跟 1.9.81 视觉一致"},
            {"1.9.81", "蓝奏云下载不再跳网页：在目录页点「下载 / 安装」，应用在后台用一个 1px 的隐形 WebView 把分享页那套跑完"
                    + "（填提取码、调 pwd()、拿到「立即下载」直链），直链一到就地自己拉流，进度弹窗直接盖在目录页上\n"
                    + "全程不出现白色网页页，跟车机管家一样：列表 + 进度条，两步都不离开目录\n"
                    + "取消还是真断连接删 .part；下完落 Download，APK 自动拉安装器"},
            {"1.9.80", "蓝奏云下载自己接管了，不再丢给系统下载器：一个暗色进度弹窗，标题是文件名，"
                    + "下面是「下载中 37%  11279337」，紫色进度条，一个「取消下载」，跟车机管家那张结构一样\n"
                    + "取消就真断连接并删掉半截 .part；下完自动改名落进 Download，APK 直接拉安装器\n"
                    + "下载请求带 WebView 的 Cookie 和 Referer，蓝奏云 CDN 才放行"},
            {"1.9.79", "蓝奏云能下载了：照车机管家那套，不是点网页按钮等人动手，而是打开文件自己的分享页，"
                    + "自动填提取码、调用网页自己的 down_p()，再把 CDN 直链交给系统下载器落进 Download\n"
                    + "下载完成照旧弹「点这里安装」通知（APK）\n"
                    + "直链必须从页面里点出来：自己拼 ajaxfile.php 拿到的链接会被 CDN 拒（denied by http_custom）\n"
                    + "文件名按分享页返回的原名保存，不再是一串乱码"},
            {"1.9.78", "蓝奏云文件菜单补齐到八项，跟车机管家那套一样：安装 / 下载 / 删除 / 改名 / 移动 / 分享 / 描述 / 返回，两列胶囊按钮\n"
                    + "移动：task=19 列出可搬的文件夹（含根目录），选完 task=20 真搬，搬完自动刷目录\n"
                    + "分享：task=22 拿外链和提取码，原样摆出来（免费号的外链固定带码）\n"
                    + "描述：task=12 读、task=11 写，蓝奏云只允许改一次\n"
                    + "修两处接口错位：删文件是 task=6（之前用 task=11，那其实是「写描述」）；下载页结构是 info 对象（is_newd/f_id），不是 text 数组\n"
                    + "列表每行补上时间，跟车机管家一样「大小 · 日期」"},
            {"1.9.77", "蓝奏云目录修正：文件夹列表接口是 task=47，之前误用了 task=3（那是「删文件夹」），"
                    + "所以根目录只看到文件、看不到「哈弗赤兔车机调试包」这类文件夹；现在文件夹排在最上面，能点进去\n"
                    + "文件/文件夹前面统一成「夹 / 件」小方块（等线没有 emoji 字形，之前那块是空白）\n"
                    + "目录里的登录态从 Cookie 的 ylogin 里取 uid，网页登录进来的也能正常读目录"},
            {"1.9.76", "蓝奏云登录换通道：蓝奏云后台现在加了防爬（官方账密接口带任何账号都回「密码不对」，网页也上了瑞数脚本），"
                    + "点蓝奏云改成先开官方登录页（accounts.woozooo.com），在页面里登一次，点右上角「我已登录」，"
                    + "应用收下 Cookie 后直接进原生目录，账号密码不落盘\n"
                    + "原生目录照旧：文件夹逐层进、文件带大小，重命名 / 删除 / 下载都在\n"
                    + "存了 Cookie 后点蓝奏云不再弹任何输入框，直接进目录；退出登录仍在目录页右上角"},
            {"1.9.75", "光鸭云盘做成扫码登录（照车机管家那张「请使用 光鸭云盘app 扫码登录」）：点光鸭就出一张自己的二维码，"
                    + "手机上确认后自动拿 access_token 存本机，下次点光鸭直接进目录\n"
                    + "二维码走光鸭官方的设备码接口（account.guangyapan.com/v1/auth/device/code），120 秒有效、2 秒轮询一次，"
                    + "过期或拒登会直接写在页面上，右上角「换一张」重新申请\n"
                    + "新增光鸭原生目录：文件夹逐层进、文件带大小，点文件可以下载到 Download（目录/下载接口是按车机管家 dex 里的"
                    + "请求模板写的，解析留了兜底：结构认不出会把原文摆在页面上，方便照真数据改）\n"
                    + "扫码成功页、退出登录都走新那套暗色弹窗"},
            {"1.9.74", "网盘改成「先加再用」：这页只剩一个「＋ 添加」，点它才弹出网盘选择器（蓝奏云/123/夸克/UC/光鸭/小飞机/139/迅雷，"
                    + "加过的打勾），加进来才在页面上变磁贴，长按磁贴可以移除，登录态和云盘文件都不动\n"
                    + "整套弹窗换掉系统 AlertDialog：深色渐变卡 + 28 大圆角 + 紫色细描边 + 等线字体 + 紫粉渐变胶囊按钮，"
                    + "跟主界面同一套语言（登录、重命名、删除确认、下载任务、目录浏览、添加地址、恢复默认全换）\n"
                    + "蓝奏云登录弹窗重做：失败原因直接写在弹窗里，不再靠一闪而过的 toast；按钮变「登录中…」防连点\n"
                    + "竖屏副标题允许两行，不再被截成「蓝奏云、123、夸克这类网盘在…」"},
            {"1.9.73", "蓝奏云出原生文件列表了（照车机管家那套）：账号密码登录后点进去就是自己画的目录，"
                    + "文件夹逐层进、文件带大小，不再是网页\n"
                    + "点文件弹操作菜单：下载/安装、重命名、删除（改名对免费号会回「会员限定」，原样透出）\n"
                    + "下载不再硬解析直链：取该文件自己的分享页丢给 WebView，让它自己的下载逻辑跑，下完照样触发一键安装\n"
                    + "本地目录补了 Android 11+ 的「所有文件访问」引导：没这个权限会自动弹说明并跳到设置页，不再干巴巴报无权限"},
            {"1.9.72", "123 云盘改成「扫码登录」（跟车机管家一样）：点 123 云盘直接出二维码，"
                    + "用 123 云盘 App 或微信扫，手机上点确认，这边自动接住状态并保存登录凭证\n"
                    + "二维码不联网生成（内置离线二维码库，不依赖第三方图床），接口用官方 generate/result 两段\n"
                    + "扫码页有实时状态：等待扫码 → 已扫到待确认 → 登录成功；二维码过期点右上角「换一张」重新申请"},
            {"1.9.71", "蓝奏云改成「账号密码登录」（跟车机管家一样）：点蓝奏云弹账号/密码两个输入框，"
                    + "直接调 pc.woozooo.com 登录接口，成功收下 Cookie 与 uid，存本机下次直接进文件页\n"
                    + "失败会原样回显接口提示（比如「密码不对」）；弹窗里可一键清掉已存登录态\n"
                    + "登录后的文件页仍是蓝奏云网页版，点文件直接下到 Download，APK 下完点通知就能装"},
            {"1.9.70", "一键安装：本地 / Download / U 盘里点任意 .apk，直接拉起系统安装器（点一下就是「安装/取消」那一屏），"
                    + "不用再进文件管理器找\n"
                    + "网盘里下完的 APK 会自动弹一条「下载完成，点这里直接安装」通知，点通知就是安装界面\n"
                    + "首次使用若被拦「未知来源」，会自动跳到「允许安装未知应用」的设置页，开完回来再点一次即可\n"
                    + "任务中心里已完成的任务也能点，直接装（失败/未完成的会提示原因）"},
            {"1.9.69", "夸克网盘 / UC 网盘改成「网页登录 + 原生目录」：在登录页点右上角「我已登录」，应用收下 Cookie 后转到自己的文件列表，"
                    + "不再是套壳网页（照车机管家那套做法，不保存账号密码）\n"
                    + "原生目录页：面包屑位置、文件夹逐层进入、返回上级、刷新、退出登录（清掉本机 Cookie）；点文件直接取直链丢进系统下载，落到 Download\n"
                    + "Cookie 过期会提示「接口返回异常」，点「退出登录」重登即可"},
            {"1.9.68", "网络存储补齐到 8 家：新增「139 云盘」「迅雷云盘」，同样是应用内网页登录 + 点文件直接下载\n"
                    + "新增「任务中心」：实时列出系统下载队列（排队/下载中/已完成/失败 + 进度百分比、已下/总大小），可一键清空记录\n"
                    + "「本地」自动扫出外接 U 盘 / SD 卡，内部存储和 U 盘各一个入口，点一下就是该卷的文件列表"},
            {"1.9.67", "网络存储浏览页顶栏重排：返回 / 主页 / 刷新 / 退出登录 四个按钮加宽、字号下调、单行不折行，"
                    + "横屏 1920x720 上不再出现「返\\n回」这种竖排断字\n"
                    + "网页标题过长时自动省略号收尾，不再把整条顶栏顶乱"},
            {"1.9.66", "侧栏新增第 6 页「网络存储」：蓝奏云、123 云盘、夸克网盘、UC 网盘、光鸭云盘、小飞机 6 家网盘入口，"
                    + "点进去在应用内打开网页版，登录一次会话就一直保留\n"
                    + "网页里点文件直接走系统下载，落到 内部存储/Download，不再跳外部浏览器；下载的 APK 用「本地」就能看到\n"
                    + "「我的地址」可以自己加任意网页版网盘 / 自建 WebDAV 网关，名称 + 地址填一次，长期留在列表里\n"
                    + "浏览页顶栏有 返回 / 主页 / 刷新 / 退出登录，退出登录会清掉网页 Cookie；本版重新开回联网权限（仅网络存储用）"},
            {"1.9.65", "「跑哪套任务」的弹窗整个重画：原来是系统自带的大方框，现在是圆角卡片、深色卡底、紫色细描边\n"
                    + "选中行整行高亮并带实心单选圆点，右边挂「当前」标签；标题、说明、取消都按车机字号重排，等线字体"},
            {"1.9.64", "「打开软件自动跑一次」新增任务选择：跑哪套任务，点右边的按钮就能选，弹窗里列出每套任务和步数\n"
                    + "可选「全部启用的任务」合并按顺序跑，也可以挑任务一 / 任务二单跑；不选就跟着「开机启动」页当前任务走\n"
                    + "选中的任务会显示在这张卡的说明里，开关打开时按选中的那套跑"},
            {"1.9.63", "「打开软件自动执行」挪到高级设置第 2 项，紧跟无障碍服务，一进页面就能看到；开机自启与延时整体下移成第 3 项\n"
                    + "功能不变：开关打开立刻试跑一次，按当前任务走完"},
            {"1.9.62", "高级设置「打开软件自动执行」这块改写得更直白：标题改成「打开软件自动跑一次」，下面直接写清会跑哪套任务、多少步\n"
                    + "把开关打开的那一刻就立刻按当前任务试跑一次，不用再等下次开软件；关掉则只影响以后\n"
                    + "补了一行说明：同一分钟内反复进出本应用只跑一次，车机重启后仍按「开机自启」那套走"},
            {"1.9.61", "内存清理再收紧一层：Android 8 车机读不到进程状态时，只清系统预装应用，你自己安装的第三方应用一律跳过（明细显示「跳过 · 你装的」）\n"
                    + "原因：读不到状态时原来是对所有已装应用无差别下发清理，按键映射/脚本/悬浮工具这类常驻工具被清掉就表现为「按键没反应」\n"
                    + "「高级设置 · 无障碍服务」卡新增一行清单，直接列出系统里当前启用了哪几个无障碍服务，映射工具还在不在一眼就能看到"},
            {"1.9.60", "修复：内存清理会把「按键映射 / 自动化脚本」这类靠无障碍服务常驻的工具当后台清掉，导致装完之后映射突然没反应\n"
                    + "现在清理前先读系统已启用的无障碍服务，凡是在提供无障碍服务的应用一律跳过，明细里显示「跳过 · 无障碍」\n"
                    + "开机自动清理、手动清理、清理明细三处走的是同一套判断，都已生效"},
            {"1.9.59", "进度浮窗改成横贯长条：默认横向居中贴顶，横屏占屏宽 65%（1240×约 130 设计单位），像播放器横幅那样一条两行\n"
                    + "第一行是步号徽章 + 当前动作，右侧进度计数；第二行动作说明，贴底一条细进度线\n"
                    + "位置存档换 pos_v6，换样式后第一次显示回居中，免得旧坐标把长条甩到屏幕外"},
            {"1.9.58", "开机进度浮窗按 12.3 寸（1920×720）重排：说明行占满整卡，计数挪到标题行右端，不再出现「还剩 3…」被截断\n"
                    + "整卡比例收成正经卡片状（520×约 190 设计单位，占屏宽 27%、高 27%），字号也按设计基准走，不再是又扁又宽的一条\n"
                    + "换尺寸后第一次显示自动回到左上角，免得旧拖拽位置把浮窗顶出屏幕"},
            {"1.9.57", "进度浮窗从 dp 基准改成和主界面同一套 1920×720 设计基准，真车上不再被 density 放大成细长条\n"
                    + "圆角、徽章、进度条、字号全部按设计单位缩放，跟主界面卡片同一个风格"},
            {"1.9.56", "新增「更新内容」弹窗：装完新版第一次打开，自动列出这次改了什么，点「知道了」本次不再弹\n"
                    + "弹窗里能往前翻最近几版的记录；版本号变了才会再弹一次"},
            {"1.9.55", "高级设置页最上面新增独立的「无障碍服务」置顶卡，一眼看到开没开、缺哪块功能\n"
                    + "一键跳系统无障碍列表，车机没有标准入口时自动退到设置首页\n"
                    + "无障碍开关改动后回到本页自动刷新；「自检与调试」里重复的那行已删掉"},
            {"1.9.54", "按你的要求整段撤掉「在线更新 / 云更新」：后台服务、网络权限、provider、发布目录、开机自启项一起清掉\n"
                    + "高级设置里不再有更新开关，APK 回到无网络权限状态"},
            {"1.9.51", "「原厂界面」四格（图库/环视、行车记录仪、车辆设置、工程模式）从「开机启动」页搬到「快捷应用」页顶部"},
            {"1.9.50", "新增「快捷应用」页：挑几个常用应用绑成卡片，点一下直接启动\n"
                    + "支持搜索、含系统应用切换、单卡 ✕ 解绑和全部解绑，顺序就是绑定顺序"}
    };

    private void maybeShowUpdateNote() {
        final String ver = BuildConfig.VERSION_NAME;
        if (ver != null && ver.equals(cfg.lastSeenVersion)) return;
        updNoteShowing = true;

        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(30), Ui.px(24), Ui.px(30), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout tRow = Ui.row(this);
        tRow.setGravity(Gravity.CENTER_VERTICAL);
        tRow.addView(Ui.text(this, "更新内容", 30, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = Ui.text(this, "✕", 20, Ui.TEXT_SUB, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Ui.bg(0x14FFFFFF, 12));
        close.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        tRow.addView(close);
        box.addView(tRow);

        TextView sub = Ui.text(this, "赤兔自启 v" + ver + " · 这次改了什么", 21, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 10);
        box.addView(sub);
        box.addView(Ui.divider(this));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, Ui.px(352));
        svlp.topMargin = Ui.px(12);
        sv.setLayoutParams(svlp);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, Ui.px(8));
        sv.addView(list, new LinearLayout.LayoutParams(-1, -2));

        for (int i = 0; i < UPDATE_LOG.length; i++) {
            String vTag = "v" + UPDATE_LOG[i][0];
            boolean isNow = i == 0;

            LinearLayout head = Ui.row(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView badge = Ui.text(this, vTag + (isNow ? " · 本次" : ""), 18,
                    isNow ? 0xFFC4B5FD : Ui.TEXT_SUB, true);
            badge.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
            badge.setBackground(isNow ? Ui.pill(0x338B5CF6, 0x668B5CF6) : Ui.pill(0x14FFFFFF, 0x24FFFFFF));
            head.addView(badge);
            if (i > 0) Ui.marginTop(head, Ui.px(26));
            list.addView(head);

            for (String ln : UPDATE_LOG[i][1].split("\n")) {
                // v1.9.124：条目正文自己已经带「· 」的，不再重复加前缀（以前会渲染成「· · 」
                String prefix = ln.startsWith("· ") ? "" : "· ";
                TextView li = Ui.text(this, prefix + ln, 20, isNow ? 0xFFE6E6F0 : 0xFFA9A9B8, false);
                li.setLineSpacing(Ui.px(6), 1f);
                Ui.marginTop(li, 10);
                list.addView(li);
            }
        }
        box.addView(sv);

        View sep = Ui.divider(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.px(1));
        slp.topMargin = Ui.px(6);
        sep.setLayoutParams(slp);
        box.addView(sep);

        Button ok = Ui.button(this, "知道了", true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, Ui.px(72));
        olp.topMargin = Ui.px(16);
        ok.setLayoutParams(olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        box.addView(ok);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                dialogStack.remove(dlg);
                updNoteShowing = false;
                cfg.lastSeenVersion = ver;
                save();
            }
        });
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            win.setLayout(Math.min((int) (w * 0.62f), Ui.px(900)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }


    /** 打开软件自动执行：开关 + 等待（v1.9.49 从 buildSettings 里抽出来独立成卡） */
    private LinearLayout buildAppOpenCard() {
        LinearLayout c0 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout ocRow = Ui.row(this);
        LinearLayout ocCol = new LinearLayout(this);
        ocCol.setOrientation(LinearLayout.VERTICAL);
        ocCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        ocCol.addView(Ui.text(this, "打开软件自动跑一次", 30, Ui.TEXT, true));
        final int selId = openRunTaskId();
        String selName = curOpenTaskName();
        int selSteps = selId == -1 ? cfg.activePlan().size() : cfg.stepCountOfTask(selId);
        TextView c0d = Ui.text(this, "打开本应用就把「" + selName + " · " + selSteps
                + " 步」走一遍，不用等车机重启；把开关打开会立刻试跑一次。",
                21, 0xFFB9B9C8, false);
        Ui.marginTop(c0d, 6);
        ocCol.addView(c0d);
        ocRow.addView(ocCol);
        ToggleView swOpen = makeToggle(cfg.runOnAppOpen);
        swOpen.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                cfg.runOnAppOpen = isChecked;
                save();
                if (!isChecked) {
                    toast("已关闭：打开本应用不再自动执行");
                    return;
                }
                if (!cfg.enabled) {
                    toast("已开启，但「开机自启」总开关是关的，自动执行不会触发");
                    return;
                }
                toast("已开启，马上按「" + curOpenTaskName() + "」跑一次");
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        startBootService(false, "打开软件自动执行", openRunTaskId());
                    }
                }, 300);
            }
        });
        ocRow.addView(swOpen);
        c0.addView(ocRow);
        c0.addView(Ui.divider(this));

        // 跑哪套任务：多套任务时可以指定，不用跟着「开机启动」页的当前任务走
        LinearLayout taskRow = Ui.row(this);
        taskRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout taskCol = new LinearLayout(this);
        taskCol.setOrientation(LinearLayout.VERTICAL);
        taskCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        taskCol.addView(Ui.text(this, "跑哪套任务", 26, Ui.TEXT, true));
        TextView td = Ui.text(this, "点右边选一套；不选就跟着「开机启动」页当前任务走。", 19, 0xFF8A8A9B, false);
        Ui.marginTop(td, 4);
        taskCol.addView(td);
        taskRow.addView(taskCol);
        Button pick = Ui.button(this, selName + " · " + selSteps + " 步 ›", false);
        pick.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(380), Ui.px(66)));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickOpenTask();
            }
        });
        taskRow.addView(pick);
        Ui.marginTop(taskRow, 16);
        c0.addView(taskRow);

        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("自动执行前等待", "打开后先等几秒，留点时间点按钮（0 ~ 30 秒）",
                0, 30, cfg.appOpenDelaySec, "秒", new OnNum() {
                    @Override
                    public void onNum(int v) {
                        cfg.appOpenDelaySec = v;
                        save();
                    }
                }));
        TextView dup = Ui.text(this, "同一分钟内反复进出本应用只会跑一次，避免把应用拉花；"
                + "车机重启后仍然按「开机自启」那套走。", 19, 0xFF8A8A9B, false);
        Ui.marginTop(dup, 14);
        dup.setLineSpacing(Ui.px(6), 1f);
        c0.addView(dup);
        return c0;
    }

    /** 新建一张卡片并挂到页尾（高级设置里给临时小节用） */
    private LinearLayout page_append_card(LinearLayout page) {
        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    /** 分组小标题（贴在页面底色上，和卡片区分开） */
    private View sectionLabel(String s) {
        TextView t = Ui.text(this, s, 21, 0xFF8A8A9B, true);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(26);
        lp.bottomMargin = Ui.px(4);
        t.setLayoutParams(lp);
        return t;
    }

    interface OnNum {
        void onNum(int v);
    }

    /** 可拖拽的时长行：左标题+说明，右侧渐变滑块 + 数值 + 单位（步进 1） */
    private View sliderRow(String title, String desc, int min, int max, int init, String unit, final OnNum cb) {
        return sliderRow(title, desc, min, max, 1, init, unit, cb);
    }

    /** 同上，带步进（如去重窗口按 10 秒一档） */
    private View sliderRow(String title, String desc, int min, int max, int step, int init, String unit, final OnNum cb) {
        // 竖屏宽度不够横排（标题说明会被挤成竖排文字），改成「标题说明一行 + 滑块一行」上下堆
        boolean narrow = Ui.portrait;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setGravity(narrow ? Gravity.LEFT : Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.px(14), 0, Ui.px(14));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(narrow ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1.1f));
        col.addView(Ui.text(this, title, narrow ? 24 : 23, Ui.TEXT, false));
        TextView ds = Ui.text(this, desc, narrow ? 18 : 20, 0xFF9A9AAB, false);
        Ui.marginTop(ds, 6);
        col.addView(ds);
        row.addView(col);

        SliderBar bar = new SliderBar(this);
        bar.setRange(min, max);
        bar.setStep(step);
        bar.setValue(Math.max(min, Math.min(max, init)));
        LinearLayout.LayoutParams blp;
        if (narrow) {
            blp = new LinearLayout.LayoutParams(0, Ui.px(46), 1f);
            blp.topMargin = Ui.px(6);
        } else {
            blp = new LinearLayout.LayoutParams(0, Ui.px(46), 1f);
            blp.leftMargin = Ui.px(18);
            blp.rightMargin = Ui.px(12);
        }
        bar.setLayoutParams(blp);

        final TextView val = Ui.text(this, String.valueOf(bar.getValue()), narrow ? 24 : 26, Ui.TEXT, true);
        val.setGravity(Gravity.CENTER);
        val.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(narrow ? 54 : 64), -2));

        TextView u = Ui.text(this, unit, narrow ? 18 : 20, 0xFFA6A6B8, false);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, -2);
        ulp.leftMargin = Ui.px(6);
        u.setLayoutParams(ulp);

        if (narrow) {
            LinearLayout lineRow = Ui.row(this);
            lineRow.setGravity(Gravity.CENTER_VERTICAL);
            lineRow.addView(bar);
            lineRow.addView(val);
            lineRow.addView(u);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
            llp.topMargin = Ui.px(4);
            row.addView(lineRow, llp);
        } else {
            row.addView(bar);
            row.addView(val);
            row.addView(u);
        }

        // 拖动过程每 260ms 最多落一次盘，松手立刻落盘，避免一指拖过去写几十次配置
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] lastV = new int[]{bar.getValue()};
        final Runnable flush = new Runnable() {
            @Override
            public void run() {
                if (cb != null) cb.onNum(lastV[0]);
            }
        };

        bar.setOnChange(new SliderBar.OnChange() {
            @Override
            public void onChange(int v) {
                val.setText(String.valueOf(v));
                lastV[0] = v;
                h.removeCallbacks(flush);
                h.postDelayed(flush, 260);
            }
        });
        bar.setOnFinish(new SliderBar.OnFinish() {
            @Override
            public void onFinish(int v) {
                lastV[0] = v;
                h.removeCallbacks(flush);
                if (cb != null) cb.onNum(v);
            }
        });
        return row;
    }

    private LinearLayout numBlock(String label, int value, String unit, final OnNum cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.text(this, label, 24, 0xFFB9B9C8, false));
        LinearLayout r = Ui.row(this);
        Ui.marginTop(r, 8);
        final EditText e = Ui.edit(this, String.valueOf(value), 90);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(26));
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    cb.onNum(parseInt(e.getText().toString(), 0));
                }
            }
        });
        r.addView(e);
        TextView u = Ui.text(this, unit, 24, 0xFFB9B9C8, false);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, -2);
        ulp.leftMargin = Ui.px(8);
        u.setLayoutParams(ulp);
        r.addView(u);
        box.addView(r);
        return box;
    }

    private LinearLayout statusRow(String label, String value, int color, final Runnable action) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.px(6), 0, Ui.px(6));
        TextView l = Ui.text(this, label, 22, Ui.TEXT, false);
        l.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(Ui.portrait ? 210 : 300), -2));
        r.addView(l);
        TextView v = Ui.text(this, value, Ui.portrait ? 19 : 20, color, false);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(v);
        if (action != null) {
            TextView go = Ui.text(this, "去设置 ›", 20, Ui.ACCENT, true);
            go.setPadding(Ui.px(10), Ui.px(8), 0, Ui.px(8));
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    action.run();
                }
            });
            r.addView(go);
        }
        return r;
    }

    // ═════════ M03 · 视图小件：状态行 / 胶囊按钮 / 定位 / 小标签 ═════════

    /** 顶部胶囊按钮：主按钮走紫→粉渐变填充，次按钮走深灰底 + 细描边 */
    private TextView pillBtn(String txt, boolean primary) {
        TextView b = Ui.text(this, txt, 22, primary ? 0xFFFFFFFF : Ui.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(26), Ui.px(15), Ui.px(30), Ui.px(15));
        if (primary) {
            b.setBackground(Ui.gradPill(Ui.GRAD_PRIMARY));
            Ui.shadow(b, 10);
        } else {
            b.setBackground(Ui.pill(Ui.CARD_2, Ui.LINE));
        }
        b.setClickable(true);
        Ui.press(b);
        return b;
    }

    /** 某个 view 顶部距离内容区 ScrollView 内容原点的像素（用于滚动定位） */
    private int offsetInScroll(View v) {
        int y = 0;
        View cur = v;
        while (cur != null) {
            y += cur.getTop();
            android.view.ViewParent p = cur.getParent();
            if (p instanceof ScrollView) break;
            if (!(p instanceof View)) break;
            cur = (View) p;
        }
        return y;
    }

    /** 刚新增的步骤：列表重建后只让这一行做入场动画 */
    private Config.Item enterItem;
    /** 当前内容区的 ScrollView，新步骤入场时用它把这一行送到眼前 */
    private ScrollView contentSv;

    // ═════════ M04 · 任务列表：新建 / 改名 / 删除 / 切换当前 ═════════

    private interface NameCb {
        void onName(String s);
    }

    /** 列表行里用的小胶囊按钮（文字自适应宽度，比 38dp 图标按钮好认） */
    private TextView smallChip(String txt, boolean accent) {
        TextView b = Ui.text(this, txt, 21, accent ? Ui.ACCENT : Ui.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.px(20), Ui.px(12), Ui.px(20), Ui.px(12));
        b.setBackground(Ui.bgStroke(accent ? 0x228B5CF6 : 0xFF2C2C3A, 12,
                accent ? Ui.LINE_PURPLE : Ui.LINE, 1));
        b.setClickable(true);
        Ui.press(b);
        return b;
    }

    /** 任务列表里的一行：名字 + 步数 + 启用开关 + 改名 + 删除 */
    private View taskRow(final Config.Task t) {
        final boolean cur = t.id == cfg.currentTaskId;
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.px(12), 0, Ui.px(8));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        TextView nm = Ui.text(this, (cur ? "● " + t.name : t.name), 26, cur ? Ui.ACCENT : Ui.TEXT, true);
        col.addView(nm);
        TextView meta = Ui.text(this, t.items.size() + " 步" + (cur ? " · 当前编辑 · 点名字改名" : " · 点名字切过来"), 19,
                cur ? 0xFFB79CF7 : 0xFF8A8A9B, false);
        Ui.marginTop(meta, 4);
        col.addView(meta);
        r.addView(col);

        // 点名字：非当前 → 切过去；当前 → 直接弹改名框
        View.OnClickListener pick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (t.id == cfg.currentTaskId) {
                    renameTaskDialog(t);
                    return;
                }
                cfg.currentTaskId = t.id;
                cfg.bindCurrent();
                save();
                showTab(0);
                toast("已切到「" + t.name + "」，下面显示的是它的步骤");
            }
        };
        nm.setOnClickListener(pick);
        meta.setOnClickListener(pick);
        col.setOnClickListener(pick);

        ToggleView sw = makeToggle(t.enabled);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.px(96), Ui.px(52));
        slp.leftMargin = Ui.px(14);
        sw.setLayoutParams(slp);
        sw.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                t.enabled = isChecked;
                save();
                toast(isChecked ? "「" + t.name + "」已启用，开机时会执行" : "「" + t.name + "」已停用，开机时跳过这套");
            }
        });
        r.addView(sw);

        TextView del = smallChip("✕", false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.leftMargin = Ui.px(12);
        del.setLayoutParams(dlp);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteTaskConfirm(t);
            }
        });
        r.addView(del);
        return r;
    }

    private void newTaskDialog() {
        int n = cfg.tasks.size() + 1;
        nameDialog("新建任务", "给这套编排起个名字，比如「任务" + n + "」或「上车版」", "任务" + n, new NameCb() {
            @Override
            public void onName(String s) {
                Config.Task t = cfg.addTask(s);
                cfg.currentTaskId = t.id;
                cfg.bindCurrent();
                save();
                showTab(0);
                toast("已新建「" + t.name + "」，现在是空任务，点「＋ 添加一步」往里放步骤");
            }
        });
    }

    private void renameTaskDialog(final Config.Task t) {
        nameDialog("重命名任务", "改成一眼能认出来的名字", t.name, new NameCb() {
            @Override
            public void onName(String s) {
                t.name = s;
                save();
                showTab(0);
                toast("已改名为「" + s + "」");
            }
        });
    }

    private void deleteTaskConfirm(final Config.Task t) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(24), Ui.px(18), Ui.px(22), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x55F87171, 1));
        box.setElevation(Ui.px(24));

        box.addView(Ui.text(this, "删除「" + t.name + "」？", 28, Ui.TEXT, true));
        TextView sub = Ui.text(this, "这套任务里的 " + t.items.size() + " 个步骤会一起删掉，删了就找不回来了。", 20, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 12);
        box.addView(sub);

        LinearLayout btns = Ui.row(this);
        btns.setLayoutParams(lpTop(20));
        Button cancel = Ui.button(this, "取消", false);
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(76), 1f));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        btns.addView(cancel);

        Button ok = Ui.button(this, "删除", true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
        olp.leftMargin = Ui.px(12);
        ok.setLayoutParams(olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.removeTask(t.id);
                save();
                animateOut(dlg, box, new Runnable() {
                    @Override
                    public void run() {
                        showTab(0);
                        toast("已删除「" + t.name + "」");
                    }
                });
            }
        });
        btns.addView(ok);
        box.addView(btns);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.90f : 0.52f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(760)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(20));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(230).setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    /** 通用单行输入弹窗（新建/重命名任务用） */
    private void nameDialog(String title, String sub, String init, final NameCb cb) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(24), Ui.px(18), Ui.px(22), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, Ui.LINE_PURPLE, 1));
        box.setElevation(Ui.px(24));

        box.addView(Ui.text(this, title, 28, Ui.TEXT, true));
        TextView s = Ui.text(this, sub, 20, Ui.TEXT_SUB, false);
        Ui.marginTop(s, 10);
        box.addView(s);

        final EditText et = Ui.edit(this, init, 0);
        et.setSingleLine(true);
        et.setTextSize(24);
        et.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, Ui.px(84));
        elp.topMargin = Ui.px(16);
        et.setLayoutParams(elp);
        box.addView(et);

        LinearLayout btns = Ui.row(this);
        btns.setLayoutParams(lpTop(18));
        Button cancel = Ui.button(this, "取消", false);
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(76), 1f));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        btns.addView(cancel);

        Button ok = Ui.button(this, "确定", true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
        olp.leftMargin = Ui.px(12);
        ok.setLayoutParams(olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String v0 = et.getText().toString().trim();
                if (v0.length() == 0) {
                    toast("名字不能空着");
                    return;
                }
                if (v0.length() > 12) v0 = v0.substring(0, 12);
                final String name = v0;
                animateOut(dlg, box, new Runnable() {
                    @Override
                    public void run() {
                        cb.onName(name);
                    }
                });
            }
        });
        btns.addView(ok);
        box.addView(btns);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.90f : 0.52f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(760)), ViewGroup.LayoutParams.WRAP_CONTENT);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(20));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(230).setInterpolator(new OvershootInterpolator(0.85f)).start();
        et.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    et.requestFocus();
                    android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        }, 260);
    }

    /** 打开软件后自动执行一次（60 秒内不重复，防止反复进出界面把应用拉花） */
    // ═════════ M05 · 开机自启触发：打开应用后是否自动跑一轮 ═════════
    private void maybeRunOnAppOpen() {
        if (!cfg.runOnAppOpen) return;
        android.content.SharedPreferences sp = getSharedPreferences("chitu_open_run", MODE_PRIVATE);
        long last = sp.getLong("last", 0L);
        long now = System.currentTimeMillis();
        if (now - last < 60L * 1000L) {
            Logger.i("打开软件自动执行：60 秒内已经跑过一次，这次跳过");
            return;
        }
        if (!cfg.enabled) {
            Logger.i("打开软件自动执行：开机自启总开关关着，跳过");
            return;
        }
        sp.edit().putLong("last", now).apply();
        final int d = Math.max(0, cfg.appOpenDelaySec);
        final int tid = openRunTaskId();
        final int taskId = tid > 0 ? tid : 0;
        Logger.i("打开软件自动执行：等 " + d + " 秒后开始，任务「" + curOpenTaskName() + "」");
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                startBootService(false, "打开软件自动执行", taskId);
            }
        }, d * 1000L);
    }

    // ═════════ M06 · 原厂界面直达：车机自带页面的快捷入口 ═════════

    /** 图库 / 环视相关原厂包（哈曼 GWMV2 系统，真车自带，模拟器需要改装版） */
    private static final String IMG_PKG = "com.harman.gwm.hmi.image";
    private static final String IMG_ACT = "com.harman.gwm.hmi.image.ui.activity.ImageMainActivity";
    private static final String DVR_PKG = "com.harman.gwm.hmi.dvr";
    private static final String DVR_ACT = "com.harman.gwm.hmi.dvr.ui.activity.DVRPreviewActivity";
    private static final String VEH_PKG = "com.harman.gwm.hmi.vehiclesetting";
    private static final String VEH_ACT = "com.harman.gwm.hmi.vehiclesetting.ui.activity.MainActivity";

    /** 主界面顶部一张卡：四个原厂界面一键跳，装没装自动判定 */
    private View buildVendorShortcutCard() {
        LinearLayout card = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(16);
        card.setLayoutParams(lp);

        LinearLayout tRow = Ui.row(this);
        tRow.addView(Ui.text(this, "原厂界面", 30, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView tag = Ui.text(this, "一键直达", 15, Ui.CYAN, true);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        tag.setBackground(Ui.pill(0x1A22D3EE, 0x3322D3EE));
        tRow.addView(tag);
        card.addView(tRow);

        TextView sub = Ui.text(this, "真车上这几个原厂页面都在，按一下直接跳过去；本机没装的那一项会自动变灰。",
                20, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 8);
        card.addView(sub);

        card.addView(Ui.divider(this));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(Ui.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        addShortcut(grid, "图库 / 环视", IMG_PKG, IMG_ACT);
        addShortcut(grid, "行车记录仪", DVR_PKG, DVR_ACT);
        addShortcut(grid, "车辆设置", VEH_PKG, VEH_ACT);
        addShortcut(grid, "工程模式", HARMAN_ENG_PKG, HARMAN_ENG_ACT);
        card.addView(grid);
        return card;
    }

    /** 一个可点的大格子：名字 + 「打开 ›」/「未安装」 */
    private void addShortcut(LinearLayout parent, String label, final String pkg, final String act) {
        boolean has = isPkgInstalled(pkg);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(has ? Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE_PURPLE, 1)
                : Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));
        box.setPadding(Ui.px(8), Ui.px(16), Ui.px(8), Ui.px(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.portrait ? -1 : 0, -2, Ui.portrait ? 0f : 1f);
        if (Ui.portrait) {
            lp.topMargin = Ui.px(12);
        } else {
            lp.rightMargin = Ui.px(12);
        }
        box.setLayoutParams(lp);

        TextView name = Ui.text(this, label, 21, has ? Ui.TEXT : Ui.TEXT_DIM, true);
        name.setGravity(Gravity.CENTER);
        box.addView(name);
        TextView st = Ui.text(this, has ? "打开 ›" : "未安装", 16, has ? Ui.ACCENT : Ui.TEXT_DIM, false);
        st.setGravity(Gravity.CENTER);
        Ui.marginTop(st, 6);
        box.addView(st);

        if (has) {
            box.setClickable(true);
            Ui.press(box);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openVendorComponent(pkg, act);
                }
            });
        } else {
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toast("本机没找到「" + pkg + "」——模拟器上要装改装版，真车是原厂自带");
                }
            });
        }
        parent.addView(box);
    }

    // ═════════ M07 · 步骤编辑：步骤行 / 序号 / 延时 / 排序落地 ═════════
    private LinearLayout buildItems() {
        LinearLayout page = page();

        // v1.9.38：主界面只留「开机任务」本身，所有开关统一收进「高级设置」
        TextView hint = Ui.text(this, "开关都在「高级设置」；这里只管开机拉起什么、按什么顺序。",
                19, 0xFF8A8A9B, false);
        hint.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        page.addView(hint);

        // ① 任务 + 编排 + 序列：全部放进同一张卡（v1.9.34 用户要求合并）
        LinearLayout head = Ui.cardAccent(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = Ui.px(18);
        page.addView(head, hlp);

        LinearLayout tRow = Ui.row(this);
        TextView h1 = Ui.text(this, "任务列表", 30, Ui.TEXT, true);
        tRow.addView(h1, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView addTk = smallChip("＋ 新建任务", true);
        addTk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newTaskDialog();
            }
        });
        tRow.addView(addTk);
        head.addView(tRow);

        TextView tkSub = Ui.text(this, "一套任务就是一份独立的编排方案，开关打开的会在开机时按顺序依次执行。点名字切到那套，点当前任务的名字可以直接改名。", 21, 0xFFB9B9C8, false);
        Ui.marginTop(tkSub, 8);
        head.addView(tkSub);

        for (Config.Task t : cfg.tasks) {
            head.addView(Ui.divider(this));
            head.addView(taskRow(t));
        }

        head.addView(Ui.divider(this));

        LinearLayout tRow2 = Ui.row(this);
        TextView h2 = Ui.text(this, "编排 · " + cfg.currentTaskName(), 30, Ui.TEXT, true);
        tRow2.addView(h2, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView chip = Ui.text(this, "AUTOMATION", 15, Ui.CYAN, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        chip.setBackground(Ui.pill(0x1A22D3EE, 0x3322D3EE));
        tRow2.addView(chip);
        head.addView(tRow2);

        TextView sub = Ui.text(this, "等几秒 → 打开某个应用 → 再等几秒 → 打开下一个 → 回桌面。每行的秒数就是「执行这一步之前先等多少秒」。", 22, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 10);
        head.addView(sub);

        boolean narrow = Ui.portrait;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.HORIZONTAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.px(20);
        col.setLayoutParams(blp);

        // 主按钮：新建一步（渐变胶囊）
        TextView newTask = pillBtn("＋  添加一步", true);
        newTask.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showNewTaskMenu();
            }
        });
        col.addView(newTask);

        // 次按钮：试跑一次（深灰底细描边）
        TextView run = pillBtn(narrow ? "▶  试跑" : "▶  试跑一次", false);
        run.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // v1.9.87 修：原来不带任务 id，跑的是「所有启用任务合并」的那套，
                // 在任务2 里点试跑却把任务一 14 步拉起来。改成只跑当前正在编辑的这套。
                startBootService(true, "界面试跑当前任务", cfg == null ? 0 : cfg.currentTaskId);
            }
        });
        LinearLayout.LayoutParams rlp1 = new LinearLayout.LayoutParams(-2, -2);
        rlp1.leftMargin = Ui.px(14);
        run.setLayoutParams(rlp1);
        col.addView(run);

        head.addView(col);

        // ② 启动序列：并进同一张卡，不再单独一张
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.topMargin = Ui.px(18);
        list.setLayoutParams(llp);
        head.addView(Ui.divider(this));
        head.addView(list);

        List<Config.Item> steps = cfg.orderedItems();

        LinearLayout lRow = Ui.row(this);
        lRow.addView(Ui.text(this, "启动序列", 30, Ui.TEXT, true), new LinearLayout.LayoutParams(-2, -2));
        TextView cnt = Ui.text(this, cfg.currentTaskName() + " · 共 " + steps.size() + " 步", 20, Ui.ACCENT, true);
        cnt.setGravity(Gravity.CENTER);
        cnt.setPadding(Ui.px(14), Ui.px(7), Ui.px(14), Ui.px(7));
        cnt.setBackground(Ui.pill(0x228B5CF6, 0x448B5CF6));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.px(14);
        cnt.setLayoutParams(clp);
        lRow.addView(cnt);
        list.addView(lRow);

        TextView dragTip = Ui.text(this, "长按任意一行约 0.3 秒（别按到数字框/按钮）即可整行浮起拖动；原位置留淡紫占位，其他行平滑让位，松手吸附落位。", 22, 0xFFB9B9C8, false);
        Ui.marginTop(dragTip, 16);
        list.addView(dragTip);

        if (steps.isEmpty()) {
            TextView empty = Ui.text(this, "这套任务还没有任何步骤。点上面「＋ 添加一步」挑一个应用或加一步等待，它就会成为第 1 步。", 22, 0xFFB9B9C8, false);
            Ui.marginTop(empty, 18);
            list.addView(empty);
        } else {
            // 行全部放进这一个容器里，拖动排序时只在这堆 view 里挪位置，绝不重建页面
            stepRowsBox = new LinearLayout(this);
            stepRowsBox.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.topMargin = Ui.px(16);
            stepRowsBox.setLayoutParams(sp);
            stepRows.clear();
            for (int i = 0; i < steps.size(); i++) {
                View row = stepRow(steps.get(i), i, steps.size());
                stepRows.add(row);
                stepRowsBox.addView(row);
                // 刚新增的那一行单独做个入场，别的行别跟着动
                if (enterItem != null && steps.get(i) == enterItem) {
                    enterItem = null;
                    row.setAlpha(0f);
                    row.setTranslationY(Ui.px(20));
                    row.setScaleX(0.96f);
                    row.setScaleY(0.96f);
                    row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                            .setStartDelay(70)
                            .setDuration(260)
                            .setInterpolator(new OvershootInterpolator(0.8f))
                            .start();
                    // 新行一般在列表末尾，滚到它那儿，否则动画在屏幕外面白做
                    // 注意：这里不能直接取 contentSv，此刻 showTab 还没把新 ScrollView 挂上来
                    final View target = row;
                    contentBox.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (target.getParent() == null || contentSv == null) return;
                            int y = Math.max(0, offsetInScroll(target) - Ui.px(80));
                            contentSv.smoothScrollTo(0, y);
                        }
                    }, 140);
                }
            }
            list.addView(stepRowsBox);
        }
        TextView tip = Ui.text(this, "整段流程开始前会先等「开机等待」；步骤之间的间隔、失败重试都在「高级设置 · 启动与延时」里调。", 22, 0xFF9A9AAB, false);
        Ui.marginTop(tip, 16);
        list.addView(tip);
        return page;
    }

    /** 新增「等待」「返回桌面」「返回主页」步骤 */
    private void addStep(int type) {
        Config.Item it = new Config.Item();
        it.type = type;
        it.enabled = true;
        if (type == Config.TYPE_WAIT) {
            it.label = "等待";
            it.delaySec = 5;
        } else if (type == Config.TYPE_LAUNCHER) {
            it.label = "返回主页";
            it.delaySec = 0;
        } else {
            it.label = "返回桌面";
            it.delaySec = 0;
        }
        it.order = cfg.items.size();
        cfg.items.add(it);
        reindex();
        save();
        enterItem = it;
        showTab(0);
        toast(type == Config.TYPE_WAIT ? "已插入一步「等待 5 秒」，点数字可改"
                : (type == Config.TYPE_LAUNCHER ? "已插入一步「返回主页」：拉起车机主屏幕"
                : "已插入一步「返回桌面」"));
    }

    /** 顺序已经挪好了，只把 order 字段按当前下标重写（不能调 sortItems，否则会被旧 order 排回去） */
    private void applyOrder() {
        for (int i = 0; i < cfg.items.size(); i++) {
            cfg.items.get(i).order = i;
        }
        save();
    }

    /** 拖动排序：把第 from 步插到第 to 步的位置 */
    private void moveStep(int from, int to) {
        int size = cfg.items.size();
        if (from < 0 || from >= size) return;
        if (to < 0) to = 0;
        if (to >= size) to = size - 1;
        if (to == from) return;
        Config.Item it = cfg.items.remove(from);
        cfg.items.add(to, it);
        applyOrder();
        showTab(0);
        toast("第 " + (from + 1) + " 步已移到第 " + (to + 1) + " 步");
    }

    /** 把某个应用加进任务序列 */
    private void addAppStep(AppEntry a) {
        Config.Item it = cfg.findItem(a.pkg);
        if (it == null) {
            it = new Config.Item(a.pkg, a.label);
            it.order = cfg.items.size();
            cfg.items.add(it);
        } else {
            it.label = a.label;
        }
        it.type = Config.TYPE_APP;
        it.system = a.system;
        it.enabled = true;
        reindex();
        save();
        enterItem = it;
        showTab(0);
        toast("已加入第 " + (cfg.items.indexOf(it) + 1) + " 步：" + a.label);
    }

    /** 一行步骤（小卡片）：序号 + 图标 + 名称/包名 + 秒数 + 拖拽把手 + 删除 */
    private View stepRow(final Config.Item it, final int idx, final int total) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.bgStroke(Ui.CARD_2, 18, Ui.LINE, 1));
        wrap.setPadding(Ui.px(18), Ui.px(15), Ui.px(16), Ui.px(15));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = Ui.px(idx == 0 ? 0 : 10);
        wrap.setLayoutParams(wlp);

        LinearLayout top = Ui.row(this);
        wrap.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // 长按整行 → 浮起 → 上下拖动换顺序（原位置留半透明占位，别人平滑让位，松手吸附落位）
        wrap.setTag(it);
        final float[] downRawY = {0f};
        final boolean[] dragging = {false};
        final Runnable[] armDrag = new Runnable[1];
        top.setClickable(true);
        top.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(final View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY[0] = e.getRawY();
                        dragging[0] = false;
                        Logger.i("步骤拖动: 按住第 " + (idx + 1) + " 步，0.3 秒后浮起");
                        armDrag[0] = new Runnable() {
                            @Override
                            public void run() {
                                int pos = stepRows.indexOf(wrap);
                                if (pos < 0) return;
                                dragging[0] = true;
                                startRowDrag(pos, v, downRawY[0]);
                                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                            }
                        };
                        v.postDelayed(armDrag[0], 300);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (dragging[0]) {
                            moveRowDrag(e.getRawY() - downRawY[0]);
                        }
                        // 没按够 0.3 秒就滑走的情况不在这里判断：滑得快时外层 ScrollView 会自己拦截，
                        // 我们会收到 ACTION_CANCEL，长按计时随之取消，等于正常翻列表。
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (armDrag[0] != null) v.removeCallbacks(armDrag[0]);
                        if (!dragging[0]) return true;
                        dragging[0] = false;
                        endRowDrag(e.getActionMasked() == MotionEvent.ACTION_CANCEL);
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });

        // 序号：两位数小字，弱化处理，不抢应用的视觉重心
        TextView badge = Ui.text(this, String.format(Locale.US, "%02d", idx + 1), 19, Ui.TEXT_DIM, true);
        badge.setGravity(Gravity.CENTER);
        badge.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(40), -2));
        top.addView(badge);

        Drawable ic = it.type == Config.TYPE_APP ? iconOf(it.pkg) : null;
        if (ic != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(ic);
            iv.setBackground(Ui.bg(0x14FFFFFF, 12));
            iv.setPadding(Ui.px(4), Ui.px(4), Ui.px(4), Ui.px(4));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(46), Ui.px(46));
            ilp.leftMargin = Ui.px(6);
            iv.setLayoutParams(ilp);
            top.addView(iv);
        } else {
            String glyphTxt = it.type == Config.TYPE_APP ? "应"
                    : (it.type == Config.TYPE_WAIT ? "等"
                    : (it.type == Config.TYPE_LAUNCHER ? "主" : "桌"));
            TextView glyph = Ui.text(this, glyphTxt, 21, Ui.ACCENT, true);
            glyph.setGravity(Gravity.CENTER);
            glyph.setBackground(Ui.grad(0x288B5CF6, 0x1822D3EE, 12));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.px(46), Ui.px(46));
            glp.leftMargin = Ui.px(6);
            glyph.setLayoutParams(glp);
            top.addView(glyph);
        }

        LinearLayout nameBox = new LinearLayout(this);
        nameBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nlp.leftMargin = Ui.px(14);
        nlp.rightMargin = Ui.px(10);
        nameBox.setLayoutParams(nlp);
        String title;
        String subTxt;
        if (it.type == Config.TYPE_APP) {
            title = it.label + (it.system ? "（系统）" : "");
            subTxt = it.pkg;
        } else {
            title = Config.itemTitle(it);
            subTxt = Config.itemSub(it);
        }
        final TextView titleTx = Ui.text(this, title, 24, Ui.TEXT, true);
        nameBox.addView(titleTx);
        TextView pv = Ui.text(this, subTxt, 16, Ui.TEXT_SUB, false);
        pv.setSingleLine(true);
        pv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Ui.marginTop(pv, 5);
        nameBox.addView(pv);
        top.addView(nameBox);

        // 横屏时秒数控件放在同一行
        if (!Ui.portrait && it.type != Config.TYPE_HOME) {
            top.addView(delayGroup(it, titleTx));
        }

        // 拖拽把手：视觉提示「这一行可以按住拖动」
        TextView handle = Ui.text(this, "⠿", 22, Ui.TEXT_DIM, true);
        handle.setGravity(Gravity.CENTER);
        handle.setBackground(Ui.bg(0x0DFFFFFF, 10));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44));
        hlp.leftMargin = Ui.px(8);
        handle.setLayoutParams(hlp);
        top.addView(handle);

        TextView del = Ui.text(this, "✕", 18, Ui.BAD, true);
        del.setGravity(Gravity.CENTER);
        del.setBackground(Ui.bg(0x14F87171, 10));
        LinearLayout.LayoutParams dlp2 = new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44));
        dlp2.leftMargin = Ui.px(8);
        del.setLayoutParams(dlp2);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 先让这一行往右缩一下再消失，别让整页瞬间闪一下
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start();
                wrap.animate().alpha(0f).scaleX(0.93f).translationX(Ui.px(34))
                        .setDuration(140)
                        .setInterpolator(new AccelerateInterpolator())
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                cfg.items.remove(it);
                                reindex();
                                save();
                                showTab(0);
                                toast("已删除第 " + (idx + 1) + " 步");
                            }
                        }).start();
            }
        });
        top.addView(del);

        // 竖屏时秒数控件单独一行
        if (Ui.portrait && it.type != Config.TYPE_HOME) {
            LinearLayout bottom = Ui.row(this);
            bottom.setPadding(Ui.px(96), Ui.px(10), 0, 0);
            bottom.addView(delayGroup(it, titleTx));
            wrap.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        }
        return wrap;
    }

    // ═════════ M08 · 拖动排序：长按抬起 / 换位 / 落位 ═════════
    // 说明：之前闪烁的根因是拖动一结束就 showTab(1) 整页重建，行 view 被卸载又重建。
    // 现在拖动全程只做两件事：① 原行留在原位变淡当占位符；② 另起一张「浮动快照」跟着手指走。
    // 其他行用 180ms 的 translationY 让位，松手后浮动快照吸附到目标位，最后只交换 view 顺序。

    private View dragRow;
    private ImageView dragSnap;
    private View dragHole;
    private int dragFrom = -1;
    private int dragTarget = -1;
    private int dragPitch = 1;
    private int dragRowTopScreen;
    private int dragHostTop;
    private int dragRowLeft;
    private float dragSnapBaseY;
    private float dragDy;

    private void startRowDrag(int pos, View touched, float downRawY) {
        if (pos < 0 || pos >= stepRows.size() || dragRow != null) return;
        dragRow = stepRows.get(pos);
        dragFrom = pos;
        dragTarget = pos;
        dragDy = 0f;

        // 行间距（一行占的高度，含分隔线）
        if (stepRows.size() > 1) {
            dragPitch = Math.max(1, stepRows.get(1).getTop() - stepRows.get(0).getTop());
        } else {
            dragPitch = Math.max(1, dragRow.getHeight());
        }

        int[] loc = new int[2];
        dragRow.getLocationOnScreen(loc);
        dragRowTopScreen = loc[1];
        dragRowLeft = loc[0];
        int w = Math.max(1, dragRow.getWidth());
        int h = Math.max(1, dragRow.getHeight());

        int[] host = new int[2];
        overlayHost.getLocationOnScreen(host);
        dragHostTop = host[1];

        // 占位符：一块半透明「空格子」，停在当前目标位置，告诉用户松手会落在哪
        dragHole = new View(this);
        dragHole.setBackground(Ui.bgStroke(0x2E8B5CF6, 18, 0x668B5CF6, 1));
        dragHole.setLayoutParams(new FrameLayout.LayoutParams(w, h));
        overlayHost.addView(dragHole);
        dragHole.setX(loc[0] - host[0]);
        dragHole.setY(loc[1] - host[1]);

        // 浮动快照：把当前这一行画成位图，贴在顶层容器上跟着手指走
        // 硬件加速下直接 draw 到软件 Canvas 会画出空白，所以临时切软件层再画
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        dragRow.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        dragRow.draw(new Canvas(bmp));
        dragRow.setLayerType(View.LAYER_TYPE_NONE, null);
        dragSnap = new ImageView(this);
        dragSnap.setImageBitmap(bmp);
        dragSnap.setBackground(Ui.bg(0xFF232330, 18));
        dragSnap.setElevation(Ui.px(18));
        dragSnap.setAlpha(0.98f);
        dragSnap.setLayoutParams(new FrameLayout.LayoutParams(w, h));
        overlayHost.addView(dragSnap);
        dragSnap.setX(loc[0] - host[0]);
        dragSnap.setY(loc[1] - host[1]);
        dragSnapBaseY = loc[1] - host[1];
        Logger.i("步骤拖动: 快照定位 loc=" + loc[0] + "," + loc[1] + " host=" + host[0] + "," + host[1]
                + " w×h=" + w + "×" + h);

        // 原行只隐藏不卸载：它继续占着自己那一格，列表布局一点都不会跳，
        // 视觉上的「原位置」由上面那块半透明占位符负责（跟着目标格子走）
        dragRow.setAlpha(0f);

        // 拖动过程中禁止外层 ScrollView 抢事件（不然拖到一半会变成翻列表）
        android.view.ViewParent p = touched.getParent();
        while (p != null) {
            p.requestDisallowInterceptTouchEvent(true);
            p = p.getParent();
        }
        Logger.i("步骤拖动: 第 " + (pos + 1) + " 步浮起（留半透明占位格），scrollY=" + scrollYOf(dragRow));
    }

    private int scrollYOf(View v) {
        android.view.ViewParent p = v.getParent();
        while (p != null) {
            if (p instanceof ScrollView) return ((ScrollView) p).getScrollY();
            p = p.getParent();
        }
        return -1;
    }

    private void moveRowDrag(float dy) {
        if (dragRow == null || dragSnap == null) return;
        dragDy = dy;
        dragSnap.setY(dragSnapBaseY + dy);
        int target = dragFrom + Math.round(dy / Math.max(1, dragPitch));
        if (target < 0) target = 0;
        if (target >= stepRows.size()) target = stepRows.size() - 1;
        if (target != dragTarget) {
            dragTarget = target;
            shiftRowsForTarget();
        }
    }

    /** 其他行让位：经过的行整体上移/下移一格，180ms 平滑过渡；占位格同步移到目标格子 */
    private void shiftRowsForTarget() {
        for (int j = 0; j < stepRows.size(); j++) {
            View r = stepRows.get(j);
            if (r == dragRow) continue;
            int offset = 0;
            if (dragFrom < dragTarget && j > dragFrom && j <= dragTarget) offset = -dragPitch;
            else if (dragFrom > dragTarget && j >= dragTarget && j < dragFrom) offset = dragPitch;
            r.animate().cancel();
            if (Math.abs(r.getTranslationY() - offset) > 0.5f) {
                r.animate().translationY(offset).setDuration(180)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
        }
        if (dragHole != null) {
            float holeY = dragRowTopScreen + (dragTarget - dragFrom) * dragPitch - dragHostTop;
            dragHole.animate().y(holeY).setDuration(180)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void endRowDrag(final boolean cancelled) {
        if (dragRow == null) return;
        final View row = dragRow;
        final ImageView snap = dragSnap;
        final int from = dragFrom;
        final int target = cancelled ? dragFrom : dragTarget;

        if (snap != null && overlayHost != null) {
            float targetY = dragRowTopScreen + (target - from) * dragPitch - dragHostTop;
            snap.animate().y(targetY).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            commitRowDrop(row, snap, from, target);
                        }
                    }).start();
        } else {
            commitRowDrop(row, snap, from, target);
        }
    }

    /** 落位：撤掉浮动快照和占位格、恢复原行、把行 view 挪到目标下标、同步数据与序号 */
    private void commitRowDrop(View row, ImageView snap, int from, int target) {
        if (snap != null && overlayHost != null) {
            overlayHost.removeView(snap);
        }
        if (dragHole != null && overlayHost != null) {
            overlayHost.removeView(dragHole);
        }
        dragHole = null;
        dragSnap = null;
        dragRow = null;
        dragFrom = -1;
        dragTarget = -1;

        if (row.getParent() != null) row.getParent().requestDisallowInterceptTouchEvent(false);
        row.setAlpha(1f);
        row.setElevation(0f);

        for (View r : stepRows) {
            r.animate().cancel();
            r.setTranslationY(0);
        }

        if (target != from && target >= 0 && target < stepRows.size() && stepRowsBox != null) {
            stepRowsBox.removeView(row);
            stepRows.remove(from);
            stepRows.add(target, row);
            stepRowsBox.addView(row, target);

            // 数据跟着视觉顺序走（不再 sortItems，避免被旧 order 排回去）
            List<Config.Item> ordered = new ArrayList<>();
            for (View r : stepRows) ordered.add((Config.Item) r.getTag());
            cfg.items.clear();
            cfg.items.addAll(ordered);
            applyOrder();

            syncRowBadges();
            toast("第 " + (from + 1) + " 步已移到第 " + (target + 1) + " 步");
            Logger.i("步骤拖动: 第 " + (from + 1) + " 步落位到第 " + (target + 1) + " 步");
            logRowOrder();
        } else {
            syncRowBadges();
        }
    }

    /** 重排后刷新每行的序号 */
    private void syncRowBadges() {
        for (int i = 0; i < stepRows.size(); i++) {
            LinearLayout top = (LinearLayout) ((LinearLayout) stepRows.get(i)).getChildAt(0);
            if (top == null || top.getChildCount() == 0) continue;
            View badge = top.getChildAt(0);
            if (badge instanceof TextView) ((TextView) badge).setText(String.format(Locale.US, "%02d", i + 1));
        }
    }

    /** 落位后把当前视觉顺序和数据显示顺序打一条日志，方便核对 */
    private void logRowOrder() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stepRows.size(); i++) {
            Config.Item it = (Config.Item) stepRows.get(i).getTag();
            sb.append(i + 1).append(". ").append(it == null ? "?" : it.label).append("  ");
        }
        sb.append("｜数据: ");
        for (int i = 0; i < cfg.items.size(); i++) {
            sb.append(i + 1).append(".").append(cfg.items.get(i).label).append("  ");
        }
        Logger.i("步骤拖动: 顺序核对 " + sb);
    }

    /** 「启动前等 / 等待 + 秒数输入框 + 秒」 */
    /** 行内秒数：迷你可拖拽滑块（拖动即改，松手存盘） */
    /** 行内 −/＋ 微调小圆按钮（滑块管大范围，它管个位数） */
    private TextView microBtn(String txt) {
        TextView b = Ui.text(this, txt, 22, Ui.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.bgStroke(0xFF2C2C3A, 10, Ui.LINE, 1));
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(38), Ui.px(38)));
        return b;
    }

    private void setDelay(Config.Item it, SliderBar bar, TextView val, TextView titleTx, int v) {
        int nv = Math.max(0, Math.min(60, v));
        bar.setValue(nv);
        it.delaySec = nv;
        val.setText(String.valueOf(nv));
        if (titleTx != null && it.type == Config.TYPE_WAIT) {
            titleTx.setText("等待 " + nv + " 秒");
        }
    }

    private LinearLayout delayGroup(final Config.Item it, final TextView titleTx) {
        LinearLayout g = Ui.row(this);
        g.setBackground(Ui.bgStroke(0xFF232330, 14, Ui.LINE, 1));
        g.setPadding(Ui.px(8), Ui.px(6), Ui.px(10), Ui.px(6));
        g.setGravity(Gravity.CENTER_VERTICAL);

        final TextView minus = microBtn("−");
        g.addView(minus);

        final SliderBar bar = new SliderBar(this);
        bar.setRange(0, 60);
        bar.setValue(Math.max(0, Math.min(60, it.delaySec)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.px(200), Ui.px(40));
        blp.leftMargin = Ui.px(8);
        blp.rightMargin = Ui.px(6);
        bar.setLayoutParams(blp);
        g.addView(bar);

        final TextView val = Ui.text(this, String.valueOf(bar.getValue()), 22, Ui.TEXT, true);
        val.setGravity(Gravity.CENTER);
        val.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(40), -2));
        g.addView(val);
        g.addView(Ui.text(this, "秒", 20, 0xFFA6A6B8, false));

        final TextView plus = microBtn("＋");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.px(38), Ui.px(38));
        plp.leftMargin = Ui.px(8);
        plus.setLayoutParams(plp);
        g.addView(plus);

        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDelay(it, bar, val, titleTx, bar.getValue() - 1);
                save();
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setDelay(it, bar, val, titleTx, bar.getValue() + 1);
                save();
            }
        });

        bar.setOnChange(new SliderBar.OnChange() {
            @Override
            public void onChange(int v) {
                setDelay(it, bar, val, titleTx, v);
            }
        });
        bar.setOnFinish(new SliderBar.OnFinish() {
            @Override
            public void onFinish(int v) {
                it.delaySec = v;
                save();
            }
        });
        return g;
    }

    private TextView stepBtn(String txt, final Config.Item it, final int dir) {
        TextView b = Ui.text(this, txt, 24, Ui.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.bgStroke(Ui.CARD_2, 10, Ui.LINE, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52));
        lp.leftMargin = Ui.px(10);
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int i = cfg.items.indexOf(it);
                int t = i + dir;
                if (i < 0 || t < 0 || t >= cfg.items.size()) {
                    toast(dir < 0 ? "已经是第一步了" : "已经是最后一步了");
                    return;
                }
                cfg.items.remove(i);
                cfg.items.add(t, it);
                applyOrder();
                showTab(0);
            }
        });
        return b;
    }

    private Drawable iconOf(String pkg) {
        if (TextUtils.isEmpty(pkg)) return null;
        synchronized (apps) {
            for (AppEntry a : apps) {
                if (pkg.equals(a.pkg)) {
                    if (a.icon == null) {
                        // v1.9.231：切走时把图标放下过，回到这一页再取一次
                        try {
                            a.icon = getPackageManager().getApplicationIcon(a.pkg);
                        } catch (Throwable ignore) {
                        }
                    }
                    return a.icon;
                }
            }
        }
        return null;
    }

    /** 新建一步：Tasker 式操作清单 —— 先选「做什么」，再设参数，最后加进序列 */
    // ═════════ M09 · 操作选择弹窗：菜单 / 分组 / 参数配置 ═════════
    private void showNewTaskMenu() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(28), Ui.px(18), Ui.px(28), Ui.px(18));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout gripRow = Ui.row(this);
        gripRow.setGravity(Gravity.CENTER);
        View grip = new View(this);
        grip.setBackground(Ui.bg(0x33FFFFFF, 999));
        grip.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(76), Ui.px(5)));
        gripRow.addView(grip);
        box.addView(gripRow, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout host = new LinearLayout(this);
        host.setOrientation(LinearLayout.VERTICAL);
        box.addView(host, lpTop(12));

        renderActionList(dlg, box, host);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            win.setLayout(Math.min((int) (w * 0.64f), Ui.px(880)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(26));
        box.setScaleX(0.93f);
        box.setScaleY(0.93f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(260).setInterpolator(new OvershootInterpolator(0.9f)).start();
    }

    /** 一级：整页操作清单（按功能分组，一行一个动作） */
    private void renderActionList(final Dialog dlg, final LinearLayout box, final LinearLayout host) {
        host.removeAllViews();
        host.addView(Ui.text(this, "选择操作", 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, "点一项 → 设参数 → 加进序列。加完还能长按整行拖动调顺序。", 17, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 6);
        host.addView(sub);

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.px(2), 0, Ui.px(2));
        sc.addView(list, new LinearLayout.LayoutParams(-1, -2));

        // v1.9.108：最常用的两项提到最前，其余按常用程度依次往下排
        addActionGroup(list, "常用");
        list.addView(actionRow("▶", "启动应用", "从车机已装的应用里挑，可按名称或包名搜", Config.TYPE_APP, null, dlg, box, host));
        list.addView(actionRow("⏱", "等待 N 秒", "这一段什么都不做，只等时间", Config.TYPE_WAIT, null, dlg, box, host));

        addActionGroup(list, "应用与界面");
        list.addView(actionRow("⌗", "打开指定界面", "包名 + 类名直达某个 Activity，隐藏页也能进", Config.TYPE_COMPONENT, null, dlg, box, host));
        list.addView(actionRow("ⓘ", "应用信息页", "挑一个应用，打开它的详情 / 权限页", Config.TYPE_APPINFO, null, dlg, box, host));
        list.addView(actionRow("≡", "最近任务", "把最近任务面板调出来", Config.TYPE_RECENTS, "需无障碍", dlg, box, host));
        list.addView(actionRow("←", "按一下返回键", "相当于替人按一次返回", Config.TYPE_BACK, "需无障碍", dlg, box, host));
        list.addView(actionRow("▤", "拉开通知栏", "下拉通知 / 快捷开关面板", Config.TYPE_NOTIF, "需无障碍", dlg, box, host));

        addActionGroup(list, "系统与设置");
        list.addView(actionRow("⚙", "打开系统设置", "系统设置首页", Config.TYPE_SETTINGS, null, dlg, box, host));
        list.addView(actionRow("≋", "打开 Wi-Fi 设置", "直接落到 Wi-Fi 开关页", Config.TYPE_WIFI_SET, null, dlg, box, host));
        list.addView(actionRow("✦", "打开蓝牙设置", "直接落到蓝牙开关页", Config.TYPE_BT_SET, null, dlg, box, host));
        list.addView(actionRow("♪", "打开声音设置", "声音 / 音量页", Config.TYPE_SOUND_SET, null, dlg, box, host));
        list.addView(actionRow("⚑", "打开哈曼工程模式", "真车才有；模拟器装了改装包也能进", Config.TYPE_ENGINEER, null, dlg, box, host));
        list.addView(actionRow("⌂", "打开本应用界面", "把赤兔自启拉到前台", Config.TYPE_SELF, null, dlg, box, host));

        addActionGroup(list, "声音与提示");
        list.addView(actionRow("＋", "媒体音量 +1 格", "只动媒体音量，不影响铃声", Config.TYPE_VOL_UP, null, dlg, box, host));
        list.addView(actionRow("－", "媒体音量 -1 格", "只动媒体音量", Config.TYPE_VOL_DOWN, null, dlg, box, host));
        list.addView(actionRow("⊘", "媒体静音", "把媒体音量压到 0", Config.TYPE_VOL_MUTE, null, dlg, box, host));
        list.addView(actionRow("⏯", "媒体：播放 / 暂停", "发给正在播放的播放器", Config.TYPE_MEDIA_PP, null, dlg, box, host));
        list.addView(actionRow("⏭", "媒体：下一曲", "同上", Config.TYPE_MEDIA_NEXT, null, dlg, box, host));
        list.addView(actionRow("⏮", "媒体：上一曲", "同上", Config.TYPE_MEDIA_PREV, null, dlg, box, host));
        list.addView(actionRow("✎", "提示一句", "这一步弹一句自己填的话", Config.TYPE_TOAST, null, dlg, box, host));
        list.addView(actionRow("◉", "震动一下", "震 300 毫秒", Config.TYPE_VIBRATE, null, dlg, box, host));

        addActionGroup(list, "编排与状态");
        list.addView(actionRow("⌂", "返回桌面", "回到车机主界面", Config.TYPE_HOME, null, dlg, box, host));
        list.addView(actionRow("⌗", "返回主页", "显式拉起车机主屏幕，再补 HOME 兜底", Config.TYPE_LAUNCHER, null, dlg, box, host));
        list.addView(actionRow("✧", "清理一次内存", "按「内存清理」页的规则清一次", Config.TYPE_MEMCLEAN, null, dlg, box, host));

        int listH = (int) (Ui.screenH * (Ui.portrait ? 0.56f : 0.62f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, listH);
        slp.topMargin = Ui.px(12);
        host.addView(sc, slp);

        TextView cancel = Ui.text(this, "取消", 19, Ui.TEXT_SUB, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, Ui.px(12), 0, Ui.px(12));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        host.addView(cancel, lpTop(6));
    }

    private void addActionGroup(LinearLayout list, String name) {
        TextView t = Ui.text(this, name, 15, Ui.TEXT_DIM, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(14);
        lp.bottomMargin = Ui.px(2);
        lp.leftMargin = Ui.px(4);
        t.setLayoutParams(lp);
        list.addView(t);
    }

    /** 清单里的一行：图标 + 名称 + 说明 + 右侧状态 */
    private View actionRow(String glyph, String name, String desc, final int type, String tag,
                           final Dialog dlg, final LinearLayout box, final LinearLayout host) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));
        r.setPadding(Ui.px(12), Ui.px(10), Ui.px(14), Ui.px(10));
        r.setClickable(true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(7);
        r.setLayoutParams(rlp);

        TextView g = Ui.text(this, glyph, 19, Ui.ACCENT, true);
        g.setGravity(Gravity.CENTER);
        g.setBackground(Ui.grad(0x288B5CF6, 0x1822D3EE, 11));
        g.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(42), Ui.px(42)));
        r.addView(g);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.leftMargin = Ui.px(12);
        col.setLayoutParams(clp);
        col.addView(Ui.text(this, name, 21, Ui.TEXT, true));
        if (!TextUtils.isEmpty(desc)) {
            TextView d = Ui.text(this, desc, 15, Ui.TEXT_SUB, false);
            d.setSingleLine(true);
            d.setEllipsize(TextUtils.TruncateAt.END);
            Ui.marginTop(d, 2);
            col.addView(d);
        }
        r.addView(col);

        if (!TextUtils.isEmpty(tag)) {
            TextView t = Ui.text(this, tag, 13, Ui.WARN, true);
            t.setPadding(Ui.px(8), Ui.px(4), Ui.px(8), Ui.px(4));
            t.setBackground(Ui.bg(0x1FFBBF24, 9));
            r.addView(t);
        } else {
            r.addView(Ui.text(this, "›", 22, Ui.ACCENT, true));
        }

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderActionConfig(dlg, box, host, type);
            }
        });
        return r;
    }

    /** 动作名（二级页标题、步骤默认名都用它） */
    private String actionName(int type) {
        Config.Item probe = new Config.Item();
        probe.type = type;
        return Config.itemTitle(probe);
    }

    /** 二级：设参数 */
    private void renderActionConfig(final Dialog dlg, final LinearLayout box, final LinearLayout host, final int type) {
        host.removeAllViews();

        TextView back = Ui.text(this, "‹  返回操作清单", 17, Ui.ACCENT, true);
        back.setPadding(0, Ui.px(2), 0, Ui.px(10));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderActionList(dlg, box, host);
            }
        });
        host.addView(back);

        host.addView(Ui.text(this, actionName(type), 28, Ui.TEXT, true));
        String dTxt = type == Config.TYPE_APP
                ? "从车机已装应用里挑一个，开机时把它拉起来"
                : Config.itemSub(probeOf(type));
        TextView d = Ui.text(this, dTxt, 16, Ui.TEXT_SUB, false);
        d.setLineSpacing(0, 1.2f);
        Ui.marginTop(d, 6);
        host.addView(d);

        final AppEntry[] picked = {null};
        final String[] cls = {""};
        final int[] sec = {5};
        final EditText[] etRef = new EditText[1];

        LinearLayout params = new LinearLayout(this);
        params.setOrientation(LinearLayout.VERTICAL);
        host.addView(params, lpTop(14));

        if (type == Config.TYPE_APP || type == Config.TYPE_APPINFO || type == Config.TYPE_COMPONENT) {
            final LinearLayout pickHolder = new LinearLayout(this);
            pickHolder.setOrientation(LinearLayout.VERTICAL);
            params.addView(pickHolder);
            buildPickBlock(pickHolder, type, picked, cls, etRef);
        } else if (type == Config.TYPE_WAIT) {
            params.addView(secStepper(sec, new Runnable() {
                @Override
                public void run() {
                    okRef[0].setText("加进序列 · 等 " + sec[0] + " 秒");
                }
            }));
        } else if (type == Config.TYPE_TOAST) {
            TextView lab = Ui.text(this, "要提示的话", 16, Ui.TEXT_SUB, false);
            params.addView(lab);
            EditText et = Ui.edit(this, "开机任务走到这一步了", 340);
            et.setSingleLine(true);
            Ui.marginTop(et, 6);
            params.addView(et);
            etRef[0] = et;
        } else {
            TextView tip = Ui.text(this, "这个动作不需要填参数，加进序列就行。", 16, Ui.TEXT_SUB, false);
            params.addView(tip);
        }

        final TextView ok = Ui.button(this, okLabelOf(type, sec), true);
        host.addView(ok, lpTop(18));

        TextView cancel = Ui.text(this, "取消", 18, Ui.TEXT_SUB, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, Ui.px(12), 0, Ui.px(8));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        host.addView(cancel);

        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Config.Item it = new Config.Item();
                it.type = type;
                it.enabled = true;
                if (type == Config.TYPE_APP || type == Config.TYPE_APPINFO || type == Config.TYPE_COMPONENT) {
                    if (picked[0] == null) {
                        toast("先点上面的格子挑一个应用");
                        return;
                    }
                    it.pkg = picked[0].pkg;
                    it.label = picked[0].label;
                    it.system = picked[0].system;
                    if (type == Config.TYPE_COMPONENT) {
                        String c = etRef[0] == null ? cls[0] : etRef[0].getText().toString().trim();
                        if (TextUtils.isEmpty(c)) {
                            toast("类名还没填，例如 com.android.settings.Settings");
                            return;
                        }
                        if (!c.contains(".")) {
                            toast("类名要带包名写全，例如 com.android.settings.Settings");
                            return;
                        }
                        it.extra = c;
                    }
                } else if (type == Config.TYPE_WAIT) {
                    it.label = "等待";
                    it.delaySec = sec[0];
                } else if (type == Config.TYPE_TOAST) {
                    String m = etRef[0] == null ? "" : etRef[0].getText().toString().trim();
                    if (TextUtils.isEmpty(m)) m = "开机任务走到这一步了";
                    it.extra = m;
                    it.label = "提示";
                } else {
                    it.label = actionName(type);
                }
                it.order = cfg.items.size();
                cfg.items.add(it);
                reindex();
                save();
                enterItem = it;
                animateOut(dlg, box, null);
                showTab(0);
                toast("已加入第 " + (cfg.items.indexOf(it) + 1) + " 步：" + Config.itemTitle(it));
            }
        });
        okRef[0] = ok;
    }

    /** 供 okLabelOf 与 secStepper 回调共享的按钮引用 */
    private final TextView[] okRef = new TextView[1];

    private String okLabelOf(int type, int[] sec) {
        if (type == Config.TYPE_WAIT) return "加进序列 · 等 " + sec[0] + " 秒";
        if (type == Config.TYPE_APP || type == Config.TYPE_APPINFO || type == Config.TYPE_COMPONENT) return "加进序列";
        return "加进序列 · " + actionName(type);
    }

    private Config.Item probeOf(int type) {
        Config.Item it = new Config.Item();
        it.type = type;
        return it;
    }

    /** 选应用那一块（「打开指定界面」还要多一个类名输入框） */
    private void buildPickBlock(final LinearLayout holder, final int type,
                                final AppEntry[] picked, final String[] cls, final EditText[] etRef) {
        holder.removeAllViews();
        holder.addView(appPickRow(picked[0], new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAppPickerForEditor(new PickerCb() {
                    @Override
                    public void onPick(AppEntry a) {
                        picked[0] = a;
                        if (type == Config.TYPE_COMPONENT && TextUtils.isEmpty(cls[0])) {
                            cls[0] = launcherClassOf(a.pkg);
                        }
                        buildPickBlock(holder, type, picked, cls, etRef);
                    }
                });
            }
        }));
        if (type == Config.TYPE_COMPONENT) {
            TextView lab = Ui.text(this, "类名（要带包名写全，例如 com.android.settings.Settings）", 16, Ui.TEXT_SUB, false);
            Ui.marginTop(lab, 12);
            holder.addView(lab);
            EditText et = Ui.edit(this, cls[0], 320);
            et.setSingleLine(true);
            Ui.marginTop(et, 6);
            holder.addView(et);
            etRef[0] = et;
        }
    }

    /** 取某个应用的启动 Activity 全名，填「打开指定界面」的默认值 */
    private String launcherClassOf(String pkg) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null && i.getComponent() != null) return i.getComponent().getClassName();
        } catch (Exception ignored) {
        }
        return "";
    }

    /** 编辑器当前渲染器（选完应用后刷新用） */
    private Runnable rebuildEditor;

    /** 应用选择器回调：新建一步时点选应用只回填，不直接插步骤 */
    interface PickerCb {
        void onPick(AppEntry a);
    }

    private PickerCb pickerCb;

    /** 快捷应用绑定弹窗的重绘入口（弹窗关闭时置空，避免弹窗没了还在重绘） */
    private Runnable quickPickerRefresh;

    private void showAppPickerForEditor(PickerCb cb) {
        pickerCb = cb;
        showAppPicker();
    }

    /** 应用选择行：没选时是提示，选好了显示图标和名称 */
    private View appPickRow(AppEntry a, View.OnClickListener click) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.bgStroke(Ui.CARD, 18, Ui.LINE, 1));
        r.setPadding(Ui.px(14), Ui.px(13), Ui.px(16), Ui.px(13));
        r.setOnClickListener(click);
        r.setClickable(true);

        if (a != null && a.icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.icon);
            iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(50), Ui.px(50)));
            r.addView(iv);
        } else {
            TextView ph = Ui.text(this, "＋", 22, 0xFFFFFFFF, true);
            ph.setGravity(Gravity.CENTER);
            ph.setBackground(Ui.gradDiag(Ui.GRAD_COOL, 14));
            ph.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(50), Ui.px(50)));
            r.addView(ph);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.leftMargin = Ui.px(14);
        col.setLayoutParams(clp);
        col.addView(Ui.text(this, a == null ? "挑一个应用" : a.label, 23, Ui.TEXT, true));
        TextView d = Ui.text(this, a == null ? "从车机已安装的应用里选，可按名称或包名搜索" : a.pkg, 16, Ui.TEXT_SUB, false);
        Ui.marginTop(d, 3);
        col.addView(d);
        r.addView(col);

        r.addView(Ui.text(this, "›", 26, Ui.ACCENT, true));
        return r;
    }

    /** 秒数滑块：直接拖动改秒数（0 ~ 60 秒），拖动过程中不重建面板 */
    private View secStepper(final int[] sec, final Runnable onChange) {
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.bgStroke(Ui.CARD, 18, Ui.LINE, 1));
        r.setPadding(Ui.px(16), Ui.px(14), Ui.px(16), Ui.px(14));
        r.setGravity(Gravity.CENTER_VERTICAL);

        r.addView(Ui.text(this, "这一步先等", 22, 0xFFB9B9C8, false), new LinearLayout.LayoutParams(-2, -2));

        SliderBar bar = new SliderBar(this);
        bar.setRange(0, 60);
        bar.setValue(sec[0]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, Ui.px(46), 1f);
        blp.leftMargin = Ui.px(18);
        blp.rightMargin = Ui.px(14);
        bar.setLayoutParams(blp);
        r.addView(bar);

        final TextView val = Ui.text(this, String.valueOf(sec[0]), 28, Ui.TEXT, true);
        val.setGravity(Gravity.CENTER);
        val.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(60), -2));
        r.addView(val);

        TextView u = Ui.text(this, "秒", 20, 0xFFA6A6B8, false);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, -2);
        ulp.leftMargin = Ui.px(6);
        u.setLayoutParams(ulp);
        r.addView(u);

        bar.setOnChange(new SliderBar.OnChange() {
            @Override
            public void onChange(int v) {
                sec[0] = v;
                val.setText(String.valueOf(v));
                if (onChange != null) onChange.run();
            }
        });
        return r;
    }

    /** 加一步指定秒数的等待 */
    private void addWaitStep(int seconds) {
        Config.Item it = new Config.Item();
        it.type = Config.TYPE_WAIT;
        it.label = "等待";
        it.delaySec = Math.max(0, seconds);
        it.enabled = true;
        it.order = cfg.items.size();
        cfg.items.add(it);
        reindex();
        save();
        enterItem = it;
        showTab(0);
        toast("已插入一步「等待 " + seconds + " 秒」");
    }

    /** 弹窗收起动画：淡出 + 微缩，结束后 dismiss；after 不为空时再接着做下一步动作 */
    private void animateOut(final Dialog dlg, final View box, final Runnable after) {
        box.animate().alpha(0f).translationY(Ui.px(16)).scaleX(0.97f).scaleY(0.97f)
                .setDuration(170).setInterpolator(new AccelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            dialogStack.remove(dlg);
                            dlg.dismiss();
                        } catch (Throwable ignore) {
                        }
                        if (after != null) after.run();
                    }
                }).start();
    }

    /** 组内细分割线（左侧让出图标宽度，看起来是一条连续列表） */
    private View thinLine() {
        View v = new View(this);
        v.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.px(1)));
        lp.leftMargin = Ui.px(76);
        lp.rightMargin = Ui.px(18);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout.LayoutParams lpTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(dp);
        return lp;
    }

    /** 夹子里的一行：渐变图标 + 标题/说明 + 箭头；整行透明，靠外层面板统一切圆角，按下有亮度反馈 */
    private LinearLayout taskOption(String glyph, String title, String desc, final Runnable action) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(0x00000000);
        row.setPadding(Ui.px(12), Ui.px(13), Ui.px(14), Ui.px(13));
        row.setClickable(true);

        TextView ic = Ui.text(this, glyph, 22, 0xFFFFFFFF, true);
        ic.setGravity(Gravity.CENTER);
        ic.setBackground(Ui.gradDiag(Ui.GRAD_COOL, 14));
        ic.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(50), Ui.px(50)));
        Ui.shadow(ic, 8);
        row.addView(ic);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.leftMargin = Ui.px(14);
        clp.rightMargin = Ui.px(10);
        col.setLayoutParams(clp);
        col.addView(Ui.text(this, title, 23, Ui.TEXT, true));
        TextView d = Ui.text(this, desc, 16, Ui.TEXT_SUB, false);
        Ui.marginTop(d, 6);
        col.addView(d);
        row.addView(col);

        TextView arrow = Ui.text(this, "›", 28, Ui.ACCENT, true);
        row.addView(arrow);

        final GradientDrawable pressed = Ui.bg(0x338B5CF6, 16);
        row.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setBackground(pressed);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setBackgroundColor(0x00000000);
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return row;
    }

    /** 应用选择器：搜索 + 含系统应用切换 + 点击即加入 */
    // ═════════ M10 · 应用选择器：全机应用列表 / 搜索 / 过滤 ═════════
    private void showAppPicker() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(28), Ui.px(22), Ui.px(28), Ui.px(18));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout tRow = Ui.row(this);
        tRow.addView(Ui.text(this, "选择应用", 28, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = Ui.text(this, "✕", 20, Ui.TEXT_SUB, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Ui.bg(0x14FFFFFF, 12));
        close.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        tRow.addView(close);
        box.addView(tRow);

        TextView sub = Ui.text(this, pickerCb != null
                ? "点一下就是把该应用填进正在编辑的这一步；已经在序列里的会标出来"
                : "点一下应用就是一步「打开应用」，会按当前顺序接在序列末尾", 22, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 8);
        box.addView(sub);

        EditText search = new EditText(this);
        search.setText(searchKey);
        search.setHint("搜索应用名称 / 包名");
        search.setSingleLine(true);
        search.setHintTextColor(Ui.TEXT_DIM);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        search.setTypeface(Fonts.regular());
        search.setBackground(Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));
        search.setPadding(Ui.px(18), 0, Ui.px(18), Ui.px(2));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.px(66));
        slp.topMargin = Ui.px(16);
        search.setLayoutParams(slp);
        box.addView(search);

        final TextView sysToggle = Ui.text(this, "", 16, Ui.CYAN, true);
        sysToggle.setGravity(Gravity.CENTER);
        sysToggle.setPadding(Ui.px(14), Ui.px(9), Ui.px(14), Ui.px(9));
        sysToggle.setBackground(Ui.pill(0x1A22D3EE, 0x3322D3EE));
        sysToggle.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));

        // v1.9.181：调试用 —— 一键把当前筛选里的应用全加进序列（已在序列里的自动跳过）。
        // 真车调试要验证「一次性拉起一堆应用」的表现，一个个点太慢。
        final TextView addAll = Ui.text(this, "＋ 全部加入", 17, 0xFFFFFFFF, true);
        addAll.setGravity(Gravity.CENTER);
        addAll.setPadding(Ui.px(18), Ui.px(10), Ui.px(18), Ui.px(10));
        addAll.setBackground(Ui.gradPill(Ui.GRAD_PRIMARY));
        addAll.setVisibility(View.GONE);
        // 两种模式都支持：新建模式直接落库回列表；编辑某一步时也直接落库，然后关掉弹层
        addAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int n = 0;
                for (AppEntry a : filteredApps()) {
                    if (cfg.findItem(a.pkg) != null) continue;
                    Config.Item it = new Config.Item();
                    it.type = Config.TYPE_APP;
                    it.pkg = a.pkg;
                    it.label = a.label;
                    it.system = a.system;
                    it.enabled = true;
                    it.order = cfg.items.size();
                    cfg.items.add(it);
                    n++;
                }
                if (n == 0) {
                    toast("当前列表里的应用都已经在序列里了");
                    return;
                }
                reindex();
                save();
                toast("已加入 " + n + " 个应用，序列共 " + cfg.items.size() + " 步");
                if (pickerCb != null) pickerCb = null;
                closeAllDialogs();
                showTab(0);
            }
        });

        LinearLayout filterRow = Ui.row(this);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(-1, -2);
        frLp.topMargin = Ui.px(12);
        filterRow.setLayoutParams(frLp);
        filterRow.addView(addAll);
        filterRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        filterRow.addView(sysToggle);
        box.addView(filterRow);

        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, Ui.px(430));
        svlp.topMargin = Ui.px(12);
        sv.setLayoutParams(svlp);
        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        box.addView(sv);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        // 不管是选完还是点 ✕ / 点外面关掉，都要清掉「编辑器的待选回调」，
        // 否则下次从列表页打开选择器会误判成编辑模式（按钮变「选它」，点了还不加入序列）
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                dialogStack.remove(dlg);
                pickerCb = null;
            }
        });
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            win.setLayout(Math.min((int) (w * 0.56f), Ui.px(860)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        final Runnable[] holder = new Runnable[1];
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                sysToggle.setText(showSystem ? "含系统应用 · 点击切成仅第三方" : "仅第三方 · 点击切成含系统");
                rows.removeAllViews();
                if (appsLoading) {
                    rows.addView(Ui.text(MainActivity.this, "正在读取应用列表…", 17, Ui.TEXT_SUB, false));
                    return;
                }
                if (!appsLoaded) {
                    rows.addView(Ui.text(MainActivity.this, "还没读到应用列表，请关闭后重进本页。", 17, Ui.TEXT_SUB, false));
                    return;
                }
                List<AppEntry> fs = filteredApps();
                int todo = 0;
                for (AppEntry a : fs) {
                    if (cfg.findItem(a.pkg) == null) todo++;
                }
                addAll.setText(todo > 0 ? ("＋ 全部加入 " + todo) : "已全部在序列");
                addAll.setAlpha(todo > 0 ? 1f : 0.45f);
                addAll.setEnabled(todo > 0);
                addAll.setVisibility(View.VISIBLE);
                if (fs.isEmpty()) {
                    rows.addView(Ui.text(MainActivity.this, "没有匹配的应用；车机导航/音乐多为系统应用，点上面的胶囊切到「含系统应用」再找。", 17, Ui.TEXT_SUB, false));
                    return;
                }
                for (AppEntry a : fs) {
                    View r = pickerRow(a, dlg);
                    rows.addView(r, new LinearLayout.LayoutParams(-1, -2));
                    rows.addView(thinLine());
                }
            }
        };
        holder[0] = refresh;

        sysToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSystem = !showSystem;
                refresh.run();
            }
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchKey = s == null ? "" : s.toString().trim();
                refresh.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });

        refresh.run();
        if (!appsLoaded) loadApps(refresh);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                pickerCb = null;
            }
        });
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(26));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(250)
                .setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    private View pickerRow(final AppEntry a, final Dialog dlg) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.px(6), Ui.px(11), Ui.px(6), Ui.px(11));

        if (a.icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.icon);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52));
            iv.setLayoutParams(ilp);
            r.addView(iv);
        }
        LinearLayout nb = new LinearLayout(this);
        nb.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nlp.leftMargin = Ui.px(14);
        nb.setLayoutParams(nlp);
        nb.addView(Ui.text(this, a.label + (a.system ? "（系统）" : ""), 22, Ui.TEXT, true));
        TextView pv = Ui.text(this, a.pkg, 17, Ui.TEXT_SUB, false);
        Ui.marginTop(pv, 3);
        nb.addView(pv);
        r.addView(nb);

        final boolean editing = pickerCb != null;
        final boolean added = cfg.findItem(a.pkg) != null;

        // 已在序列里的应用：按钮直接变绿色「已在序列」，点它只给提示、不重复加
        TextView tag = Ui.text(this, added ? "已在序列" : (editing ? "选它" : "＋ 加入"), 17,
                added ? Ui.OK : 0xFFFFFFFF, true);
        tag.setPadding(Ui.px(16), Ui.px(9), Ui.px(16), Ui.px(9));
        tag.setBackground(added ? Ui.pill(0x1A34D399, 0x3334D399) : Ui.gradPill(Ui.GRAD_PRIMARY));
        r.addView(tag);

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (added) {
                    int at = cfg.items.indexOf(cfg.findItem(a.pkg)) + 1;
                    toast(editing ? "「" + a.label + "」已经在第 " + at + " 步了，要改它就去那一步点编辑"
                            : "「" + a.label + "」已经在第 " + at + " 步了，不用再加");
                    return;
                }
                if (pickerCb != null) {
                    PickerCb cb = pickerCb;
                    pickerCb = null;
                    dialogStack.remove(dlg);
                    dlg.dismiss();
                    cb.onPick(a);
                    return;
                }
                dialogStack.remove(dlg);
                dlg.dismiss();
                addAppStep(a);
            }
        });
        return r;
    }

    private List<AppEntry> filteredApps() {
        List<AppEntry> out = new ArrayList<>();
        String key = searchKey == null ? "" : searchKey.toLowerCase(Locale.CHINA);
        synchronized (apps) {
            for (AppEntry a : apps) {
                if (!showSystem && a.system) continue;
                if (!TextUtils.isEmpty(key)
                        && !a.label.toLowerCase(Locale.CHINA).contains(key)
                        && !a.pkg.toLowerCase(Locale.CHINA).contains(key)) continue;
                out.add(a);
            }
        }
        return out;
    }

    /** 重排顺序值，保持 0..n-1 */
    private void reindex() {
        cfg.sortItems();
        for (int i = 0; i < cfg.items.size(); i++) {
            cfg.items.get(i).order = i;
        }
    }

    private void loadApps(final Runnable done) {
        if (appsLoading) return;
        appsLoading = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<AppEntry> list = new ArrayList<>();
                try {
                    PackageManager pm = getPackageManager();
                    List<ApplicationInfo> infos = pm.getInstalledApplications(0);
                    for (ApplicationInfo ai : infos) {
                        Intent li = pm.getLaunchIntentForPackage(ai.packageName);
                        if (li == null) continue;
                        if (ai.packageName.equals(getPackageName())) continue;
                        AppEntry e = new AppEntry();
                        e.pkg = ai.packageName;
                        e.label = String.valueOf(pm.getApplicationLabel(ai));
                        e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                                || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                        try {
                            e.icon = pm.getApplicationIcon(ai.packageName);
                        } catch (Exception ignored) {
                        }
                        list.add(e);
                    }
                    final Collator coll = Collator.getInstance(Locale.CHINA);
                    Collections.sort(list, new Comparator<AppEntry>() {
                        @Override
                        public int compare(AppEntry a, AppEntry b) {
                            return coll.compare(a.label, b.label);
                        }
                    });
                } catch (Exception e) {
                    Logger.e("读取应用列表失败: " + e);
                }
                synchronized (apps) {
                    apps.clear();
                    apps.addAll(list);
                }
                appsLoading = false;
                appsLoaded = true;
                Logger.i("读取到可启动应用 " + list.size() + " 个");
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done != null) done.run();
                        else if (currentTab == 0 || currentTab == 2) showTab(currentTab);
                    }
                });
            }
        }, "app-scan").start();
    }

    // ═════════ M11 · 高级设置：延时 / 重试 / 附加动作 / 氛围灯 / 权限 ═════════

    /** v1.9.121：重建氛围灯预览 —— 整块换掉而不是改参数，省得在预览 View 里加一堆 setter */
    private void refreshGlowPreview() {
        if (glowPreviewBox == null) return;
        glowPreviewBox.removeAllViews();
        android.view.View pv = AmbientGlow.makePreviewView(this, cfg.glowTheme, cfg.glowStyle, true, false);
        glowPreviewBox.addView(pv, new FrameLayout.LayoutParams(-2, -2));
    }

    /** v1.9.121：配色选择行首的渐变色块，一眼看出这套配色长什么样 */
    private android.view.View glowThemeChip(int theme) {
        FrameLayout chip = new FrameLayout(this);
        android.view.View inner = new android.view.View(this);
        int idx = Math.max(0, Math.min(AmbientGlow.THEMES.length - 1, theme));
        int[] src = AmbientGlow.THEMES[idx];
        if (theme == AmbientGlow.CUSTOM_INDEX && AmbientGlow.customPalette != null) src = AmbientGlow.customPalette;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, src);
        g.setCornerRadius(Ui.px(9));
        inner.setBackground(g);
        chip.addView(inner, new FrameLayout.LayoutParams(Ui.px(52), Ui.px(32)));
        return chip;
    }

    /** v1.9.121：样式选择行首的迷你预览（静态一帧，和全屏那盏同一条绘制链） */
    private android.view.View glowStyleThumb(int style) {
        FrameLayout chip = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0A0A10);
        bg.setCornerRadius(Ui.px(8));
        bg.setStroke(Math.max(1, Ui.px(1)), 0x338B5CF6);
        chip.setBackground(bg);
        chip.setClipToOutline(true);
        android.view.View pv = AmbientGlow.makePreviewView(this, cfg.glowTheme, style, false, true);
        // v1.9.132：预览要往里收 6px —— 之前光带正好压在圆角上，被 clipToOutline 切掉，
        // 128×60 的格子只剩黑底，这才是一整列缩略图全黑的真正原因
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(Ui.px(116), Ui.px(52));
        flp.gravity = android.view.Gravity.CENTER;
        chip.addView(pv, flp);
        return chip;
    }

    /** v1.9.239：快捷手势卡 —— 可拖小白点 + 三指上下滑调亮度（对齐参考视频里的两项设置） */
    private LinearLayout buildGestureCard() {
        // ⓪-b v1.9.239：小白点 / 三指调亮度（跟参考视频里那两样对齐）
        LinearLayout cDot = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cDotLp = new LinearLayout.LayoutParams(-1, -2);
        cDotLp.bottomMargin = Ui.px(16);
        cDot.setLayoutParams(cDotLp);
        cDot.addView(Ui.text(this, "快捷手势", 30, Ui.TEXT, true));
        TextView dotD = Ui.text(this, "车机上少点几下屏：一个能拖的小白点，加三指上下滑直接改亮度", 21, 0xFFB9B9C8, false);
        Ui.marginTop(dotD, 6);
        cDot.addView(dotD);
        cDot.addView(Ui.divider(this));

        LinearLayout rDot = Ui.row(this);
        LinearLayout colDot = new LinearLayout(this);
        colDot.setOrientation(LinearLayout.VERTICAL);
        colDot.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        colDot.addView(Ui.text(this, "小白点", 26, Ui.TEXT, false));
        TextView sDot = Ui.text(this, "可拖动；点一下弹「清后台 / 回桌面 / 亮度± / 收起」，位置会记住", 20, 0xFFB9B9C8, false);
        Ui.marginTop(sDot, 5);
        colDot.addView(sDot);
        rDot.addView(colDot);
        ToggleView tDot = makeToggle(prefBool("whiteDot", true));
        tDot.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean c) {
                putBool("whiteDot", c);
                applyWhiteDot();
                toast(c ? "小白点已打开" : "小白点已收起");
            }
        });
        rDot.addView(tDot);
        cDot.addView(rDot);
        cDot.addView(Ui.divider(this));

        LinearLayout rTri = Ui.row(this);
        LinearLayout colTri = new LinearLayout(this);
        colTri.setOrientation(LinearLayout.VERTICAL);
        colTri.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        colTri.addView(Ui.text(this, "三指调亮度", 26, Ui.TEXT, false));
        TextView sTri = Ui.text(this, "任意页面三指上下滑，亮度 5% ~ 100%，屏幕中间冒一条百分比", 20, 0xFFB9B9C8, false);
        Ui.marginTop(sTri, 5);
        colTri.addView(sTri);
        rTri.addView(colTri);
        ToggleView tTri = makeToggle(prefBool("tripleBright", true));
        tTri.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean c) {
                putBool("tripleBright", c);
                toast(c ? "三指调亮度已开启" : "三指调亮度已关闭");
            }
        });
        rTri.addView(tTri);
        cDot.addView(rTri);
        cDot.addView(Ui.divider(this));

        LinearLayout rPerm = Ui.row(this);
        LinearLayout colPerm = new LinearLayout(this);
        colPerm.setOrientation(LinearLayout.VERTICAL);
        colPerm.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        colPerm.addView(Ui.text(this, "改系统亮度（可选）", 24, Ui.TEXT, false));
        TextView sPerm = Ui.text(this, "允许后三指调的亮度回桌面也保持；不允许就只影响本 App 画面", 20, 0xFFB9B9C8, false);
        Ui.marginTop(sPerm, 5);
        colPerm.addView(sPerm);
        rPerm.addView(colPerm);
        boolean canW = android.provider.Settings.System.canWrite(this);
        TextView permBtn = Ui.text(this, canW ? "已允许" : "去允许", 24, canW ? 0xFF5EE0B4 : Ui.ACCENT, true);
        permBtn.setPadding(Ui.px(14), Ui.px(10), Ui.px(14), Ui.px(10));
        permBtn.setClickable(true);
        permBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.provider.Settings.System.canWrite(MainActivity.this)) {
                    toast("已经允许了");
                    return;
                }
                try {
                    android.content.Intent i = new android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS);
                    i.setData(android.net.Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                    toast("在那一页把「允许修改系统设置」打开");
                } catch (Throwable t) {
                    toast("这台车机没有这个开关，三指改亮度只影响本 App");
                }
            }
        });
        rPerm.addView(permBtn);
        cDot.addView(rPerm);
        return cDot;
    }

    private LinearLayout buildAdvanced() {
        LinearLayout page = page();

        page.addView(buildGestureCard());


        // ⓪ 开机自启：总开关 + 三个时间参数，和「开机启动」页顶部是同一份配置
        LinearLayout c0 = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c0, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout swRow = Ui.row(this);
        LinearLayout swCol = new LinearLayout(this);
        swCol.setOrientation(LinearLayout.VERTICAL);
        swCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        swCol.addView(Ui.text(this, "开机自启", 30, Ui.TEXT, true));
        TextView swD = Ui.text(this, "开机广播 → 等系统就绪 → 按「开机启动」页排好的序列拉起。关掉只影响开机那次，不影响手动试跑。", 21, 0xFFB9B9C8, false);
        Ui.marginTop(swD, 6);
        swCol.addView(swD);
        swRow.addView(swCol);
        ToggleView swAdv = makeToggle(cfg.enabled);
        swAdv.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                cfg.enabled = isChecked;
                save();
                toast(isChecked ? "开机自启已开启" : "开机自启已关闭，开机时不再自动执行");
            }
        });
        swRow.addView(swAdv);
        c0.addView(swRow);
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("开机等待", "开机后先等系统就绪，再开始拉起序列（0 ~ 60 秒）", 0, 60, cfg.globalDelaySec, "秒", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.globalDelaySec = v;
                save();
            }
        }));
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("启动间隔", "相邻两步之间额外停顿，避免抢焦点（0 ~ 30 秒）", 0, 30, cfg.launchGapSec, "秒", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.launchGapSec = v;
                save();
            }
        }));
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("失败重试", "某一步没拉起来时再试几次（0 ~ 5 次）", 0, 5, cfg.retryCount, "次", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.retryCount = v;
                save();
            }
        }));
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("重试间隔", "两次重试之间等多久（0 ~ 30 秒）", 0, 30, cfg.retryGapSec, "秒", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.retryGapSec = v;
                save();
            }
        }));
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("去重窗口", "同一次开机内，距上次触发不足这么多秒就忽略，避免整段序列重复拉起（10 ~ 180 秒）",
                10, 180, 10, cfg.dedupeWindowSec, "秒", new OnNum() {
                    @Override
                    public void onNum(int v) {
                        cfg.dedupeWindowSec = v;
                        save();
                    }
                }));

        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(18);
        c2.setLayoutParams(c2lp);
        page.addView(c2);
        c2.addView(Ui.text(this, "开机附加动作（可多选）", 30, Ui.TEXT, true));
        c2.addView(Ui.divider(this));
        // v1.9.109：进度浮窗最常开，按用户要求排到这一组第一项
        c2.addView(toggle("启动进度浮窗", "屏幕左上角小卡片，实时显示第几步 / 共几步，完成后 1.6 秒自动消失", cfg.progressOverlay, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.progressOverlay = v;
                save();
                if (v) {
                    if (!Settings.canDrawOverlays(MainActivity.this)) {
                        toast("先开启「悬浮窗权限」，浮窗才会显示");
                        requestOverlay();
                    }
                }
            }
        }));
        c2.addView(Ui.text(this, "氛围灯那几项已搬到「律动条」页（侧栏第 5 项），这一页不再重复", 17, Ui.TEXT_DIM, false));
        c2.addView(toggle("启动完成后回到桌面", "所有启动项拉起后回到车机桌面", cfg.goHomeAfter, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.goHomeAfter = v;
                save();
            }
        }));
        c2.addView(toggle("启动过程屏幕常亮", "避免启动途中屏幕熄灭（稍费电）", cfg.keepScreenOn, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.keepScreenOn = v;
                save();
            }
        }));
        c2.addView(toggle("开机静音媒体音量", "先把媒体音量归零再启动应用", cfg.muteMedia, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.muteMedia = v;
                save();
            }
        }));
        c2.addView(toggle("开机打开 WiFi", "车机上有效；系统版本更高的机型会被拦", cfg.wifiOn, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.wifiOn = v;
                save();
            }
        }));
        c2.addView(toggle("开机打开蓝牙", "部分车机需系统权限才能开启", cfg.bluetoothOn, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.bluetoothOn = v;
                save();
            }
        }));
        c2.addView(toggle("启动后显示本应用界面", "便于确认开机自启是否真的执行了", cfg.showSelf, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.showSelf = v;
                save();
            }
        }));
        c2.addView(Ui.divider(this));
        // v1.9.129：滑条从「只存配置」改成「拖哪就是哪」——条一动就真去改系统媒体流；
        // 上限也不再写死 15，按系统 getStreamMaxVolume 取（车机常见 30/40）
        final int vmax = mediaMax();
        c2.addView(sliderRow("媒体音量", "0 = 静音，" + vmax + " = 最大；最左 -1 表示不碰系统音量。拖动即刻生效，只动媒体流",
                -1, vmax, Math.min(Math.max(-1, cfg.mediaVolume), vmax), "档", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.mediaVolume = v;
                save();
                applyMediaVolume(v, false);
            }
        }));
        {
            LinearLayout rowV = Ui.row(this);
            rowV.setPadding(0, 0, 0, Ui.px(16));
            final TextView cur = Ui.text(this, "当前系统媒体音量 " + mediaCur() + "/" + vmax + " · 点这里读一次", 18, Ui.TEXT_SUB, false);
            volCurLabel = cur;
            rowV.addView(cur);
            rowV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    updateVolLabel();
                    toast("当前系统媒体音量 " + mediaCur() + "/" + mediaMax() + "；滑条拖到 -1 就不动它");
                }
            });
            Ui.press(rowV);
            c2.addView(rowV);
        }

        return page;
    }

    // ---------------- v1.9.129：系统媒体音量（真去改，不再只存配置） ----------------

    /** 「当前系统媒体音量 x/y」那行，拖完滑条要跟着刷新 */
    private TextView volCurLabel;

    private void updateVolLabel() {
        if (volCurLabel == null) return;
        volCurLabel.setText("当前系统媒体音量 " + mediaCur() + "/" + mediaMax() + " · 点这里读一次");
    }

    private int mediaMax() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int m = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                if (m > 3 && m <= 200) return m;
            }
        } catch (Throwable ignore) {
        }
        return 15;
    }

    private int mediaCur() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) return am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        } catch (Throwable ignore) {
        }
        return 0;
    }

    /** v：-1 表示不碰系统音量；其余直接 setStreamVolume，播着的歌当场就变 */
    private void applyMediaVolume(int v, boolean speak) {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) {
                if (speak) toast("拿不到音频服务，改不了音量");
                return;
            }
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
            if (v < 0) {
                if (speak) toast("媒体音量：不碰系统（当前 " + cur + "/" + max + "）");
                return;
            }
            int target = Math.max(0, Math.min(v, max));
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
            updateVolLabel();
            if (speak) toast("媒体音量已到 " + target + "/" + max);
        } catch (Throwable t) {
            if (speak) toast("改音量失败：" + t);
        }
    }

    interface OnToggle {
        void onToggle(boolean v);
    }

    private LinearLayout toggle(String title, String desc, boolean checked, final OnToggle cb) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.px(14), 0, Ui.px(14));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(Ui.text(this, title, 24, Ui.TEXT, false));
        TextView s = Ui.text(this, desc, 17, Ui.TEXT_SUB, false);
        Ui.marginTop(s, 4);
        box.addView(s);
        row.addView(box);
        ToggleView sw = makeToggle(checked);
        sw.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean v) {
                cb.onToggle(v);
            }
        });
        row.addView(sw);
        if ("音乐律动".equals(title)) swMusicPulse = sw;
        return row;
    }

    // ═════════ M12 · 运行日志：查看 / 导出 / 清空 / 崩溃记录 ═════════

    private LinearLayout buildLogs() {
        LinearLayout page = page();
        LinearLayout bar = Ui.row(this);
        page.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        Button refresh = Ui.button(this, "刷新", false);
        refresh.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(160), Ui.px(76)));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTab(4);
            }
        });
        bar.addView(refresh);

        Button clear = Ui.button(this, "清空", false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(160), Ui.px(76));
        clp.leftMargin = Ui.px(14);
        clear.setLayoutParams(clp);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Logger.clear(MainActivity.this);
                showTab(4);
            }
        });
        bar.addView(clear);

        Button exp = Ui.button(this, "导出日志", true);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
        elp.leftMargin = Ui.px(14);
        exp.setLayoutParams(elp);
        exp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // v1.9.87 改：原来只弹一句 toast，一眨眼就没了，用户根本不知道文件存哪；
                // 现在把完整路径摆成弹窗，还能一键复制。
                final File f = Logger.export(MainActivity.this);
                if (f == null) {
                    toast("导出失败，存储空间不够或被系统拦了");
                    return;
                }
                final Dlg d = Dlg.make(MainActivity.this, "日志已导出",
                        f.getAbsolutePath());
                d.note("在文件管理器里进「内部存储 / ChituBoot」就能看到这个 txt，"
                        + "拷到 U 盘拿到电脑上打开就行。");
                d.secondary("关闭", null);
                d.primary("复制路径", new Dlg.OnAct() {
                    @Override
                    public void on() {
                        try {
                            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                    getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("log", f.getAbsolutePath()));
                            toast("路径已复制");
                        } catch (Throwable e) {
                            toast(f.getAbsolutePath());
                        }
                        d.dismiss();
                    }
                });
                d.show();
            }
        });
        bar.addView(exp);

        // v1.9.106：把落盘日志体积和 5 MB 上限摊在页面上，超了自动清理
        long fb = Logger.fileBytes();
        String sizeStr;
        if (fb < 1024) sizeStr = fb + " B";
        else if (fb < 1024 * 1024) sizeStr = (fb / 1024) + " KB";
        else sizeStr = String.format(Locale.CHINA, "%.1f MB", fb / 1048576.0);
        TextView cap = Ui.text(this, "日志文件 " + sizeStr + " ／ 上限 5 MB · 超过后自动清理，只留最近 1500 行",
                Ui.portrait ? 18 : 19, 0xFF8A8A9B, false);
        Ui.marginTop(cap, 12);
        page.addView(cap);

        // v1.9.114：告诉用户怎么读这一页 —— 每行中间的 [类.方法:行] 就是出问题时的坐标
        TextView howTo = Ui.text(this, "每行中间方括号里的 [类名.方法名:行号] 是这条日志的出处，"
                + "报问题时连这一起发；v1.9.113 及更早的历史行没有坐标，属正常。",
                Ui.portrait ? 17 : 18, 0xFF75758A, false);
        Ui.marginTop(howTo, 8);
        page.addView(howTo);

        // v1.9.114：崩溃记录 —— 有就摆在日志正文上面，一眼看到上次闪退的现场
        LinearLayout crashCard = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(-1, -2);
        clp2.topMargin = Ui.px(16);
        crashCard.setLayoutParams(clp2);
        crashCard.addView(Ui.text(this, "崩溃记录", 26, Ui.TEXT, true));
        crashCard.addView(Ui.divider(this));
        final int crashCount = CrashGuard.count();
        if (crashCount == 0) {
            crashCard.addView(Ui.text(this, "无记录 —— 没闪退过，或记录已清空。", 20, 0xFF8A8A9B, false));
        } else {
            crashCard.addView(Ui.text(this, "共 " + crashCount + " 份。最近一次：\n" + CrashGuard.lastSummary(),
                    20, 0xFFF2B8C6, false));
            LinearLayout crow = Ui.row(this);
            Ui.marginTop(crow, 14);
            Button see = Ui.button(this, "查看 / 复制完整堆栈", true);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
            see.setLayoutParams(slp);
            see.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final String full = CrashGuard.lastFull();
                    final android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
                    Dlg d = Dlg.make(MainActivity.this, "上次崩溃的完整现场", "");
                    d.note("里面写了版本、机型、ABI、线程、页面、异常类型和完整堆栈，"
                            + "还有出事前最后 60 行日志。点下面的按钮复制，粘到记事本发给开发者即可。");
                    d.secondary("关闭", null);
                    d.primary("复制全文", new Dlg.OnAct() {
                        @Override
                        public void on() {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", full));
                            toast("已复制，去粘贴就行");
                            d.dismiss();
                        }
                    });
                    d.show();
                }
            });
            crow.addView(see);
            Button wipe = Ui.button(this, "清空", false);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(Ui.px(150), Ui.px(76));
            wlp.leftMargin = Ui.px(14);
            wipe.setLayoutParams(wlp);
            wipe.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CrashGuard.clear();
                    toast("崩溃记录已清空");
                    showTab(4);
                }
            });
            crow.addView(wipe);
            crashCard.addView(crow);
        }
        page.addView(crashCard);

        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(16);
        c.setLayoutParams(lp);
        page.addView(c);
        StringBuilder sb = new StringBuilder();
        // v1.9.114：倒序只铺最近 60 条 —— 打开就是最新的，排查时不用往下翻半天
        List<String> all = Logger.lines();
        int shown = Math.min(60, all.size());
        int from = all.size() - shown;
        for (int i = all.size() - 1; i >= from; i--) sb.append(all.get(i)).append('\n');
        if (from > 0) {
            TextView more = Ui.text(this, "只列最近 60 条，按时间倒序（最新在最上面）；更容易找的完整记录点「导出日志」",
                    Ui.portrait ? 17 : 18, 0xFF75758A, false);
            Ui.marginTop(more, 10);
            c.addView(more);
        }
        TextView tv = Ui.text(this, sb.length() == 0 ? "暂无日志" : sb.toString(), 20, 0xFFD8E1EC, false);
        tv.setTextIsSelectable(true);
        c.addView(tv);
        return page;
    }

    // ═════════ M13 · 关于：设备环境 / 版本信息 / 配置备份 ═════════

    private LinearLayout buildAbout() {
        LinearLayout page = page();

        LinearLayout c1 = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));
        c1.addView(Ui.text(this, "设备与环境", 30, Ui.TEXT, true));
        c1.addView(Ui.divider(this));
        c1.addView(kv("机型", Build.MANUFACTURER + " " + Build.MODEL));
        c1.addView(kv("系统版本", "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）"));
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "未知";
        c1.addView(kv("CPU 架构", abi + " ｜ 共 " + Build.SUPPORTED_ABIS.length + " 种 ABI"));
        c1.addView(kv("屏幕", getResources().getDisplayMetrics().widthPixels + " × "
                + getResources().getDisplayMetrics().heightPixels + " px"));
        c1.addView(kv("应用版本", BuildConfig.VERSION_NAME + "（x86 / ARM 通用 · 横竖屏自适应）"));

        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(18);
        c2.setLayoutParams(c2lp);
        page.addView(c2);
        c2.addView(Ui.text(this, "自启白名单怎么加（哈弗赤兔车机）", 30, Ui.TEXT, true));
        c2.addView(Ui.divider(this));
        String guide = "1. 车机设置 → 应用 → 本应用「赤兔自启」：允许自启动、允许后台运行、关闭「省电限制」。\n"
                + "2. 若车机有「车机管家 / 权限管理」：把本应用加入自启动白名单与后台保活白名单。\n"
                + "3. 到上面「自检与调试」一段看状态：悬浮窗、电池优化白名单、通知、开机自启，缺哪项点「去设置」补哪项。\n"
                + "4. 若以上都做了仍不启动：说明车机对第三方自启管控较严，"
                + "可以试试点「立即执行」看能不能拉起，或联系 4S 店/车机厂商开放自启权限。\n"
                + "5. 每次开机是否真的执行了，可回到「运行日志」页面查看记录（含失败原因）。";
        TextView g = Ui.text(this, guide, 22, 0xFFB9B9C8, false);
        g.setLineSpacing(Ui.px(8), 1f);
        c2.addView(g);

        TextView permTip = Ui.text(this,
                "悬浮窗 / 电池白名单 / 通知 / 开机自启 这四项的开关和状态都在上面「自检与调试」那一段，"
                        + "那页能看是否已授予，也能直接跳到系统设置，这里不重复放按钮。",
                20, 0xFF8A8A9B, false);
        Ui.marginTop(permTip, 14);
        permTip.setLineSpacing(Ui.px(6), 1f);
        c2.addView(permTip);

        LinearLayout c3 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c3lp = new LinearLayout.LayoutParams(-1, -2);
        c3lp.topMargin = Ui.px(18);
        c3.setLayoutParams(c3lp);
        page.addView(c3);
        c3.addView(Ui.text(this, "参数备份 / 恢复", 30, Ui.TEXT, true));
        c3.addView(Ui.divider(this));
        LinearLayout br = Ui.row(this);
        Button expCfg = Ui.button(this, "导出全部参数", false);
        expCfg.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(80), 1f));
        expCfg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                File f = exportConfig();
                toast(f == null ? "导出失败" : "已导出：" + f.getAbsolutePath());
            }
        });
        br.addView(expCfg);
        Button impCfg = Ui.button(this, "从备份恢复", false);
        LinearLayout.LayoutParams p4 = new LinearLayout.LayoutParams(0, Ui.px(80), 1f);
        p4.leftMargin = Ui.px(14);
        impCfg.setLayoutParams(p4);
        impCfg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                File dir = new File(getExternalFilesDir(null), "");
                File f = new File(dir, "config_backup.json");
                if (!f.exists()) {
                    toast("没找到备份文件：" + f.getAbsolutePath());
                    return;
                }
                try {
                    String s = readAll(f);
                    cfg = Config.fromJson(new org.json.JSONObject(s));
                    save();
                    toast("已恢复参数");
                    showTab(3);
                } catch (Exception e) {
                    toast("恢复失败：" + e);
                }
            }
        });
        br.addView(impCfg);
        c3.addView(br);

        Button reset = Ui.button(this, "恢复默认参数", false);
        LinearLayout.LayoutParams p5 = new LinearLayout.LayoutParams(-1, Ui.px(80));
        p5.topMargin = Ui.px(14);
        reset.setLayoutParams(p5);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Dlg.confirm(MainActivity.this, "恢复默认", "会清空所有启动项与参数，回到出厂那套，确定吗？",
                        "确定恢复", "取消", new Dlg.OnAct() {
                            @Override
                            public void on() {
                                cfg = new Config();
                                save();
                                showTab(3);
                            }
                        });
            }
        });
        c3.addView(reset);

        // v1.9.163：删掉页底那句「赤兔自启 vX · 纯 Java 实现 · 无第三方依赖 · 适配 Android 5.0+…」，
        //           版本号上面「设备信息」里已经有了，这里不再重复一行小字

        // v1.9.170：用户协议随时能再翻一遍，不用清数据重装
        LinearLayout cEula = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(cEula, new LinearLayout.LayoutParams(-1, -2));
        {
            LinearLayout rowE = Ui.row(this);
            LinearLayout colE = new LinearLayout(this);
            colE.setOrientation(LinearLayout.VERTICAL);
            colE.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            colE.addView(Ui.text(this, "用户协议与免责声明", 24, Ui.TEXT, false));
            TextView sE = Ui.text(this, "首次打开时读过一次；这里随时能再翻一遍", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(sE, 4);
            colE.addView(sE);
            rowE.addView(colE);
            rowE.addView(Ui.text(this, cfg.agreed ? "已同意" : "未同意", 20, cfg.agreed ? Ui.OK : Ui.WARN, false));
            rowE.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Dlg.info(MainActivity.this, "免责声明", EULA_BODY, "知道了");
                }
            });
            Ui.press(rowE);
            cEula.addView(rowE);
        }
        return page;
    }

    private LinearLayout kv(String k, String v) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.px(9), 0, Ui.px(9));
        TextView kl = Ui.text(this, k, 21, Ui.TEXT_SUB, false);
        kl.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(240), -2));
        r.addView(kl);
        TextView vl = Ui.text(this, v, 21, Ui.TEXT, false);
        vl.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(vl);
        return r;
    }

    // ═════════ M14 · 通用与启动：存档 / toast / 起 BootService ═════════

    private LinearLayout page() {
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
        return content;
    }

    private ToggleView makeToggle(boolean checked) {
        ToggleView s = new ToggleView(this);
        s.setChecked(checked);
        s.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(96), Ui.px(52)));
        return s;
    }

    private void save() {
        cfg.save(this);
    }

    // ---------------- v1.9.127：律动条外观（位置 / 长度 / 厚度） ----------------

    private GradientDrawable waveChipBg(boolean on) {
        return Ui.pill(on ? 0x338B5CF6 : 0x10FFFFFF, on ? 0xCC8B5CF6 : 0x1FFFFFFF);
    }

    /** v1.9.183：形态选择 —— 三张带示意图的卡片，替换原来一行三个文字胶囊 */
    private void waveShapeGroup(LinearLayout parent, int cur, final Dlg.OnIndex cb) {
        String[] names = {"柱状", "波形带", "峰林"};
        String[] subs = {"一根根高矮", "发光丝带", "频谱山"};
        TextView t = Ui.text(this, "形态", 21, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = Ui.px(16);
        parent.addView(t, tlp);
        LinearLayout rowC = new LinearLayout(this);
        rowC.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(10);
        parent.addView(rowC, rlp);
        final LinearLayout[] cards = new LinearLayout[3];
        final TextView[] nms = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setPadding(Ui.px(8), Ui.px(16), Ui.px(8), Ui.px(16));
            card.setBackground(waveChipBg(i == cur));
            TextView nm = Ui.text(this, names[i], 22, i == cur ? 0xFFEDE4FF : Ui.TEXT_SUB, true);
            nm.setGravity(Gravity.CENTER);
            card.addView(nm, new LinearLayout.LayoutParams(-1, -2));
            TextView sb = Ui.text(this, subs[i], 17, 0xFF8E8E9C, false);
            sb.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = Ui.px(3);
            card.addView(sb, slp);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = Ui.px(12);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int k = 0; k < cards.length; k++) {
                        cards[k].setBackground(waveChipBg(k == idx));
                        nms[k].setTextColor(k == idx ? 0xFFEDE4FF : Ui.TEXT_SUB);
                    }
                    if (cb != null) cb.on(idx);
                }
            });
            Ui.press(card);
            rowC.addView(card, lp);
            cards[i] = card;
            nms[i] = nm;
        }
    }

    /** 一组胶囊：小标题 + 一行选项，选中那项描紫；点谁就回调谁的下标 */
    private void waveGroup(LinearLayout parent, String title, String[] labels, int cur, final Dlg.OnIndex cb) {
        TextView t = Ui.text(this, title, 21, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = Ui.px(16);
        parent.addView(t, tlp);
        LinearLayout rowC = new LinearLayout(this);
        rowC.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(10);
        parent.addView(rowC, rlp);
        final TextView[] chips = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            final TextView chip = Ui.text(this, labels[i], 22, i == cur ? 0xFFEDE4FF : Ui.TEXT_SUB, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setBackground(waveChipBg(i == cur));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(78), 1f);
            if (i > 0) lp.leftMargin = Ui.px(12);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int k = 0; k < chips.length; k++) {
                        chips[k].setBackground(waveChipBg(k == idx));
                        chips[k].setTextColor(k == idx ? 0xFFEDE4FF : Ui.TEXT_SUB);
                    }
                    if (cb != null) cb.on(idx);
                }
            });
            Ui.press(chip);
            rowC.addView(chip, lp);
            chips[i] = chip;
        }
    }

    /**
     * v1.9.154：律动条独立成页 —— 从「高级设置」里拎出来，侧栏放在「网络存储」下面。
     * 上面是总开关，下面是六组外观（贴哪边 / 长度 / 高度 / 密度 / 条宽 / 形态），改完当场生效。
     */
    private LinearLayout buildWavePage() {
        LinearLayout page = page();

        // —— 卡片一：总开关 ——
        LinearLayout c1 = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));
        c1.addView(toggle("底部律动条", "屏幕最下沿一排光条，自己按固定节奏起伏；不再读歌曲信息，所以没放歌也在动，和四周那圈氛围灯互不影响，单独开关。", cfg.musicWave, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.musicWave = v;
                save();
                MusicWaveOverlay.sync(MainActivity.this);
                if (v) {
                    // v1.9.207：律动条不再读音乐，也就不再申请录音权限、不再启动音频采集
                    if (!MusicWaveOverlay.shown()) {
                        toast("律动条已开，但缺悬浮窗权限 —— 去「高级设置」自检那段给一下");
                    } else {
                        toast("律动条已开：底部那排条会自己按节奏起伏");
                    }
                } else {
                    toast("律动条已关");
                }
            }
        }));

        // v1.9.166：四周氛围灯从高级设置搬过来，和底部律动条并列两个开关
        LinearLayout cGlow = buildGlowCard();
        LinearLayout.LayoutParams cGlowLp = new LinearLayout.LayoutParams(-1, -2);
        cGlowLp.topMargin = Ui.px(16);
        page.addView(cGlow, cGlowLp);

        // —— 卡片二：外观六组 ——
        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(16);
        page.addView(c2, c2lp);

        LinearLayout head = Ui.row(this);
        LinearLayout hbox = new LinearLayout(this);
        hbox.setOrientation(LinearLayout.VERTICAL);
        hbox.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        hbox.addView(Ui.text(this, "律动条外观", 30, Ui.TEXT, true));
        TextView hsub = Ui.text(this, "六样在这一页：贴哪边 / 多宽 / 多高 / 一排排几根 / 每根多粗 / 柱状还是波形带。节奏是自带的，不再读歌曲；颜色按「我的配色」或「跟着当前歌曲换色」走", 22, 0xFFB9B9C8, false);
        Ui.marginTop(hsub, 6);
        hbox.addView(hsub);
        head.addView(hbox);
        final TextView valW = Ui.text(this, MusicWaveOverlay.desc(cfg), 19, 0xFFC9B6FF, true);
        valW.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
        valW.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
        head.addView(valW);
        c2.addView(head);

        // v1.9.155：这一页里内嵌一块缩小预览 —— 真正的浮层在本页会被收起来（不然压在自己的字上），
        // 改了参数就在这块里看效果，回桌面再看真条。
        LinearLayout prevBox = new LinearLayout(this);
        prevBox.setOrientation(LinearLayout.VERTICAL);
        prevBox.setBackground(Ui.bgStroke(0x0DFFFFFF, 18, 0x26FFFFFF, 1));
        prevBox.setPadding(Ui.px(12), Ui.px(10), Ui.px(12), Ui.px(8));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.px(18);
        c2.addView(prevBox, blp);

        final MusicWave mwPrev = new MusicWave(this);
        mwPrev.setFlip(false);
        mwPrev.setFillRatio(1.7f);   // v1.9.155：预览里把丝带撑满整块，不留大片空
        mwPrev.applyLook(cfg.waveDensity, cfg.waveBar);
        mwPrev.setShape(cfg.waveShape);
        mwPrev.setDemo(true);   // v1.9.159：没放歌也让预览一直在动，调参数才看得出差别
        wavePrev = mwPrev;
        prevBox.addView(mwPrev, new LinearLayout.LayoutParams(-1, prevH(cfg.waveThick)));

        // v1.9.158：一行说明右边挂「放大查看」，点开是一个大窗口，按当前档位接近真实比例显示
        LinearLayout prow = Ui.row(this);
        TextView prevNote = Ui.text(this, "预览 · 这里看到的就是桌面那排的节奏，一直在动", 17, 0xFF8E8E9C, false);
        prevNote.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        prow.addView(prevNote);
        TextView prevBigBtn = Ui.text(this, "放大查看 ›", 17, 0xFFC9B6FF, true);
        prevBigBtn.setPadding(Ui.px(10), Ui.px(2), Ui.px(2), Ui.px(2));
        prevBigBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showWaveBig();
            }
        });
        prow.addView(prevBigBtn);
        Ui.marginTop(prow, 6);
        prevBox.addView(prow);

        final String[] POS = {"贴底边", "贴顶边"};
        final String[] LEN = {"短 60%", "中 80%", "全宽 100%"};
        final int[] LENV = {60, 80, 100};
        final String[] THK = {"低", "中", "高"};
        final int[] THKV = {14, 33, 50};
        final String[] DEN = {"稀疏 · 缝宽", "标准 · 默认", "密排 · 缝窄"};
        final String[] BAR = {"细", "中", "粗"};
        final String[] SHP = {"柱状 · 一根根", "波形带 · 发光丝带", "峰林 · 频谱山"};

        waveGroup(c2, "贴哪边", POS, cfg.wavePos == 1 ? 1 : 0, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.wavePos = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(c2, "长度（占屏宽）", LEN, cfg.waveLen >= 100 ? 2 : (cfg.waveLen >= 80 ? 1 : 0), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveLen = LENV[k];
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(c2, "高度（占屏高）", THK, cfg.waveThick >= 42 ? 2 : (cfg.waveThick <= 20 ? 0 : 1), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveThick = THKV[k];
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(c2, "密度（一排排几根）", DEN, Math.max(0, Math.min(2, cfg.waveDensity)), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveDensity = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(c2, "条宽（每根多粗）", BAR, Math.max(0, Math.min(2, cfg.waveBar)), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveBar = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveShapeGroup(c2, Math.max(0, Math.min(2, cfg.waveShape)), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveShape = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });

        // v1.9.207：这一项不再是「跟音乐的频率」，而是「一排条的层次」——律动本身已经是自带的
        c2.addView(toggle("频谱层次", "开：每根条按位置各有高低，低频那段最猛，像仪表上的频谱；关：不分层次，整排一起起落，看着更安静。两种都不读歌曲信息", cfg.waveFreq, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.waveFreq = v;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        }));

        TextView note = Ui.text(this, "高度三档：低约一成半、中约三分之一、高正好占屏幕一半。三种形态：柱状是一根根分开的条，整根走青→绿→黄→红的竖向渐变，柱顶压一道细白线，矮条只到青绿、高条才发红；波形带是一束发光丝带，横向三种颜色渐变，线下压一层淡雾和细竖纹；峰林是照 X4 频谱显示器做的一片山形峰群，顶边一道白线、峰顶飘白点。柱状和峰林固定用频谱色，不跟专辑封面；波形带跟专辑封面走。", 19, 0xFF8E8E9C, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = Ui.px(18);
        note.setLineSpacing(Ui.px(4), 1f);
        c2.addView(note, nlp);

        return page;
    }

    /**
     * v1.9.166：整块「启动过程氛围灯」从「高级设置 · 开机附加动作」搬到「律动条」页。
     * 开关、效果预览、外观四组、跟音乐两组全在这儿，逻辑一行没改，只换了挂载的页面。
     */
    private LinearLayout buildGlowCard() {
        LinearLayout card = Ui.card(this, LinearLayout.VERTICAL);
        card.addView(Ui.text(this, "四周氛围灯", 30, Ui.TEXT, true));
        TextView gs = Ui.text(this, "开机启动那一刻，屏幕四边一圈低饱和柔光缓缓亮起，整段启动都亮着，做完淡出；需悬浮窗权限", 22, 0xFFB9B9C8, false);
        Ui.marginTop(gs, 6);
        card.addView(gs);
        card.addView(Ui.divider(this));
        // v1.9.166：整块氛围灯从「高级设置 · 开机附加动作」搬到「律动条」页，开关与逻辑一行没改
        card.addView(toggle("启动过程氛围灯", "屏幕四边一圈低饱和柔光，启动时缓缓亮起、完成后淡出；需悬浮窗权限", cfg.ambientGlow, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.ambientGlow = v;
                save();
                if (v && !Settings.canDrawOverlays(MainActivity.this)) {
                    toast("先开启「悬浮窗权限」，氛围灯才会显示");
                    requestOverlay();
                }
            }
        }));
        // v1.9.121：实时预览 —— 选配色 / 样式 / 风格时当场看到，不用先点「试看 8 秒」
        {
            LinearLayout wrapP = new LinearLayout(this);
            wrapP.setOrientation(LinearLayout.VERTICAL);
            wrapP.setPadding(0, Ui.px(14), 0, Ui.px(10));
            LinearLayout headP = new LinearLayout(this);
            headP.setOrientation(LinearLayout.HORIZONTAL);
            headP.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView ttlP = Ui.text(this, "效果预览", 24, Ui.TEXT, false);
            headP.addView(ttlP, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView live = Ui.text(this, "实时", 16, 0xFF7DD3FC, true);
            live.setBackground(Ui.pill(0x1F22D3EE, 0x5922D3EE));
            live.setPadding(Ui.px(12), Ui.px(4), Ui.px(12), Ui.px(5));
            headP.addView(live);
            wrapP.addView(headP);
            TextView subP = Ui.text(this, "按 16:9 缩小的车机屏幕，比例和实车一致；下面三行改什么，这里就立刻变成什么样", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subP, 4);
            wrapP.addView(subP);

            FrameLayout frame = new FrameLayout(this);
            GradientDrawable bgP = new GradientDrawable();
            bgP.setColor(0xFF08080D);
            bgP.setCornerRadius(Ui.px(18));
            bgP.setStroke(Math.max(1, Ui.px(1)), 0x338B5CF6);
            frame.setBackground(bgP);
            frame.setClipToOutline(true);
            glowPreviewBox = frame;
            // v1.9.124：预览缩到内容区的六成左右，宽度不再撑满容器，居中摆放
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
            flp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            flp.topMargin = Ui.px(12);
            wrapP.addView(frame, flp);
            card.addView(wrapP);
            refreshGlowPreview();
        }
        // v1.9.134：加一个轻量分组标题，把「外观」和「跟音乐」分开，页面不再一长串行
        {
            TextView gA = Ui.text(this, "外观", 19, Ui.TEXT_DIM, true);
            gA.setLetterSpacing(0.08f);
            LinearLayout.LayoutParams gAlp = new LinearLayout.LayoutParams(-2, -2);
            gAlp.topMargin = Ui.px(6);
            gAlp.bottomMargin = Ui.px(2);
            card.addView(gA, gAlp);
        }
        // v1.9.118：推荐风格（4 档，点开就是一张列表，选中直接套用配色 + 样式）
        {
            LinearLayout rowG = Ui.row(this);
            rowG.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxG = new LinearLayout(this);
            boxG.setOrientation(LinearLayout.VERTICAL);
            boxG.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxG.addView(Ui.text(this, "氛围灯风格", 24, Ui.TEXT, false));
            TextView subG = Ui.text(this, "四套配好的组合，点一下连颜色带样式一起换", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subG, 4);
            boxG.addView(subG);
            rowG.addView(boxG);
            final int g0 = cfg.glowPreset;
            final TextView valG = Ui.text(this,
                    (g0 >= 0 && g0 < AmbientGlow.PRESET_NAMES.length) ? AmbientGlow.PRESET_NAMES[g0] : "自定义",
                    19, 0xFFC9B6FF, true);
            glowValPreset = valG;
            valG.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valG.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowG.addView(valG);
            rowG.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final Dlg d = Dlg.make(MainActivity.this, "氛围灯风格", "选中即同时套用配色和样式，之后还能在下面两行单独微调");
                    for (int i = 0; i < AmbientGlow.PRESET_NAMES.length; i++) {
                        d.item(AmbientGlow.PRESET_NAMES[i] + "  ·  " + AmbientGlow.PRESET_DESC[i], i, new Dlg.OnIndex() {
                            @Override
                            public void on(int k) {
                                cfg.glowPreset = k;
                                cfg.glowTheme = AmbientGlow.PRESETS[k][0];
                                cfg.glowStyle = AmbientGlow.PRESETS[k][1];
                                save();
                                // v1.9.146：四套风格搭配都是预设配色，律动条同步退回冷白
                                MusicWaveOverlay.setPalette(null);
                                valG.setText(AmbientGlow.PRESET_NAMES[k]);
                                toast("风格：" + AmbientGlow.PRESET_NAMES[k] + "（配色 "
                                        + AmbientGlow.THEME_NAMES[cfg.glowTheme] + "，样式 "
                                        + AmbientGlow.STYLE_NAMES[cfg.glowStyle] + "）");
                                d.dismiss();
                                if (glowValTheme != null) glowValTheme.setText(AmbientGlow.THEME_NAMES[cfg.glowTheme]);
                                if (glowValStyle != null) {
                                    glowValStyle.setText(AmbientGlow.STYLE_NAMES[cfg.glowStyle]);
                                }
                                refreshGlowPreview();
                            }
                        });
                    }
                    d.show();
                }
            });
            Ui.press(rowG);
            card.addView(rowG);
        }
        // v1.9.118：氛围灯配色（点开列表选，不再是点一下切一档）
        {
            LinearLayout rowT = Ui.row(this);
            rowT.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxT = new LinearLayout(this);
            boxT.setOrientation(LinearLayout.VERTICAL);
            boxT.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxT.addView(Ui.text(this, "氛围灯配色", 24, Ui.TEXT, false));
            TextView subT = Ui.text(this, "灯用哪种颜色：7 套现成 + 你自己存的那套，和样式分开调", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subT, 4);
            boxT.addView(subT);
            rowT.addView(boxT);
            final int t0 = Math.max(0, Math.min(AmbientGlow.THEME_NAMES.length - 1, cfg.glowTheme));
            final TextView valT = Ui.text(this, (t0 == AmbientGlow.CUSTOM_INDEX && AmbientGlow.customPalette == null) ? "我的配色 · 未设置" : AmbientGlow.THEME_NAMES[t0], 19, 0xFFC9B6FF, true);
            glowValTheme = valT;
            valT.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valT.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowT.addView(valT);
            rowT.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final Dlg d = Dlg.make(MainActivity.this, "氛围灯配色", "全部低饱和同色系，不会再出现撞色彩条");
                    for (int i = 0; i < AmbientGlow.THEME_NAMES.length; i++) {
                        d.item(AmbientGlow.THEME_NAMES[i] + "  ·  " + AmbientGlow.THEME_DESC[i], i,
                                glowThemeChip(i), new Dlg.OnIndex() {
                            @Override
                            public void on(int k) {
                                if (k == AmbientGlow.CUSTOM_INDEX && AmbientGlow.customPalette == null) {
                                    toast("先去下面的「颜色自定义专区」挑一套三色");
                                    return;
                                }
                                cfg.glowTheme = k;
                                cfg.glowPreset = -1;
                                valT.setText(AmbientGlow.THEME_NAMES[k]);
                                if (glowValPreset != null) glowValPreset.setText("自定义");
                                save();
                                // v1.9.146：底部律动条只有「我的配色」才染色，选回预设即退回冷白
                                MusicWaveOverlay.setPalette(k == AmbientGlow.CUSTOM_INDEX ? AmbientGlow.customPalette : null);
                                // v1.9.148：切到「我的配色」时，桌面上已经挂着的那盏也立刻换过去
                                if (k == AmbientGlow.CUSTOM_INDEX && AmbientGlow.customPalette != null) {
                                    AmbientGlow.applyCustomPalette(AmbientGlow.customPalette);
                                }
                                refreshGlowPreview();
                                toast("氛围灯配色：" + AmbientGlow.THEME_NAMES[k]);
                                d.dismiss();
                            }
                        });
                    }
                    d.show();
                }
            });
            Ui.press(rowT);
            card.addView(rowT);
        }
        // v1.9.143：颜色自定义专区 —— 三色卡探索 / 收藏 / 从专辑封面取色
        {
            LinearLayout rowP = Ui.row(this);
            rowP.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxP = new LinearLayout(this);
            boxP.setOrientation(LinearLayout.VERTICAL);
            boxP.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxP.addView(Ui.text(this, "颜色自定义专区", 24, Ui.TEXT, false));
            TextView subP = Ui.text(this, "自己挑三个色，或从歌曲封面自动取色，存成「我的配色」", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subP, 4);
            boxP.addView(subP);
            rowP.addView(boxP);
            final int[] cst = PaletteStudio.parse(cfg.glowCustom);
            final TextView valP = Ui.text(this, cst == null ? "未挑选" : "我的配色", 19, 0xFFC9B6FF, true);
            glowValCustom = valP;
            valP.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valP.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowP.addView(valP);
            rowP.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    PaletteStudio.open(MainActivity.this, cfg.glowCustom, new PaletteStudio.Applied() {
                        @Override
                        public void on(int[] colors) {
                            // 专区里已经写过盘，这里把主界面这份 cfg 同步好再存一次
                            cfg.glowTheme = AmbientGlow.CUSTOM_INDEX;
                            cfg.glowCustom = PaletteStudio.toHex(colors);
                            cfg.glowPreset = -1;
                            valP.setText("我的配色");
                            if (glowValTheme != null) {
                                glowValTheme.setText(AmbientGlow.THEME_NAMES[AmbientGlow.CUSTOM_INDEX]);
                            }
                            if (glowValPreset != null) glowValPreset.setText("自定义");
                            save();
                            // v1.9.148：手动挑的这套当场生效；把跟随的起点对齐到当前这首，
                            // 免得刚挑完就被同一首歌重新覆盖回去
                            AmbientGlow.applyCustomPalette(colors);
                            CoverFollower.markHandled(MainActivity.this);
                            refreshGlowPreview();
                            toast("我的配色已更新");
                        }
                    });
                }
            });
            Ui.press(rowP);
            card.addView(rowP);
        }
        // v1.9.148：跟着当前歌曲换色 —— 切歌就重读封面，不用再手动点「从专辑封面取色」
        {
            LinearLayout rowF = Ui.row(this);
            rowF.setPadding(0, Ui.px(10), 0, Ui.px(10));
            LinearLayout boxF = new LinearLayout(this);
            boxF.setOrientation(LinearLayout.VERTICAL);
            boxF.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxF.addView(Ui.text(this, "跟着当前歌曲换色", 24, Ui.TEXT, false));
            TextView subF = Ui.text(this, "开着就不用管：切下一首自动按新封面换色，四周那圈氛围灯和底部律动条一起变。配色要先选「我的配色」，否则看不到效果。", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subF, 4);
            boxF.addView(subF);
            rowF.addView(boxF);
            final ToggleView swF = makeToggle(cfg.followCover);
            swF.setOnChecked(new ToggleView.OnChecked() {
                @Override
                public void onChecked(boolean isChecked) {
                    cfg.followCover = isChecked;
                    save();
                    CoverFollower.start(MainActivity.this);
                    CoverFollower.refresh();
                    if (!isChecked) {
                        toast("已关闭：切歌不再自动换色");
                        return;
                    }
                    if (cfg.glowTheme != AmbientGlow.CUSTOM_INDEX) {
                        // v1.9.167：不再只弹一句「先切过去」，直接按当前这首取一套色并切到「我的配色」；
                        // 取不到（没通知使用权 / 没在放歌 / 播放器没带封面）就把开关弹回去，说清卡在哪
                        int[] cs = PaletteStudio.fromAlbum(MainActivity.this);
                        if (cs == null) {
                            swF.setChecked(false);
                            cfg.followCover = false;
                            save();
                            toast("开关先关着 —— " + PaletteStudio.stateText(MainActivity.this));
                            return;
                        }
                        cfg.glowTheme = AmbientGlow.CUSTOM_INDEX;
                        cfg.glowCustom = PaletteStudio.toHex(cs);
                        cfg.glowPreset = -1;
                        if (glowValCustom != null) glowValCustom.setText("我的配色");
                        if (glowValTheme != null) {
                            glowValTheme.setText(AmbientGlow.THEME_NAMES[AmbientGlow.CUSTOM_INDEX]);
                        }
                        if (glowValPreset != null) glowValPreset.setText("自定义");
                        save();
                        AmbientGlow.applyCustomPalette(cs);
                        CoverFollower.markHandled(MainActivity.this);
                        refreshGlowPreview();
                        toast("已切到「我的配色」，并按当前这首取了一次色");
                        return;
                    }
                    toast("已开启，先按当前这首取一次色");
                    CoverFollower.pullNow(MainActivity.this, new Runnable() {
                        @Override
                        public void run() {
                            refreshGlowPreview();
                            if (glowValCustom != null && AmbientGlow.customPalette != null) {
                                glowValCustom.setText("我的配色");
                            }
                        }
                    });
                }
            });
            rowF.addView(swF);
            Ui.press(rowF);
            card.addView(rowF);
        }
        // v1.9.118：氛围灯样式（11 种，点开列表选，副标题跟着换说明）
        {
            LinearLayout rowS = Ui.row(this);
            rowS.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxS = new LinearLayout(this);
            boxS.setOrientation(LinearLayout.VERTICAL);
            boxS.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxS.addView(Ui.text(this, "氛围灯样式", 24, Ui.TEXT, false));
            final int s0 = Math.max(0, Math.min(AmbientGlow.STYLE_COUNT - 1, cfg.glowStyle));
            final TextView subS = Ui.text(this, "23 种走灯方式，分四组：绕圈光带 / 线点刻度 / 跟音乐 / 贴边波", 17, Ui.TEXT_SUB, false);
            glowSubStyle = subS;
            Ui.marginTop(subS, 4);
            boxS.addView(subS);
            rowS.addView(boxS);
            final TextView valS = Ui.text(this, AmbientGlow.STYLE_NAMES[s0], 19, 0xFFC9B6FF, true);
            glowValStyle = valS;
            valS.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valS.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowS.addView(valS);
            rowS.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final Dlg d = Dlg.make(MainActivity.this, "氛围灯样式", "分四组：绕屏一圈的光带 / 线点刻度 / 跟音乐的 / 贴边起伏的波；选完可以点「试看 8 秒」");
                    final LinearLayout cvS = d.content();
                    final String[] GNAME = {"① 绕屏一圈 · 光带", "② 绕屏一圈 · 线点刻度", "③ 跟音乐的律动", "④ 贴边起伏的波"};
                    final int[] GAT = {0, 11, 18, 20};
                    for (int i = 0; i < AmbientGlow.STYLE_COUNT; i++) {
                        for (int g = 0; g < GAT.length; g++) {
                            if (i != GAT[g]) continue;
                            TextView gt = Ui.text(MainActivity.this, GNAME[g], 19, Ui.TEXT_DIM, true);
                            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
                            glp.topMargin = Ui.px(g == 0 ? 4 : 20);
                            gt.setLetterSpacing(0.06f);
                            cvS.addView(gt, glp);
                        }
                        d.item(AmbientGlow.STYLE_NAMES[i] + "  ·  " + AmbientGlow.STYLE_DESC[i], i,
                                glowStyleThumb(i), new Dlg.OnIndex() {
                            @Override
                            public void on(int k) {
                                cfg.glowStyle = k;
                                cfg.glowPreset = -1;
                                // v1.9.133：选了「律动 / 律动波」就自动把音乐律动打开 —— 这两个样式
                                // 本来就是吃音频能量的，开关没开它们只会定在一帧上，看着像坏了
                                boolean autoPulse = k >= 18 && !cfg.musicPulse;
                                if (autoPulse) {
                                    cfg.musicPulse = true;
                                    AmbientGlow.pulseEnabled = true;
                                    if (swMusicPulse != null) swMusicPulse.setChecked(true);
                                    AudioPulse.start(MainActivity.this);
                                }
                                valS.setText(AmbientGlow.STYLE_NAMES[k]);
                                if (glowValPreset != null) glowValPreset.setText("自定义");
                                save();
                                refreshGlowPreview();
                                toast("氛围灯样式：" + AmbientGlow.STYLE_NAMES[k] + (autoPulse ? "（已自动打开音乐律动）" : ""));
                                d.dismiss();
                            }
                        });
                    }
                    d.show();
                }
            });
            Ui.press(rowS);
            card.addView(rowS);
        }
        // v1.9.134：方向 + 厚度合成一行，点开里面是「方向两档 + 一条滑条」，页面上少一行
        {
            LinearLayout rowDT = Ui.row(this);
            rowDT.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxDT = new LinearLayout(this);
            boxDT.setOrientation(LinearLayout.VERTICAL);
            boxDT.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxDT.addView(Ui.text(this, "方向与厚度", 24, Ui.TEXT, false));
            TextView subDT = Ui.text(this, "绕圈的光带往哪边跑、光带多粗", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subDT, 4);
            boxDT.addView(subDT);
            rowDT.addView(boxDT);
            final TextView valDT = Ui.text(this, "", 19, 0xFFC9B6FF, true);
            valDT.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valDT.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowDT.addView(valDT);
            final Runnable dtRefresh = new Runnable() {
                @Override
                public void run() {
                    valDT.setText((cfg.glowDir == 1 ? "逆" : "顺") + " · " + cfg.glowThick + "%");
                }
            };
            dtRefresh.run();
            rowDT.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final Dlg d = Dlg.make(MainActivity.this, "方向与厚度",
                            "方向管「绕着边跑」的样式往哪边绕；厚度只管线宽和外圈光晕，亮度不变");
                    LinearLayout cvDT = d.content();
                    waveGroup(cvDT, "绕行方向", new String[]{"顺时针", "逆时针"}, cfg.glowDir == 1 ? 1 : 0, new Dlg.OnIndex() {
                        @Override
                        public void on(int k) {
                            cfg.glowDir = k;
                            AmbientGlow.applyLook(cfg);
                            save();
                            dtRefresh.run();
                            refreshGlowPreview();
                        }
                    });
                    cvDT.addView(sliderRow("线条厚度", "40 ~ 220%，100% 是原来的粗细", 40, 220, 5, cfg.glowThick, "%", new OnNum() {
                        @Override
                        public void onNum(int v) {
                            cfg.glowThick = v;
                            AmbientGlow.applyLook(cfg);
                            save();
                            dtRefresh.run();
                        }
                    }));
                    d.primary("完成", new Dlg.OnAct() {
                        @Override
                        public void on() {
                            d.dismiss();
                        }
                    });
                    d.show();
                }
            });
            Ui.press(rowDT);
            card.addView(rowDT);
        }
        // v1.9.140：试看 8 秒挪进「外观」组 —— 改完样式不用滚到页面底部就能点
        {
            LinearLayout rowP = Ui.row(this);
            rowP.setPadding(0, Ui.px(12), 0, Ui.px(12));
            LinearLayout boxP = new LinearLayout(this);
            boxP.setOrientation(LinearLayout.VERTICAL);
            boxP.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxP.addView(Ui.text(this, "预览效果", 24, Ui.TEXT, false));
            TextView subP = Ui.text(this, "在真实屏幕上亮一圈，8 秒后自动收起", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subP, 4);
            boxP.addView(subP);
            rowP.addView(boxP);
            final TextView btnP = Ui.text(this, "点亮", 19, 0xFFC9B6FF, true);
            btnP.setBackground(Ui.pill(0x1F22D3EE, 0x5522D3EE));
            btnP.setPadding(Ui.px(20), Ui.px(7), Ui.px(20), Ui.px(8));
            rowP.addView(btnP);
            final AmbientGlow[] pv = new AmbientGlow[1];
            final Handler pvH = new Handler();
            rowP.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!Settings.canDrawOverlays(MainActivity.this)) {
                        toast("先开启「悬浮窗权限」，氛围灯才能显示");
                        requestOverlay();
                        return;
                    }
                    if (pv[0] != null) {
                        pv[0].finish(0);
                        pv[0] = null;
                    }
                    AmbientGlow g = new AmbientGlow(MainActivity.this);
                    pv[0] = g;
                    g.show();
                    pvH.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (pv[0] == g) g.setProgress(5, 10);
                        }
                    }, 260);
                    // 只关自己这一盏：连续试看不同样式时，旧定时器不能把新灯掐掉
                    pvH.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (pv[0] == g) {
                                g.finish(0);
                                pv[0] = null;
                            }
                        }
                    }, 8000);
                    toast("氛围灯：" + AmbientGlow.STYLE_NAMES[Math.max(0, Math.min(AmbientGlow.STYLE_COUNT - 1, cfg.glowStyle))]
                            + " · " + AmbientGlow.THEME_NAMES[Math.max(0, Math.min(2, cfg.glowTheme))]);
                }
            });
            Ui.press(rowP);
            card.addView(rowP);
        }
        // v1.9.134：「跟音乐」这一组加个分组标题，说明压短到一行
        {
            TextView gM = Ui.text(this, "跟音乐", 19, Ui.TEXT_DIM, true);
            gM.setLetterSpacing(0.08f);
            LinearLayout.LayoutParams gMlp = new LinearLayout.LayoutParams(-2, -2);
            gMlp.topMargin = Ui.px(22);
            gMlp.bottomMargin = Ui.px(2);
            card.addView(gM, gMlp);
        }
        // v1.9.125：音乐律动（独立开关，不影响另外 18 种样式；关了律动样式就按固定节奏走）
        card.addView(toggle("音乐律动", "四周那圈灯跟着歌的节奏亮，停了变淡光", cfg.musicPulse, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.musicPulse = v;
                AmbientGlow.pulseEnabled = v;
                save();
                if (v) {
                    AudioPulse.start(MainActivity.this);
                    if (!AudioPulse.hasPermission(MainActivity.this) && Build.VERSION.SDK_INT >= 23) {
                        requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 8);
                        toast("已申请录音权限：允许后是真频谱，拒绝也能用合成律动");
                    } else {
                        toast("音乐律动已开：播歌时跟节奏，暂停即停");
                    }
                } else {
                    toast("音乐律动已关：灯回到固定节奏");
                }
                refreshGlowPreview();
            }
        }));
        // v1.9.154：底部律动条的总开关与六组外观已整块搬到侧栏独立的「律动条」页（网络存储下面），这里不再重复
        // v1.9.141：音频判据自检 —— 暂停了还在跳时，点开就知道系统到底给了什么信号
        {
            LinearLayout rowAud = Ui.row(this);
            rowAud.setPadding(0, Ui.px(4), 0, Ui.px(12));
            LinearLayout boxAud = new LinearLayout(this);
            boxAud.setOrientation(LinearLayout.VERTICAL);
            boxAud.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            boxAud.addView(Ui.text(this, "氛围灯跟音乐 · 信号自检", 24, Ui.TEXT, false));
            TextView subAud = Ui.text(this, "只管四周那圈氛围灯（底部律动条已经不读歌曲了）；点开看它靠什么判断在放歌", 17, Ui.TEXT_SUB, false);
            Ui.marginTop(subAud, 4);
            boxAud.addView(subAud);
            rowAud.addView(boxAud);
            final TextView valAud = Ui.text(this, AudioPulse.judgeSource, 19, 0xFFC9B6FF, true);
            valAud.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
            valAud.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(8));
            rowAud.addView(valAud);
            rowAud.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    valAud.setText(AudioPulse.judgeSource);
                    final Dlg d = Dlg.make(MainActivity.this, "播放状态识别",
                            "三种信号从上往下依次尝试，右侧是现在真正在用的那一种");
                    LinearLayout cvA = d.content();
                    String[] lines = new String[]{
                            "现在在用：" + AudioPulse.judgeSource,
                            "通知使用权：" + (AudioPulse.diagSessionAllowed
                                    ? "已给（最准的一层，播放器一暂停就立刻停）"
                                    : "没给，只能退到下一层 —— 想根治请点下面那个按钮"),
                            "播放器上报：" + (AudioPulse.diagSessionAllowed ? "读得到" : "读不到"),
                            "播放器状态：正在播的媒体任务 " + AudioPulse.diagCfgs + " 个，其中真的在出声 " + AudioPulse.diagStarted + " 个",
                            "系统「有音乐」标记：" + (AudioPulse.diagMusicActive ? "有（暂停了也常亮着，只能当兜底）" : "没有"),
                            "真实频谱：" + (AudioPulse.visualizerOk ? "有（录音权限已给）" : "没有（改用合成律动）"),
                            "此刻判定：" + (AudioPulse.musicPlaying ? "在放歌" : "没在放")
                    };
                    for (int i = 0; i < lines.length; i++) {
                        TextView lnA = Ui.text(MainActivity.this, lines[i], 18, Ui.TEXT_SUB, false);
                        Ui.marginTop(lnA, i == 0 ? 6 : 8);
                        cvA.addView(lnA);
                    }
                    d.primary("去开「通知使用权」", new Dlg.OnAct() {
                        @Override
                        public void on() {
                            try {
                                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                                toast("在列表里找到「赤兔自启」打开，再回来按一次暂停看看");
                            } catch (Throwable t) {
                                toast("这个系统没有这页，去设置里搜「通知使用权」");
                            }
                            d.dismiss();
                        }
                    });
                    d.show();
                }
            });
            Ui.press(rowAud);
            card.addView(rowAud);
        }
        return card;
    }

    private void showWaveLook(final TextView valW) {
        final Dlg d = Dlg.make(this, "律动条外观", "六样都在这一页：贴哪边 / 多宽 / 多高 / 一排排几根 / 每根多粗 / 柱状还是波形带。高度三档：低约一成半、中约三分之一、高正好占屏幕一半。波形带是一束按三色渐变的发光丝带线，线下一层柔雾 + 细竖纹，不是实心色块。改完立刻生效");
        LinearLayout cv = d.content();
        final String[] POS = {"贴底边", "贴顶边"};
        final String[] LEN = {"短 60%", "中 80%", "全宽 100%"};
        final int[] LENV = {60, 80, 100};
        final String[] THK = {"低", "中", "高"};
        final int[] THKV = {14, 33, 50};
        // v1.9.150：不再写死「约 60 / 94 / 133 根」（那是 1600 宽屏的数，换了屏就不对），
        // 只写相对观感 —— 改长度/换车机都不会出现「文案与实际不符」
        final String[] DEN = {"稀疏 · 缝宽", "标准 · 默认", "密排 · 缝窄"};
        final String[] BAR = {"细", "中", "粗"};
        // v1.9.152：形态 —— 柱状是一根根分开；波形带是顶部连成一条起伏的曲线、下面整片填充
        final String[] SHP = {"柱状 · 一根根", "波形带 · 发光丝带", "峰林 · 频谱山"};

        int posCur = cfg.wavePos == 1 ? 1 : 0;
        int lenCur = cfg.waveLen >= 100 ? 2 : (cfg.waveLen >= 80 ? 1 : 0);
        int thkCur = cfg.waveThick >= 42 ? 2 : (cfg.waveThick <= 20 ? 0 : 1);
        int denCur = Math.max(0, Math.min(2, cfg.waveDensity));
        int barCur = Math.max(0, Math.min(2, cfg.waveBar));

        waveGroup(cv, "贴哪边", POS, posCur, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.wavePos = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(cv, "长度（占屏宽）", LEN, lenCur, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveLen = LENV[k];
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(cv, "高度（占屏高）", THK, thkCur, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveThick = THKV[k];
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        // v1.9.149：密度 = 条间距（同一屏宽里能放几根），条宽 = 每根多粗，两者一起决定缝
        waveGroup(cv, "密度（一排排几根）", DEN, denCur, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveDensity = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveGroup(cv, "条宽（每根多粗）", BAR, barCur, new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveBar = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        waveShapeGroup(cv, Math.max(0, Math.min(2, cfg.waveShape)), new Dlg.OnIndex() {
            @Override
            public void on(int k) {
                cfg.waveShape = k;
                waveApply();
                valW.setText(MusicWaveOverlay.desc(cfg));
            }
        });
        d.primary("完成", new Dlg.OnAct() {
            @Override
            public void on() {
                d.dismiss();
            }
        });
        d.show();
    }

    /**
     * v1.9.158：把律动条放大到一个窗口里看。
     * 页里那块预览只有巴掌高，丝带的雾、梳纹、辉光在这个尺寸里基本糊成一条线，看着像没效果；
     * 这里按当前高度档位放大到接近真实的厚度，参数一改窗口里也跟着变。
     */
    private void showWaveBig() {
        if (waveBigDlg != null && waveBigDlg.isShowing()) {
            waveBigDlg.dismiss();
            return;
        }
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.px(28), Ui.px(24), Ui.px(28), Ui.px(20));
        wrap.setBackground(Ui.bgStroke(0xF214141C, 22, 0x33FFFFFF, 1));

        LinearLayout head = Ui.row(this);
        LinearLayout hb = new LinearLayout(this);
        hb.setOrientation(LinearLayout.VERTICAL);
        hb.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        hb.addView(Ui.text(this, "律动条放大预览", 26, Ui.TEXT, true));
        TextView sub = Ui.text(this, "当前：" + MusicWaveOverlay.desc(cfg), 17, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 4);
        hb.addView(sub);
        head.addView(hb);
        TextView close = Ui.text(this, "关闭", 17, 0xFFC9B6FF, true);
        close.setPadding(Ui.px(16), Ui.px(7), Ui.px(16), Ui.px(7));
        close.setBackground(Ui.pill(0x1F8B5CF6, 0x598B5CF6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        head.addView(close);
        wrap.addView(head);

        MusicWave big = new MusicWave(this);
        big.setFlip(cfg.wavePos == 1);
        big.setFillRatio(1.5f);   // 放大窗里让起伏撑到约 87% 高，别把上半块留成一片黑
        big.applyLook(cfg.waveDensity, cfg.waveBar);
        big.setShape(cfg.waveShape);
        big.setDemo(true);   // v1.9.159：窗口里同样用演示信号，没歌也在动
        waveBig = big;
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, bigH(cfg.waveThick));
        blp2.topMargin = Ui.px(16);
        wrap.addView(big, blp2);

        TextView tip = Ui.text(this, "按当前档位放大；节奏是自带的，一直在动。真实那排是全屏宽、贴在屏幕最下沿", 15, 0xFF8E8E9C, false);
        Ui.marginTop(tip, 10);
        wrap.addView(tip);

        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f), -2);
            w.setGravity(Gravity.CENTER);
        }
        waveBigDlg = d;
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                waveBigDlg = null;
                waveBig = null;
            }
        });
        d.show();
    }

    /** 放大窗口里的高度：按档位折成接近真实的厚度，最厚不超过半屏多一点 */
    private int bigH(int thick) {
        int t = Math.max(10, Math.min(55, thick));
        float dmH = getResources().getDisplayMetrics().heightPixels;
        int h = (int) (dmH * (t / 100f) * 0.92f);
        return Math.max(Ui.px(130), Math.min(Ui.px(340), h));
    }

    private void waveApply() {
        save();
        // v1.9.155：本页预览跟着刷新（浮层在本页是收起来的，只能看这块）
        if (wavePrev != null) {
            wavePrev.setFlip(cfg.wavePos == 1);
            wavePrev.applyLook(cfg.waveDensity, cfg.waveBar);
            wavePrev.setShape(cfg.waveShape);
            int ph = prevH(cfg.waveThick);
            LinearLayout.LayoutParams plp = (LinearLayout.LayoutParams) wavePrev.getLayoutParams();
            if (plp != null && plp.height != ph) {
                plp.height = ph;
                wavePrev.setLayoutParams(plp);
            }
        }
        // v1.9.158：放大窗口开着的话也一起变
        if (waveBig != null) {
            waveBig.setFlip(cfg.wavePos == 1);
            waveBig.applyLook(cfg.waveDensity, cfg.waveBar);
            waveBig.setShape(cfg.waveShape);
            int bh = bigH(cfg.waveThick);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) waveBig.getLayoutParams();
            if (lp != null && lp.height != bh) {
                lp.height = bh;
                waveBig.setLayoutParams(lp);
            }
        }
        MusicWaveOverlay.sync(this);
        toast("律动条：" + MusicWaveOverlay.desc(cfg));
    }

    /** v1.9.158：页内预览高度按三档放大（低 / 中 / 高），让档位差别和雾、梳纹在这个尺寸里也看得出来 */
    private int prevH(int thick) {
        int t = Math.max(6, Math.min(55, thick));
        return Ui.px(34 + (int) (t * 3.0f));
    }


    /** 一次关掉所有还开着的弹层（批量加入这种「一次做完一件事」的场景用，
     *  不然总览弹层会留在屏幕上挡住刚刷新的列表） */
    private void closeAllDialogs() {
        List<android.app.Dialog> copy = new ArrayList<>(dialogStack);
        for (int i = copy.size() - 1; i >= 0; i--) {
            try {
                if (copy.get(i).isShowing()) copy.get(i).dismiss();
            } catch (Exception ignored) {
            }
        }
        dialogStack.clear();
    }

    private void toast(String s) {
        // 弹窗开着的时候挂到弹窗那层，不然气泡被弹窗盖住，用户以为没提示
        while (!dialogStack.isEmpty() && !dialogStack.get(dialogStack.size() - 1).isShowing()) {
            dialogStack.remove(dialogStack.size() - 1);
        }
        View host = null;
        if (!dialogStack.isEmpty()) {
            android.app.Dialog top = dialogStack.get(dialogStack.size() - 1);
            try {
                host = top.getWindow() == null ? null : top.getWindow().getDecorView();
            } catch (Exception ignored) {
            }
        }
        ToastChip.show(this, s, host);
    }

    private int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private void startBootService(boolean simulate) {
        startBootService(simulate, simulate ? "界面模拟触发" : "界面立即执行");
    }

    private void startBootService(boolean simulate, String source) {
        startBootService(simulate, source, 0);
    }

    private void startBootService(boolean simulate, String source, int taskId) {
        try {
            Intent i = new Intent(this, BootService.class);
            i.setAction(BootService.ACTION_RUN);
            i.putExtra(BootService.EXTRA_SIMULATE, simulate);
            i.putExtra(BootService.EXTRA_SOURCE, source);
            if (taskId > 0) i.putExtra(BootService.EXTRA_TASK_ID, taskId);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
            else startService(i);
            toast(simulate ? "模拟启动已开始，去日志页看过程"
                    : ("打开软件自动执行".equals(source) ? "已自动开始执行当前任务，去日志页看过程" : "已开始执行开机启动流程"));
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (currentTab == 4) showTab(4);
                }
            }, 1500);
        } catch (Exception e) {
            toast("启动服务失败：" + e);
        }
    }

    // ═════════ M15 · 快捷应用：绑定卡片 / 应用选择器 ═════════

    /** 快捷应用：自己挑几个应用绑成卡片，点一下就启动；绑定 / 解绑都在这一页 */
    // ═════════ M16 · 网络存储：网盘登录 / 浏览 / 下载 / 本地文件 ═════════

    /** 内置的网盘入口：全部走网页版，登录一次就记住；第 3 列是能转原生目录的 provider key */
    private static final String[][] NET_PROVIDERS = {
            {"蓝奏云", "https://pc.woozooo.com/mydisk.php", "lanzou"},
            {"123 云盘", "https://www.123pan.com/login", "123"},
            {"夸克网盘", "https://pan.quark.cn/", "quark"},
            {"UC 网盘", "https://drive.uc.cn/", "uc"},
            {"光鸭云盘", "https://www.guangyapan.com/", "guangya"},
            {"小飞机", "https://www.feijipan.com/", "feiji"},
            {"139 云盘", "https://yun.139.com/", "139"},
            {"迅雷云盘", "https://pan.xunlei.com/", "xunlei"},
    };

    private LinearLayout buildNetStore() {
        LinearLayout page = page();

        LinearLayout c1 = Ui.cardAccent(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));

        // 顶行：左边「网盘 + 已添加几家」，右边一个「＋ 添加」，跟车机管家那条栏一个意思
        LinearLayout head = Ui.row(this);
        LinearLayout tcol = new LinearLayout(this);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        tcol.addView(Ui.text(this, "网盘", 30, Ui.TEXT, true));
        final String[] added = addedProviders();
        TextView cnt = Ui.text(this, added.length == 0
                        ? "还没添加，点右边 ＋ 挑一家"
                        : "已添加 " + added.length + " 家 · 长按磁贴可移除",
                20, Ui.TEXT_SUB, false);
        Ui.marginTop(cnt, 6);
        tcol.addView(cnt);
        head.addView(tcol);

        Button add = Ui.button(this, "＋ 添加", true);
        add.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(24));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, Ui.px(76));
        alp.leftMargin = Ui.px(14);
        add.setLayoutParams(alp);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddProvider();
            }
        });
        head.addView(add);
        c1.addView(head);

        if (added.length == 0) {
            // 空态：一整块虚线感的提示区，点一下就等于点「＋ 添加」
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setBackground(Ui.bgStroke(0xFF20202B, 18, 0x33FFFFFF, 1));
            empty.setPadding(Ui.px(24), Ui.px(22), Ui.px(24), Ui.px(22));
            empty.addView(Ui.text(this, "还没有网盘", 24, Ui.TEXT, true));
            TextView e2 = Ui.text(this, "点右上角「＋ 添加」挑一家：蓝奏云填账号密码、123 扫码、"
                    + "夸克 / UC 进官方登录页，加进来后磁贴会留在这页，下次点一下就进。", 20, 0xFFA5A5B4, false);
            e2.setLineSpacing(Ui.px(7), 1f);
            Ui.marginTop(e2, 8);
            empty.addView(e2);
            empty.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showAddProvider();
                }
            });
            Ui.press(empty);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
            elp.topMargin = Ui.px(18);
            c1.addView(empty, elp);
        } else {
            for (int i = 0; i < added.length; i++) {
                final String key = added[i];
                String[] p = providerByKey(key);
                if (p == null) continue;
                // v1.9.85：每行右边一个「✕」删除按钮，不用再靠长按去猜
                LinearLayout row = Ui.row(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Ui.px(94));
                rlp.topMargin = Ui.px(12);
                c1.addView(row, rlp);

                LinearLayout chip = netChip(p[0], p[1], p[2], new Runnable() {
                    @Override
                    public void run() {
                        showRemoveProviderDialog(key);
                    }
                });
                row.addView(chip, new LinearLayout.LayoutParams(0, Ui.px(94), 1f));

                Button del = Ui.button(this, "✕", false);
                del.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(26));
                del.setPadding(0, 0, 0, 0);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(90), Ui.px(94));
                dlp.leftMargin = Ui.px(12);
                del.setLayoutParams(dlp);
                del.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showRemoveProviderDialog(key);
                    }
                });
                row.addView(del);
            }
        }

        TextView tip = Ui.text(this, "蓝奏云走账号密码，123 走扫码，其余走应用内网页登录；"
                + "下载都落到 内部存储/Download，下面「本地」能直接看到。", 18, 0xFF8A8A9B, false);
        Ui.marginTop(tip, 16);
        tip.setLineSpacing(Ui.px(6), 1f);
        c1.addView(tip);

        page.addView(buildNetLocalCard());
        page.addView(buildNetTasksCard());
        page.addView(buildNetDrivesCard());
        return page;
    }

    // ---------- v1.9.74：网盘「先加再用」 ----------

    private String[] addedProviders() {
        String s = getSharedPreferences("net_store", MODE_PRIVATE).getString("added", "");
        if (TextUtils.isEmpty(s)) return new String[0];
        return s.split(",");
    }

    private boolean isProviderAdded(String key) {
        if (TextUtils.isEmpty(key)) return false;
        for (String k : addedProviders()) if (k.equals(key)) return true;
        return false;
    }

    private void saveProviderAdded(String key, boolean on) {
        StringBuilder sb = new StringBuilder();
        for (String k : addedProviders()) {
            // v1.9.84 修：原来写的是 `k.equals(key) == on`，
            // 移除(on=false)时会把「不等于 key」的项全部跳过，等于把其它网盘全删了，只留被删的那家。
            // 正确语义：等于 key 的一律先跳过（去重/删除都靠它），最后如果是添加再追加一次。
            if (k.equals(key)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(k);
        }
        if (on) {
            if (sb.length() > 0) sb.append(',');
            sb.append(key);
        }
        getSharedPreferences("net_store", MODE_PRIVATE).edit().putString("added", sb.toString()).apply();
    }

    private String[] providerByKey(String key) {
        for (String[] p : NET_PROVIDERS) if (p[2].equals(key)) return p;
        return null;
    }

    private String providerLoginHint(String key) {
        if ("lanzou".equals(key)) return "账号密码登录";
        if ("123".equals(key)) return "扫码登录";
        if ("quark".equals(key) || "uc".equals(key)) return "网页登录 → 原生目录";
        if ("guangya".equals(key)) return "扫码登录";
        if ("feiji".equals(key)) return "账号密码登录";
        return "网页登录";
    }

    /** 点「＋ 添加」弹出来的选择器：8 家挨着列，加过的打勾，点一下就开 */
    private void showAddProvider() {
        final Dlg d = Dlg.make(this, "添加网盘", "挑一家加进来。加过的会打勾，点一下直接打开。");
        for (int i = 0; i < NET_PROVIDERS.length; i++) {
            final String name = NET_PROVIDERS[i][0];
            final String url = NET_PROVIDERS[i][1];
            final String key = NET_PROVIDERS[i][2];
            final boolean on = isProviderAdded(key);
            d.item((on ? "✓  " : "＋  ") + name + "     " + providerLoginHint(key), i, new Dlg.OnIndex() {
                @Override
                public void on(int idx) {
                    d.dismiss();
                    if (on) {
                        openProvider(name, url, key);
                        return;
                    }
                    saveProviderAdded(key, true);
                    toast("已添加 " + name);
                    showTab(5);
                }
            });
        }
        d.note("SMB / FTP / FTPS / SFTP / WebDAV 五个协议直连还在做，这一版先不列出来。");
        d.secondary("关闭", null);
        d.show();
    }

    /** v1.9.85：点行尾「✕」出来的选择——只移出列表，或者连账号登录态一起删 */
    private void showRemoveProviderDialog(final String key) {
        String[] p = providerByKey(key);
        final String name = p == null ? key : p[0];
        final Dlg d = Dlg.make(this, "移除 " + name,
                "两种删法：只从这页列表拿掉（登录态和云盘里的文件都不动，加回来不用重新登录）；"
                        + "或者连账号一起删，本地存的 Cookie / token 全清，下次进来要重新登录。");
        d.note("网盘里的文件不会被动，动的是这台车上存的那点登录信息。");
        d.secondary("仅移出列表", new Dlg.OnAct() {
            @Override
            public void on() {
                d.dismiss();
                saveProviderAdded(key, false);
                toast("已移出 " + name + "，登录态还在");
                showTab(5);
            }
        });
        d.primaryDanger("删除账号", new Dlg.OnAct() {
            @Override
            public void on() {
                d.dismiss();
                purgeProviderAccount(key);
                toast("已删除 " + name + " 账号和登录态");
                showTab(5);
            }
        });
        d.show();
    }

    /** 删除账号：清 prefs 里的 Cookie / token，再把 WebView 里这家站点的 Cookie 顶掉，最后移出列表 */
    private void purgeProviderAccount(String key) {
        android.content.SharedPreferences.Editor ed = getSharedPreferences("net_store", MODE_PRIVATE).edit();
        ed.remove("cookie_" + key)
                .remove("token_" + key)
                .remove("refresh_" + key)
                .remove("refresh_token_" + key)
                .remove(key + "_uid")
                .remove(key + "_name");
        if ("lanzou".equals(key)) ed.remove("cookie_lanzou").remove("lanzou_uid");
        if ("123".equals(key)) ed.remove("token_123").remove("token_123_fk");
        if ("guangya".equals(key)) ed.remove("token_guangya").remove("refresh_guangya");
        ed.apply();
        purgeWebCookies(cookieHosts(key));
        saveProviderAdded(key, false);
    }

    /** 这家网盘登录时可能落 Cookie 的域名 */
    private String[] cookieHosts(String key) {
        if ("lanzou".equals(key)) return new String[]{"pc.woozooo.com", "accounts.woozooo.com", "wwavx.lanzouc.com", "wwavx.lanzoui.com"};
        if ("123".equals(key)) return new String[]{"www.123pan.com", "login.123pan.com", "123pan.com"};
        if ("quark".equals(key)) return new String[]{"pan.quark.cn", "drive-m.quark.cn"};
        if ("uc".equals(key)) return new String[]{"drive.uc.cn", "fast.uc.cn"};
        if ("guangya".equals(key)) return new String[]{"www.guangyapan.com", "account.guangyapan.com"};
        if ("139".equals(key)) return new String[]{"yun.139.com", "www.139.com"};
        if ("xunlei".equals(key)) return new String[]{"pan.xunlei.com", "i.xunlei.com"};
        if ("feiji".equals(key)) return new String[]{"www.feijipan.com", "api.feijipan.com", "api.feejii.com"};
        return new String[0];
    }

    /** 逐条把域名下的 Cookie 置为过期，等价于「这家站点在这台车上退出登录」 */
    private void purgeWebCookies(String[] hosts) {
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            for (String h : hosts) {
                String base = "https://" + h + "/";
                String ck = cm.getCookie(base);
                if (TextUtils.isEmpty(ck)) continue;
                for (String kv : ck.split(";")) {
                    String n = kv.split("=")[0].trim();
                    if (n.isEmpty()) continue;
                    cm.setCookie(base, n + "=; Max-Age=0; path=/; domain=" + h);
                }
            }
            cm.flush();
        } catch (Throwable ignore) {
        }
    }

    /** 一个网盘入口：方块图标 + 名称；长按可以改成自定义地址 */
    private LinearLayout netChip(String name, final String url, final String providerKey, final Runnable onLong) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.px(16), Ui.px(10), Ui.px(16), Ui.px(10));
        chip.setBackgroundDrawable(Ui.bgStroke(Ui.CARD_2, 18, Ui.LINE, 1));

        TextView badge = Ui.text(this, name.substring(0, 1), 26, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundDrawable(Ui.grad(new int[]{0xFF7C3AED, 0xFF22D3EE}, 14));
        chip.addView(badge, new LinearLayout.LayoutParams(Ui.px(58), Ui.px(58)));

        TextView label = Ui.text(this, name, 24, Ui.TEXT, true);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1f);
        llp.leftMargin = Ui.px(12);
        chip.addView(label, llp);

        TextView go = Ui.text(this, "›", 30, 0xFF8E8E9C, false);
        chip.addView(go);

        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openProvider(name, url, providerKey);
            }
        });
        if (onLong != null) {
            chip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    onLong.run();
                    return true;
                }
            });
        }
        return chip;
    }

    /** v1.9.69：夸克/UC 有登录态就直接进原生目录，否则先网页登录 */
    private void openProvider(String name, String url, String providerKey) {
        if ("lanzou".equals(providerKey)) {
            openLanzou();
            return;
        }
        if ("123".equals(providerKey)) {
            open123();
            return;
        }
        if ("guangya".equals(providerKey)) {
            openGuangya();
            return;
        }
        boolean nativeOk = "quark".equals(providerKey) || "uc".equals(providerKey);
        if (nativeOk) {
            String ck = getSharedPreferences("net_store", MODE_PRIVATE)
                    .getString("cookie_" + providerKey, "");
            if (!TextUtils.isEmpty(ck)) {
                try {
                    Intent it = new Intent(this, NetDriveActivity.class);
                    it.putExtra("provider", providerKey);
                    startActivity(it);
                    return;
                } catch (Throwable ignore) {
                }
            }
        }
        openNetWeb(name, url, providerKey);
    }

    private void openNetWeb(String title, String url) {
        openNetWeb(title, url, null);
    }

    // ---------- v1.9.71：蓝奏云 = 账号密码登录（照车机管家那套，不走网页登录页） ----------

    private void openLanzou() {
        android.content.SharedPreferences sp = getSharedPreferences("net_store", MODE_PRIVATE);
        String ck = sp.getString("cookie_lanzou", "");
        String uid = sp.getString("lanzou_uid", "");
        if (!TextUtils.isEmpty(ck)) {
            try {
                startActivity(new Intent(this, LanzouDriveActivity.class));
                return;
            } catch (Throwable ignore) {
            }
            openLanzouPage(uid, ck);
            return;
        }
        // v1.9.76：蓝奏云官网账号密码接口现在一律回「密码不对」（后台加了防爬），改走网页登录
        openNetWeb("蓝奏云 · 网页登录",
                "https://accounts.woozooo.com/accounts.php?action=login&ref=pc.woozooo.com", "lanzou");
    }

    /** v1.9.75：光鸭有 token 就进原生目录，没有就扫码（照车机管家那张二维码页） */
    private void openGuangya() {
        String tk = getSharedPreferences("net_store", MODE_PRIVATE).getString("token_guangya", "");
        if (!TextUtils.isEmpty(tk)) {
            try {
                startActivity(new Intent(this, GuangyaDriveActivity.class));
                return;
            } catch (Throwable ignore) {
            }
        }
        try {
            startActivity(new Intent(this, GuangyaQrActivity.class));
        } catch (Throwable e) {
            toast("打不开扫码页：" + e.getMessage());
        }
    }

    private void open123() {
        String token = getSharedPreferences("net_store", MODE_PRIVATE).getString("token_123", "");
        if (TextUtils.isEmpty(token)) {
            try {
                startActivity(new Intent(this, QrLoginActivity.class));
            } catch (Throwable e) {
                toast("打不开扫码页：" + e.getMessage());
            }
            return;
        }
        open123Web(token);
    }

    private void open123Web(String token) {
        try {
            Intent it = new Intent(this, NetBrowseActivity.class);
            it.putExtra("url", "https://www.123pan.com/");
            it.putExtra("title", "123 云盘");
            it.putExtra("provider", "123");
            it.putExtra("inject_ls_key", "authorToken");
            it.putExtra("inject_ls_val", token);
            startActivity(it);
        } catch (Throwable e) {
            toast("打不开：" + e.getMessage());
        }
    }

    private void openLanzouPage(String uid, String cookie) {        String url = "https://pc.woozooo.com/mydisk.php?item=files&action=index&u=" + uid;
        try {
            Intent it = new Intent(this, NetBrowseActivity.class);
            it.putExtra("url", url);
            it.putExtra("title", "蓝奏云");
            it.putExtra("provider", "lanzou");
            it.putExtra("inject_cookie", cookie);
            startActivity(it);
        } catch (Throwable e) {
            toast("打不开：" + e.getMessage());
        }
    }

    private void showLanzouLogin() {
        final Dlg d = Dlg.make(this, "蓝奏云 · 账号密码登录",
                "登录一次就行，Cookie 留在本机，以后点蓝奏云直接进自己的文件列表。");

        final android.widget.EditText u = d.input("账号 / 手机号", null, false);
        final android.widget.EditText p = d.input("密码", null, true);

        d.note("Cookie 只存在本机、不上传任何地方；哪天失效了，用下面的链接清掉重新登一次。");
        d.link("清掉已存登录态", new Dlg.OnAct() {
            @Override
            public void on() {
                getSharedPreferences("net_store", MODE_PRIVATE).edit()
                        .remove("cookie_lanzou").remove("lanzou_uid").apply();
                toast("已清掉蓝奏云登录态，下次重新登录");
            }
        });
        d.secondary("取消", null);

        final TextView[] okRef = new TextView[1];
        TextView ok = d.primary("登录", new Dlg.OnAct() {
            @Override
            public void on() {
                final TextView okBtn = okRef[0];
                final String user = u.getText().toString().trim();
                final String pwd = p.getText().toString().trim();
                if (TextUtils.isEmpty(user) || TextUtils.isEmpty(pwd)) {
                    toast("账号和密码都要填");
                    return;
                }
                if (okBtn != null) {
                    okBtn.setEnabled(false);
                    okBtn.setText("登录中…");
                }
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            final org.json.JSONObject r = LanzouLogin.login(user, pwd);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (okBtn != null) {
                                        okBtn.setEnabled(true);
                                        okBtn.setText("登录");
                                    }
                                    boolean done = r.optBoolean("ok", false);
                                    String msg = r.optString("msg", "");
                                    if (!done) {
                                        // 失败原因直接显示在弹窗里，不靠一闪而过的 toast
                                        d.note("接口回的：" + (TextUtils.isEmpty(msg) ? "登录失败" : msg));
                                        toast(TextUtils.isEmpty(msg) ? "登录失败" : msg);
                                        return;
                                    }
                                    String ck = r.optString("cookie", "");
                                    String uid = r.optString("uid", "");
                                    getSharedPreferences("net_store", MODE_PRIVATE).edit()
                                            .putString("cookie_lanzou", ck)
                                            .putString("lanzou_uid", uid).apply();
                                    d.dismiss();
                                    toast("登录成功，进文件列表");
                                    startActivity(new Intent(MainActivity.this, LanzouDriveActivity.class));
                                }
                            });
                        } catch (Throwable e) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (okBtn != null) {
                                        okBtn.setEnabled(true);
                                        okBtn.setText("登录");
                                    }
                                    toast("登录出错：" + e.getMessage());
                                }
                            });
                        }
                    }
                }).start();
            }
        });
        okRef[0] = ok;
        d.show();
    }

    private void openNetWeb(String title, String url, String providerKey) {
        try {
            Intent it = new Intent(this, NetBrowseActivity.class);
            it.putExtra("url", url);
            if (!TextUtils.isEmpty(title)) it.putExtra("title", title);
            if (!TextUtils.isEmpty(providerKey)) it.putExtra("provider", providerKey);
            startActivity(it);
        } catch (Throwable e) {
            toast("打不开：" + e.getMessage());
        }
    }

    /** 本地：内部存储 / Download，点文件能看到路径 */
    private LinearLayout buildNetLocalCard() {
        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(18);
        c.setLayoutParams(lp);

        c.addView(Ui.text(this, "本地", 30, Ui.TEXT, true));
        TextView path = Ui.text(this, "位置：内部存储  ›  Download", 22, 0xFFB9B9C8, false);
        Ui.marginTop(path, 8);
        c.addView(path);

        // v1.9.86：完整路径直接摊在这儿，不用点开列表才知道存哪；点一下还能复制
        final String abs = downloadDir().getAbsolutePath();
        TextView p2 = Ui.text(this, abs, 21, 0xFF9F8CFC, false);
        p2.setPadding(0, Ui.px(6), 0, 0);
        p2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("path", abs));
                    toast("路径已复制");
                } catch (Throwable e) {
                    toast(abs);
                }
            }
        });
        c.addView(p2);

        // 存储位置：内部存储 + 自动检测到的 U 盘 / SD 卡（v1.9.68）
        LinearLayout volRow = Ui.row(this);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
        vlp.topMargin = Ui.px(12);
        c.addView(volRow, vlp);
        addVolumeChip(volRow, "内部存储", rootDir(), true);
        for (final File v : externalVolumes()) addVolumeChip(volRow, "U盘 " + v.getName(), v, false);

        LinearLayout bar = Ui.row(this);
        bar.setOrientation(Ui.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        Ui.marginTop(bar, 14);

        Button list = Ui.button(this, "看 Download 目录", true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
        list.setLayoutParams(blp);
        list.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDownloadList();
            }
        });
        bar.addView(list);

        Button other = Ui.button(this, "其他目录", false);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
        if (!Ui.portrait) olp.leftMargin = Ui.px(14);
        if (Ui.portrait) olp.topMargin = Ui.px(12);
        other.setLayoutParams(olp);
        other.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSdcardList();
            }
        });
        bar.addView(other);

        c.addView(bar);

        TextView tip = Ui.text(this, "下载下来的 APK 也在这里，拷贝到 U 盘就能给车机装。", 18, 0xFF8A8A9B, false);
        Ui.marginTop(tip, 12);
        c.addView(tip);

        // v1.9.88：网页缓存一键清（登录蓝奏云、逛目录攒下来的那堆，清了不动 Cookie）
        final long cs = webCacheSize();
        LinearLayout ccRow = Ui.row(this);
        LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(-1, -2);
        cclp.topMargin = Ui.px(14);
        c.addView(ccRow, cclp);
        Button ccBtn = Ui.button(this, cs <= 0 ? "网页缓存是空的" : ("清网页缓存     " + fmtSize(cs)), false);
        ccBtn.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.px(72)));
        ccBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long before = webCacheSize();
                if (before <= 0) {
                    toast("已经没有网页缓存了");
                    return;
                }
                wipeWebCache(before);
            }
        });
        ccRow.addView(ccBtn);

        TextView ccTip = Ui.text(this, "清的是网页浏览留下的图片/视频缓存，蓝奏云那些登录态不动，清完照样能进目录。", 18, 0xFF8A8A9B, false);
        Ui.marginTop(ccTip, 8);
        c.addView(ccTip);
        return c;
    }

    /** v1.9.88：WebView 的缓存目录体积（Cookies 在 app_webview 里，这里不碰） */
    private long webCacheSize() {
        return dirSize(new File(getCacheDir(), "WebView"));
    }

    private long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        File[] fs = f.listFiles();
        if (fs == null) return 0;
        long s = 0;
        for (File c : fs) s += dirSize(c);
        return s;
    }

    private boolean wipeTree(File f) {
        if (f == null || !f.exists()) return true;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) wipeTree(c);
        try {
            return f.delete();
        } catch (Throwable e) {
            return false;
        }
    }

    private void wipeWebCache(final long before) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                wipeTree(new File(getCacheDir(), "WebView"));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        toast("网页缓存清掉 " + fmtSize(before) + "，登录态没动");
                        showTab(5);
                    }
                });
            }
        }).start();
    }

    private File downloadDir() {
        File f = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (f == null) f = new File("/storage/emulated/0/Download");
        return f;
    }

    private void showDownloadList() {
        showDirList(downloadDir(), "Download", true);
    }

    private void showSdcardList() {
        File root = Environment.getExternalStorageDirectory();
        if (root == null) root = new File("/storage/emulated/0");
        showDirList(root, "内部存储", false);
    }

    private File rootDir() {
        File root = Environment.getExternalStorageDirectory();
        if (root == null) root = new File("/storage/emulated/0");
        return root;
    }

    /** 扫 /storage 下的外接卷（U 盘、SD 卡）：/storage/emulated 是内部存储本身，跳过 */
    private List<File> externalVolumes() {
        List<File> out = new ArrayList<>();
        try {
            File s = new File("/storage");
            File[] fs = s.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    String n = f.getName();
                    if ("emulated".equals(n) || "self".equals(n)) continue;
                    if (!f.isDirectory() || !f.canRead()) continue;
                    File[] inside = f.listFiles();
                    if (inside == null) continue;
                    out.add(f);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private void addVolumeChip(LinearLayout row, final String name, final File dir, boolean primary) {
        TextView chip = Ui.text(this, name, 22, 0xFFFFFFFF, true);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setBackgroundDrawable(primary
                ? Ui.grad(new int[]{0xFF7C3AED, 0xFFEC4899}, 16)
                : Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE_PURPLE, 1.2f));
        chip.setPadding(Ui.px(22), Ui.px(12), Ui.px(22), Ui.px(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.px(12);
        lp.bottomMargin = Ui.px(8);
        row.addView(chip, lp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDirList(dir, name, true);
            }
        });
    }

    /** 任务中心：把系统下载队列里的任务列出来（网页里点文件走的也是 downloadManager） */
    private LinearLayout buildNetTasksCard() {
        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(18);
        c.setLayoutParams(lp);

        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "任务中心", 30, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        int running = downloadTaskCount();
        TextView badge = Ui.text(this, running > 0 ? ("进行中 " + running) : "空闲", 22, running > 0 ? 0xFF34D399 : 0xFF8E8E9C, true);
        head.addView(badge);
        c.addView(head);

        TextView sub = Ui.text(this, "从网盘网页里点下载的文件都会进这个队列，下完自动落到 内部存储/Download。", 22, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 8);
        sub.setLineSpacing(Ui.px(6), 1f);
        c.addView(sub);

        Button b = Ui.button(this, "查看下载任务", false);
        Ui.marginTop(b, 14);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDownloadTasks();
            }
        });
        c.addView(b, new LinearLayout.LayoutParams(Ui.portrait ? -1 : Ui.px(320), Ui.px(76)));
        return c;
    }

    private int downloadTaskCount() {
        android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (dm == null) return 0;
        android.database.Cursor cur = null;
        try {
            cur = dm.query(new android.app.DownloadManager.Query()
                    .setFilterByStatus(android.app.DownloadManager.STATUS_PENDING
                            | android.app.DownloadManager.STATUS_RUNNING
                            | android.app.DownloadManager.STATUS_PAUSED));
            return cur == null ? 0 : cur.getCount();
        } catch (Throwable e) {
            return 0;
        } finally {
            if (cur != null) cur.close();
        }
    }

    private void showDownloadTasks() {
        android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (dm == null) {
            toast("系统下载服务不可用");
            return;
        }
        android.database.Cursor cur = null;
        final List<long[]> ids = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        final List<String> localUris = new ArrayList<>();
        try {
            cur = dm.query(new android.app.DownloadManager.Query());
            if (cur == null || !cur.moveToFirst()) {
                toast("任务列表是空的");
                return;
            }
            int iId = cur.getColumnIndex(android.app.DownloadManager.COLUMN_ID);
            int iTitle = cur.getColumnIndex(android.app.DownloadManager.COLUMN_TITLE);
            int iStatus = cur.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS);
            int iTotal = cur.getColumnIndex(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
            int iDone = cur.getColumnIndex(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
            int iReason = cur.getColumnIndex(android.app.DownloadManager.COLUMN_REASON);
            int iUri = cur.getColumnIndex(android.app.DownloadManager.COLUMN_LOCAL_URI);
            List<long[]> sortKey = new ArrayList<>();
            List<String> sortLabel = new ArrayList<>();
            List<String> sortUri = new ArrayList<>();
            do {
                long id = cur.getLong(iId);
                String title = iTitle >= 0 ? cur.getString(iTitle) : "";
                String uri = iUri >= 0 ? cur.getString(iUri) : "";
                int status = cur.getInt(iStatus);
                long total = iTotal >= 0 ? cur.getLong(iTotal) : 0;
                long done = iDone >= 0 ? cur.getLong(iDone) : 0;
                int reason = iReason >= 0 ? cur.getInt(iReason) : 0;
                String st;
                if (status == android.app.DownloadManager.STATUS_SUCCESSFUL) st = "已完成";
                else if (status == android.app.DownloadManager.STATUS_RUNNING) st = "下载中 " + pct(done, total);
                else if (status == android.app.DownloadManager.STATUS_PENDING) st = "排队中";
                else if (status == android.app.DownloadManager.STATUS_PAUSED) st = "已暂停";
                else st = "失败(" + reason + ")";
                String size = total > 0 ? (fmtSize(done) + " / " + fmtSize(total)) : fmtSize(done);
                boolean apk = title != null && title.toLowerCase(Locale.US).endsWith(".apk");
                String hint = (status == android.app.DownloadManager.STATUS_SUCCESSFUL && apk) ? "   ·   点一下直接安装" : "";
                sortKey.add(new long[]{id});
                sortLabel.add((TextUtils.isEmpty(title) ? "未命名任务" : title) + "\n" + st + "  ·  " + size + hint);
                sortUri.add(uri);
            } while (cur.moveToNext());
            ids.clear();
            labels.clear();
            localUris.clear();
            for (int i = sortLabel.size() - 1; i >= 0; i--) {
                ids.add(sortKey.get(i));
                labels.add(sortLabel.get(i));
                localUris.add(sortUri.get(i));
            }
        } catch (Throwable e) {
            toast("读任务失败：" + e.getMessage());
            return;
        } finally {
            if (cur != null) cur.close();
        }
        if (labels.isEmpty()) {
            toast("任务列表是空的");
            return;
        }
        final Dlg tdlg = Dlg.make(this, "下载任务", "共 " + labels.size() + " 条 · 点已完成的 APK 直接装");
        for (int i = 0; i < labels.size(); i++) {
            final int which = i;
            tdlg.item(labels.get(i), i, new Dlg.OnIndex() {
                @Override
                public void on(int idx) {
                    String uri = localUris.get(which);
                    if (TextUtils.isEmpty(uri)) {
                        toast("任务 ID " + ids.get(which)[0] + "，下完在 Download 里找同名文件");
                        return;
                    }
                    try {
                        File f = new File(android.net.Uri.parse(uri).getPath());
                        if (f.exists() && f.getName().toLowerCase(Locale.US).endsWith(".apk")) {
                            installApk(f);
                        } else {
                            toast("文件还没落地或不是 APK：" + f.getAbsolutePath());
                        }
                    } catch (Throwable e) {
                        toast("打不开：" + e.getMessage());
                    }
                }
            });
        }
        tdlg.secondary("关闭", null);
        tdlg.primaryDanger("清空全部", new Dlg.OnAct() {
            @Override
            public void on() {
                tdlg.dismiss();
                android.app.DownloadManager d = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (d != null) for (long[] k : ids) d.remove(k[0]);
                toast("已清空下载记录");
            }
        });
        tdlg.show();
    }

    private String pct(long done, long total) {
        if (total <= 0) return fmtSize(done);
        return String.format(Locale.US, "%.0f%%", done * 100.0 / total);
    }

    /** v1.9.70：一键安装 —— 点 APK 直接拉起系统安装器（走 FileProvider，不报 FileUriExposed） */
    private void installApk(File apk) {
        if (apk == null || !apk.exists()) {
            toast("文件不存在");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                toast("先允许「安装未知应用」，再点一次就能装");
                Intent si = new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES");
                si.setData(Uri.parse("package:" + getPackageName()));
                try {
                    startActivity(si);
                } catch (Throwable ignore) {
                    startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                }
                return;
            }
            Uri uri = ApkProvider.uriFor(apk);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(uri, "application/vnd.android.package-archive");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
            Logger.i("一键安装：" + apk.getAbsolutePath());
        } catch (Throwable e) {
            toast("拉起安装器失败：" + e.getMessage());
        }
    }

    private void showDirList(File dir, String title, boolean allowDelete) {
        final File d = dir;
        final String t2 = title;
        final boolean canDel = allowDelete;
        // v1.9.73：Android 11+ 分区存储下，普通应用读不到整个外部存储，得先要「所有文件访问」
        if (Build.VERSION.SDK_INT >= 30 && !android.os.Environment.isExternalStorageManager()) {
            Dlg.confirm(this, "还需要「所有文件访问」", "Android 11 以后系统只放行应用自己的目录。"
                    + "要看 Download、U 盘里的文件，得在设置里给「赤兔自启」开「允许访问所有文件」，开完回来再点这个按钮。",
                    "去开启", "先算了", new Dlg.OnAct() {
                        @Override
                        public void on() {
                            openAllFilesSetting();
                        }
                    });
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE",
                    "android.permission.WRITE_EXTERNAL_STORAGE"}, 9001);
            toast("先给一下存储权限，再点一次就能看到目录");
            return;
        }
        File[] fs = d.listFiles();
        if (fs == null) {
            toast("无权限读取此目录（系统存储权限被限制）");
            return;
        }
        final List<File> items = new ArrayList<>();
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            items.add(f);
        }
        Collections.sort(items, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        if (items.isEmpty()) {
            toast("目录是空的：" + d.getAbsolutePath());
            return;
        }
        final String[] names = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            File f = items.get(i);
            names[i] = (f.isDirectory() ? "📁 " : "📄 ") + f.getName()
                    + (f.isDirectory() ? "" : "   " + fmtSize(f.length()));
        }
        final Dlg ddir = Dlg.make(this, title, d.getAbsolutePath());
        for (int i = 0; i < items.size(); i++) {
            final File f = items.get(i);
            final String label = (f.isDirectory() ? "📁  " : "📄  ") + f.getName()
                    + (f.isDirectory() ? "" : "     " + fmtSize(f.length()));
            Dlg.OnIndex open = new Dlg.OnIndex() {
                @Override
                public void on(int idx) {
                    ddir.dismiss();
                    if (f.isDirectory()) showDirList(f, f.getName(), canDel);
                    else if (f.getName().toLowerCase(Locale.US).endsWith(".apk")) installApk(f);
                    else toast(f.getAbsolutePath());
                }
            };
            // v1.9.86：只给文件加「✕」，目录不在这儿删，免得一下连里面的东西一起没了
            if (canDel && !f.isDirectory()) {
                ddir.itemDel(label, i, open, new Dlg.OnAct() {
                    @Override
                    public void on() {
                        ddir.dismiss();
                        confirmDeleteFile(f, t2, d);
                    }
                });
            } else {
                ddir.item(label, i, open);
            }
        }
        ddir.secondary("关闭", null);
        ddir.show();
    }

    /** v1.9.86：Download 里删单个文件；删完自动把目录重开一次，不用退出去再点进来 */
    private void confirmDeleteFile(final File f, final String title, final File parent) {
        Dlg.danger(this, "删掉这个文件？", f.getName() + "\n" + f.getAbsolutePath() + "\n"
                + fmtSize(f.length()) + " · 直接从存储里删，没有回收站", "删掉它", new Dlg.OnAct() {
            @Override
            public void on() {
                boolean ok = false;
                try {
                    ok = f.delete();
                } catch (Throwable ignore) {
                }
                toast(ok ? "已删掉 " + f.getName() : "删不掉（被占用或没权限）");
                showDirList(parent, title, true);
            }
        });
    }

    /** Android 11+ 的「所有文件访问」设置页，某些车机改了名字就退到总设置 */
    private void openAllFilesSetting() {
        try {
            Intent it = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION");
            it.setData(Uri.parse("package:" + getPackageName()));
            startActivity(it);
        } catch (Throwable e) {
            try {
                startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
            } catch (Throwable ignore) {
                toast("这个系统没有这个设置页");
            }
        }
    }

    private String fmtSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1024.0 / 1024.0);
        return String.format(Locale.US, "%.2f GB", b / 1024.0 / 1024.0 / 1024.0);
    }

    private static final String NET_PREF = "net_store";
    private static final String NET_DRIVES = "drives";

    private List<String[]> netDrives() {
        List<String[]> out = new ArrayList<>();
        String raw = getSharedPreferences(NET_PREF, MODE_PRIVATE).getString(NET_DRIVES, "");
        if (TextUtils.isEmpty(raw)) return out;
        for (String line : raw.split("\n")) {
            if (TextUtils.isEmpty(line)) continue;
            String[] p = line.split("\\|", 2);
            if (p.length == 2) out.add(new String[]{p[0], p[1]});
        }
        return out;
    }

    private void netDrivesSave(List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] p : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(p[0]).append('|').append(p[1]);
        }
        getSharedPreferences(NET_PREF, MODE_PRIVATE).edit().putString(NET_DRIVES, sb.toString()).apply();
    }

    /** 自己加的地址：任何网页版网盘 / WebDAV 网关都能塞进来 */
    private LinearLayout buildNetDrivesCard() {
        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(18);
        c.setLayoutParams(lp);

        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "我的地址", 30, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        Button add = Ui.button(this, "＋ 添加", true);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddDriveDialog();
            }
        });
        head.addView(add, new LinearLayout.LayoutParams(Ui.px(180), Ui.px(66)));
        c.addView(head);

        final List<String[]> drives = netDrives();
        if (drives.isEmpty()) {
            TextView empty = Ui.text(this, "暂时没加过额外地址。内置这 8 家之外还有 NAS、自建 WebDAV 之类的，"
                    + "把网页地址填进来就会出现在这里。", 22, Ui.TEXT_SUB, false);
            Ui.marginTop(empty, 10);
            empty.setLineSpacing(Ui.px(8), 1f);
            c.addView(empty);
            return c;
        }

        c.addView(Ui.divider(this));
        for (int i = 0; i < drives.size(); i++) {
            final String[] item = drives.get(i);
            LinearLayout r = Ui.row(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = Ui.px(12);
            c.addView(r, rlp);

            LinearLayout chip = netChip(item[0], item[1], null, null);
            chip.setBackgroundDrawable(Ui.bgStroke(Ui.CARD_2, 18, Ui.LINE_PURPLE, 1.2f));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.px(94), 1f);
            r.addView(chip, clp);

            Button del = Ui.button(this, "✕", false);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(90), Ui.px(94));
            dlp.leftMargin = Ui.px(12);
            del.setLayoutParams(dlp);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String[]> now = netDrives();
                    for (int k = 0; k < now.size(); k++) {
                        if (now.get(k)[0].equals(item[0]) && now.get(k)[1].equals(item[1])) {
                            now.remove(k);
                            break;
                        }
                    }
                    netDrivesSave(now);
                    toast("已移除 " + item[0]);
                    showTab(5);
                }
            });
            r.addView(del);
        }
        return c;
    }

    private void showAddDriveDialog() {
        final Dlg d = Dlg.make(this, "添加网盘地址", "内置那 8 家之外的自建网盘、NAS、WebDAV 网关都从这儿加。");
        final EditText name = d.input("名称 · 例如 家里 NAS", null, false);
        final EditText url = d.input("网页地址 · https://…", null, false);
        d.note("填登录页或文件列表页的地址就行，进来以后照常登录。");
        d.secondary("取消", null);
        d.primary("保存", new Dlg.OnAct() {
            @Override
            public void on() {
                String n = name.getText().toString().trim();
                String u = url.getText().toString().trim();
                if (TextUtils.isEmpty(n)) n = "自定义网盘";
                if (!u.startsWith("http")) u = "https://" + u;
                if (u.length() < 10) {
                    toast("地址看着不对，再检查一下");
                    return;
                }
                List<String[]> now = netDrives();
                now.add(new String[]{n, u});
                netDrivesSave(now);
                d.dismiss();
                toast("已添加 " + n);
                showTab(5);
            }
        });
        d.show();
    }

    /** 内置的「直连 ADB」快捷项，不是应用包名，卡片单独渲染 */
    private static final String QK_ADB = "@adb";
    /** 防止「进快捷应用页就补一次 ADB 握手」并发重入 */
    private static boolean quickAdbSyncing = false;

    private LinearLayout buildQuickApps() {
        LinearLayout page = page();

        // 原厂界面直达（v1.9.51：从「开机启动」挪到这一页，真车上按一下就跳过去）
        page.addView(buildVendorShortcutCard());

        LinearLayout c1 = Ui.card(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));
        c1.addView(Ui.text(this, "绑定快捷应用", 30, Ui.TEXT, true));
        TextView d = Ui.text(this, "挑几个上车常用的绑进来，绑好就是一张卡片，点一下直接启动。不要了点卡片右上角 ✕ 解绑。",
                22, 0xFFB9B9C8, false);
        Ui.marginTop(d, 8);
        c1.addView(d);

        final List<String> qs = quickAppPkgs();
        LinearLayout bar = Ui.row(this);
        bar.setOrientation(Ui.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        Button add = Ui.button(this, "＋ 绑定应用", true);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
        alp.topMargin = Ui.px(16);
        add.setLayoutParams(alp);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQuickPicker();
            }
        });
        bar.addView(add);

        if (!qs.isEmpty()) {
            Button clr = Ui.button(this, "全部解绑", false);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.portrait ? -1 : 0, Ui.px(76), Ui.portrait ? 0f : 1f);
            clp.topMargin = Ui.px(Ui.portrait ? 12 : 16);
            if (!Ui.portrait) clp.leftMargin = Ui.px(14);
            clr.setLayoutParams(clp);
            clr.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Dlg.danger(MainActivity.this, "全部解绑", "把 " + quickAppPkgs().size()
                                    + " 个快捷应用全部解绑？应用本身不会被卸载或改动。", "全部解绑",
                            new Dlg.OnAct() {
                                @Override
                                public void on() {
                                    cfg.quickApps = "";
                                    save();
                                    toast("已全部解绑");
                                    showTab(2);
                                }
                            });
                }
            });
            bar.addView(clr);
        }
        c1.addView(bar);

        // —— 已绑定的卡片 ——
        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(18);
        c2.setLayoutParams(c2lp);
        page.addView(c2);
        c2.addView(Ui.text(this, qs.isEmpty() ? "还没有绑定应用" : ("已绑定 " + qs.size() + " 个快捷应用"), 30, Ui.TEXT, true));

        if (qs.isEmpty()) {
            TextView empty = Ui.text(this, "点上面的「＋ 绑定应用」，从应用列表里挑几个（车机上的导航、音乐、视频、微信都可以）。"
                    + "绑好后这里会出现卡片，卡片顺序就是你绑定的顺序。", 22, Ui.TEXT_SUB, false);
            empty.setLineSpacing(Ui.px(8), 1f);
            Ui.marginTop(empty, 10);
            c2.addView(empty);
            return page;
        }

        c2.addView(Ui.divider(this));
        int cols = Ui.portrait ? 2 : 4;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        Ui.marginTop(grid, 12);
        c2.addView(grid);

        LinearLayout rowBox = null;
        for (int i = 0; i < qs.size(); i++) {
            if (i % cols == 0) {
                rowBox = Ui.row(this);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = Ui.px(12);
                grid.addView(rowBox, rlp);
            }
            View card = quickCard(qs.get(i));
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i % cols != 0) klp.leftMargin = Ui.px(12);
            rowBox.addView(card, klp);
        }
        // 最后一行没排满时补空位，保证卡片宽度一致
        int rest = qs.size() % cols;
        if (rest != 0) {
            for (int i = rest; i < cols; i++) {
                View ph = new View(this);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, 1, 1f);
                if (i != 0) plp.leftMargin = Ui.px(12);
                rowBox.addView(ph, plp);
            }
        }

        TextView tip = Ui.text(this, "点卡片直接启动该应用（「直连 ADB」那张是重连车机 ADB，不是开软件）；点右上角 ✕ 解绑。"
                + "这一页只是快捷入口，不影响「开机启动」里排的序列。",
                18, 0xFF8A8A9B, false);
        Ui.marginTop(tip, 14);
        tip.setLineSpacing(Ui.px(6), 1f);
        c2.addView(tip);

        // 还没连上就顺手补一次握手，连上后把卡片的副标题刷成「已连 · 端口」
        if (qs.contains(QK_ADB) && !AdbBridge.isConnected() && !quickAdbSyncing) {
            final MainActivity self = this;
            quickAdbSyncing = true;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Shell.adbReady(self);
                    quickAdbSyncing = false;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (currentTab == 2 && AdbBridge.isConnected()) showTab(2);
                        }
                    });
                }
            }, "adb-quick-sync").start();
        }
        return page;
    }

    /** 结束一个应用（pkg 为空 = 全部第三方）；走 am force-stop，不用 root */
    private void killRunningApps(final String pkg) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (pkg != null) {
                    String out = Shell.exec(MainActivity.this, "am force-stop " + pkg);
                    final String msg = out == null
                            ? "结束失败：" + Shell.adbError()
                            : "已结束「" + labelOf(pkg) + "」";
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            toast(msg);
                            refreshMemApps();
                        }
                    });
                    return;
                }
                // 全部结束：只动第三方，跳过自己和系统应用
                int n = 0;
                try {
                    MemApps.Detail d = MemApps.read(MainActivity.this);
                    List<MemApps.Row> all = d.allRows.isEmpty() ? d.rows : d.allRows;
                    for (MemApps.Row r : all) {
                        if (r.self) continue;
                        if (isSysApp(r.pkg)) continue;
                        if (r.pssKb < 4096) continue;
                        if (Shell.exec(MainActivity.this, "am force-stop " + r.pkg) != null) n++;
                    }
                } catch (Throwable e) {
                    Logger.e("全部结束失败: " + e);
                }
                final long selfMb = trimSelfMemoryMb();
                final int c = n;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String m = c > 0 ? ("已结束 " + c + " 个后台应用") : "没有可结束的应用，或者 ADB 没连上";
                        if (selfMb > 0) m = m + " · 本机省 " + selfMb + " MB";
                        toast(m);
                        refreshMem();
                        // v1.9.228：不再立刻重建列表——重建这 15 行会把刚回收的内存又吃回来，想看新数据点 ↻
                    }
                });
            }
        }, "app-kill").start();
    }

    private boolean isSysApp(String pkg) {
        try {
            return (getPackageManager().getApplicationInfo(pkg, 0).flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable e) {
            return false;
        }
    }

    private String labelOf(String pkg) {
        try {
            return String.valueOf(getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Throwable e) {
            return pkg;
        }
    }

    /** 一张快捷应用卡：左图标 + 右侧名称/包名 + 右上角解绑 */
    private View quickCard(final String pkg) {
        final boolean isAdb = QK_ADB.equals(pkg);
        AppEntry ent = isAdb ? null : appByPkg(pkg);
        final String label = isAdb ? "直连 ADB" : (ent != null ? ent.label : pkg);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));
        card.setPadding(Ui.px(16), Ui.px(14), Ui.px(12), Ui.px(14));
        card.setClickable(true);
        Ui.press(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isAdb) {
                    reconnectAdb();
                } else {
                    openAppByPkg(pkg, label);
                }
            }
        });

        if (isAdb) {
            TextView ic = Ui.text(this, "⚡", 30, 0xFFB39DFF, true);
            ic.setGravity(Gravity.CENTER);
            ic.setBackground(Ui.pill(0x1AB39DFF, 0x4DB39DFF));
            LinearLayout.LayoutParams ilp2 = new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52));
            ilp2.rightMargin = Ui.px(14);
            card.addView(ic, ilp2);
        } else {
            ImageView iv = new ImageView(this);
            if (ent != null && ent.icon != null) iv.setImageDrawable(ent.icon);
            LinearLayout.LayoutParams ivlp = new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52));
            ivlp.rightMargin = Ui.px(14);
            card.addView(iv, ivlp);
        }

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, label, 20, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(name);

        String sub = pkg;
        if (isAdb) {
            sub = AdbBridge.isConnected()
                    ? ("已连 · 127.0.0.1:" + AdbBridge.port(this))
                    : "未连 · 点一下重连";
        }
        TextView pk = Ui.text(this, sub, 13, isAdb ? 0xFF9FD8C8 : 0xFF9A9AAB, false);
        pk.setSingleLine(true);
        pk.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Ui.marginTop(pk, 5);
        txt.addView(pk);
        card.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView x = Ui.text(this, "✕", 16, 0xFF8A8A9B, true);
        x.setGravity(Gravity.CENTER);
        x.setBackground(Ui.bg(0x14FFFFFF, 10));
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(Ui.px(32), Ui.px(32));
        xlp.leftMargin = Ui.px(10);
        x.setLayoutParams(xlp);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> qs = quickAppPkgs();
                qs.remove(pkg);
                setQuickApps(qs);
                toast("已解绑「" + label + "」");
                showTab(2);
            }
        });
        card.addView(x);
        return card;
    }

    /** 「直连 ADB」快捷：重新握一次手，连上就能读全机进程；连不上就把人送到工程模式去开 */
    private void reconnectAdb() {
        toast("正在连车机 ADB…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                AdbBridge.close();
                final boolean ok = Shell.adbReady(MainActivity.this);
                final String err = Shell.adbError();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            toast("ADB 连上了，去「内存清理」就能看全机进程");
                            if (currentTab == 2) showTab(2);
                        } else {
                            askOpenEngAdb(err);
                        }
                    }
                });
            }
        }, "adb-quick").start();
    }

    /** 连不上 ADB 时的引导：真车得先去工程模式把 ADB 打开，这里直接把入口递到手上 */
    private void askOpenEngAdb(String err) {
        boolean hasEng = isPkgInstalled(HARMAN_ENG_PKG);
        final Dlg d = Dlg.make(this, "ADB 还没开",
                "模拟器一开机就带着调试口，车机不一样：真车必须先去工程模式里把 ADB 打开，App 才连得上自己。");
        d.note((err != null && err.length() > 0 ? err + "\n\n" : "")
                + "路径：工程模式 → 一路翻到第 20 页 → 点「ADB Enable/Disable」→ 选「启用ADB」。\n"
                + "开完回到这里点这张卡，会弹一次「允许调试」，点允许，以后就不用再管了。");
        d.secondary("知道了", null);
        d.primary(hasEng ? "去工程模式" : "去设置看看", new Dlg.OnAct() {
            @Override
            public void on() {
                d.dismiss();
                if (isPkgInstalled(HARMAN_ENG_PKG)) {
                    openVendorComponent(HARMAN_ENG_PKG, HARMAN_ENG_ACT);
                } else {
                    openSystemSettings();
                }
            }
        });
        d.show();
    }

    private AppEntry appByPkg(String pkg) {
        synchronized (apps) {
            for (AppEntry a : apps) {
                if (a.pkg.equals(pkg)) return a;
            }
        }
        return null;
    }

    private List<String> quickAppPkgs() {
        List<String> out = new ArrayList<>();
        if (cfg.quickApps == null || cfg.quickApps.length() == 0) return out;
        for (String s : cfg.quickApps.split(",")) {
            String t = s.trim();
            if (t.length() > 0 && !out.contains(t)) out.add(t);
        }
        return out;
    }

    private void setQuickApps(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        cfg.quickApps = sb.toString();
        save();
    }

    /** 启动一个应用；没有可启动界面就给提示，不静默失败 */
    private void openAppByPkg(String pkg, String label) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                toast("「" + label + "」找不到可启动的界面（可能已卸载或被系统禁用）");
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT);
            startActivity(i);
        } catch (Exception e) {
            toast("打开「" + label + "」失败：" + e.getMessage());
        }
    }

    /** 绑定选择器：搜索 + 含系统应用切换 + 逐个绑定 / 解绑（可一次选多个） */
    private void showQuickPicker() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(28), Ui.px(22), Ui.px(28), Ui.px(18));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout tRow = Ui.row(this);
        tRow.addView(Ui.text(this, "绑定快捷应用", 28, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = Ui.text(this, "✕", 20, Ui.TEXT_SUB, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Ui.bg(0x14FFFFFF, 12));
        close.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        tRow.addView(close);
        box.addView(tRow);

        TextView sub = Ui.text(this, "点右边按钮即可绑定 / 解绑，可以连着选好几个；绑定的顺序就是卡片顺序。", 22, 0xFFB9B9C8, false);
        Ui.marginTop(sub, 8);
        box.addView(sub);

        EditText search = new EditText(this);
        search.setText(searchKey);
        search.setHint("搜索应用名称 / 包名");
        search.setSingleLine(true);
        search.setHintTextColor(Ui.TEXT_DIM);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        search.setTypeface(Fonts.regular());
        search.setBackground(Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));
        search.setPadding(Ui.px(18), 0, Ui.px(18), Ui.px(2));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.px(66));
        slp.topMargin = Ui.px(16);
        search.setLayoutParams(slp);
        box.addView(search);

        final TextView sysToggle = Ui.text(this, "", 16, Ui.CYAN, true);
        sysToggle.setGravity(Gravity.CENTER);
        sysToggle.setPadding(Ui.px(14), Ui.px(9), Ui.px(14), Ui.px(9));
        sysToggle.setBackground(Ui.pill(0x1A22D3EE, 0x3322D3EE));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = Ui.px(12);
        sysToggle.setLayoutParams(tlp);
        box.addView(sysToggle);

        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, Ui.px(430));
        svlp.topMargin = Ui.px(12);
        sv.setLayoutParams(svlp);
        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        box.addView(sv);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                dialogStack.remove(dlg);
                quickPickerRefresh = null;
                // 关掉选择器就回快捷应用页，卡片按新绑定重画
                if (currentTab == 2) showTab(2);
            }
        });
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            win.setLayout(Math.min((int) (w * 0.56f), Ui.px(860)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                sysToggle.setText(showSystem ? "含系统应用 · 点击切成仅第三方" : "仅第三方 · 点击切成含系统");
                rows.removeAllViews();
                if (appsLoading) {
                    rows.addView(Ui.text(MainActivity.this, "正在读取应用列表…", 17, Ui.TEXT_SUB, false));
                    return;
                }
                if (!appsLoaded) {
                    rows.addView(Ui.text(MainActivity.this, "还没读到应用列表，请关闭后重进本页。", 17, Ui.TEXT_SUB, false));
                    return;
                }
                List<AppEntry> fs = filteredApps();
                List<String> bound0 = quickAppPkgs();

                // 置顶一行内置快捷：直连 ADB（不是应用，单独渲染）
                String key = searchKey == null ? "" : searchKey.toLowerCase();
                boolean showAdb = key.length() == 0
                        || "直连adb".contains(key) || "adb".contains(key) || "连接".contains(key);
                if (showAdb) {
                    LinearLayout ar = Ui.row(MainActivity.this);
                    ar.setPadding(Ui.px(6), Ui.px(11), Ui.px(6), Ui.px(11));
                    TextView aic = Ui.text(MainActivity.this, "⚡", 28, 0xFFB39DFF, true);
                    aic.setGravity(Gravity.CENTER);
                    aic.setBackground(Ui.pill(0x1AB39DFF, 0x4DB39DFF));
                    ar.addView(aic, new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52)));
                    LinearLayout anb = new LinearLayout(MainActivity.this);
                    anb.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams anlp = new LinearLayout.LayoutParams(0, -2, 1f);
                    anlp.leftMargin = Ui.px(14);
                    anb.setLayoutParams(anlp);
                    anb.addView(Ui.text(MainActivity.this, "直连 ADB", 22, Ui.TEXT, true));
                    TextView apv = Ui.text(MainActivity.this,
                            AdbBridge.isConnected() ? "已连接 · 点卡片可重连" : "内置 · 真车先在工程模式开 ADB",
                            17, Ui.TEXT_SUB, false);                    Ui.marginTop(apv, 3);
                    anb.addView(apv);
                    ar.addView(anb);

                    final boolean aBound = bound0.contains(QK_ADB);
                    TextView atag = Ui.text(MainActivity.this, aBound ? "已绑定 ✓" : "＋ 绑定", 17,
                            aBound ? Ui.OK : 0xFFFFFFFF, true);
                    atag.setPadding(Ui.px(16), Ui.px(9), Ui.px(16), Ui.px(9));
                    atag.setBackground(aBound ? Ui.pill(0x1A34D399, 0x3334D399)
                            : Ui.gradPill(Ui.GRAD_PRIMARY));
                    ar.addView(atag);
                    ar.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            List<String> qs = quickAppPkgs();
                            if (qs.contains(QK_ADB)) {
                                qs.remove(QK_ADB);
                                toast("已解绑「直连 ADB」");
                            } else {
                                qs.add(QK_ADB);
                                toast("已绑定「直连 ADB」");
                            }
                            setQuickApps(qs);
                            if (quickPickerRefresh != null) quickPickerRefresh.run();
                        }
                    });
                    rows.addView(ar, new LinearLayout.LayoutParams(-1, -2));
                    rows.addView(thinLine());
                }

                if (fs.isEmpty()) {
                    rows.addView(Ui.text(MainActivity.this, "没有匹配的应用；车机导航 / 音乐多为系统应用，点上面的胶囊切到「含系统应用」再找。", 17, Ui.TEXT_SUB, false));
                    return;
                }
                List<String> bound = bound0;
                for (AppEntry a : fs) {
                    final AppEntry cur = a;
                    LinearLayout r = Ui.row(MainActivity.this);
                    r.setPadding(Ui.px(6), Ui.px(11), Ui.px(6), Ui.px(11));
                    if (a.icon != null) {
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageDrawable(a.icon);
                        r.addView(iv, new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52)));
                    }
                    LinearLayout nb = new LinearLayout(MainActivity.this);
                    nb.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
                    nlp.leftMargin = Ui.px(14);
                    nb.setLayoutParams(nlp);
                    nb.addView(Ui.text(MainActivity.this, a.label + (a.system ? "（系统）" : ""), 22, Ui.TEXT, true));
                    TextView pv = Ui.text(MainActivity.this, a.pkg, 17, Ui.TEXT_SUB, false);
                    Ui.marginTop(pv, 3);
                    nb.addView(pv);
                    r.addView(nb);

                    final boolean isBound = bound.contains(a.pkg);
                    TextView tag = Ui.text(MainActivity.this, isBound ? "已绑定 ✓" : "＋ 绑定", 17,
                            isBound ? Ui.OK : 0xFFFFFFFF, true);
                    tag.setPadding(Ui.px(16), Ui.px(9), Ui.px(16), Ui.px(9));
                    tag.setBackground(isBound ? Ui.pill(0x1A34D399, 0x3334D399) : Ui.gradPill(Ui.GRAD_PRIMARY));
                    r.addView(tag);

                    r.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            List<String> qs = quickAppPkgs();
                            if (qs.contains(cur.pkg)) {
                                qs.remove(cur.pkg);
                                toast("已解绑「" + cur.label + "」");
                            } else {
                                qs.add(cur.pkg);
                                toast("已绑定「" + cur.label + "」");
                            }
                            setQuickApps(qs);
                            if (quickPickerRefresh != null) quickPickerRefresh.run();
                        }
                    });
                    rows.addView(r, new LinearLayout.LayoutParams(-1, -2));
                    rows.addView(thinLine());
                }
            }
        };
        quickPickerRefresh = refresh;

        sysToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSystem = !showSystem;
                refresh.run();
            }
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchKey = s == null ? "" : s.toString().trim();
                refresh.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });

        refresh.run();
        if (!appsLoaded) loadApps(null);
        dlg.show();
        box.setAlpha(0f);
        box.setTranslationY(Ui.px(26));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(250)
                .setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    // ═════════ M17 · 内存清理：实时占用 / 扫描 / 一键清 / 结果清单 ═════════

    /** 三个大号数值块（已用 / 可用 / 总量），字号放大到一眼能看清 */
    // 环形总览 / 内存分析 / 工具网格 的即时引用
    private MemRing memRing;
    private TextView memRingPct;
    private TextView memRingSub;
    private TextView memTotalTx;
    private TextView memThisTx;
    /** v1.9.235：中间第三个球「可用内存」（环 + 两个数） */
    private TextView memAvailTx;
    private TextView memAvailSubTx;
    private MemRing memAvailRing;
    /** v1.9.233：「本次清理」只认这一次开机里真清过没有，-1=还没清，避免一直显示上次残留的旧数字 */
    private int sessionCleanApps = -1;
    /** v1.9.233：胶囊下面那行小字，写「每 30 秒自动刷新 · 时刻」，让用户看得见数字确实在动 */
    private TextView memTickTx;
    /** v1.9.224：内存占用卡最右那块「赤兔自启 · 本机占用」，读自己进程的 PSS */
    private TextView memSelfTx;
    private TextView memSelfSubTx;
    /** v1.9.237：本机独占多少，放到球下面（圈里改成「占已用百分之几」） */
    private TextView memSelfOwnTx;
    /** v1.9.232：本机占用也做成和左边同款的环 */
    private MemRing memSelfRing;
    /** v1.9.229：这两张卡平时不挂在页面上，只在工具菜单里弹出来 */
    private LinearLayout appsCardRef;
    private LinearLayout spaceCardRef;
    /** v1.9.225：本机 PSS 走列表同一个来源，免得卡片右边和列表那一行对不上 */
    private long memSelfPssKb;
    private TextView memCapTx;
    private TextView memUsedCell;
    private TextView memRunCell;
    private TextView memCandCell;
    private TextView memCacheCell;
    private TextView memResultTx;
    private TextView memDetailLink;
    private ToggleView memBootToggle;
    /** 「当前内存占用」卡：四个水位值 + 逐应用列表 */
    private TextView memAppUsed;
    private TextView memAppAvail;
    private TextView memAppCached;
    private TextView memAppSwap;
    private TextView memAppNote;
    private LinearLayout memAppList;
    /** v1.9.222：收起时只藏这一块（其它应用的标题 + 行 + 看全部） */
    private LinearLayout memOthersBox;
    /** 「运行中的应用」整卡收起：收起时只留标题行，下面的水位/列表全藏起来 */
    private LinearLayout memAppBody;
    private TextView memAppFold;
    private TextView memAppKillAll;
    private TextView memAppReread;
    /** 逐应用读取正在跑，避免 3 秒一刷叠了好几层线程 */
    private volatile boolean memAppsBusy;
    /** 内存页「运行中的应用」是否展开了全部进程（默认只列前 15 个） */
    private boolean memShowAll;
    /** 「应用占用空间」：排序状态 + 一次读到的全量数据（点表头只重排，不重扫） */
    private LinearLayout appStatList;
    private TextView appStatNote;
    private TextView[] appStatHeadCells;
    private List<AppStats.App> appStatsCache;
    private int appSortCol = 3;
    private boolean appSortDesc = true;
    private boolean appStatsNoPerm;
    private volatile boolean appStatsBusy;
    /** 自身缓存目录大小（字节），-1 = 还没算过 */
    private long cacheSizeBytes = -1;
    /** 最近一次扫描/清理的明细与统计，供「查看明细」用 */
    private List<MemCleaner.Entry> lastMemDetail;
    private MemCleaner.Result lastMemResult;

    /** MB 显示：过了 1024 就换 GB，免得车机上出现 3932 MB 这种长数字 */
    private static String fmtMb(long mb) {
        if (mb >= 1024) return String.format(Locale.US, "%.1f GB", mb / 1024f);
        return mb + " MB";
    }

    /**
     * 环形内存表：底环 + 紫粉渐变进度弧 + 弧头亮点；中心的百分比数字由外层 TextView 叠上去。
     * 只画一条弧，比进度条一眼有量，也不吃性能（3 秒才 invalidate 一次）。
     */
    static class MemRing extends View {
        private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pArc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private Shader sweep;
        private float pct = 0f;
        /** 环线宽（dp）；左边大环 13，右边本机小环用 9，缩小时不至于糊成一圈 */
        private int strokeDp = 13;

        MemRing(Context c) {
            super(c);
            pBg.setStyle(Paint.Style.STROKE);
            pBg.setStrokeCap(Paint.Cap.ROUND);
            pBg.setColor(0x38FFFFFF);
            pArc.setStyle(Paint.Style.STROKE);
            pArc.setStrokeCap(Paint.Cap.ROUND);
            pDot.setStyle(Paint.Style.FILL);
        }

        void setPct(float v) {
            pct = Math.max(0f, Math.min(100f, v));
            invalidate();
        }

        /** v1.9.232：小环用细一点的线，跟大环同款但看着不笨 */
        void setStrokeDp(int v) {
            strokeDp = v;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            // 斜向线性渐变，不用 SweepGradient：环形首尾相接的地方会留一道色差接缝
            sweep = new LinearGradient(0, 0, 0, h,
                    new int[]{0xFF7A5BE0, 0xFFA855F7, 0xFFE070A8}, null, Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float sw = Ui.px(strokeDp);
            float pad = sw / 2f + Ui.px(2);
            oval.set(pad, pad, getWidth() - pad, getHeight() - pad);
            pBg.setStrokeWidth(sw);
            pArc.setStrokeWidth(sw);
            canvas.drawArc(oval, 0, 360, false, pBg);
            if (pct <= 0f || sweep == null) return;
            pArc.setShader(sweep);
            canvas.drawArc(oval, -90, 360 * pct / 100f, false, pArc);
            // 弧头亮点：外面一圈淡的做辉光，里面一个实心点
            double ang = Math.toRadians(-90 + 360 * pct / 100f);
            float r = oval.width() / 2f;
            float cx = getWidth() / 2f + (float) (r * Math.cos(ang));
            float cy = getHeight() / 2f + (float) (r * Math.sin(ang));
            pDot.setColor(0x33FFFFFF);
            canvas.drawCircle(cx, cy, sw * 1.35f, pDot);
            pDot.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, sw * 0.5f, pDot);
        }
    }

    private LinearLayout.LayoutParams spaced(float w) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, w);
        p.leftMargin = Ui.px(12);
        return p;
    }

    /** v1.9.234：中间那两个数字也套个圆圈，跟左右两个环一个调性（纯描边圆容器，不代表进度，不会谎报比例） */
    private FrameLayout statCircle(TextView v, int diaDp) {
        FrameLayout box = new FrameLayout(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0x0DFFFFFF);
        d.setStroke(Ui.px(3), 0x55B39DFF);
        box.setBackground(d);
        v.setGravity(Gravity.CENTER);
        box.addView(v, new FrameLayout.LayoutParams(-1, -1));
        box.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(diaDp), Ui.px(diaDp)));
        return box;
    }

    /** 分析三格里的一格 */
    private LinearLayout anaCell(String label, int idx, int color) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(Ui.bgStroke(0x14FFFFFF, 16, Ui.LINE, 1));
        b.setPadding(Ui.px(16), Ui.px(14), Ui.px(16), Ui.px(14));
        b.addView(Ui.text(this, label, 20, Ui.TEXT_SUB, false));
        TextView v = idx == 2 ? Ui.text(this, "待扫描", 22, Ui.TEXT_SUB, true) : Ui.text(this, "--", 26, color, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
        vlp.topMargin = Ui.px(7);
        b.addView(v, vlp);
        if (idx == 0) memUsedCell = v;
        else if (idx == 1) memRunCell = v;
        else memCandCell = v;
        return b;
    }

    /** 工具网格里的一格：图标 + 名称 + 一行副标题（副标题打了 tag，方便后面改字） */
    private LinearLayout toolCell(String icon, String label, String sub, int subColor, View.OnClickListener click) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        b.setBackground(Ui.bgStroke(0x14FFFFFF, 18, Ui.LINE, 1));
        b.setPadding(Ui.px(10), Ui.px(14), Ui.px(10), Ui.px(14));
        TextView ic = Ui.text(this, icon, 26, 0xFFB39DFF, true);
        ic.setGravity(Gravity.CENTER);
        b.addView(ic);
        TextView lb = Ui.text(this, label, 22, Ui.TEXT, true);
        lb.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
        lblLp.topMargin = Ui.px(9);
        b.addView(lb, lblLp);
        if (sub != null) {
            TextView s = Ui.text(this, sub, 18, subColor, false);
            s.setTag("sub");
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams toolSubLp = new LinearLayout.LayoutParams(-2, -2);
            toolSubLp.topMargin = Ui.px(5);
            b.addView(s, toolSubLp);
        }
        if (click != null) {
            b.setOnClickListener(click);
            Ui.press(b);
        }
        return b;
    }

    /** v1.9.229：把一张整卡提到弹层里看——平时不建、不挂在页面上，点开才建、才去读 */
    private void showCardSheet(String title, final boolean apps) {
        if (overlayHost == null) return;
        LinearLayout built = apps ? appsCardRef : spaceCardRef;
        if (built == null) {
            built = apps ? buildMemAppsCard() : buildAppSpaceCard();
            if (apps) appsCardRef = built;
            else spaceCardRef = built;
        }
        final LinearLayout card = built;
        final FrameLayout veil = new FrameLayout(this);
        veil.setBackgroundColor(0xE6101018);
        veil.setClickable(true);
        veil.setFocusable(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, Ui.LINE_PURPLE, 1));
        box.setPadding(Ui.px(24), Ui.px(18), Ui.px(24), Ui.px(16));

        LinearLayout h = Ui.row(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(Ui.text(this, title, 30, Ui.TEXT, true), Ui.lpw(1f, -2));
        TextView close = Ui.text(this, "关闭", 19, 0xFFB39DFF, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.px(16), Ui.px(6), Ui.px(16), Ui.px(6));
        close.setBackground(Ui.pill(0x22B39DFF, 0x55B39DFF));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ((android.view.ViewGroup) card.getParent()).removeView(card);
                } catch (Throwable ignore) {
                }
                try {
                    overlayHost.removeView(veil);
                } catch (Throwable ignore) {
                }
                // v1.9.229：关掉就把明细行拆了，卡壳留着下次复用，行 View 不再占着
                try {
                    if (apps) {
                        if (memAppList != null) memAppList.removeAllViews();
                        memOthersBox = null;
                    } else if (appStatsHost != null) {
                        appStatsHost.removeAllViews();
                        appStatList = null;
                    }
                } catch (Throwable ignore) {
                }
                // v1.9.231：关了就把这轮列表占的堆收回来，不然打开一次弹层会一直挂着十几兆
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Thread.sleep(250);
                            Runtime.getRuntime().gc();
                            System.runFinalization();
                        } catch (Throwable ignore) {
                        }
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (currentTab == 1) refreshMem();
                            }
                        });
                    }
                }, "sheet-gc").start();
                refreshMem();
            }
        });
        Ui.press(close);
        h.addView(close);
        box.addView(h);
        box.addView(Ui.divider(this));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);

        // 同一张卡只能有一个父容器，先摘下来再挂进弹层
        try {
            ((android.view.ViewGroup) card.getParent()).removeView(card);
        } catch (Throwable ignore) {
        }
        card.setBackground(null);
        card.setPadding(0, Ui.px(10), 0, 0);
        // 弹层外面已经有标题了，卡里那行标题/收起就别重复
        View ct = card.findViewWithTag("cardtitle");
        if (ct != null) ct.setVisibility(View.INVISIBLE);
        View tg = card.findViewWithTag("toggle");
        if (tg != null) tg.setVisibility(View.GONE);
        View fd = card.findViewWithTag("fold");
        if (fd != null) fd.setVisibility(View.GONE);
        sv.addView(card, new android.widget.FrameLayout.LayoutParams(-1, -2));
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        int cw = Math.min(Ui.px(960), (int) (Ui.screenW * 0.88f));
        int chh = (int) (Ui.screenH * 0.9f);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cw, chh);
        cp.gravity = Gravity.CENTER;
        veil.addView(box, cp);
        overlayHost.addView(veil, new FrameLayout.LayoutParams(-1, -1));

        if (apps) {
            // 弹出来就是要看全的，强制展开
            cfg.memAppsFolded = false;
            applyMemAppFold();
            refreshMem();
            refreshMemApps();
        } else {
            appStatsOpen = true;
            if (appStatToggle != null) appStatToggle.setText("收起");
            renderAppStatsBody();
        }
    }

    /** v1.9.229：第一次点开工具菜单时才建这张「运行中的应用」卡 */
    private LinearLayout buildMemAppsCard() {
        LinearLayout cApps = Ui.card(this, LinearLayout.VERTICAL);

        LinearLayout ah = Ui.row(this);
        ah.setGravity(Gravity.CENTER_VERTICAL);
        TextView aTitle = Ui.text(this, "运行中的应用", 26, Ui.TEXT, true);
        aTitle.setTag("cardtitle");
        ah.addView(aTitle, Ui.lpw(1f, -2));

        memAppReread = Ui.text(this, "↻", 23, 0xFFB39DFF, true);
        memAppReread.setGravity(Gravity.CENTER);
        memAppReread.setPadding(Ui.px(18), Ui.px(2), Ui.px(18), Ui.px(2));
        memAppReread.setBackground(Ui.pill(0x22B39DFF, 0x55B39DFF));
        LinearLayout.LayoutParams reLp = new LinearLayout.LayoutParams(-2, -2);
        reLp.leftMargin = Ui.px(6);
        memAppReread.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshMem();
                refreshMemApps();
            }
        });
        Ui.press(memAppReread);
        ah.addView(memAppReread, reLp);

        memAppKillAll = Ui.text(this, "全部结束", 19, 0xFFF87171, true);
        memAppKillAll.setGravity(Gravity.CENTER);
        memAppKillAll.setPadding(Ui.px(14), Ui.px(5), Ui.px(14), Ui.px(5));
        memAppKillAll.setBackground(Ui.pill(0x1AF87171, 0x3DF87171));
        LinearLayout.LayoutParams kalp = new LinearLayout.LayoutParams(-2, -2);
        kalp.leftMargin = Ui.px(8);
        memAppKillAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                killRunningApps(null);
            }
        });
        Ui.press(memAppKillAll);
        ah.addView(memAppKillAll, kalp);

        memAppFold = Ui.text(this, cfg.memAppsFolded ? "展开" : "收起", 19, 0xFFB39DFF, true);
        memAppFold.setGravity(Gravity.CENTER);
        memAppFold.setPadding(Ui.px(14), Ui.px(5), Ui.px(14), Ui.px(5));
        memAppFold.setBackground(Ui.pill(0x22B39DFF, 0x55B39DFF));
        memAppFold.setTag("fold");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
        flp.leftMargin = Ui.px(8);
        memAppFold.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMemAppFolded(!cfg.memAppsFolded);
            }
        });
        Ui.press(memAppFold);
        ah.addView(memAppFold, flp);

        cApps.addView(ah);

        memAppBody = new LinearLayout(this);
        memAppBody.setOrientation(LinearLayout.VERTICAL);
        memAppBody.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        cApps.addView(memAppBody);

        TextView asub = Ui.text(this, "其他应用此刻各吃多少 · 点 ↻ 重读", 21, Ui.TEXT_SUB, false);
        Ui.marginTop(asub, 6);
        memAppBody.addView(asub);

        LinearLayout sumRow = Ui.row(this);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(-1, -2);
        sumLp.topMargin = Ui.px(14);
        sumRow.setLayoutParams(sumLp);
        LinearLayout s1 = memSumCell("已用", 0xFFF472B6);
        memAppUsed = (TextView) s1.findViewWithTag("v");
        sumRow.addView(s1, Ui.lpw(1f, -2));
        LinearLayout s2 = memSumCell("可用", Ui.OK);
        memAppAvail = (TextView) s2.findViewWithTag("v");
        sumRow.addView(s2, spaced(1f));
        LinearLayout s3 = memSumCell("缓存", 0xFF7DD3FC);
        memAppCached = (TextView) s3.findViewWithTag("v");
        sumRow.addView(s3, spaced(1f));
        LinearLayout s4 = memSumCell("交换", 0xFFB39DFF);
        memAppSwap = (TextView) s4.findViewWithTag("v");
        sumRow.addView(s4, spaced(1f));
        memAppBody.addView(sumRow);

        memAppList = new LinearLayout(this);
        memAppList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(-1, -2);
        listLp.topMargin = Ui.px(10);
        memAppList.setLayoutParams(listLp);
        memAppBody.addView(memAppList);

        memAppNote = Ui.text(this, "正在读…", 19, Ui.TEXT_SUB, false);
        Ui.marginTop(memAppNote, 8);
        memAppBody.addView(memAppNote);

        applyMemAppFold();
        return cApps;
    }

    /** v1.9.229：第一次点开工具菜单时才建这张「应用占用空间」卡 */
    private LinearLayout buildAppSpaceCard() {
        LinearLayout cSpace = Ui.card(this, LinearLayout.VERTICAL);

        LinearLayout ch = Ui.row(this);
        ch.setGravity(Gravity.CENTER_VERTICAL);
        TextView spTitle = Ui.text(this, "应用占用空间", 26, Ui.TEXT, true);
        spTitle.setTag("cardtitle");
        ch.addView(spTitle, Ui.lpw(1f, -2));
        appStatToggle = Ui.text(this, appStatsOpen ? "收起" : "展开 ›", 19, 0xFFB39DFF, true);
        appStatToggle.setBackground(Ui.pill(0x22B39DFF, 0x55B39DFF));
        appStatToggle.setPadding(Ui.px(14), Ui.px(6), Ui.px(14), Ui.px(6));
        appStatToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                appStatsOpen = !appStatsOpen;
                if (appStatsOpen) appStatsCache = null;
                renderAppStatsBody();
            }
        });
        appStatToggle.setTag("toggle");
        ch.addView(appStatToggle);
        cSpace.addView(ch);

        appStatSub = Ui.text(this, "", 21, Ui.TEXT_SUB, false);
        Ui.marginTop(appStatSub, 6);
        cSpace.addView(appStatSub);

        appStatsHost = new LinearLayout(this);
        appStatsHost.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(-1, -2);
        ahLp.topMargin = Ui.px(12);
        appStatsHost.setLayoutParams(ahLp);
        cSpace.addView(appStatsHost);
        renderAppStatsBody();
        return cSpace;
    }

    /** v1.9.228：常用工具选择框——选一个执行，点完自动关 */
    private void showMemTools() {
        if (overlayHost == null) return;
        final FrameLayout veil = new FrameLayout(this);
        veil.setBackgroundColor(0xE6000000);
        veil.setClickable(true);
        veil.setFocusable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.bgStroke(Ui.DIALOG, 26, Ui.LINE_PURPLE, 1));
        card.setPadding(Ui.px(28), Ui.px(22), Ui.px(28), Ui.px(18));

        card.addView(Ui.text(this, "常用工具", 32, Ui.TEXT, true));
        TextView sub = Ui.text(this, "选一个直接执行，点完自动关", 20, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 6);
        card.addView(sub);
        card.addView(Ui.divider(this));

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        card.addView(list);

        list.addView(memToolItem(veil, "▣", "运行中的应用", "谁在吃内存，点开才扫一遍", new Runnable() {
            @Override
            public void run() {
                showCardSheet("运行中的应用", true);
            }
        }));
        list.addView(memToolItem(veil, "◍", "应用占用空间", "哪个 App 占盘多，点开才算", new Runnable() {
            @Override
            public void run() {
                showCardSheet("应用占用空间", false);
            }
        }));
        list.addView(memToolItem(veil, "✧", "深度清理", "连清两轮后台 + 清自己的缓存", new Runnable() {
            @Override
            public void run() {
                runDeepClean();
            }
        }));
        // v1.9.236：「扫描后台 / 启动清理 / 清理设置」这三项页面上本来就有入口
        // （下面「扫描后台明细」按钮、开机自动清理卡、卡里的秒数），不再重复塞进菜单
        list.addView(memToolItem(veil, "▤", "本机缓存",
                cacheSizeBytes < 0 ? "清掉赤兔自启自己的缓存" : ("当前 " + fmtSize(cacheSizeBytes) + "，点一下清掉"),
                new Runnable() {
                    @Override
                    public void run() {
                        clearOwnCache();
                    }
                }));
        list.addView(memToolItem(veil, "☰", "清理记录", "去运行日志翻历史", new Runnable() {
            @Override
            public void run() {
                showTab(4);
            }
        }));

        Button close = Ui.button(this, "关闭", false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    overlayHost.removeView(veil);
                } catch (Throwable ignore) {
                }
            }
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = Ui.px(12);
        card.addView(close, cl);

        int cw = Math.min(Ui.px(760), (int) (Ui.screenW * 0.68f));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cw, -2);
        cp.gravity = Gravity.CENTER;
        veil.addView(card, cp);
        overlayHost.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    }

    /** 选择框里的一行：图标 + 名称/说明 + › */
    private View memToolItem(final FrameLayout veil, String icon, String title, String desc, final Runnable action) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.px(8), Ui.px(15), Ui.px(8), Ui.px(15));

        TextView ic = Ui.text(this, icon, 24, 0xFFB39DFF, true);
        ic.setGravity(Gravity.CENTER);
        r.addView(ic, new LinearLayout.LayoutParams(Ui.px(54), -2));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(Ui.text(this, title, 23, Ui.TEXT, false));
        TextView d = Ui.text(this, desc, 18, Ui.TEXT_SUB, false);
        Ui.marginTop(d, 3);
        col.addView(d);
        r.addView(col);
        r.addView(Ui.text(this, "›", 26, 0xFF8E8E9C, false));

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    overlayHost.removeView(veil);
                } catch (Throwable ignore) {
                }
                action.run();
            }
        });
        Ui.press(r);
        return r;
    }

    private LinearLayout buildMemPage() {
        LinearLayout page = page();

        // ① 环形总览：左侧进度环，右侧累计/本次/可用
        LinearLayout c1 = Ui.cardAccent(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout headRow = Ui.row(this);
        LinearLayout hl = new LinearLayout(this);
        hl.setOrientation(LinearLayout.VERTICAL);
        hl.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        hl.addView(Ui.text(this, "内存占用", 30, Ui.TEXT, true));
        TextView hsub = Ui.text(this, "每 30 秒轻刷一次 · 点 ↻ 立即重读", 22, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams hSubLp = new LinearLayout.LayoutParams(-2, -2);
        hSubLp.topMargin = Ui.px(6);
        hl.addView(hsub, hSubLp);
        headRow.addView(hl);
        c1.addView(headRow);

        LinearLayout body = Ui.row(this);
        body.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.px(18);
        body.setLayoutParams(blp);

        int dia = Ui.px(176);
        // v1.9.235：整机占用这个球下面挂一行「累计清理」，跟中球、右球凑成三个球
        LinearLayout leftWrap = new LinearLayout(this);
        leftWrap.setOrientation(LinearLayout.VERTICAL);
        leftWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout ringBox = new FrameLayout(this);
        leftWrap.addView(ringBox, new LinearLayout.LayoutParams(dia, dia));
        memRing = new MemRing(this);
        ringBox.addView(memRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout ringTxt = new LinearLayout(this);
        ringTxt.setOrientation(LinearLayout.VERTICAL);
        ringTxt.setGravity(Gravity.CENTER);
        ringBox.addView(ringTxt, new FrameLayout.LayoutParams(-1, -1));
        memRingPct = Ui.text(this, "--", 52, Ui.TEXT, true);
        memRingPct.setGravity(Gravity.CENTER);
        ringTxt.addView(memRingPct, new LinearLayout.LayoutParams(-1, -2));
        memRingSub = Ui.text(this, "已用", 19, Ui.TEXT_SUB, false);
        memRingSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ringSubLp = new LinearLayout.LayoutParams(-1, -2);
        ringSubLp.topMargin = Ui.px(8);
        ringTxt.addView(memRingSub, ringSubLp);

        // v1.9.235：整机球下面挂一行「累计清理」
        memTotalTx = Ui.text(this, "累计清理 0 次", 18, Ui.TEXT_SUB, false);
        memTotalTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams totalLp = new LinearLayout.LayoutParams(-2, -2);
        totalLp.topMargin = Ui.px(10);
        leftWrap.addView(memTotalTx, totalLp);
        body.addView(leftWrap);

        // v1.9.235：中间就放一个「可用内存」球，里面是可用 / 总量，跟左右同尺寸同线宽；
        // 原来的「累计/本次」两个小圈撤了——累计挪到左边球下，本次清理结果在下面「一键清理」卡里
        LinearLayout midWrap = new LinearLayout(this);
        midWrap.setOrientation(LinearLayout.VERTICAL);
        midWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, -2, 1f);
        midLp.leftMargin = Ui.px(20);
        midLp.rightMargin = Ui.px(20);
        midWrap.setLayoutParams(midLp);

        FrameLayout availBox = new FrameLayout(this);
        midWrap.addView(availBox, new LinearLayout.LayoutParams(dia, dia));
        memAvailRing = new MemRing(this);
        availBox.addView(memAvailRing, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout availTxt = new LinearLayout(this);
        availTxt.setOrientation(LinearLayout.VERTICAL);
        availTxt.setGravity(Gravity.CENTER);
        availBox.addView(availTxt, new FrameLayout.LayoutParams(-1, -1));

        TextView lbAvail = Ui.text(this, "可用", 17, Ui.TEXT_SUB, false);
        lbAvail.setGravity(Gravity.CENTER);
        availTxt.addView(lbAvail, new LinearLayout.LayoutParams(-1, -2));

        memAvailTx = Ui.text(this, "--", 30, 0xFF5EE0B4, true);
        memAvailTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams availLp = new LinearLayout.LayoutParams(-1, -2);
        availLp.topMargin = Ui.px(4);
        availTxt.addView(memAvailTx, availLp);

        memAvailSubTx = Ui.text(this, "总量 --", 15, 0xFF7A7A8C, false);
        memAvailSubTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams availSubLp = new LinearLayout.LayoutParams(-1, -2);
        availSubLp.topMargin = Ui.px(5);
        availTxt.addView(memAvailSubTx, availSubLp);

        // v1.9.233：这行小字带秒级时间戳，30 秒跳一次，直接证明上面的数在刷新
        memTickTx = Ui.text(this, "每 30 秒刷新 · --:--:--", 15, 0xFF8A8A99, false);
        memTickTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(-2, -2);
        tickLp.topMargin = Ui.px(10);
        midWrap.addView(memTickTx, tickLp);

        body.addView(midWrap);

        // v1.9.232：右边这块改成跟左边一模一样大的环（同尺寸、同线宽、同渐变），
        // 同一基准（都按占总量算），一眼能对上「整机已用 24%」和「自己占 3%」是什么关系
        LinearLayout selfWrap = new LinearLayout(this);
        selfWrap.setOrientation(LinearLayout.VERTICAL);
        selfWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams selfLp = new LinearLayout.LayoutParams(-2, -2);
        selfLp.leftMargin = Ui.px(24);
        selfWrap.setLayoutParams(selfLp);

        selfWrap.addView(Ui.text(this, "赤兔自启", 18, 0xFF9A9AA8, false));

        int selfDia = Ui.px(176);
        FrameLayout selfRingBox = new FrameLayout(this);
        LinearLayout.LayoutParams srbLp = new LinearLayout.LayoutParams(selfDia, selfDia);
        srbLp.topMargin = Ui.px(10);
        selfWrap.addView(selfRingBox, srbLp);

        memSelfRing = new MemRing(this);
        selfRingBox.addView(memSelfRing, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout selfTxt = new LinearLayout(this);
        selfTxt.setOrientation(LinearLayout.VERTICAL);
        selfTxt.setGravity(Gravity.CENTER);
        selfRingBox.addView(selfTxt, new FrameLayout.LayoutParams(-1, -1));

        memSelfTx = Ui.text(this, "-- MB", 30, 0xFFB39DFF, true);
        memSelfTx.setGravity(Gravity.CENTER);
        selfTxt.addView(memSelfTx, new LinearLayout.LayoutParams(-1, -2));

        memSelfSubTx = Ui.text(this, "占已用 --", 18, 0xFF7A7A8C, false);
        memSelfSubTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams selfSubLp = new LinearLayout.LayoutParams(-1, -2);
        selfSubLp.topMargin = Ui.px(6);
        selfTxt.addView(memSelfSubTx, selfSubLp);

        // v1.9.237：本机占总量只有 3%，环上几乎看不见弧，看不懂。
        // 改成占「已用内存」的比例（自己 109 MB / 已用 1.0 GB ≈ 11%），弧看得见，文字也写清楚是哪种口径
        memSelfOwnTx = Ui.text(this, "自己独用 -- MB", 17, 0xFF7A7A8C, false);
        memSelfOwnTx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ownLp = new LinearLayout.LayoutParams(-2, -2);
        ownLp.topMargin = Ui.px(10);
        selfWrap.addView(memSelfOwnTx, ownLp);

        body.addView(selfWrap);

        c1.addView(body);

        // ② 内存分析：已用 / 运行进程 / 可清理
        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(16);
        page.addView(c2, c2lp);

        c2.addView(Ui.text(this, "内存分析", 26, Ui.TEXT, true));
        // v1.9.233：把「可清理」这个数怎么来的说清楚，免得清完还是 15 个让人以为没干活
        TextView anaNote = Ui.text(this, "「可清理」是本机能读到的后台进程数。这台 ROM 不给读进程状态，就按已安装应用估算，清理时是「下发」不是硬杀，所以清完这个数不一定马上变小。",
                19, 0xFF8A8A99, false);
        LinearLayout.LayoutParams anaNoteLp = new LinearLayout.LayoutParams(-1, -2);
        anaNoteLp.topMargin = Ui.px(6);
        c2.addView(anaNote, anaNoteLp);
        LinearLayout ana = Ui.row(this);
        LinearLayout.LayoutParams alap = new LinearLayout.LayoutParams(-1, -2);
        alap.topMargin = Ui.px(14);
        ana.setLayoutParams(alap);
        ana.addView(anaCell("已用内存", 0, Ui.TEXT), Ui.lpw(1f, -2));
        ana.addView(anaCell("可用内存", 1, Ui.OK), spaced(1f));
        LinearLayout candCell = anaCell("可清理", 2, Ui.ACCENT);
        candCell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doScanOnly();
            }
        });
        Ui.press(candCell);
        ana.addView(candCell, spaced(1f));
        c2.addView(ana);

        // v1.9.229：「运行中的应用」「应用占用空间」两块都收进工具菜单了，
        // 第一次点开时才 build（buildMemAppsCard / buildAppSpaceCard），平时一个控件都不建

        // ③ 常用工具：六格，点一下直接干活
        LinearLayout c3 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c3lp = new LinearLayout.LayoutParams(-1, -2);
        c3lp.topMargin = Ui.px(16);
        page.addView(c3, c3lp);

        c3.addView(Ui.text(this, "常用工具", 26, Ui.TEXT, true));
        TextView tsub = Ui.text(this, "页面上没单独摆的工具都收在这里，点一个直接执行", 21, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams toolTipLp = new LinearLayout.LayoutParams(-2, -2);
        toolTipLp.topMargin = Ui.px(6);
        c3.addView(tsub, toolTipLp);

        // v1.9.228：六格不再常驻，收进一个选择框（少铺一堆 View，页面也清爽）
        Button openTools = Ui.button(this, "打开工具菜单", false);
        openTools.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMemTools();
            }
        });
        LinearLayout.LayoutParams otLp = new LinearLayout.LayoutParams(-1, -2);
        otLp.topMargin = Ui.px(14);
        c3.addView(openTools, otLp);

        // v1.9.223：顺序改成 ①内存占用（环形） ②常用工具 ③内存分析 ④运行中的应用 …
        page.removeView(c3);
        c3lp.topMargin = Ui.px(16);
        page.addView(c3, 1, c3lp);
        if (c1.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) c1.getLayoutParams()).topMargin = 0;
        }

        // ④ 一键清理
        LinearLayout c4 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c4lp = new LinearLayout.LayoutParams(-1, -2);
        c4lp.topMargin = Ui.px(16);
        page.addView(c4, c4lp);

        c4.addView(Ui.text(this, "一键清理", 26, Ui.TEXT, true));
        TextView tip = Ui.text(this, "清理后台应用进程并回收页缓存；已加入开机任务的应用、桌面、当前前台应用会自动跳过，不会被误杀。",
                22, 0xFFB9B9C8, false);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(-1, -2);
        tipLp.topMargin = Ui.px(10);
        c4.addView(tip, tipLp);

        memResultTx = Ui.text(this, "● 尚未清理", 22, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams resLp = new LinearLayout.LayoutParams(-1, -2);
        resLp.topMargin = Ui.px(14);
        c4.addView(memResultTx, resLp);

        memDetailLink = Ui.text(this, "查看明细 ›", 22, Ui.CYAN, true);

        memDetailLink.setVisibility(View.GONE);
        memDetailLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMemDetail(lastMemDetail, lastMemResult);
            }
        });
        LinearLayout.LayoutParams detLp = new LinearLayout.LayoutParams(-2, -2);
        detLp.topMargin = Ui.px(10);
        c4.addView(memDetailLink, detLp);

        Button normalBtn = Ui.button(this, "立即清理后台", true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, Ui.px(72));
        nlp.topMargin = Ui.px(14);
        normalBtn.setLayoutParams(nlp);
        normalBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                memResultTx.setText("正在清理…");
                runClean();
            }
        });
        c4.addView(normalBtn);

        LinearLayout scanWrap = Ui.row(this);
        scanWrap.setGravity(Gravity.CENTER);
        TextView scanBtn = Ui.text(this, "扫描后台明细（只看不清）", 21, Ui.TEXT_SUB, false);
        scanBtn.setBackground(Ui.pill(Ui.CARD_2, Ui.LINE));
        scanBtn.setPadding(Ui.px(28), 0, Ui.px(28), 0);
        scanBtn.setMinimumHeight(Ui.px(56));
        scanBtn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(-2, Ui.px(56));
        scanLp.topMargin = Ui.px(14);
        scanBtn.setLayoutParams(scanLp);
        scanWrap.addView(scanBtn);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doScanOnly();
            }
        });
        c4.addView(scanWrap);

        // ⑤ 开机自动清理
        LinearLayout c5 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c5lp = new LinearLayout.LayoutParams(-1, -2);
        c5lp.topMargin = Ui.px(16);
        page.addView(c5, c5lp);
        c5.setTag("bootcard");

        c5.addView(Ui.text(this, "开机自动清理", 26, Ui.TEXT, true));

        LinearLayout r1 = Ui.row(this);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(-1, -2);
        r1lp.topMargin = Ui.px(14);
        r1.setLayoutParams(r1lp);
        LinearLayout t1 = new LinearLayout(this);
        t1.setOrientation(LinearLayout.VERTICAL);
        t1.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        t1.addView(Ui.text(this, "每次开机自动清理一次", 24, Ui.TEXT, false));
        TextView d1 = Ui.text(this, "在所有启动项拉起完成后执行，避免把刚启动的导航/音乐清掉", 21, 0xFFB9B9C8, false);
        LinearLayout.LayoutParams d1Lp = new LinearLayout.LayoutParams(-2, -2);
        d1Lp.topMargin = Ui.px(6);
        t1.addView(d1, d1Lp);
        r1.addView(t1);
        memBootToggle = makeToggle(cfg.memCleanOnBoot);
        memBootToggle.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                cfg.memCleanOnBoot = isChecked;
                save();
                syncBootCells();
                toast(isChecked ? "开机自动清理已开启" : "开机自动清理已关闭");
            }
        });
        r1.addView(memBootToggle);
        c5.addView(r1);

        c5.addView(Ui.divider(this));

        c5.addView(sliderRow("清理前等待", "启动项都拉起后，再等这几秒才开始清（0 ~ 30 秒）", 0, 30, cfg.memCleanDelaySec, "秒", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.memCleanDelaySec = v;
                save();
                // 网格那格的副标题也得跟着变，不然拖完滑杆两处数字对不上
                View c = content == null ? null : content.findViewWithTag("setcell");
                if (c instanceof ViewGroup) {
                    View sb = ((ViewGroup) c).findViewWithTag("sub");
                    if (sb instanceof TextView) ((TextView) sb).setText("开机清理 " + v + " 秒");
                }
            }
        }));

        // ⑥ 清理白名单：全盘扫描时点名放过哪些应用
        LinearLayout c6 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c6lp = new LinearLayout.LayoutParams(-1, -2);
        c6lp.topMargin = Ui.px(16);
        page.addView(c6, c6lp);
        c6.addView(Ui.text(this, "清理白名单", 26, Ui.TEXT, true));

        LinearLayout wRow = Ui.row(this);
        wRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams wRowLp = new LinearLayout.LayoutParams(-1, -2);
        wRowLp.topMargin = Ui.px(12);
        wRow.setLayoutParams(wRowLp);

        LinearLayout wCol = new LinearLayout(this);
        wCol.setOrientation(LinearLayout.VERTICAL);
        wCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        wCol.addView(Ui.text(this, "全盘扫描到也不会动它们", 23, Ui.TEXT, false));
        TextView wSub = Ui.text(this, "", 21, 0xFFB9B9C8, false);
        wSub.setTag("whitesub");
        LinearLayout.LayoutParams wSubLp = new LinearLayout.LayoutParams(-2, -2);
        wSubLp.topMargin = Ui.px(6);
        wCol.addView(wSub, wSubLp);
        wRow.addView(wCol);

        TextView wBtn = Ui.text(this, "管理", 22, 0xFFE9DDFF, true);
        wBtn.setGravity(Gravity.CENTER);
        wBtn.setPadding(Ui.px(24), Ui.px(10), Ui.px(24), Ui.px(10));
        wBtn.setBackground(Ui.bgStroke(0x2EB39DFF, 999, 0x55B39DFF, 1));
        wBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showWhiteList();
            }
        });
        Ui.press(wBtn);
        wRow.addView(wBtn);
        c6.addView(wRow);

        // 首次渲染 + 定时刷新
        MemCleaner.ensureWhiteInit(this);
        // 老版本把系统件也塞进了白名单，这里剔一次，白名单只剩真正装上的应用
        MemCleaner.purgeSystemWhite(this);
        // ensureWhiteInit 写的是另一份 Config，这里重新读一次，界面上才会立刻显示「已保护 N 个」
        cfg = Config.load(this);
        refreshMem();
        refreshMemApps();
        // 应用占用空间：展开着才定时刷，15 秒一次；折叠时一次都不扫
        appLoopR = new Runnable() {
            @Override
            public void run() {
                if (currentTab != 1 || screenOff || !appStatsOpen) return;
                if (appStatList == null || appStatList.getParent() == null) return;
                refreshAppStats(true);
                ui.postDelayed(this, 15000);
            }
        };
        if (appStatsOpen) ui.postDelayed(appLoopR, 15000);
        memLoop = new Runnable() {
            @Override
            public void run() {
                if (currentTab != 1 || screenOff) return;
                if (memRing == null || memRing.getParent() == null) return;
                // v1.9.228：只刷几个轻量数字（/proc/meminfo + 自己 PSS），
                // 应用列表不再每 5 秒重读 dumpsys、重建 15 行 View——那才是内存和 CPU 的大头
                refreshMem();
                ui.postDelayed(this, 30000);
            }
        };
        ui.postDelayed(memLoop, 30000);

        // v1.9.228：进页面先自我回收一轮，把刚才建页面堆出来的临时对象吐掉，数字不至于虚高
        if (memRing != null) {
            memRing.postDelayed(new Runnable() {
                @Override
                public void run() {
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Runtime.getRuntime().gc();
                                System.runFinalization();
                                Thread.sleep(120);
                                Runtime.getRuntime().gc();
                            } catch (Throwable ignore) {
                            }
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (currentTab == 1) refreshMem();
                                }
                            });
                        }
                    }, "mem-self-gc").start();
                }
            }, 3500);
        }

        // v1.9.233：进页面后台静默扫一次，把「可清理」那格从「待扫描」填成真实个数
        // （只读扫描、不弹明细、不清理；点「扫描后台明细」才看得到逐条清单）
        if (memRing != null) {
            memRing.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (currentTab == 1 && memRing != null && memRing.getParent() != null) doScanOnly(false);
                }
            }, 1600);
        }

        return page;
    }

    /** 清理白名单：全盘应用摆一屏，点一行切换「保护中 / 可清理」 */
    private void showWhiteList() {
        if (overlayHost == null) return;

        final FrameLayout veil = new FrameLayout(this);
        veil.setBackgroundColor(0xE6000000);
        veil.setClickable(true);
        veil.setFocusable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.bgStroke(Ui.DIALOG, 26, Ui.LINE_PURPLE, 1));
        card.setPadding(Ui.px(30), Ui.px(24), Ui.px(30), Ui.px(20));

        card.addView(Ui.text(this, "清理白名单", 34, Ui.TEXT, true));
        TextView sub = Ui.text(this, "点一行切换。这里只列你自己装的应用", 20, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 6);
        card.addView(sub);
        card.addView(Ui.divider(this));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        List<MemCleaner.Entry> apps = MemCleaner.allApps(this);
        Set<String> white = cfg.whiteSet();
        TextView tip = Ui.text(this, "共 " + apps.size() + " 个应用 · 已保护 " + white.size() + " 个", 19, Ui.TEXT_SUB, false);
        for (MemCleaner.Entry e : apps) {
            list.addView(whiteRow(e, white.contains(e.pkg), tip, apps.size()));
        }
        if (apps.isEmpty()) list.addView(Ui.text(this, "没有可管理的应用", 22, Ui.TEXT_SUB, false));

        card.addView(Ui.divider(this));
        Ui.marginTop(tip, 10);
        card.addView(tip);

        Button ok = Ui.button(this, "完成", true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    overlayHost.removeView(veil);
                } catch (Throwable ignore) {
                }
                refreshMem();
            }
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(-1, -2);
        okLp.topMargin = Ui.px(12);
        card.addView(ok, okLp);

        int cw = Math.min(Ui.px(880), (int) (Ui.screenW * 0.74f));
        int ch = Math.min(Ui.px(1040), (int) (Ui.screenH * 0.92f));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cw, ch);
        cp.gravity = Gravity.CENTER;
        veil.addView(card, cp);
        overlayHost.addView(veil, new FrameLayout.LayoutParams(-1, -1));
    }

    /** 白名单里的一行：应用名 + 包名，右侧胶囊显示当前状态，点整行切换 */
    private View whiteRow(final MemCleaner.Entry e, boolean on, final TextView tip, final int total) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.px(4), Ui.px(11), Ui.px(4), Ui.px(11));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(Ui.text(this, e.label, 23, Ui.TEXT, false));
        TextView pk = Ui.text(this, e.pkg + (e.system ? " · 系统" : ""), 18, 0xFF8A8A9B, false);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.topMargin = Ui.px(4);
        col.addView(pk, plp);
        r.addView(col);

        final TextView pill = Ui.text(this, on ? "保护中" : "可清理", 19, on ? Ui.OK : Ui.TEXT_SUB, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(Ui.px(15), Ui.px(7), Ui.px(15), Ui.px(7));
        pill.setBackground(Ui.pill(on ? 0x1F34D399 : 0x14FFFFFF, on ? 0x5534D399 : 0x22FFFFFF));
        r.addView(pill);

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Set<String> w = cfg.whiteSet();
                boolean nowOn = !w.contains(e.pkg);
                if (nowOn) w.add(e.pkg);
                else w.remove(e.pkg);
                StringBuilder sb = new StringBuilder();
                for (String s : w) {
                    if (sb.length() > 0) sb.append((char) 44);
                    sb.append(s);
                }
                cfg.cleanWhite = sb.toString();
                cfg.cleanWhiteInit = true;
                save();
                pill.setText(nowOn ? "保护中" : "可清理");
                pill.setTextColor(nowOn ? Ui.OK : Ui.TEXT_SUB);
                pill.setBackground(Ui.pill(nowOn ? 0x1F34D399 : 0x14FFFFFF,
                        nowOn ? 0x5534D399 : 0x22FFFFFF));
                // 底部计数和主卡片副标题都得跟着变，否则说的和看到的不一致
                if (tip != null) tip.setText("共 " + total + " 个应用 · 已保护 " + w.size() + " 个");
                View ws = content == null ? null : content.findViewWithTag("whitesub");
                if (ws instanceof TextView) {
                    ((TextView) ws).setText(w.size() > 0
                            ? ("已保护 " + w.size() + " 个应用，其余全盘照清")
                            : "白名单是空的，全盘扫到的都会清");
                }
            }
        });
        Ui.press(r);
        return r;
    }

    /** 「清理设置」格：秒数就在本页下面的开机清理卡里，滚过去而不是跳去高级设置 */
    private void scrollToBootCard() {
        if (content == null || contentSv == null) return;
        final View card = content.findViewWithTag("bootcard");
        if (card == null) return;
        contentSv.postDelayed(new Runnable() {
            @Override
            public void run() {
                contentSv.smoothScrollTo(0, Math.max(0, offsetInScroll(card) - Ui.px(18)));
            }
        }, 60);
    }

    /** 启动清理那格的副标题跟着开关走，避免网格和下面卡片说的不一样 */
    private void syncBootCells() {
        if (content == null) return;
        View bootCell = content.findViewWithTag("bootcell");
        if (bootCell instanceof ViewGroup) {
            View sub = ((ViewGroup) bootCell).findViewWithTag("sub");
            if (sub instanceof TextView) {
                ((TextView) sub).setText(cfg.memCleanOnBoot ? "已开启" : "已关闭");
                ((TextView) sub).setTextColor(cfg.memCleanOnBoot ? 0xFF34D399 : Ui.TEXT_SUB);
            }
        }
    }

    private void refreshMem() {
        try {
            MemCleaner.Stat s = MemCleaner.stat(this);
            if (memRing != null) memRing.setPct(s.usedPct);
            if (memRingPct != null) memRingPct.setText(s.usedPct + "%");
            if (memRingSub != null) memRingSub.setText("已用 " + fmtMb(s.usedMb()));
            if (memTotalTx != null) memTotalTx.setText("累计清理 " + (cfg.memCleanCount > 0 ? cfg.memCleanCount : 0) + " 次");
            if (memThisTx != null) memThisTx.setText(sessionCleanApps >= 0 ? (sessionCleanApps + " 个") : "待清");
            View ws = content == null ? null : content.findViewWithTag("whitesub");
            if (ws instanceof TextView) {
                int wn = cfg.whiteSet().size();
                ((TextView) ws).setText(wn > 0 ? ("已保护 " + wn + " 个应用，其余全盘照清")
                        : "白名单是空的，全盘扫到的都会清");
            }
            // v1.9.235：中球——可用 / 总量，环按「可用占总量的比例」走
            if (memAvailTx != null) memAvailTx.setText(fmtMb(s.availMb));
            if (memAvailSubTx != null) memAvailSubTx.setText("总量 " + fmtMb(s.totalMb));
            if (memAvailRing != null && s.totalMb > 0) memAvailRing.setPct(s.availMb * 100f / s.totalMb);
            if (memCapTx != null) memCapTx.setText("可用 " + fmtMb(s.availMb) + " · 总量 " + fmtMb(s.totalMb));
            if (memTickTx != null) {
                memTickTx.setText("每 30 秒刷新 · "
                        + android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()));
            }
            // v1.9.224：本机（赤兔自启）自己吃多少——优先用列表同一份 PSS，读不到再用自己进程兜底
            // v1.9.228：改成实时读自己进程（便宜），不再沿用列表里那份可能过时的 PSS
            if (memSelfTx != null) {
                long kb = selfPssKb();
                if (kb <= 0) kb = memSelfPssKb;
                long selfMb = kb / 1024;
                long usedMb = s.usedMb();
                memSelfTx.setText(fmtMb(selfMb));
                // v1.9.237：环改成「自己占已用内存的比例」。按占总量算只有 3%，弧短到看不出，
                // 用户看到的就是顶上一个小点；按已用算通常 8~12%，一眼能看见，圈里也写清「占已用 x%」
                float p = usedMb > 0 ? (selfMb * 100f / usedMb) : 0f;
                if (memSelfRing != null) memSelfRing.setPct(p);
                if (memSelfSubTx != null) memSelfSubTx.setText("占已用 " + Math.round(p) + "%");
                if (memSelfOwnTx != null) {
                    long pkb = selfPrivateKb();
                    memSelfOwnTx.setText(pkb > 0 ? ("自己独用 " + fmtMb(pkb / 1024)) : "自己独用 --");
                }
            }
            if (memUsedCell != null) memUsedCell.setText(fmtMb(s.usedMb()));
            if (memRunCell != null) memRunCell.setText(fmtMb(s.availMb));
            if (memCacheCell != null && cacheSizeBytes < 0) {
                cacheSizeBytes = dirSize(getCacheDir()) + dirSize(getCodeCacheDir());
                memCacheCell.setText(fmtSize(cacheSizeBytes));
            }
        } catch (Exception e) {
            Logger.e("刷新内存信息失败: " + e);
        }
    }

    /** 「当前内存占用」四个小格之一，数值塞在 tag=v 里，刷新时直接取 */
    private LinearLayout memSumCell(String cap, int color) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(Ui.bgStroke(0x12FFFFFF, 16, Ui.LINE, 1));
        b.setPadding(Ui.px(14), Ui.px(10), Ui.px(14), Ui.px(10));
        b.addView(Ui.text(this, cap, 19, Ui.TEXT_SUB, false));
        TextView v = Ui.text(this, "--", 24, color, true);
        v.setTag("v");
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
        vlp.topMargin = Ui.px(4);
        b.addView(v, vlp);
        return b;
    }

    /** 逐应用的一行：图标 + 应用名（+进程数）+ 右侧内存值 + 占比细条 */
    private View memAppRow(MemApps.Row r, long maxKb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.px(9), 0, Ui.px(9));

        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);

        android.widget.ImageView ic = new android.widget.ImageView(this);
        int sz = Ui.px(42);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(sz, sz);
        icLp.rightMargin = Ui.px(14);
        try {
            ic.setImageDrawable(getPackageManager().getApplicationIcon(r.pkg));
        } catch (Throwable ignore) {
            // 底层进程（zygote、ql_server 之类）没有图标，给个浅色占位，别留空洞
            ic.setBackground(Ui.pill(0x1AFFFFFF, 0x2EFFFFFF));
        }
        top.addView(ic, icLp);

        boolean sys = false;
        try {
            sys = (getPackageManager().getApplicationInfo(r.pkg, 0).flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable ignore) {
        }

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        nameCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        int nameColor = r.self ? 0xFFE9DDFF : (sys ? 0xFFEBC98A : 0xFF8FD8F2);
        nameCol.addView(Ui.text(this, r.label, 23, nameColor, true));
        String sub = r.proc == null ? r.pkg : r.proc;
        if (r.procs > 1) sub = sub + " · " + r.procs + " 个进程";
        TextView sb = Ui.text(this, sub, 17, 0xFF8A8A9B, false);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-2, -2);
        sbLp.topMargin = Ui.px(3);
        nameCol.addView(sb, sbLp);
        top.addView(nameCol);

        boolean has = r.pssKb > 0;
        int valColor;
        if (!has) valColor = 0xFF6E6E80;
        else if (r.self) valColor = 0xFFE9DDFF;
        else if (r.pssKb >= 102400) valColor = 0xFFF5A97F;
        else if (r.pssKb >= 51200) valColor = 0xFFC9B8FF;
        else valColor = 0xFF7DD3FC;

        TextView val = Ui.text(this, has ? fmtMb(r.pssKb / 1024) : "—", 24, valColor, true);
        top.addView(val);

        // 右边直接给「结束」：走 am force-stop，自己那一行不给按（杀自己会闪退）
        boolean mine = r.self || getPackageName().equals(r.pkg);
        TextView end = Ui.text(this, mine ? "自己" : "结束", 17,
                mine ? 0xFF6E6E80 : 0xFFF87171, true);
        end.setGravity(Gravity.CENTER);
        end.setPadding(Ui.px(13), Ui.px(6), Ui.px(13), Ui.px(6));
        end.setBackground(mine ? Ui.pill(0x0CFFFFFF, 0x1AFFFFFF) : Ui.pill(0x1AF87171, 0x3DF87171));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
        elp.leftMargin = Ui.px(12);
        if (!mine) {
            end.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    killRunningApps(r.pkg);
                }
            });
            Ui.press(end);
        }
        top.addView(end, elp);
        box.addView(top);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.pill(0x12FFFFFF, 0));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.px(6));
        blp.topMargin = Ui.px(7);
        blp.leftMargin = Ui.px(56);
        bar.setLayoutParams(blp);
        float share = (maxKb <= 0 || !has) ? 0f : Math.max(0.03f, r.pssKb / (float) maxKb);
        if (share > 1f) share = 1f;
        if (share > 0f) {
            View fill = new View(this);
            fill.setBackground(Ui.pill(r.self ? 0xFFE9DDFF : 0xFF7C5CFF, 0));
            bar.addView(fill, new LinearLayout.LayoutParams(0, -1, share));
        }
        View rest = new View(this);
        bar.addView(rest, new LinearLayout.LayoutParams(0, -1, Math.max(0.0001f, 1f - share)));
        box.addView(bar);
        return box;
    }

    private boolean adbKicking = false;

    /** 后台连一次本机 ADB，连上就自动重读全机进程（不打扰用户） */
    private void kickAdb() {
        if (adbKicking || Shell.channel() != Shell.NONE) return;
        adbKicking = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Shell.adbReady(MainActivity.this);
                adbKicking = false;
                if (ok) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshMemApps();
                        }
                    });
                }
            }
        }, "adb-kick").start();
    }

    /** 逐应用内存：后台读一次再回主线程铺行；读不到就照实标「—」，不编数字 */
    /** 「运行中的应用」收起 / 展开：收起时连「全部结束」「↻」也一起藏掉，只留一行标题 */
    private void setMemAppFolded(boolean f) {
        cfg.memAppsFolded = f;
        save();
        applyMemAppFold();
        if (!f) refreshMemApps();
    }

    private void applyMemAppFold() {
        boolean f = cfg.memAppsFolded;
        // v1.9.222：收起只收「其它应用」那一段；本机（赤兔自启）和它下面那排按钮一直留着
        if (memOthersBox != null) memOthersBox.setVisibility(f ? View.GONE : View.VISIBLE);
        if (memAppFold != null) memAppFold.setText(f ? "展开" : "收起");
    }

    private void refreshMemApps() {        if (memAppList == null || memAppList.getParent() == null) return;
        // 收起状态下不跟着刷，但首次进页面还得读一次，不然本机那框和「展开」都没东西可挂
        if (cfg.memAppsFolded && memOthersBox != null) return;
        if (memAppsBusy) return;
        memAppsBusy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                MemApps.Detail d;
                try {
                    d = MemApps.read(MainActivity.this);
                } catch (Throwable e) {
                    Logger.e("读逐应用内存失败: " + e);
                    d = null;
                }
                final MemApps.Detail fd = d;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        memAppsBusy = false;
                        if (fd == null) return;
                        if (memAppList == null || memAppList.getParent() == null) return;
                        if (memAppUsed != null) memAppUsed.setText(fmtMb(fd.usedMb));
                        if (memAppAvail != null) memAppAvail.setText(fmtMb(fd.availMb));
                        if (memAppCached != null) memAppCached.setText(fmtMb(fd.cachedMb));
                        if (memAppSwap != null) memAppSwap.setText(fd.swapTotalMb > 0 ? fmtMb(fd.swapUsedMb) : "无");

                        memAppList.removeAllViews();
                        if (!fd.listed) {
                            // 只读得到自己：数字单独上色加粗标出来，其余照实说明
                            long selfKb = 0;
                            for (MemApps.Row r : fd.rows) if (r.self) selfKb = r.pssKb;
                            if (memAppNote != null) {
                                memAppNote.setVisibility(View.VISIBLE);
                                String v = fmtMb(selfKb / 1024);
                                String all = "本应用占用 " + v;
                                android.text.SpannableString ss = new android.text.SpannableString(all);
                                int st = all.indexOf(v);
                                if (st >= 0) {
                                    int en = st + v.length();
                                    ss.setSpan(new android.text.style.ForegroundColorSpan(0xFF7DD3FC), st, en,
                                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                    ss.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, en,
                                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                    ss.setSpan(new android.text.style.RelativeSizeSpan(1.18f), st, en,
                                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                }
                                memAppNote.setText(ss);
                            }
                            // 读不到全机清单：后台自己连本机 ADB，连上就自动重读
                            boolean connected = Shell.channel() != Shell.NONE;
                            if (!connected) kickAdb();
                            TextView b = Ui.text(MainActivity.this,
                                    connected ? "重连 ADB · 再读一次" : "正在连本机 ADB …", 21, 0xFFE9DDFF, true);
                            b.setGravity(Gravity.CENTER);
                            b.setPadding(Ui.px(26), Ui.px(13), Ui.px(26), Ui.px(13));
                            b.setBackground(Ui.bgStroke(0x2EB39DFF, 999, 0x55B39DFF, 1));
                            final TextView btn = b;
                            b.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    btn.setText("正在连 127.0.0.1:" + AdbBridge.port(MainActivity.this) + " …");
                                    btn.setEnabled(false);
                                    AdbBridge.close();
                                    new Thread(new Runnable() {
                                        @Override
                                        public void run() {
                                            final boolean ok = Shell.adbReady(MainActivity.this);
                                            final String err = Shell.adbError();
                                            runOnUiThread(new Runnable() {
                                                @Override
                                                public void run() {
                                                    btn.setEnabled(true);
                                                    btn.setText("重连 ADB · 再读一次");
                                                    if (ok) {
                                                        toast("连上了，开始读全机进程");
                                                        refreshMemApps();
                                                    } else {
                                                        toast(err.length() > 0 ? err : "连不上这台机器的 ADB");
                                                    }                                                }
                                            });
                                        }
                                    }, "adb-manual").start();
                                }
                            });
                            Ui.press(b);
                            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-2, -2);
                            blp2.topMargin = Ui.px(14);
                            memAppList.addView(b, blp2);
                            {
                                TextView tip = Ui.text(MainActivity.this,
                                        "先到车机工程模式里把 ADB 打开。第一次连会弹一次「允许调试」，点允许以后就不用管了。",
                                        19, Ui.TEXT_SUB, false);
                                Ui.marginTop(tip, 12);
                                memAppList.addView(tip);
                            }
                            return;
                        }
                        if (memAppNote != null) memAppNote.setVisibility(View.VISIBLE);
                        List<MemApps.Row> show = (memShowAll && fd.allRows.size() > 0) ? fd.allRows : fd.rows;
                        long maxKb = 0;
                        for (MemApps.Row r : show) if (r.pssKb > maxKb) maxKb = r.pssKb;
                        // v1.9.226：本机那行不再在列表里重复，数字只在上面的「内存占用」卡里出现
                        MemApps.Row selfRow = null;
                        ArrayList<MemApps.Row> others = new ArrayList<MemApps.Row>();
                        for (MemApps.Row r : show) {
                            if (r.self) selfRow = r;
                            else others.add(r);
                        }
                        if (selfRow != null) {
                            memSelfPssKb = selfRow.pssKb;
                            if (memSelfTx != null) memSelfTx.setText(fmtMb(selfRow.pssKb / 1024));
                        }
                        // 「其它应用」整段装进一个容器，收起时只藏这一块
                        memOthersBox = new LinearLayout(MainActivity.this);
                        memOthersBox.setOrientation(LinearLayout.VERTICAL);
                        if (others.isEmpty() && selfRow == null) {
                            memOthersBox.addView(Ui.text(MainActivity.this, "没读到正在运行的应用", 21, Ui.TEXT_SUB, false));
                        } else {
                            for (MemApps.Row r : others) {
                                memOthersBox.addView(memAppRow(r, maxKb));
                                memOthersBox.addView(Ui.divider(MainActivity.this));
                            }
                            // 前 15 个之后还有：给一个看全部的入口
                            if (!memShowAll && fd.allRows.size() > fd.rows.size()) {
                                TextView more = Ui.text(MainActivity.this,
                                        "看全部 " + fd.procCount + " 个 ›", 20, 0xFFB39DFF, true);
                                more.setGravity(Gravity.CENTER);
                                more.setPadding(0, Ui.px(16), 0, Ui.px(10));
                                more.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        memShowAll = true;
                                        refreshMemApps();
                                    }
                                });
                                Ui.press(more);
                                memOthersBox.addView(more);
                            }
                        }
                        memAppList.addView(memOthersBox);
                        applyMemAppFold();
                        if (memAppNote != null) {
                            if (!fd.listed) {
                                memAppNote.setText("这台机器只让读本应用自己的内存，其他应用只看得到在不在跑");
                            } else if (fd.pssSumKb <= 0) {
                                memAppNote.setText("读到 " + fd.procCount + " 个进程，但读不到各自的内存数值");
                            } else {
                                String src = fd.channel == null || fd.channel.length() == 0
                                        ? "" : " · 走 " + fd.channel;
                                long totalKb = 0;
                                for (MemApps.Row r : show) totalKb += r.pssKb;
                                if (memShowAll) src = src + " · 展开时不自动刷，点 ↻ 重读";
                                memAppNote.setText("共 " + fd.procCount + " 个进程 · 已列 " + show.size()
                                        + " 个 = " + fmtMb(totalKb / 1024) + src);
                            }
                        }
                    }
                });
            }
        }, "mem-apps").start();
    }

    private LinearLayout.LayoutParams colLp() {
        return new LinearLayout.LayoutParams(Ui.px(150), -2);
    }

    private TextView appNum(long b, int color) {
        TextView v = Ui.text(this, fmtSize(b), 18, color, false);
        v.setGravity(Gravity.END);
        v.setSingleLine(true);
        return v;
    }

    /** 「应用占用空间」的一行：图标 + 名字 + APK/缓存/数据/总占用 四列 */
    private View appStatRow(AppStats.App a) {
        return appStatRow(a, false);
    }

    private View appStatRow(AppStats.App a, boolean self) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.px(8), 0, Ui.px(8));

        android.widget.ImageView ic = new android.widget.ImageView(this);
        try {
            ic.setImageDrawable(getPackageManager().getApplicationIcon(a.pkg));
        } catch (Throwable ignore) {
        }
        row.addView(ic, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        nlp.leftMargin = Ui.px(12);
        nameCol.setLayoutParams(nlp);
        TextView nm = Ui.text(this, a.label, 22, Ui.TEXT, false);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameCol.addView(nm);
        TextView pk = Ui.text(this, a.pkg + (a.system ? " · 系统" : "") + (self ? " · 本应用" : ""), 16,
                self ? 0xFFB39DFF : 0xFF7A7A8C, false);
        pk.setSingleLine(true);
        pk.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.topMargin = Ui.px(2);
        nameCol.addView(pk, plp);
        row.addView(nameCol);

        row.addView(appNum(a.apkBytes, 0xFF7DD3FC), colLp());
        row.addView(appNum(a.cacheBytes, 0xFFB39DFF), colLp());
        row.addView(appNum(a.dataBytes, 0xFFF0A868), colLp());
        row.addView(appNum(a.total(), 0xFFE9DDFF), colLp());
        return row;
    }

    private long appStatValue(AppStats.App a) {
        switch (appSortCol) {
            case 0:
                return a.apkBytes;
            case 1:
                return a.cacheBytes;
            case 2:
                return a.dataBytes;
            default:
                return a.total();
        }
    }

    /** 空间卡内容：折叠时一个控件都不建（也就不会触发统计），展开时才建表头 + 列表 + 合计 */
    private void renderAppStatsBody() {
        if (appStatsHost == null) return;
        appStatsHost.removeAllViews();
        appStatHeadCells = null;
        appStatList = null;
        appStatNote = null;
        if (appStatToggle != null) appStatToggle.setText(appStatsOpen ? "收起" : "展开 ›");
        if (!appStatsOpen) {
            if (appStatSub != null) appStatSub.setText("点「展开」才统计：平时不算、不扫、不占控件");
            appStatsCache = null;
            return;
        }
        if (appStatSub != null) appStatSub.setText("APK + 缓存 + 数据 · 点表头换排序 · 15 秒自动刷");

        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView rerun = Ui.text(this, "↻", 22, 0xFFB39DFF, true);
        rerun.setGravity(Gravity.CENTER);
        rerun.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                appStatsCache = null;
                refreshAppStats(false);
            }
        });
        head.addView(rerun, new LinearLayout.LayoutParams(Ui.px(52), Ui.px(44)));
        head.addView(new View(this), Ui.lpw(1f, -2));
        String[] cols = {"应用", "缓存", "数据", "总占用"};
        appStatHeadCells = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int col = i;
            TextView h = Ui.text(this, cols[i], 19, Ui.TEXT_SUB, true);
            h.setGravity(Gravity.END);
            h.setPadding(0, Ui.px(4), 0, Ui.px(4));
            h.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (appSortCol == col) {
                        appSortDesc = !appSortDesc;
                    } else {
                        appSortCol = col;
                        appSortDesc = true;
                    }
                    renderAppStats();
                }
            });
            appStatHeadCells[i] = h;
            head.addView(h, colLp());
        }
        appStatsHost.addView(head);

        appStatList = new LinearLayout(this);
        appStatList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(-1, -2);
        asLp.topMargin = Ui.px(6);
        appStatList.setLayoutParams(asLp);
        appStatsHost.addView(appStatList);

        appStatNote = Ui.text(this, "正在统计…", 19, Ui.TEXT_SUB, false);
        Ui.marginTop(appStatNote, 8);
        appStatsHost.addView(appStatNote);

        refreshAppStats(false);
    }

    private void renderAppStats() {
        if (appStatList == null) return;
        if (appStatHeadCells != null) {
            String[] cols = {"应用", "缓存", "数据", "总占用"};
            for (int i = 0; i < appStatHeadCells.length; i++) {
                boolean on = appSortCol == i;
                appStatHeadCells[i].setText(cols[i] + (on ? (appSortDesc ? " ▼" : " ▲") : ""));
                appStatHeadCells[i].setTextColor(on ? 0xFFE9DDFF : Ui.TEXT_SUB);
            }
        }
        appStatList.removeAllViews();

        if (appStatsNoPerm) {
            TextView warn = Ui.text(this, "还没开「使用情况访问权限」，读不到各应用的大小。\nAndroid 8+ 规定只有拿到这个权限，才能查别的应用占了多少空间。",
                    21, 0xFFB9B9C8, false);
            appStatList.addView(warn);
            TextView go = Ui.text(this, "去打开使用情况访问权限 ›", 22, 0xFFE9DDFF, true);
            go.setBackground(Ui.bgStroke(0x2EB39DFF, 999, 0x55B39DFF, 1));
            go.setGravity(Gravity.CENTER);
            go.setPadding(Ui.px(24), Ui.px(12), Ui.px(24), Ui.px(12));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
            glp.topMargin = Ui.px(12);
            go.setLayoutParams(glp);
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
                        toast("找到「赤兔自启」把开关打开");
                    } catch (Throwable e) {
                        toast("这台车机没有这个系统页面，可用 adb 授权");
                    }
                }
            });
            appStatList.addView(go);
            if (appStatNote != null) appStatNote.setText("权限是一个开关，开一次以后都能读");
            return;
        }

        if (appStatsCache == null) {
            if (appStatNote != null) appStatNote.setText("正在统计各应用占用…");
            return;
        }

        java.util.List<AppStats.App> src = new java.util.ArrayList<>();
        for (AppStats.App a : appStatsCache) if (a.total() > 0) src.add(a);
        final boolean desc = appSortDesc;
        java.util.Collections.sort(src, new java.util.Comparator<AppStats.App>() {
            @Override
            public int compare(AppStats.App x, AppStats.App y) {
                long vx = appStatValue(x), vy = appStatValue(y);
                if (vx == vy) return x.label.compareTo(y.label);
                if (desc) return vy > vx ? 1 : -1;
                return vx > vy ? 1 : -1;
            }
        });
        int n = Math.min(15, src.size());
        // 自己（赤兔自启）固定排第一行，免得体积小一路排到 15 名之外，翻半天找不到
        AppStats.App self = null;
        for (AppStats.App a : src) {
            if (getPackageName().equals(a.pkg)) {
                self = a;
                break;
            }
        }
        int shown = 0;
        if (self != null) {
            appStatList.addView(appStatRow(self, true));
            appStatList.addView(Ui.divider(this));
            shown = 1;
        }
        for (int i = 0; i < src.size() && shown < n; i++) {
            AppStats.App a = src.get(i);
            if (self != null && a == self) continue;
            appStatList.addView(appStatRow(a, false));
            appStatList.addView(Ui.divider(this));
            shown++;
        }
        if (appStatNote != null) {
            long sum = 0;
            for (AppStats.App a : src) sum += a.total();
            appStatNote.setText("共 " + src.size() + " 个应用在占空间 · 合计 " + fmtSize(sum)
                    + (src.size() > n ? " · 只列前 " + n + " 个" : ""));
        }
    }

    /** 应用占用空间：后台扫一遍（很轻），点表头只重排不重扫；silent=true 时是定时静默刷新，不闪「正在统计」 */
    private void refreshAppStats(final boolean silent) {
        if (appStatList == null || appStatList.getParent() == null) return;
        if (appStatsBusy) return;
        appStatsBusy = true;
        if (!silent && appStatNote != null) appStatNote.setText("正在统计各应用占用…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean acc = AppStats.hasAccess(MainActivity.this);
                java.util.List<AppStats.App> ls = acc
                        ? AppStats.list(MainActivity.this)
                        : new java.util.ArrayList<AppStats.App>();
                final boolean fa = acc;
                final java.util.List<AppStats.App> fl = ls;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        appStatsBusy = false;
                        boolean same = fa == !appStatsNoPerm && sameAppStats(fl, appStatsCache);
                        appStatsNoPerm = !fa;
                        appStatsCache = fl;
                        if (silent && same) return; // 数字没变就不重建，免得列表每 5 秒闪一下
                        if (silent) keepScroll(new Runnable() {
                            @Override
                            public void run() {
                                renderAppStats();
                            }
                        });
                        else renderAppStats();
                    }
                });
            }
        }, "app-stats").start();
    }

    /** 重建列表时把外层滚动位置留住，别把正在看的人弹回顶部 */
    private void keepScroll(final Runnable r) {
        int y = 0;
        View v = appStatList;
        while (v != null) {
            if (v instanceof ScrollView) {
                y = v.getScrollY();
                break;
            }
            if (!(v.getParent() instanceof View)) {
                v = null;
                break;
            }
            v = (View) v.getParent();
        }
        final int fy = y;
        final View sc = v;
        r.run();
        if (sc != null) {
            sc.postDelayed(new Runnable() {
                @Override
                public void run() {
                    sc.scrollTo(0, fy);
                }
            }, 60);
        }
    }

    /** 两次扫的结果是否一模一样（包名 + 三个数值） */
    private boolean sameAppStats(java.util.List<AppStats.App> a, java.util.List<AppStats.App> b) {
        if (a == null || b == null) return false;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            AppStats.App x = a.get(i);
            AppStats.App y = b.get(i);
            if (x == null || y == null) return false;
            if (!x.pkg.equals(y.pkg)) return false;
            if (x.apkBytes != y.apkBytes || x.cacheBytes != y.cacheBytes || x.dataBytes != y.dataBytes) return false;
        }
        return true;
    }

    /** 清空目录内容（保留目录本身），返回放掉的字节数 */
    private long wipeChildren(File dir) {
        if (dir == null || !dir.exists()) return 0;
        File[] cs = dir.listFiles();
        if (cs == null) return 0;
        long s = 0;
        for (File c : cs) {
            long len = dirSize(c);
            if (wipeTree(c)) s += len;
        }
        return s;
    }

    /** 单格「本机缓存」：只动我们自己的缓存目录，不碰别人的数据 */
    private void clearOwnCache() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final long b = wipeChildren(getCacheDir()) + wipeChildren(getCodeCacheDir());
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        cacheSizeBytes = -1;
                        refreshMem();
                        toast(b > 0 ? "已清 " + fmtSize(b) + " 缓存" : "缓存已经是空的");
                        Logger.i("清本机缓存：" + fmtSize(b));
                    }
                });
            }
        }, "mem-cache").start();
    }

    /** v1.9.226：清理时把自己那部分也收一收——GC 两轮 + 清自己的缓存目录，PSS 能掉一截 */
    private long trimSelfMemoryMb() {
        long beforeKb = selfPssKb();
        try {
            wipeChildren(getCacheDir());
            wipeChildren(getCodeCacheDir());
        } catch (Throwable ignore) {
        }
        for (int i = 0; i < 2; i++) {
            try {
                Runtime.getRuntime().gc();
                System.runFinalization();
            } catch (Throwable ignore) {
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException ignore) {
            }
        }
        long afterKb = selfPssKb();
        if (afterKb > 0) memSelfPssKb = afterKb;
        cacheSizeBytes = -1;
        if (beforeKb <= 0 || afterKb <= 0) return 0;
        long d = (beforeKb - afterKb) / 1024;
        return d > 0 ? d : 0;
    }

    /** 只读自己这一个进程的 PSS，便宜，不用走 adb */
    private long selfPssKb() {
        try {
            android.os.Debug.MemoryInfo mi = new android.os.Debug.MemoryInfo();
            android.os.Debug.getMemoryInfo(mi);
            return mi.getTotalPss();
        } catch (Throwable e) {
            return 0;
        }
    }

    /** v1.9.228：自己独占的那部分（私有脏页 + 私有干净页），不含系统共享库 */
    private long selfPrivateKb() {
        try {
            android.os.Debug.MemoryInfo mi = new android.os.Debug.MemoryInfo();
            android.os.Debug.getMemoryInfo(mi);
            long a = mi.getTotalPrivateDirty();
            long b = mi.getTotalPrivateClean();
            return a + b;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 深度清理：连清两轮后台 + 顺手清掉自己的缓存目录 */
    private void runDeepClean() {
        if (memResultTx != null) memResultTx.setText("深度清理：第一轮…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                MemCleaner.Result r1 = null, r2 = null;
                try {
                    r1 = MemCleaner.clean(MainActivity.this, cfg.activeItems());
                } catch (Exception e) {
                    Logger.e("深度清理第一轮失败: " + e);
                }
                try {
                    Thread.sleep(900);
                } catch (InterruptedException ignore) {
                }
                final long cbF = wipeChildren(getCacheDir()) + wipeChildren(getCodeCacheDir());
                try {
                    r2 = MemCleaner.clean(MainActivity.this, cfg.activeItems());
                } catch (Exception e) {
                    Logger.e("深度清理第二轮失败: " + e);
                }
                // v1.9.226：本机自己也收一收
                final long selfMb = trimSelfMemoryMb();
                final MemCleaner.Result r = r2 != null ? r2 : r1;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        int freed = r == null ? 0 : r.freedMb();
                        int killed = r == null ? 0 : r.killed;
                        StringBuilder sb = new StringBuilder("深度清理完成：清掉 ").append(killed).append(" 个");
                        if (freed > 0) sb.append(" · 释放 ").append(freed).append(" MB");
                        if (cbF > 0) sb.append(" · 缓存 ").append(fmtSize(cbF));
                        if (selfMb > 0) sb.append(" · 本机省 ").append(selfMb).append(" MB");
                        if (memResultTx != null) memResultTx.setText(sb.toString());
                        Logger.i("深度清理：" + sb);
                        if (freed > 0) cfg.memCleanedTotalMb += freed;
                        if (killed > 0) {
                            cfg.memCleanCount++;
                            cfg.memCleanApps = killed;
                        }
                        if (freed > 0 || killed > 0) save();
                        cacheSizeBytes = -1;
                        lastMemDetail = r == null ? null : r.details;
                        lastMemResult = r;
                        if (r != null && r.details != null && !r.details.isEmpty() && memDetailLink != null) {
                            memDetailLink.setText("查看明细：清掉 " + r.killed + " 个 · 跳过 " + r.skipped() + " 个 ›");
                            memDetailLink.setVisibility(View.VISIBLE);
                        }
                        sessionCleanApps = killed;
                        refreshMem();
                        if (r != null) showCleanResult(r, r.details);
                        rescanCandLater();
                    }
                });
            }
        }, "mem-deep").start();
    }

    private void runClean() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MemCleaner.Result r;
                try {
                    r = MemCleaner.clean(MainActivity.this, cfg.activeItems());
                } catch (Exception e) {                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (memResultTx != null) memResultTx.setText("清理失败：" + e);
                        }
                    });
                    return;
                }
                // v1.9.226：清完别人顺手把自己也收一收
                final long selfMb = trimSelfMemoryMb();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        int freed = r.freedMb();
                        // 卡片里只留一行摘要，长说明移进结果弹窗，免得糊一大段小字
                        StringBuilder sb = new StringBuilder();
                        sb.append("清理完成：").append(r.listLimited ? "已下发 " : "清掉 ").append(r.killed).append(" 个");
                        if (r.failed > 0) sb.append(" · 没清掉 ").append(r.failed).append(" 个");
                        if (freed >= 1) sb.append(" · 释放 ").append(freed).append(" MB");
                        else if (r.killed > 0) sb.append(" · 释放不明显");
                        else sb.append(" · 没有可清理的后台应用");
                        if (selfMb > 0) sb.append(" · 本机省 ").append(selfMb).append(" MB");
                        sb.append(" · 可用 ").append(r.availAfterMb).append(" / ").append(r.totalMb).append(" MB");
                        if (memResultTx != null) memResultTx.setText(sb.toString());
                        if (freed > 0) cfg.memCleanedTotalMb += freed;
                        if (r.killed > 0) {
                            cfg.memCleanCount++;
                            cfg.memCleanApps = r.killed;
                        }
                        if (freed > 0 || r.killed > 0) save();
                        sessionCleanApps = r.killed;
                        Logger.i("内存清理：" + sb + (r.listLimited ? "｜读不到运行状态，按已安装应用下发" : "")
                                + (r.note != null && r.note.length() > 0 ? "｜" + r.note : ""));
                        lastMemDetail = r.details;
                        lastMemResult = r;
                        if (memDetailLink != null && r.details != null && !r.details.isEmpty()) {
                            memDetailLink.setText("查看明细：" + (r.listLimited ? "已下发 " : "清掉 ") + r.killed
                                    + " 个 · 跳过 " + r.skipped() + " 个 ›");
                            memDetailLink.setVisibility(View.VISIBLE);
                        }
                        refreshMem();
                        showCleanResult(r, r.details);
                        rescanCandLater();
                    }
                });
            }
        }, "mem-clean").start();
    }

    /** v1.9.233：清理完过 2.5 秒静默重扫一次，只更新「可清理」那个数，不碰清理结果和明细 */
    private void rescanCandLater() {
        if (memRing == null) return;
        memRing.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (currentTab == 1 && memRing != null && memRing.getParent() != null) doScanOnly(false, false);
            }
        }, 2500);
    }

    /** 只扫描、不清理：先把「谁在后台、谁会被跳过」摆出来看 */
    private void doScanOnly() {
        doScanOnly(true);
    }

    /** v1.9.233：openDetail=false 时不弹明细、不改「一键清理」那行文案，只把「可清理」那格填上 */
    private void doScanOnly(final boolean openDetail) {
        doScanOnly(openDetail, true);
    }

    /** remember=false 时连「明细列表 / 查看明细」都不动，纯粹只为刷「可清理」那一个数 */
    private void doScanOnly(final boolean openDetail, final boolean remember) {
        if (openDetail && memResultTx != null) memResultTx.setText("正在扫描后台进程…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<MemCleaner.Entry> list;
                try {
                    list = MemCleaner.scan(MainActivity.this, cfg.activeItems());
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (memResultTx != null) memResultTx.setText("扫描失败：" + e);
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        int cand = 0, skip = 0;
                        boolean limited = true;
                        for (MemCleaner.Entry e : list) {
                            if (e.status == MemCleaner.ST_CAND) cand++;
                            else if (e.skipped()) skip++;
                            if (e.status != MemCleaner.ST_SELF && e.status != MemCleaner.ST_HOME
                                    && e.importance >= 0) limited = false;
                        }
                        if (remember) {
                            lastMemDetail = list;
                            lastMemResult = null;
                        }
                        if (openDetail && memResultTx != null) {
                            memResultTx.setText("扫描完成：共 " + list.size() + " 条，可清理 " + cand + " 个，跳过 " + skip + " 个"
                                    + (limited ? "｜读不到运行状态，按已安装应用估算" : ""));
                        }
                        if (memCandCell != null) memCandCell.setText(cand + " 个");
                        if (remember && memDetailLink != null) {
                            memDetailLink.setText("查看扫描明细（" + list.size() + "）›");
                            memDetailLink.setVisibility(View.VISIBLE);
                        }
                        Logger.i("内存扫描完成：共 " + list.size() + " 条，可清理 " + cand + " 个，跳过 " + skip + " 个");
                        if (openDetail) openMemDetail(list, null);
                    }
                });
            }
        }, "mem-scan").start();
    }

    // ═════════ M18 · 首次权限引导：通知 / 悬浮窗 / 电池 / 自启自检 ═════════

    private long permSkipUntil() {
        return getSharedPreferences("chitu_perm", MODE_PRIVATE).getLong("skip_until", 0L);
    }

    /** 三项权限缺任意一项就弹；三项齐了、或刚点过「稍后」，都不打扰 */
    private void maybeShowPermGuide() {
        if (permDialogShowing || isFinishing()) return;
        if (System.currentTimeMillis() < permSkipUntil()) return;
        boolean ov = hasOverlay();
        boolean bt = isIgnoringBattery();
        boolean nt = notificationsOn();
        boolean bo = bootAutoStartMarked();
        if (ov && bt && nt && bo) return;
        showPermGuide(ov, bt, nt, bo);
    }

    private void showPermGuide(boolean ov, boolean bt, boolean nt, boolean bo) {
        if (permDialogShowing) return;
        permDialogShowing = true;

        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(24), Ui.px(16), Ui.px(22), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x66F59E0B, 1));
        box.setElevation(Ui.px(24));

        LinearLayout headRow = Ui.row(this);
        headRow.setLayoutParams(lpTop(12));
        TextView title = Ui.text(this, "先给四项权限", Ui.portrait ? 26 : 30, Ui.TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headRow.addView(title);
        TextView badge = Ui.text(this, "首次使用", 17, 0xFFFBBF24, true);
        badge.setPadding(Ui.px(12), Ui.px(4), Ui.px(12), Ui.px(4));
        badge.setBackground(Ui.bg(0x2AF59E0B, 999));
        headRow.addView(badge);
        box.addView(headRow);

        TextView sub = Ui.text(this, "前三项决定后台能不能活下来，第四项决定开机那一次能不能真被系统放行。缺哪项，开机自启都可能白配。", 18, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 12);
        box.addView(sub);

        // 点任意一行：先把弹窗收掉再跳，回来时按最新状态重弹（不然停在旧状态上）
        box.addView(permRow("悬浮窗权限", "拉起应用时挂 1px 窗口保底，启动时显示进度浮窗", ov, new Runnable() {
            @Override
            public void run() {
                closePermGuide(dlg, box);
                requestOverlay();
            }
        }));
        box.addView(permRow("电池优化白名单", "不让系统在后台把本应用冻结或清掉", bt, new Runnable() {
            @Override
            public void run() {
                closePermGuide(dlg, box);
                requestIgnoreBattery();
            }
        }));
        box.addView(permRow("通知", "前台服务运行时显示常驻通知，被拦也能看出迹象", nt, new Runnable() {
            @Override
            public void run() {
                closePermGuide(dlg, box);
                openNotificationSettings();
            }
        }));
        // v1.9.35：加开机自启这一项，直接跳厂商的自启管理页
        box.addView(permRow("开机自启", "车机/系统默认会拦后台自启，去把本应用加进自启白名单里", bo, new Runnable() {
            @Override
            public void run() {
                closePermGuide(dlg, box);
                openAutoStartSettings();
            }
        }));

        LinearLayout btns = Ui.row(this);
        btns.setLayoutParams(lpTop(16));
        Button later = Ui.button(this, "稍后", false);
        later.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(76), 1f));
        later.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences("chitu_perm", MODE_PRIVATE).edit()
                        .putLong("skip_until", System.currentTimeMillis() + 24L * 3600L * 1000L).apply();
                closePermGuide(dlg, box);
            }
        });
        btns.addView(later);

        // 主按钮直接跳第一个还缺的项；回来后会继续弹下一项，像一路走完
        String okTxt = !ov ? "去开悬浮窗" : (!bt ? "去开白名单" : (!nt ? "去开通知" : "去设开机自启"));
        Button go = Ui.button(this, okTxt, true);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
        glp.leftMargin = Ui.px(12);
        go.setLayoutParams(glp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePermGuide(dlg, box);
                if (!hasOverlay()) {
                    requestOverlay();
                } else if (!isIgnoringBattery()) {
                    requestIgnoreBattery();
                } else if (!notificationsOn()) {
                    openNotificationSettings();
                } else {
                    openAutoStartSettings();
                }
            }
        });
        btns.addView(go);
        box.addView(btns);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                permDialogShowing = false;
            }
        });
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.90f : 0.56f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(860)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(24));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(250).setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    private void closePermGuide(final Dialog dlg, final View box) {
        permDialogShowing = false;
        animateOut(dlg, box, null);
    }

    /** 引导里的一行：左侧标题+说明，右侧「已开启 / 未开启」状态胶囊，整行可点 */
    private View permRow(String name, String desc, boolean on, final Runnable tap) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.px(14), 0, Ui.px(14));
        row.setClickable(true);
        Ui.press(row);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(Ui.text(this, name, 22, Ui.TEXT, false));
        TextView d = Ui.text(this, desc, 17, Ui.TEXT_SUB, false);
        Ui.marginTop(d, 4);
        col.addView(d);
        row.addView(col);

        TextView badge = Ui.text(this, on ? "已开启" : "未开启", 17, on ? Ui.OK : Ui.WARN, true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(Ui.px(16), Ui.px(6), Ui.px(16), Ui.px(6));
        badge.setBackground(Ui.bg(on ? 0x2234D399 : 0x22F59E0B, 999));
        row.addView(badge);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (tap != null) tap.run();
            }
        });
        return row;
    }

    /** 清理结果弹窗：干完立刻把「清掉几个、释放多少」摆到脸上，不用去卡片里找小字 */
    private void showCleanResult(final MemCleaner.Result r, final List<MemCleaner.Entry> list) {
        if (r == null) return;
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(24), Ui.px(18), Ui.px(22), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout gripRow = Ui.row(this);
        gripRow.setGravity(Gravity.CENTER);
        View grip = new View(this);
        grip.setBackground(Ui.bg(0x33FFFFFF, 999));
        grip.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(76), Ui.px(5)));
        gripRow.addView(grip);
        box.addView(gripRow, new LinearLayout.LayoutParams(-1, -2));

        int freed = r.freedMb();

        LinearLayout headRow = Ui.row(this);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-1, -2);
        hrlp.topMargin = Ui.px(16);
        headRow.setLayoutParams(hrlp);
        TextView title = Ui.text(this, "清理完成", Ui.portrait ? 27 : 30, Ui.TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headRow.addView(title);
        TextView badge = Ui.text(this, (r.listLimited ? "已下发 " : "清掉 ") + r.killed + " 个", 18, Ui.ACCENT, true);
        badge.setPadding(Ui.px(12), Ui.px(4), Ui.px(12), Ui.px(4));
        badge.setBackground(Ui.bg(0x2A8B5CF6, 999));
        headRow.addView(badge);
        box.addView(headRow);

        LinearLayout stats = Ui.row(this);
        stats.setLayoutParams(lpTop(16));
        stats.addView(resultBlock("清理个数", String.valueOf(r.killed), freed >= 1 ? Ui.OK : Ui.TEXT_SUB),
                new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, -2, 1f);
        m2.leftMargin = Ui.px(10);
        stats.addView(resultBlock("释放内存", freed >= 1 ? freed + " MB" : "0 MB", freed >= 1 ? Ui.ACCENT : Ui.TEXT_SUB), m2);
        LinearLayout.LayoutParams m3 = new LinearLayout.LayoutParams(0, -2, 1f);
        m3.leftMargin = Ui.px(10);
        stats.addView(resultBlock("当前可用", r.availAfterMb + " MB", Ui.TEXT), m3);
        box.addView(stats);

        String sub;
        if (r.killed == 0) sub = "这次没有可清理的后台应用，后台本来就干净";
        else if (r.failed > 0) sub = "有 " + r.failed + " 个没能清掉，点「查看明细」能看到具体原因";
        else if (freed < 1) sub = "进程已腾退，这台机器本来就宽裕，可用内存变化不明显";
        else sub = "后台进程已腾退，可用内存回升 " + freed + " MB";
        TextView subTx = Ui.text(this, sub, 19, Ui.TEXT_SUB, false);
        Ui.marginTop(subTx, 14);
        box.addView(subTx);

        LinearLayout btns = Ui.row(this);
        btns.setLayoutParams(lpTop(18));
        if (list != null && !list.isEmpty()) {
            Button detail = Ui.button(this, "查看明细", false);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
            dlp.rightMargin = Ui.px(12);
            detail.setLayoutParams(dlp);
            detail.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    animateOut(dlg, box, new Runnable() {
                        @Override
                        public void run() {
                            openMemDetail(list, r);
                        }
                    });
                }
            });
            btns.addView(detail);
        }
        Button ok = Ui.button(this, "好", true);
        ok.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(76), 1f));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        btns.addView(ok);
        box.addView(btns);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.88f : 0.52f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(820)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(24));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(250).setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    private LinearLayout resultBlock(String label, String value, int valueColor) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(Ui.bgStroke(0x14FFFFFF, 16, Ui.LINE, 1));
        b.setPadding(Ui.px(16), Ui.px(12), Ui.px(16), Ui.px(12));
        b.addView(Ui.text(this, label, 24, 0xFFB9B9C8, false));
        TextView v = Ui.text(this, value, Ui.portrait ? 26 : 32, valueColor, true);
        v.setSingleLine(true);
        Ui.marginTop(v, 6);
        b.addView(v);
        return b;
    }

    /** 明细弹窗：逐条列出每个应用的状态和原因，可按「全部 / 清掉 / 跳过」筛 */
    private void openMemDetail(final List<MemCleaner.Entry> list, final MemCleaner.Result r) {
        if (list == null || list.isEmpty()) {
            toast("还没有明细，先点「扫描后台明细」或「普通清理」");
            return;
        }
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(28), Ui.px(18), Ui.px(22), Ui.px(18));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, 0x488B5CF6, 1));
        box.setElevation(Ui.px(24));

        LinearLayout gripRow = Ui.row(this);
        gripRow.setGravity(Gravity.CENTER);
        View grip = new View(this);
        grip.setBackground(Ui.bg(0x33FFFFFF, 999));
        grip.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(76), Ui.px(5)));
        gripRow.addView(grip);
        box.addView(gripRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout headRow = Ui.row(this);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-1, -2);
        hrlp.topMargin = Ui.px(16);
        headRow.setLayoutParams(hrlp);
        TextView title = Ui.text(this, "内存扫描明细", 30, Ui.TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headRow.addView(title);
        TextView badge = Ui.text(this, list.size() + " 条", 18, Ui.ACCENT, true);
        badge.setPadding(Ui.px(12), Ui.px(4), Ui.px(12), Ui.px(4));
        badge.setBackground(Ui.bg(0x2A8B5CF6, 999));
        headRow.addView(badge);
        box.addView(headRow);

        int killed = 0, fail = 0, cand = 0, skip = 0;
        for (MemCleaner.Entry e : list) {
            if (e.status == MemCleaner.ST_KILLED) killed++;
            else if (e.status == MemCleaner.ST_FAIL) fail++;
            else if (e.status == MemCleaner.ST_CAND) cand++;
            else if (e.skipped()) skip++;
        }
        String subText;
        if (r != null) {
            subText = (r.listLimited ? "已下发 " : "清掉 ") + killed + " 个 · 没清掉 " + fail + " 个 · 跳过 " + skip
                    + " 个 · 释放 " + r.freedMb() + " MB";
            if (r.listLimited) subText += "（本机读不到运行状态，按已安装应用估算）";
        } else {
            subText = "可清理 " + cand + " 个 · 跳过 " + skip + " 个（这次只扫描，没有清理）";
        }
        TextView sub = Ui.text(this, subText, 19, Ui.TEXT_SUB, false);
        Ui.marginTop(sub, 8);
        box.addView(sub);

        // 分段：全部 / 清掉 / 跳过
        final int[] mode = {0};
        final LinearLayout seg = Ui.row(this);
        seg.setBackground(Ui.bgStroke(0xFF232330, 18, Ui.LINE, 1));
        seg.setPadding(Ui.px(4), Ui.px(4), Ui.px(4), Ui.px(4));
        final TextView[] tabs = new TextView[3];
        String[] names = {"全部 " + list.size(),
                (r != null && r.listLimited ? "已下发 " : "清掉 ") + killed,
                "跳过 " + skip};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = Ui.text(this, names[i], Ui.portrait ? 17 : 19, Ui.TEXT_SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.px(10), 0, Ui.px(10));
            t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mode[0] = idx;
                    for (int k = 0; k < 3; k++) {
                        boolean on = k == mode[0];
                        tabs[k].setTextColor(on ? 0xFFFFFFFF : Ui.TEXT_SUB);
                        tabs[k].setBackground(on ? Ui.gradPill(Ui.GRAD_PRIMARY) : Ui.bg(0x00000000, 999));
                    }
                    if (detailRender != null) detailRender.run();
                }
            });
            tabs[i] = t;
            seg.addView(t);
        }
        tabs[0].setTextColor(0xFFFFFFFF);
        tabs[0].setBackground(Ui.gradPill(Ui.GRAD_PRIMARY));
        box.addView(seg, lpTop(14));

        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        sv.addView(holder, new FrameLayout.LayoutParams(-1, -2));

        final int capH = (int) (Ui.screenH * (Ui.portrait ? 0.48f : 0.54f));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, capH);
        svlp.topMargin = Ui.px(14);
        box.addView(sv, svlp);

        final Runnable fixH = new Runnable() {
            @Override
            public void run() {
                int h = holder.getHeight();
                if (h <= 0) return;
                ViewGroup.LayoutParams lp = sv.getLayoutParams();
                int want = Math.min(Math.max(h, Ui.px(88)), capH);
                if (lp.height != want) {
                    lp.height = want;
                    sv.setLayoutParams(lp);
                }
            }
        };

        detailRender = new Runnable() {
            @Override
            public void run() {
                holder.removeAllViews();
                int shown = 0;
                for (MemCleaner.Entry e : list) {
                    boolean show = mode[0] == 0
                            || (mode[0] == 1 && e.status == MemCleaner.ST_KILLED)
                            || (mode[0] == 2 && e.skipped());
                    if (!show) continue;
                    holder.addView(memDetailRow(e));
                    shown++;
                }
                if (shown == 0) {
                    TextView none = Ui.text(MainActivity.this, "这一栏里没有条目", 19, Ui.TEXT_SUB, false);
                    none.setGravity(Gravity.CENTER);
                    none.setPadding(0, Ui.px(26), 0, Ui.px(26));
                    holder.addView(none);
                }
                holder.post(fixH);
            }
        };
        detailRender.run();

        Button close = Ui.button(this, "好", true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Ui.px(76));
        clp.topMargin = Ui.px(14);
        close.setLayoutParams(clp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        box.addView(close);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.86f : 0.62f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(980)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(24));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(250).setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    private Runnable detailRender;

    /** 明细里的一行：应用图标/首字 + 名称包名原因 + 右侧状态胶囊 */
    private View memDetailRow(MemCleaner.Entry e) {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.bg(0xFF232330, 16));
        row.setPadding(Ui.px(12), Ui.px(11), Ui.px(12), Ui.px(11));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.px(9);
        row.setLayoutParams(rlp);

        int size = Ui.px(38);
        Drawable ico = iconOf(e.pkg);
        if (ico != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(ico);
            row.addView(iv, new LinearLayout.LayoutParams(size, size));
        } else {
            TextView g = Ui.text(this, firstChar(e.label), 20, 0xFFFFFFFF, true);
            g.setGravity(Gravity.CENTER);
            g.setBackground(Ui.grad(gradFor(e.label), 999));
            g.setLayoutParams(new LinearLayout.LayoutParams(size, size));
            row.addView(g);
        }

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.px(13);
        tlp.rightMargin = Ui.px(10);
        tx.setLayoutParams(tlp);

        TextView name = Ui.text(this, e.label, 21, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(name);

        TextView pk = Ui.text(this, e.pkg, 15, Ui.TEXT_DIM, false);
        pk.setSingleLine(true);
        pk.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Ui.marginTop(pk, 3);
        tx.addView(pk);

        // 「读不到运行状态…」这条是这一批的共同背景，副标题里已经说过一次了，
        // 每行都重复一遍反而糊住列表，就只在有具体原因的（跳过/失败/已清）行里显示
        String why = e.reason;
        boolean generic = why != null && why.indexOf("读不到运行状态") == 0;
        if (!generic && why != null && why.length() > 0) {
            TextView rsn = Ui.text(this, why, 16, Ui.TEXT_SUB, false);
            rsn.setMaxLines(2);
            Ui.marginTop(rsn, 5);
            tx.addView(rsn);
        }
        row.addView(tx);

        TextView tag = Ui.text(this, e.stateText(), 16, tagColor(e), true);
        tag.setPadding(Ui.px(11), Ui.px(5), Ui.px(11), Ui.px(5));
        tag.setBackground(Ui.bg(tagBg(e), 999));
        row.addView(tag);
        return row;
    }

    private int tagColor(MemCleaner.Entry e) {
        if (e.status == MemCleaner.ST_KILLED) return Ui.OK;
        if (e.status == MemCleaner.ST_FAIL) return Ui.BAD;
        if (e.status == MemCleaner.ST_CAND) return Ui.ACCENT;
        return Ui.TEXT_SUB;
    }

    private int tagBg(MemCleaner.Entry e) {
        if (e.status == MemCleaner.ST_KILLED) return 0x2234D399;
        if (e.status == MemCleaner.ST_FAIL) return 0x22F87171;
        if (e.status == MemCleaner.ST_CAND) return 0x2A8B5CF6;
        return 0x14FFFFFF;
    }

    private String firstChar(String s) {
        if (TextUtils.isEmpty(s)) return "?";
        return s.substring(0, 1).toUpperCase(Locale.getDefault());
    }

    private int[] gradFor(String s) {
        int h = s == null ? 0 : Math.abs(s.hashCode());
        int m = h % 3;
        if (m == 0) return Ui.GRAD_PRIMARY;
        if (m == 1) return Ui.GRAD_COOL;
        return new int[]{0xFF22D3EE, 0xFFEC4899};
    }

    // ---- 权限相关 ----

    private boolean hasOverlay() {
        if (Build.VERSION.SDK_INT < 23) return true;
        if (Build.VERSION.SDK_INT >= 26) {
            return Settings.canDrawOverlays(this);
        }
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow("android:system_alert_window", android.os.Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return true;
        }
    }

    private void requestOverlay() {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } else {
                toast("Android 6.0 以下默认允许悬浮窗");
            }
        } catch (Exception e) {
            toast("当前车机没有该设置页，请到「设置-应用-特殊权限」里开启");
        }
    }

    private boolean isIgnoringBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return Build.VERSION.SDK_INT < 23 || pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void requestIgnoreBattery() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                toast("当前车机没有该设置页，请在「设置-电池」里手动允许后台运行");
            }
        }
    }

    private boolean notificationsOn() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                return ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).areNotificationsEnabled();
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private void openNotificationSettings() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26) {
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            }
            startActivity(i);
        } catch (Exception e) {
            toast("当前车机没有该设置页");
        }
    }

    /** 用户有没有走过去「开机自启白名单」那一步（系统没有可查的公开开关，只能记"已引导过"） */
    private boolean bootAutoStartMarked() {
        try {
            return getSharedPreferences("chitu_perm", MODE_PRIVATE).getBoolean("boot_ok", false);
        } catch (Exception e) {
            return false;
        }
    }

    /** 跳厂商的自启管理页；都没有就退到本应用详情页（里面通常有「自启动 / 后台活动」） */
    private void openAutoStartSettings() {
        try {
            getSharedPreferences("chitu_perm", MODE_PRIVATE).edit().putBoolean("boot_ok", true).apply();
        } catch (Exception ignored) {
        }
        String[][] pages = {
                {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"},
                {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"},
                {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                {"com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity"},
                {"com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"},
                {"com.lenovo.security", "com.lenovo.security.autorunmanage.AutoRunActivity"},
                {"com.transsion.phonemaster", "com.transsion.phonemaster.booster.BootManagerActivity"},
        };
        for (String[] p : pages) {
            try {
                Intent i = new Intent();
                i.setComponent(new android.content.ComponentName(p[0], p[1]));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (i.resolveActivity(getPackageManager()) != null) {
                    startActivity(i);
                    Logger.i("已跳转开机自启管理页: " + p[0] + "/" + p[1]);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Intent d = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            d.setData(Uri.parse("package:" + getPackageName()));
            d.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(d);
            Logger.i("没找到厂商自启管理页，已打开本应用详情页");
            toast("在应用详情页里找「自启动 / 后台活动 / 允许开机启动」，打开它");
        } catch (Exception e) {
            toast("打不开设置页，手动去系统设置里的「自启动 / 权限管理」允许本应用");
        }
    }

    /** 普通 App 读得到 ADB 开关状态，但改不了（写 adb_enabled 要系统签名或 root） */
    private boolean adbEnabled() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 开发者选项有没有解锁（连点版本号 7 次之后才会变成 1） */
    private boolean devOptionsEnabled() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 车机路径：ADB 藏在本厂「工程模式」里，第三方 App 只能把用户送到设置首页 */
    private void openSystemSettings() {
        try {
            Intent s = new Intent(Settings.ACTION_SETTINGS);
            s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(s);
            Logger.i("跳系统设置首页（车机工程模式入口）");
            toast("车机的 ADB 在工程模式第 20 页：点「ADB Enable/Disable」→「启用ADB」");
        } catch (Exception e) {
            toast("打不开设置：手动进工程模式（第 20 页）点「ADB Enable/Disable」开 ADB");
        }
    }

    /** 跳「开发者选项」让用户自己拨 USB 调试；车机上没这个入口就送去设置首页走工程模式 */
    private void openDevSettings() {
        if (!devOptionsEnabled()) {
            openSystemSettings();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(getPackageManager()) != null) {
                startActivity(i);
                Logger.i("已跳转开发者选项");
                toast(adbEnabled() ? "USB 调试已经是开的，改完直接返回" : "在「开发者选项」里找到「USB 调试」打开它");
                return;
            }
        } catch (Throwable ignored) {
        }
        openSystemSettings();
    }

    /** 点 ADB 行：先说清状态和边界，再给一键入口（系统那页在开发者选项关着时会自己闪退，所以先弹自己的） */
    private void showAdbDialog() {
        final boolean on = adbEnabled();
        final boolean devOn = devOptionsEnabled();
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialogStack.add(dlg);

        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.px(24), Ui.px(18), Ui.px(22), Ui.px(20));
        box.setBackground(Ui.bgStroke(Ui.DIALOG, 26, on ? 0x5534D399 : 0x55F59E0B, 1));
        box.setElevation(Ui.px(24));

        LinearLayout headRow = Ui.row(this);
        TextView title = Ui.text(this, "USB 调试（ADB）", Ui.portrait ? 26 : 30, Ui.TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headRow.addView(title);
        TextView badge = Ui.text(this, on ? "已开启" : "未开启", 17, on ? Ui.OK : Ui.WARN, true);
        badge.setPadding(Ui.px(12), Ui.px(4), Ui.px(12), Ui.px(4));
        badge.setBackground(Ui.bg(on ? 0x2234D399 : 0x22F59E0B, 999));
        headRow.addView(badge);
        box.addView(headRow);

        TextView sub = Ui.text(this, on
                ? "能 adb install 装包、能 adb logcat 抓日志"
                : "装包、抓日志、调试都要它", 19, Ui.TEXT_SUB, false);
        sub.setLayoutParams(lpTop(12));
        box.addView(sub);

        TextView sub2 = Ui.text(this, on
                ? "这个开关第三方 App 只能读、改不了；要关就得你自己进工程模式拨"
                : "这个开关第三方 App 改不了，得你自己进工程模式打开", 18, 0xFF9AA0AE, false);
        sub2.setLayoutParams(lpTop(10));
        box.addView(sub2);

        View dv = new View(this);
        dv.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 1);
        dlp.topMargin = Ui.px(18);
        dv.setLayoutParams(dlp);
        box.addView(dv);

        TextView step = Ui.text(this, !devOn
                ? "车机的 ADB 开关在「工程模式」里：进工程模式 → 一直往下翻到第 20 页 → 点「ADB Enable/Disable」→ 选「启用ADB」。这条路径已经在真机上核对过。"
                : (on
                ? "关闭路径：设置 → 开发者选项 → 关掉「USB 调试」。关掉后 adb install / adb shell 会断。"
                : "打开路径：设置 → 开发者选项 → 打开「USB 调试」。"),
                18, Ui.TEXT, false);
        step.setLayoutParams(lpTop(18));
        box.addView(step);

        LinearLayout btns = Ui.row(this);
        btns.setLayoutParams(lpTop(16));
        Button later = Ui.button(this, "知道了", false);
        later.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.px(76), 1f));
        later.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
            }
        });
        btns.addView(later);

        Button go = Ui.button(this, devOn ? "去开发者选项" : "去设置", true);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0, Ui.px(76), 1f);
        glp.leftMargin = Ui.px(12);
        go.setLayoutParams(glp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                animateOut(dlg, box, null);
                openDevSettings();
            }
        });
        btns.addView(go);
        box.addView(btns);

        dlg.setContentView(box);
        dlg.setCanceledOnTouchOutside(true);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            win.setGravity(Gravity.CENTER);
            int w = getResources().getDisplayMetrics().widthPixels;
            float ratio = Ui.portrait ? 0.88f : 0.56f;
            win.setLayout(Math.min((int) (w * ratio), Ui.px(820)), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();

        box.setAlpha(0f);
        box.setTranslationY(Ui.px(24));
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(250).setInterpolator(new OvershootInterpolator(0.85f)).start();
    }

    /** 哈曼 GWMV2（欧拉好猫 21 款、长城 VV7 18/19 款同系）的系统设置包 */
    private static final String HARMAN_PKG = "com.harman.gwm.hmi.setting";
    /** 真车（GWMV2 / 赤兔 / 好猫 / VV7）的工程模式是独立包，不是设置包里的隐藏页 */
    private static final String HARMAN_ENG_PKG = "com.harman.gwm.hmi.engineermode";
    private static final String HARMAN_ENG_ACT =
            "com.harman.gwm.hmi.engineermode.view.activity.MainActivity";
    /** 车机原生 Car 设置（哈曼移植版） */
    private static final String CAR_SET_PKG = "com.android.car.settings";

    /** 厂商入口卡里「哈曼设置包 / 工程模式包：已找到 / 没找到」那两行，扫描后要跟着刷新 */
    private TextView vendorPkgRow;
    private TextView vendorEngRow;

    private void refreshVendorPkgRow() {
        if (vendorPkgRow != null) {
            boolean has = isPkgInstalled(HARMAN_PKG);
            vendorPkgRow.setText(has
                    ? "哈曼设置包：已找到（本机就是这套系统）"
                    : "哈曼设置包：没找到（本机可能换了包名，下面扫描会再按关键词找一遍）");
            vendorPkgRow.setTextColor(has ? Ui.OK : 0xFF8A8A9B);
        }
        if (vendorEngRow != null) {
            boolean has = isPkgInstalled(HARMAN_ENG_PKG);
            vendorEngRow.setText(has
                    ? "哈曼工程模式包：已找到（ADB 开关在列表第 20 页）"
                    : "哈曼工程模式包：没找到（真车才有；模拟器上没这套系统）");
            vendorEngRow.setTextColor(has ? Ui.OK : 0xFF8A8A9B);
        }
    }

    private boolean isPkgInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 扫本机厂商入口：先认哈曼三个真包，再按包名关键词兜底；每项 = {包名, Activity 全名} */
    private List<String[]> scanVendorEntries() {
        List<String[]> out = new ArrayList<String[]>();
        PackageManager pm = getPackageManager();
        addPkgActs(pm, HARMAN_ENG_PKG, out);
        addPkgActs(pm, HARMAN_PKG, out);
        addPkgActs(pm, CAR_SET_PKG, out);
        // 环视 / 图库 / 记录仪 / 车辆设置的首页类名不带 setting 关键词，单独点名收进来
        if (isPkgInstalled(IMG_PKG)) out.add(new String[]{IMG_PKG, IMG_ACT});
        if (isPkgInstalled(DVR_PKG)) out.add(new String[]{DVR_PKG, DVR_ACT});
        if (isPkgInstalled(VEH_PKG)) out.add(new String[]{VEH_PKG, VEH_ACT});
        String[] key = {"harman", "gwm", "haval", "greatwall"};
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            for (ApplicationInfo ai : apps) {
                if (ai == null || ai.packageName == null) continue;
                String low = ai.packageName.toLowerCase(Locale.ROOT);
                boolean hit = false;
                for (String k : key) {
                    if (low.contains(k)) {
                        hit = true;
                        break;
                    }
                }
                if (!hit) continue;
                boolean dup = false;
                for (String[] o : out) {
                    if (o[0].equals(ai.packageName)) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) addPkgActs(pm, ai.packageName, out);
            }
        } catch (Throwable ignored) {
        }
        // 兜底：本机不是哈曼/长城系统时，至少把系统设置里能进的页列出来
        if (out.isEmpty()) addPkgActs(pm, "com.android.settings", out);
        return out;
    }

    /** 取一个包里的「工程 / 调试 / 工厂」类页面；普通 App 也能枚举，不用 root。
     *  先收工程/调试类，再收普通设置页，保证关键的排在前面 */
    private void addPkgActs(PackageManager pm, String pkg, List<String[]> out) {
        try {
            android.content.pm.PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES);
            if (pi == null || pi.activities == null) return;
            String[][] ROUNDS = {
                    {"engineer", "factory", "diag", "debug", "adb", "secret", "hidden", "servicemode", "vendor"},
                    {"setting"}
            };
            for (String[] KEY : ROUNDS) {
                for (android.content.pm.ActivityInfo a : pi.activities) {
                    if (a == null || a.name == null) continue;
                    String low = a.name.toLowerCase(Locale.ROOT);
                    boolean hit = false;
                    for (String k : KEY) {
                        if (low.contains(k)) {
                            hit = true;
                            break;
                        }
                    }
                    // 工程模式包的入口就叫 MainActivity，名字里没有 engineer，按包名收
                    if (!hit && pkg != null && (pkg.toLowerCase(Locale.ROOT).contains("engineermode")
                            || pkg.equals(HARMAN_PKG))) {
                        hit = true;
                    }
                    if (!hit) continue;
                    boolean dup = false;
                    for (String[] o : out) {
                        if (o[0].equals(pkg) && o[1].equals(a.name)) {
                            dup = true;
                            break;
                        }
                    }
                    if (dup) continue;
                    if (out.size() >= 24) return;
                    out.add(new String[]{pkg, a.name});
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private String shortAct(String name) {
        if (name == null) return "?";
        int i = name.lastIndexOf('.');
        String last = i >= 0 ? name.substring(i + 1) : name;
        if (last.endsWith("Activity")) last = last.substring(0, last.length() - 8);
        if (last.endsWith("Settings")) last = last.substring(0, last.length() - 8) + " Settings";
        if (last.endsWith("Mode")) last = last.substring(0, last.length() - 4) + " Mode";
        return last.trim().length() == 0 ? name : last.trim();
    }

    /** 厂商入口的中文名：先认哈曼几个主入口，再按 Activity 名里的关键词翻 */
    private String cnActLabel(String pkg, String act) {
        String pk = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        String low = act == null ? "" : act.toLowerCase(Locale.ROOT);
        // 包级先认：这几个包的主界面名字固定，跟类名叫什么无关
        if (pk.contains("engineermode") && low.endsWith("mainactivity")) return "工程模式";
        if (pk.contains("vehiclesetting")) return "车辆设置";
        if (pk.contains("hmi.image")) return "图库 / 环视";
        if (pk.contains("hmi.dvr") && (low.endsWith("mainactivity") || low.endsWith("dvrpreviewactivity")))
            return "行车记录仪";
        if (pk.contains("hmi.setting") && low.endsWith("mainactivity")) return "车机设置";
        if (pk.equals("com.android.car.settings") && low.endsWith("mainactivity")) return "车机原生设置";
        String[][] MAP = {
                {"manageunknownapp", "未知来源应用"},
                {"bluetooth", "蓝牙设置"},
                {"wifisetting", "Wi-Fi 设置"},
                {"datasettings", "数据连接"},
                {"displaysettings", "显示设置"},
                {"deviceinfo", "设备信息"},
                {"audiosettings", "声音设置"},
                {"audiodump", "音频转储"},
                {"applicationsettings", "应用管理"},
                {"appdetail", "应用详情"},
                {"adbswitch", "ADB 开关"},
                {"secretmenu", "隐藏菜单"},
                {"factorytest", "工厂模式"},
                {"factory", "工厂模式"},
                {"diagactivity", "诊断"},
                {"diagnostic", "诊断"},
                {"systeminfo", "系统信息"},
                {"settingshome", "设置首页"},
                {"blockedengineer", "工程页（已锁）"},
                {"engineermode", "工程模式"},
                {"engineer", "工程页"},
                {"servicemode", "工程服务"},
                {"coloractivity", "颜色校准"},
                {"dvrsetting", "记录仪设置"},
                {"dvrgallery", "记录仪相册"},
                {"dvrplayer", "记录仪播放"},
                {"dvrpreview", "记录仪预览"},
                {"carsetting", "车机原生设置"},
                {"settingactivity", "设置"},
                {"setting", "设置"}
        };
        String leaf = low.lastIndexOf('.') >= 0 ? low.substring(low.lastIndexOf('.') + 1) : low;
        for (String[] kv : MAP) {
            if (leaf.contains(kv[0])) return kv[1];
        }
        return shortAct(act);
    }

    /** Activity 类名末段（英文原名，给副标题当"翻译"用） */
    private String rawAct(String act) {
        if (act == null) return "?";
        int i = act.lastIndexOf('.');
        return i >= 0 ? act.substring(i + 1) : act;
    }

    private void openVendorComponent(final String pkg, final String act) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, act));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            Logger.i("厂商入口：打开 " + pkg + "/" + act);
        } catch (Throwable e) {
            toast("打不开「" + cnActLabel(pkg, act) + "」：这页没对外开放，只有系统自己调得动");
        }
    }

    private View vendorRow(final String pkg, final String act) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.px(12), 0, Ui.px(12));
        row.setClickable(true);
        Ui.press(row);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        String cn = cnActLabel(pkg, act);
        String en = rawAct(act);
        col.addView(Ui.text(this, cn, 22, Ui.TEXT, true));
        TextView sub = Ui.text(this, cn.equals(en) ? pkg : en + " · " + pkg, 15, 0xFF8A8A9B, false);
        Ui.marginTop(sub, 5);
        col.addView(sub);
        row.addView(col);
        TextView go = Ui.text(this, "打开 ›", 19, 0xFF8B5CF6, true);
        row.addView(go);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openVendorComponent(pkg, act);
            }
        });
        return row;
    }

    /** 哈曼 / 长城 主机入口：扫出本机能进的工程页，点一下直接跳 */
    private void buildVendorPage(LinearLayout page) {
        LinearLayout card = page_append_card(page);
        card.addView(Ui.text(this, "哈曼 / 长城 主机入口", 30, Ui.TEXT, true));
        TextView d = Ui.text(this,
                "原厂 OTA（GWM_EXT_R12.9 / Android 8.1）：工程模式是独立包 com.harman.gwm.hmi.engineermode，"
                        + "系统设置 com.harman.gwm.hmi.setting（11 页），原生设置 com.android.car.settings。"
                        + "ADB 开关在工程模式第 20 页：ADB Enable/Disable → 启用ADB。",
                21, 0xFFB9B9C8, false);
        d.setLayoutParams(lpTop(6));
        card.addView(d);

        vendorPkgRow = Ui.text(this, "", 19, 0xFF8A8A9B, false);
        vendorPkgRow.setLayoutParams(lpTop(8));
        card.addView(vendorPkgRow);
        vendorEngRow = Ui.text(this, "", 19, 0xFF8A8A9B, false);
        vendorEngRow.setLayoutParams(lpTop(4));
        card.addView(vendorEngRow);
        refreshVendorPkgRow();
        card.addView(Ui.divider(this));

        Button engBtn = Ui.button(this, "一键进哈曼工程模式", true);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, Ui.px(76));
        elp.topMargin = Ui.px(12);
        engBtn.setLayoutParams(elp);
        engBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isPkgInstalled(HARMAN_ENG_PKG)) {
                    openVendorComponent(HARMAN_ENG_PKG, HARMAN_ENG_ACT);
                } else {
                    toast("本机没有哈曼工程模式包，真车上才有；模拟器里进不去");
                }
            }
        });
        card.addView(engBtn);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutParams(lpTop(6));

        Button scan = Ui.button(this, "扫描本机厂商入口", true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.px(76));
        blp.topMargin = Ui.px(14);
        scan.setLayoutParams(blp);
        scan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                list.removeAllViews();
                List<String[]> items = scanVendorEntries();
                refreshVendorPkgRow();
                if (items.isEmpty()) {
                    TextView t = Ui.text(MainActivity.this, "没扫到哈曼 / 长城相关的入口页。可以在「关于」里把车机的包名（或工程模式那页的截图）发我，我照着补候选。",
                            19, 0xFF8A8A9B, false);
                    t.setLayoutParams(lpTop(14));
                    list.addView(t);
                    return;
                }
                int harman = 0;
                for (int i = 0; i < items.size(); i++) {
                    String p = items.get(i)[0];
                    if (HARMAN_PKG.equals(p) || HARMAN_ENG_PKG.equals(p) || CAR_SET_PKG.equals(p)) harman++;
                }
                for (int i = 0; i < items.size(); i++) {
                    if (i > 0) list.addView(Ui.divider(MainActivity.this));
                    list.addView(vendorRow(items.get(i)[0], items.get(i)[1]));
                }
                TextView tip = Ui.text(MainActivity.this,
                        "共 " + items.size() + " 个页" + (harman > 0 ? "，其中 " + harman + " 个来自哈曼原厂包" : "")
                                + "；点不开的那些说明被系统锁了，只能系统自己调。",
                        18, 0xFF8A8A9B, false);
                tip.setLayoutParams(lpTop(10));
                list.addView(tip);
                toast("扫到 " + items.size() + " 个厂商入口");
            }
        });
        card.addView(scan);
        card.addView(list);
    }

    // ---- 配置导入导出 ----

    private File exportConfig() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir != null && !dir.exists()) dir.mkdirs();
            File f = new File(dir, "config_backup.json");
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(cfg.toJson().toString(2).getBytes("UTF-8"));
            fos.close();
            Logger.i("参数已导出到 " + f.getAbsolutePath());
            return f;
        } catch (Exception e) {
            Logger.e("导出参数失败: " + e);
            return null;
        }
    }

    private String readAll(File f) throws Exception {
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line).append('\n');
        br.close();
        return sb.toString();
    }
}




