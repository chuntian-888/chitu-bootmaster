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
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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

/**
 * 主界面：左侧导航 + 右侧内容，按 1920x720 设计稿缩放。
 */
public class MainActivity extends Activity {

    /** v1.9.36：主界面只留开机任务自启，其余全部收进「高级设置」
     *  v1.9.46：内存清理按用户要求提回侧边栏，排在「开机启动」下面 */
    private static final String[] TABS = {"开机启动", "内存清理", "高级设置", "运行日志"};
    /** 侧栏图标字（单字，不依赖图片资源） */
    private static final String[] NAV_ICON = {"启", "清", "设", "志"};
    /** 侧栏细线条图标类型（Canvas 绘制，替代汉字字形） */
    private static final int[] NAV_ICON_TYPE = {NavIcon.POWER, NavIcon.CLEAN, NavIcon.GEAR, NavIcon.LOG};
    /** 竖屏侧边栏用短标签，避免 178 宽的侧栏里被截断 */
    private static final String[] NAV_SHORT = {"启动", "清理", "设置", "日志"};

    /** 每页副标题 */
    private static final String[] PAGE_SUB = {
            "开机拉起哪些应用、按什么顺序 —— 只留这一件事",
            "实时看占用、一键清后台、定开机自动清理",
            "延时、重试、附加动作、权限自检、设备与备份",
            "每次开机拉起过程的时间线记录"};

    private Config cfg;
    private FrameLayout contentBox;
    private LinearLayout content;
    /** 拖拽时承载「浮起来那一行」的顶层容器（和应用界面同一坐标系） */
    private FrameLayout overlayHost;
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
    /** 导航分组：0 开机启动/内存清理，1 高级设置/运行日志。跨组不做长距离滑动 */
    private static final int[] NAV_GROUP = {0, 0, 1, 1};
    private final Handler ui = new Handler();

    private final List<AppEntry> apps = new ArrayList<>();
    private boolean appsLoading = false;
    private boolean appsLoaded = false;
    private boolean showSystem = true;
    private String searchKey = "";
    private int currentTab = 0;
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
        cfg = Config.load(this);

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        buildShell();
        showTab(0);
        loadApps(null);
        startClock();

        // v1.9.33：打开软件自动执行（开关开了才跑，60 秒内不重复）
        maybeRunOnAppOpen();
    }

    /** 权限引导弹窗是否正显示：避免 onResume 反复叠加 */
    private boolean permDialogShowing = false;
    private String lastPermSig = null;

    /** 每次回到界面（含首次安装后第一次打开）都查一遍权限，缺就弹，补齐了自然不再弹 */
    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                // 从系统设置页回来，自检的真假值可能变了，按需重画高级设置页
                if (!permDialogShowing && currentTab == 2 && permSigChanged()) showTab(2);
                if (!permDialogShowing) maybeShowPermGuide();
            }
        }, 900);
    }

    private String permSig() {
        return (hasOverlay() ? "1" : "0") + (isIgnoringBattery() ? "1" : "0")
                + (notificationsOn() ? "1" : "0") + (bootAutoStartMarked() ? "1" : "0");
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

    // ================= 外壳 =================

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
        shell.addView(root, new FrameLayout.LayoutParams(-1, -1));
        overlayHost = new FrameLayout(this);
        shell.addView(overlayHost, new FrameLayout.LayoutParams(-1, -1));
        setContentView(shell);
        Fonts.apply(root);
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
        rail.setBackground(Ui.bgStroke(Ui.SIDE, R_RAIL, Ui.LINE, 1));
        rail.setPadding(Ui.px(10), Ui.px(20), Ui.px(10), Ui.px(18));
        Ui.shadow(rail, 12);
        outer.addView(rail, new LinearLayout.LayoutParams(-1, -1));

        // —— 品牌：紫青渐变方块 + 白色闪电（不再复用「启」字，避免和第二个导航项重字） ——
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(Ui.gradDiag(Ui.GRAD_COOL, 18));
        Ui.shadow(logoBox, 10);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.px(52), Ui.px(52));
        llp.bottomMargin = Ui.px(22);
        logoBox.setLayoutParams(llp);
        NavIcon bolt = new NavIcon(this, NavIcon.LOGO);
        bolt.setIconColor(0xFFFFFFFF);
        logoBox.addView(bolt, new FrameLayout.LayoutParams(Ui.px(30), Ui.px(30), Gravity.CENTER));
        rail.addView(logoBox);

        // —— 导航组：外层 FrameLayout，选中高亮块在图标背后滑动 ——
        navRowPx = Ui.px(ROW_H);
        navGapPx = Ui.px(GAP_IN);
        navPillIdx = -1;

        FrameLayout navBox = new FrameLayout(this);
        navBox.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

        navPill = new View(this);
        navPill.setBackground(Ui.gradPill(Ui.GRAD_PRIMARY));
        Ui.shadow(navPill, 14);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, Ui.px(52));
        plp.gravity = Gravity.TOP;
        navBox.addView(navPill, plp);

        LinearLayout navCol = new LinearLayout(this);
        navCol.setOrientation(LinearLayout.VERTICAL);
        navCol.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
        // 层级要比背后那块高亮胶囊高，否则选中项的图标会被胶囊盖住（elevation 会改变绘制顺序）
        navCol.setElevation(Ui.px(16));
        for (int i = 0; i < TABS.length; i++) {
            navCol.addView(navItem(i));
        }
        navBox.addView(navCol);
        rail.addView(navBox);

        View filler = new View(this);
        filler.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        rail.addView(filler);

        TextView ver = Ui.text(this, "v" + BuildConfig.VERSION_NAME, 13, Ui.TEXT_DIM, false);
        ver.setGravity(Gravity.CENTER);
        if (!p) rail.addView(ver);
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
        pageSub.setSingleLine(true);
        pageSub.setEllipsize(TextUtils.TruncateAt.END);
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

    /** 一个侧边栏条目：细线条图标 + 全称文字（选中态由背后那块渐变胶囊负责） */
    private View navItem(final int idx) {
        final boolean p = Ui.portrait;

        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setTag(idx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.px(ROW_H));
        lp.topMargin = Ui.px(idx == 0 ? 0 : GAP_IN);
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

    /** 根据 currentTab 刷新侧边栏选中态：选中行沉到渐变胶囊里，图标与全称一起提亮 */
    private void refreshNav() {
        for (int i = 0; i < navItems.size(); i++) {
            LinearLayout item = navItems.get(i);
            boolean on = i == currentTab;
            NavIcon icon = (NavIcon) item.getChildAt(0);
            TextView label = (TextView) item.getChildAt(1);
            icon.setIconColor(on ? 0xFFFFFFFF : 0xFFA6A6B8);
            icon.setAlpha(on ? 1f : 0.92f);
            label.setTextColor(on ? 0xFFFFFFFF : 0xFFB9B9C8);
            label.setTypeface(on ? Fonts.bold() : Fonts.regular());
        }
        moveNavPill(currentTab);
        if (pageTitle != null) {
            pageTitle.setText(TABS[currentTab]);
        }
        if (pageSub != null) {
            pageSub.setText(PAGE_SUB[currentTab]);
        }
    }

    private int navPillY(int idx) {
        return idx * (navRowPx + navGapPx) + Ui.px((56 - 52) / 2f);
    }

    /**
     * 高亮块动效（对齐 AGENTS.md 的动效规范）：
     * 同分组内切换 → 200ms 平滑滑动；跨分组切换 → 80ms 淡出 + 换位 + 80ms 淡入，
     * 不做长距离滑动扫过无关菜单项。首次布局直接落位，不播动画。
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
        boolean sameGroup = NAV_GROUP[from] == NAV_GROUP[idx];
        navPillIdx = idx;
        if (sameGroup) {
            Logger.i("侧栏高亮: 组内滑动 " + TABS[from] + " → " + TABS[idx] + "（200ms）");
            navPill.animate().y(target).alpha(1f).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            Logger.i("侧栏高亮: 跨组淡入淡出 " + TABS[from] + " → " + TABS[idx] + "（80+80ms）");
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
                page = buildSettings();
                break;
            case 3:
                page = buildLogs();
                break;
            default:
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

    // ================= 总控台 =================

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
        c2.addView(statusRow("开机广播接收", "已注册（BOOT_COMPLETED / QUICKBOOT）", Ui.OK, null));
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

        // v1.9.45：动作清单里「返回键 / 最近任务 / 通知栏」这三项要靠无障碍服务
        c2.addView(statusRow("无障碍服务",
                ActionService.ready() ? "已开（返回键 / 最近任务 / 通知栏都能用）" : "没开（这三类动作执行不了）",
                ActionService.ready() ? Ui.OK : Ui.WARN, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                            toast("在无障碍列表里找到「赤兔自启」打开开关（只用来按返回键 / 开最近任务，不读界面内容）");
                        } catch (Exception e) {
                            toast("这台车机打不开无障碍设置页");
                        }
                    }
                }));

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

        // ① 开机自启：总开关 + 全部时间参数 + 附加动作（原来散成 3 张卡，v1.9.49 合成 2 张）
        page.addView(sectionLabel("开机自启与延时"));
        page.addView(buildAdvanced());

        // ② 打开软件自动执行：独立一段，和「开机自启」是两回事，别混在一起看
        page.addView(sectionLabel("打开软件自动执行"));
        page.addView(buildAppOpenCard());

        // ③ 自检：手动触发 + 权限状态 + 执行序列
        page.addView(sectionLabel("自检与调试"));
        page.addView(buildDebugAndCheck());

        // ④ 厂商入口：工程模式 / 图库 / 记录仪 等原厂页直达
        page.addView(sectionLabel("车机厂商入口"));
        buildVendorPage(page);

        // ⑤ 设备信息与备份：权限开关不再重复放这里，统一在「自检与调试」里看状态
        page.addView(sectionLabel("设备与备份"));
        page.addView(buildAbout());
        return page;
    }

    /** 打开软件自动执行：开关 + 等待（v1.9.49 从 buildSettings 里抽出来独立成卡） */
    private LinearLayout buildAppOpenCard() {
        LinearLayout c0 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout ocRow = Ui.row(this);
        LinearLayout ocCol = new LinearLayout(this);
        ocCol.setOrientation(LinearLayout.VERTICAL);
        ocCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        ocCol.addView(Ui.text(this, "打开软件自动执行", 30, Ui.TEXT, true));
        TextView c0d = Ui.text(this, "打开本应用就走一遍当前任务，不用等车机重启；适合点完桌面图标马上验证。", 21, 0xFFB9B9C8, false);
        Ui.marginTop(c0d, 6);
        ocCol.addView(c0d);
        ocRow.addView(ocCol);
        ToggleView swOpen = makeToggle(cfg.runOnAppOpen);
        swOpen.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                cfg.runOnAppOpen = isChecked;
                save();
                toast(isChecked ? "已开启：打开本应用后自动执行当前任务" : "已关闭：打开本应用不再自动执行");
            }
        });
        ocRow.addView(swOpen);
        c0.addView(ocRow);
        c0.addView(Ui.divider(this));
        c0.addView(sliderRow("自动执行前等待", "打开后先等几秒，留点时间点按钮（0 ~ 30 秒）",
                0, 30, cfg.appOpenDelaySec, "秒", new OnNum() {
                    @Override
                    public void onNum(int v) {
                        cfg.appOpenDelaySec = v;
                        save();
                    }
                }));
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

    // ================= 开机任务编排 =================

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

    // ================= 任务列表（v1.9.33）=================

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
        Logger.i("打开软件自动执行：等 " + d + " 秒后开始，任务「" + cfg.currentTaskName() + "」");
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                startBootService(false, "打开软件自动执行");
            }
        }, d * 1000L);
    }

    // ================= 原厂界面直达（主界面顶部） =================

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

    private LinearLayout buildItems() {
        LinearLayout page = page();

        // v1.9.38：主界面只留「开机任务」本身，所有开关统一收进「高级设置」
        TextView hint = Ui.text(this, "开关都在「高级设置」；这里只管开机拉起什么、按什么顺序。",
                19, 0xFF8A8A9B, false);
        hint.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        page.addView(hint);

        // 原厂界面直达：真车上这几个包都在，按一下就跳过去（模拟器没装的自动变灰）
        page.addView(buildVendorShortcutCard());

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
                startBootService(true);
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

    // ================= 长按拖动排序（不重建页面，只挪 view） =================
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
                if (pkg.equals(a.pkg)) return a.icon;
            }
        }
        return null;
    }

    /** 新建一步：Tasker 式操作清单 —— 先选「做什么」，再设参数，最后加进序列 */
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

        addActionGroup(list, "应用与界面");
        list.addView(actionRow("▶", "启动应用", "从车机已装的应用里挑，可按名称或包名搜", Config.TYPE_APP, null, dlg, box, host));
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
        list.addView(actionRow("⏱", "等待 N 秒", "这一段什么都不做", Config.TYPE_WAIT, null, dlg, box, host));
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
                        else if (currentTab == 0) showTab(0);
                    }
                });
            }
        }, "app-scan").start();
    }

    // ================= 高级设置 =================

    private LinearLayout buildAdvanced() {
        LinearLayout page = page();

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
        // v1.9.37：唤醒屏幕、自动解锁两项已按用户要求下线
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
        c2.addView(toggle("开机打开 WiFi", "Android 8 车机有效，Android 10+ 会被系统限制", cfg.wifiOn, new OnToggle() {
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
        c2.addView(toggle("启动后显示本应用界面", "便于确认开机自启是否真的执行了", cfg.showSelf, new OnToggle() {
            @Override
            public void onToggle(boolean v) {
                cfg.showSelf = v;
                save();
            }
        }));
        c2.addView(Ui.divider(this));
        c2.addView(sliderRow("媒体音量", "0 = 静音，15 = 最大；最左 -1 表示不碰系统音量", -1, 15, cfg.mediaVolume, "档", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.mediaVolume = v;
                save();
            }
        }));
        return page;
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
        row.addView(sw);        return row;
    }

    // ================= 日志 =================

    private LinearLayout buildLogs() {
        LinearLayout page = page();
        LinearLayout bar = Ui.row(this);
        page.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        Button refresh = Ui.button(this, "刷新", false);
        refresh.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(160), Ui.px(76)));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTab(3);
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
                showTab(3);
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
                File f = Logger.export(MainActivity.this);
                toast(f == null ? "导出失败" : "已导出到：" + f.getAbsolutePath());
            }
        });
        bar.addView(exp);

        LinearLayout c = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(16);
        c.setLayoutParams(lp);
        page.addView(c);
        StringBuilder sb = new StringBuilder();
        for (String s : Logger.lines()) sb.append(s).append('\n');
        TextView tv = Ui.text(this, sb.length() == 0 ? "暂无日志" : sb.toString(), 20, 0xFFD8E1EC, false);
        tv.setTextIsSelectable(true);
        c.addView(tv);
        return page;
    }

    // ================= 关于 =================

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
        c1.addView(kv("应用版本", BuildConfig.VERSION_NAME + "（x86 32 位车机版 · 横竖屏自适应）"));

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
                    showTab(2);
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
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("恢复默认")
                        .setMessage("会清空所有启动项与参数，确定吗？")
                        .setPositiveButton("确定恢复", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                cfg = new Config();
                                save();
                                showTab(2);
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
        c3.addView(reset);

        TextView ver = Ui.text(this, "赤兔自启 v" + BuildConfig.VERSION_NAME + " · 纯 Java 实现 · 无第三方依赖 · 适配 Android 5.0 ~ 8.1 的 x86 车机", 22, 0xFFB9B9C8, false);
        Ui.marginTop(ver, 18);
        page.addView(ver);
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

    // ================= 通用 =================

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
        try {
            Intent i = new Intent(this, BootService.class);
            i.setAction(BootService.ACTION_RUN);
            i.putExtra(BootService.EXTRA_SIMULATE, simulate);
            i.putExtra(BootService.EXTRA_SOURCE, source);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
            else startService(i);
            toast(simulate ? "模拟启动已开始，去日志页看过程"
                    : ("打开软件自动执行".equals(source) ? "已自动开始执行当前任务，去日志页看过程" : "已开始执行开机启动流程"));
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (currentTab == 3) showTab(3);
                }
            }, 1500);
        } catch (Exception e) {
            toast("启动服务失败：" + e);
        }
    }

    // ================= 内存清理 =================

    /** 三个大号数值块（已用 / 可用 / 总量），字号放大到一眼能看清 */
    private final TextView[] memStats = new TextView[3];
    private TextView memPctTx;
    private TextView memResultTx;
    private LinearLayout memBar;
    /** 最近一次扫描/清理的明细与统计，供「查看明细」用 */
    private List<MemCleaner.Entry> lastMemDetail;
    private MemCleaner.Result lastMemResult;
    private TextView memDetailLink;

    private LinearLayout statBlock(String label, int idx, int valueColor) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(Ui.bgStroke(0x14FFFFFF, 16, Ui.LINE, 1));
        b.setPadding(Ui.px(18), Ui.px(13), Ui.px(18), Ui.px(13));
        b.addView(Ui.text(this, label, 24, 0xFFB9B9C8, false));
        // 竖屏三块并排时单块内宽只有 180 左右，36 号会把「1553 MB」挤成两行
        TextView v = Ui.text(this, "-- MB", Ui.portrait ? 29 : 36, valueColor, true);
        Ui.marginTop(v, 7);
        b.addView(v);
        memStats[idx] = v;
        return b;
    }

    private LinearLayout buildMemPage() {
        LinearLayout page = page();

        // ① 占用卡片：百分比超大号 + 三个数值块 + 渐变进度条
        LinearLayout c1 = Ui.cardAccent(this, LinearLayout.VERTICAL);
        page.addView(c1, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout headRow = Ui.row(this);
        LinearLayout hl = new LinearLayout(this);
        hl.setOrientation(LinearLayout.VERTICAL);
        hl.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        hl.addView(Ui.text(this, "内存占用", 30, Ui.TEXT, true));
        TextView hsub = Ui.text(this, "实时读取车机内存 · 每 3 秒刷新", 24, Ui.TEXT_SUB, false);
        Ui.marginTop(hsub, 7);
        hl.addView(hsub);
        headRow.addView(hl);

        memPctTx = Ui.text(this, "--", 56, Ui.ACCENT, true);
        headRow.addView(memPctTx);
        c1.addView(headRow);

        LinearLayout stats = Ui.row(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.px(18);
        stats.setLayoutParams(slp);
        LinearLayout b1 = statBlock("已用", 0, Ui.TEXT);
        LinearLayout b2 = statBlock("可用", 1, Ui.OK);
        LinearLayout b3 = statBlock("总量", 2, Ui.TEXT_SUB);
        stats.addView(b1, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams b2p = new LinearLayout.LayoutParams(0, -2, 1f);
        b2p.leftMargin = Ui.px(12);
        stats.addView(b2, b2p);
        LinearLayout.LayoutParams b3p = new LinearLayout.LayoutParams(0, -2, 1f);
        b3p.leftMargin = Ui.px(12);
        stats.addView(b3, b3p);
        c1.addView(stats);

        memBar = new LinearLayout(this);
        memBar.setOrientation(LinearLayout.HORIZONTAL);
        memBar.setBackground(Ui.bg(0xFF232330, 999));
        LinearLayout.LayoutParams mbp = new LinearLayout.LayoutParams(-1, Ui.px(18));
        mbp.topMargin = Ui.px(18);
        memBar.setLayoutParams(mbp);
        c1.addView(memBar);

        // ② 一键清理
        LinearLayout c2 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(-1, -2);
        c2lp.topMargin = Ui.px(16);
        page.addView(c2, c2lp);

        c2.addView(Ui.text(this, "一键清理", 30, Ui.TEXT, true));
        TextView tip = Ui.text(this, "清理后台应用进程并回收页缓存；已加入开机任务的应用、桌面、当前前台应用会自动跳过，不会被误杀。",
                24, 0xFFB9B9C8, false);
        Ui.marginTop(tip, 12);
        c2.addView(tip);

        memResultTx = Ui.text(this, "● 尚未清理", 24, Ui.TEXT_SUB, false);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(18);
        memResultTx.setLayoutParams(rlp);
        c2.addView(memResultTx);

        // 明细入口：扫完/清完才出现，点开就是逐个应用的状态与原因
        memDetailLink = Ui.text(this, "查看明细 ›", 23, Ui.CYAN, true);
        Ui.marginTop(memDetailLink, 12);
        memDetailLink.setVisibility(View.GONE);
        memDetailLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMemDetail(lastMemDetail, lastMemResult);
            }
        });
        c2.addView(memDetailLink);

        LinearLayout btns = Ui.row(this);
        LinearLayout.LayoutParams b1lp = new LinearLayout.LayoutParams(-1, Ui.px(80));
        b1lp.topMargin = Ui.px(16);
        Button normalBtn = Ui.button(this, "立即清理后台", true);
        normalBtn.setLayoutParams(b1lp);
        normalBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                memResultTx.setText("正在清理…");
                runClean();
            }
        });
        btns.addView(normalBtn);
        c2.addView(btns);

        Button scanBtn = Ui.button(this, "扫描后台明细（只看不清）", false);
        LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(-1, Ui.px(72));
        scanLp.topMargin = Ui.px(14);
        scanBtn.setLayoutParams(scanLp);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doScanOnly();
            }
        });
        c2.addView(scanBtn);

        // ③ 自动清理设置
        LinearLayout c3 = Ui.card(this, LinearLayout.VERTICAL);
        LinearLayout.LayoutParams c3lp = new LinearLayout.LayoutParams(-1, -2);
        c3lp.topMargin = Ui.px(16);
        page.addView(c3, c3lp);

        c3.addView(Ui.text(this, "开机自动清理", 30, Ui.TEXT, true));

        LinearLayout r1 = Ui.row(this);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(-1, -2);
        r1lp.topMargin = Ui.px(16);
        r1.setLayoutParams(r1lp);
        LinearLayout t1 = new LinearLayout(this);
        t1.setOrientation(LinearLayout.VERTICAL);
        t1.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        t1.addView(Ui.text(this, "每次开机自动清理一次", 23, Ui.TEXT, false));
        TextView d1 = Ui.text(this, "在所有启动项拉起完成后执行，避免把刚启动的导航/音乐清掉", 24, 0xFFB9B9C8, false);
        Ui.marginTop(d1, 6);
        t1.addView(d1);
        r1.addView(t1);
        ToggleView sw1 = makeToggle(cfg.memCleanOnBoot);
        sw1.setOnChecked(new ToggleView.OnChecked() {
            @Override
            public void onChecked(boolean isChecked) {
                cfg.memCleanOnBoot = isChecked;
                save();
                toast(isChecked ? "开机自动清理已开启" : "开机自动清理已关闭");
            }
        });
        r1.addView(sw1);
        c3.addView(r1);

        c3.addView(Ui.divider(this));

        c3.addView(sliderRow("清理前等待", "所有启动项拉起完成后，再等这么多秒才开始清理（0 ~ 30 秒）", 0, 30, cfg.memCleanDelaySec, "秒", new OnNum() {
            @Override
            public void onNum(int v) {
                cfg.memCleanDelaySec = v;
                save();
            }
        }));

        // 首次渲染 + 定时刷新
        refreshMem();
        final Runnable loop = new Runnable() {
            @Override
            public void run() {
                if (currentTab != 1) return;
                if (memBar == null || memBar.getParent() == null) return;
                refreshMem();
                ui.postDelayed(this, 3000);
            }
        };
        ui.postDelayed(loop, 3000);

        return page;
    }

    private void refreshMem() {
        try {
            MemCleaner.Stat s = MemCleaner.stat(this);
            if (memPctTx != null) memPctTx.setText(s.usedPct + "%");
            if (memStats[0] != null) memStats[0].setText(s.usedMb() + " MB");
            if (memStats[1] != null) memStats[1].setText(s.availMb + " MB");
            if (memStats[2] != null) memStats[2].setText(s.totalMb + " MB");
            if (memBar == null) return;
            int used = Math.max(2, Math.min(98, s.usedPct));
            memBar.removeAllViews();
            View f = new View(this);
            // 进度条用紫→粉渐变，和主按钮同色系
            f.setBackground(Ui.grad(new int[]{0xFF7C3AED, 0xFFEC4899}, 999));
            memBar.addView(f, new LinearLayout.LayoutParams(0, -1, used));
            View rest = new View(this);
            rest.setBackgroundColor(0x00000000);
            memBar.addView(rest, new LinearLayout.LayoutParams(0, -1, 100 - used));
        } catch (Exception e) {
            Logger.e("刷新内存信息失败: " + e);
        }
    }

    private void runClean() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MemCleaner.Result r;
                try {
                    r = MemCleaner.clean(MainActivity.this, cfg.activeItems());
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (memResultTx != null) memResultTx.setText("清理失败：" + e);
                        }
                    });
                    return;
                }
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
                        sb.append(" · 可用 ").append(r.availAfterMb).append(" / ").append(r.totalMb).append(" MB");
                        if (memResultTx != null) memResultTx.setText(sb.toString());
                        Logger.i("内存清理：" + sb + (r.listLimited ? "｜本机读不到运行状态（Android 8+ 限制），按已安装应用下发" : "")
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
                    }
                });
            }
        }, "mem-clean").start();
    }

    /** 只扫描、不清理：先把「谁在后台、谁会被跳过」摆出来看 */
    private void doScanOnly() {
        if (memResultTx != null) memResultTx.setText("正在扫描后台进程…");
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
                        lastMemDetail = list;
                        lastMemResult = null;
                        if (memResultTx != null) {
                            memResultTx.setText("扫描完成：共 " + list.size() + " 条，可清理 " + cand + " 个，跳过 " + skip + " 个"
                                    + (limited ? "｜本机读不到运行状态（Android 8+ 限制），按已安装应用估算" : ""));
                        }
                        if (memDetailLink != null) {
                            memDetailLink.setText("查看扫描明细（" + list.size() + "）›");
                            memDetailLink.setVisibility(View.VISIBLE);
                        }
                        Logger.i("内存扫描完成：共 " + list.size() + " 条，可清理 " + cand + " 个，跳过 " + skip + " 个");
                        openMemDetail(list, null);
                    }
                });
            }
        }, "mem-scan").start();
    }

    // ================= 首次权限引导 =================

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


