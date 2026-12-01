package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     engine 后台进程扫描与清理（killBackgroundProcesses） MainActivity 内存页 M17 ActivityManager
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内存清理引擎（v1.9.28 起只有普通清理一种方式，ROOT 深度清理已下线）。
 *
 * 清理手段：ActivityManager.killBackgroundProcesses(pkg)，把后台进程清掉，
 *          系统会把它们的匿名页回收，可用内存随即上升，不需要 root。
 *
 * 扫描分两条路：
 *  1) 优先读 ActivityManager.getRunningAppProcesses()，拿到真正"活着"的进程、
 *     进程名、importance 等级 —— 这是判断「该不该清、为什么跳过」的依据；
 *  2) Android 8.0 起普通应用只能读到自己一个进程，此时退化为
 *     「有桌面入口的已安装应用」清单，明细里会标注读不到运行状态。
 *
 * 保护名单（按顺序判断，都会写进明细的原因里）：
 *     本应用 → 车机桌面 → 当前输入法 → 系统界面(systemui) → 系统常驻(persistent)
 *     → 前台/可见(importance ≤ VISIBLE) → 「开机启动项」里启用中的应用。
 */
public class MemCleaner {

    // ---- 明细里每个应用的状态 ----
    public static final int ST_CAND = 0;      // 可清理（还没动）
    public static final int ST_KILLED = 1;    // 已清理
    public static final int ST_FAIL = 2;      // 发了 kill 但进程还在 / 被拒绝
    public static final int ST_SELF = 3;      // 跳过：本应用
    public static final int ST_HOME = 4;      // 跳过：车机桌面
    public static final int ST_IME = 5;       // 跳过：当前输入法
    public static final int ST_SYSUI = 6;     // 跳过：系统界面
    public static final int ST_PERSIST = 7;   // 跳过：系统常驻
    public static final int ST_FG = 8;        // 跳过：前台/可见
    public static final int ST_KEEPITEM = 9;  // 跳过：在开机启动项里
    public static final int ST_IDLE = 10;     // 未在运行（只是列出来看看）
    public static final int ST_SYSPKG = 11;   // 跳过：系统预装应用
    public static final int ST_A11Y = 12;     // 跳过：正在提供无障碍服务（按键映射/辅助类）
    public static final int ST_USERAPP = 13;  // 跳过：用户自己装的第三方应用（读不到运行状态时不动）

    /** 明细的一行 */
    public static class Entry {
        public String pkg = "";
        public String label = "";
        public String proc = "";
        public String reason = "";
        public int status = ST_CAND;
        /** 运行时等级：100 前台 / 200 可见 / 300 服务 / 400 缓存 / -1 未知 */
        public int importance = -1;
        public boolean system;
        public boolean persistent;
        /** 是否在这次运行里被读到过（false = 未在运行） */
        public boolean alive;
        /** 只确认指令已下发（读不到运行状态时），状态胶囊显示「已下发」而不是「已清理」 */
        public boolean sentOnly;
        public boolean skipped() {
            return status == ST_SELF || status == ST_HOME || status == ST_IME || status == ST_SYSUI
                    || status == ST_PERSIST || status == ST_FG || status == ST_KEEPITEM || status == ST_IDLE
                    || status == ST_SYSPKG || status == ST_A11Y || status == ST_USERAPP;
        }

        public String stateText() {
            switch (status) {
                case ST_KILLED: return sentOnly ? "已下发" : "已清理";
                case ST_FAIL: return "没清掉";
                case ST_CAND: return "待清理";
                case ST_SELF: return "跳过 · 本应用";
                case ST_HOME: return "跳过 · 桌面";
                case ST_IME: return "跳过 · 输入法";
                case ST_SYSUI: return "跳过 · 系统界面";
                case ST_PERSIST: return "跳过 · 系统常驻";
                case ST_FG: return "跳过 · 前台";
                case ST_KEEPITEM: return "跳过 · 启动项";
                case ST_SYSPKG: return "跳过 · 系统应用";
                case ST_A11Y: return "跳过 · 无障碍";
                case ST_USERAPP: return "跳过 · 你装的";
                default: return "未在运行";
            }
        }
    }

    public static class Stat {
        public long totalMb;
        public long availMb;
        public int usedPct;

        public long usedMb() {
            return Math.max(0, totalMb - availMb);
        }
    }

    public static class Result {
        public long totalMb;
        public long availBeforeMb;
        public long availAfterMb;
        public int candidates;
        public int killed;
        public int failed;
        /** 总明细条数（含跳过的） */
        public int scanned;
        /** 本次真正读到的运行中进程数（0 表示 ROM 不给读） */
        public int runningCount;
        public boolean listLimited;
        public String note = "";
        /** 明细列表，供界面「查看明细」用 */
        public List<Entry> details = new ArrayList<>();

        public int skipped() {
            int n = 0;
            for (Entry e : details) if (e.skipped()) n++;
            return n;
        }

        public int freedMb() {
            return (int) Math.max(0, availAfterMb - availBeforeMb);
        }
    }

    public static Stat stat(Context ctx) {
        Stat s = new Stat();
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.totalMb = mi.totalMem / (1024 * 1024);
            s.availMb = mi.availMem / (1024 * 1024);
            s.usedPct = (int) ((s.totalMb - s.availMb) * 100 / Math.max(1, s.totalMb));
        } catch (Exception e) {
            s.totalMb = 1;
            s.availMb = 0;
            s.usedPct = 0;
        }
        return s;
    }

    // ==================== 扫描 ====================

    /**
     * 扫描后台应用，返回带原因的明细（不执行清理）。
     * 界面上的「扫描明细」按钮和清理流程都走这里。
     */
    public static List<Entry> scan(Context ctx, List<Config.Item> keepItems) {
        List<Entry> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);

        String self = ctx.getPackageName();
        String home = homePackage(ctx);
        String ime = defaultImePackage(ctx);

        // 开机启动项里启用的应用：清掉会把刚拉起的导航/音乐打断
        Set<String> keep = new HashSet<>();
        if (keepItems != null) {
            for (Config.Item it : keepItems) {
                if (it != null && it.enabled && it.pkg != null && it.pkg.length() > 0) keep.add(it.pkg);
            }
        }

        // 正在提供无障碍服务的应用（按键映射、自动化脚本、悬浮球一类）必须放过：
        // 这类工具的功能全靠无障碍服务常驻，一旦被清掉，用户会觉得"映射/按键突然没反应了"。
        Set<String> a11y = a11yPackages(ctx);

        // ① 读运行中的进程
        Map<String, Integer> imp = new LinkedHashMap<>();
        Map<String, String> proc = new LinkedHashMap<>();
        boolean limited = true;
        try {
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            int counted = 0;
            if (rl != null) {
                for (ActivityManager.RunningAppProcessInfo ri : rl) {
                    if (ri == null || ri.pkgList == null) continue;
                    for (String p : ri.pkgList) {
                        if (p == null || p.length() == 0) continue;
                        Integer cur = imp.get(p);
                        if (cur == null || ri.importance < cur) imp.put(p, ri.importance);
                        if (!proc.containsKey(p)) proc.put(p, ri.processName);
                        counted++;
                    }
                }
            }
            // 只读到自己一个进程 → 这个 ROM 不给普通应用看运行列表
            limited = counted <= 1;
        } catch (Exception e) {
            Logger.e("读取运行进程失败，改用已安装应用清单: " + e);
            limited = true;
        }

        List<String> pkgs = new ArrayList<>();
        if (!limited) {
            pkgs.addAll(imp.keySet());
        } else {
            // 退化路：有桌面入口的应用（和旧版行为一致）
            try {
                Intent launcher = new Intent(Intent.ACTION_MAIN);
                launcher.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> list = pm.queryIntentActivities(launcher, 0);
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (pkg == null || pkg.length() == 0) continue;
                    if (!pkgs.contains(pkg)) pkgs.add(pkg);
                }
            } catch (Exception e) {
                Logger.e("内存清理候选扫描失败: " + e);
            }
        }

        for (String pkg : pkgs) {
            Entry e = new Entry();
            e.pkg = pkg;
            e.label = labelOf(pm, pkg);
            e.importance = imp.containsKey(pkg) ? imp.get(pkg) : -1;
            e.proc = proc.containsKey(pkg) ? proc.get(pkg) : "";
            e.alive = imp.containsKey(pkg) || !limited;
            e.system = isSystemApp(pm, pkg);
            e.persistent = isPersistent(pm, pkg) || "android".equals(pkg);

            // ② 按顺序判定：为什么清 / 为什么跳过
            if (pkg.equals(self)) {
                e.status = ST_SELF;
                e.reason = "本应用自己的进程，清了会把自己弄崩";
            } else if (pkg.equals(home)) {
                e.status = ST_HOME;
                e.reason = "车机桌面，清掉会黑屏/回主界面重载";
            } else if (ime != null && pkg.equals(ime)) {
                e.status = ST_IME;
                e.reason = "当前输入法，清掉键盘会消失";
            } else if (pkg.contains("systemui") || pkg.equals("com.android.systemui")) {
                e.status = ST_SYSUI;
                e.reason = "系统界面（状态栏/导航栏），清掉会假死";
            } else if (e.persistent) {
                e.status = ST_PERSIST;
                e.reason = "系统常驻进程，杀了系统立刻拉回，清了没意义";
            } else if (keep.contains(pkg)) {
                e.status = ST_KEEPITEM;
                e.reason = "在「开机启动项」里，清了会把刚拉起的应用打断";
            } else if (a11y.contains(pkg)) {
                e.status = ST_A11Y;
                e.reason = "正在提供无障碍服务（按键映射/自动化类工具），清了会失效";
            } else if (e.importance >= 0 && e.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                e.status = ST_FG;
                e.reason = "前台/可见进程，系统不允许清（清了也会被拉回）";
            } else if (limited) {
                // Android 8.0 起普通应用只能读到自己一个进程，运行状态是拿不到的。
                // 这时不能当成「未运行」——否则候选全被判掉，清理功能等于失效。
                // 但也不能按已安装清单无差别下发：第三方应用里有按键映射、自动化脚本、
                // 悬浮工具这类「清掉就不干活」的常驻工具，误清一次用户就没法用。
                // 所以读不到状态时只动系统预装应用，用户自己装的一律放过。
                if (!e.system) {
                    e.status = ST_USERAPP;
                    e.reason = "你自己安装的应用（读不到运行状态，怕误清按键映射/脚本类工具）";
                } else {
                    e.status = ST_CAND;
                    e.reason = "系统预装应用，读不到运行状态，按已安装清单下发";
                }
            } else if (e.importance < 0) {
                e.status = ST_IDLE;
                e.reason = "当前没有在运行，不用清";
            } else {
                e.status = ST_CAND;
                e.reason = importanceText(e.importance);
            }
            out.add(e);
        }

        // 排序：待清理 → 已清理/失败 → 跳过，再按名称
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int ra = rank(a), rb = rank(b);
                if (ra != rb) return ra - rb;
                return a.label.compareToIgnoreCase(b.label);
            }

            private int rank(Entry e) {
                switch (e.status) {
                    case ST_CAND: return 0;
                    case ST_KILLED: return 1;
                    case ST_FAIL: return 2;
                    default: return 3;
                }
            }
        });
        return out;
    }

    private static String importanceText(int imp) {
        if (imp <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "前台进程";
        if (imp <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return "可见进程";
        if (imp <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE) return "后台服务";
        if (imp <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) return "缓存进程";
        return "空进程";
    }

    private static String labelOf(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            if (l != null && l.length() > 0) return l.toString();
        } catch (Exception ignored) {
        }
        return pkg;
    }

    private static boolean isSystemApp(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isPersistent(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * 当前已启用的无障碍服务对应的应用包名。
     * 读 Settings.Secure（不需要任何权限），格式是 a/b/c 用冒号分隔的 "包名/服务类名"。
     */
    private static Set<String> a11yPackages(Context ctx) {
        Set<String> out = new HashSet<>();
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null || enabled.length() == 0) return out;
            String[] arr = TextUtils.split(enabled, ":");
            for (String s : arr) {
                if (s == null) continue;
                String t = s.trim();
                if (t.length() == 0) continue;
                int i = t.indexOf('/');
                String pkg = i > 0 ? t.substring(0, i) : t;
                if (pkg.length() > 0) out.add(pkg);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String defaultImePackage(Context ctx) {
        try {
            String v = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (v != null) {
                int i = v.indexOf('/');
                return i > 0 ? v.substring(0, i) : v;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 只取可清理的包名（给旧调用方用） */
    public static List<String> candidates(Context ctx, List<Config.Item> keepItems) {
        List<String> out = new ArrayList<>();
        for (Entry e : scan(ctx, keepItems)) {
            if (e.status == ST_CAND) out.add(e.pkg);
        }
        return out;
    }

    public static String homePackage(Context ctx) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(i, 0);
            if (ri != null && ri.activityInfo != null) return ri.activityInfo.packageName;
        } catch (Exception ignored) {
        }
        return null;
    }

    // ==================== 清理 ====================

    /**
     * 执行清理（普通权限，一种方式）。
     */
    public static Result clean(Context ctx, List<Config.Item> keepItems) {
        Result r = new Result();
        Stat before = stat(ctx);
        r.totalMb = before.totalMb;
        r.availBeforeMb = before.availMb;

        Config cfg = Config.load(ctx);
        List<Entry> list = scan(ctx, keepItems != null ? keepItems : cfg.activeItems());
        r.details = list;
        r.scanned = list.size();
        // 判断这次是真读到了运行列表，还是只有自己一个进程（Android 8+ 的限制）。
        // 注意要把「本应用」这一条排除掉：自己的 importance 永远读得到，不能拿它当证据。
        r.listLimited = true;
        int running = 0;
        for (Entry e : list) {
            if (e.status == ST_SELF || e.status == ST_HOME) continue;
            if (e.importance >= 0) {
                r.listLimited = false;
                running++;
            }
        }
        r.runningCount = running;

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        List<Entry> cand = new ArrayList<>();
        for (Entry e : list) if (e.status == ST_CAND) cand.add(e);
        r.candidates = cand.size();
        if (cand.isEmpty() && !list.isEmpty()) {
            r.note = "没有可清理的后台应用（能清的都是受保护名单里的）";
        }

        for (Entry e : cand) {
            try {
                am.killBackgroundProcesses(e.pkg);
                e.status = ST_KILLED;
            } catch (Exception ex) {
                e.status = ST_FAIL;
                e.reason = "系统拒绝清理：" + ex.getMessage();
            }
        }

        // 二次确认：killBackgroundProcesses 对常驻/前台无效，别把"发过指令"当成"清掉了"
        Set<String> still = runningPackages(am);
        if (!still.isEmpty()) {
            for (Entry e : cand) {
                if (e.status == ST_KILLED && still.contains(e.pkg)) {
                    e.status = ST_FAIL;
                    e.reason = "发过清理指令，但进程还在（多为常驻服务）";
                }
            }
        }
        r.killed = 0;
        r.failed = 0;
        for (Entry e : cand) {
            if (e.status == ST_KILLED) {
                r.killed++;
                e.sentOnly = r.listLimited;
                e.reason = r.listLimited ? "已下发清理指令（读不到运行状态，无法确认是否真清掉）" : "后台进程已清掉";
            } else if (e.status == ST_FAIL) {
                r.failed++;
            }
        }

        // 给系统一点回收时间再统计：连续采几次取最大值，
        // 刚被杀掉的进程内存不会立刻体现在可用量上，只采一次经常显示「释放 0 MB」
        Stat after = stat(ctx);
        long best = after.availMb;
        for (int k = 0; k < 2; k++) {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
            }
            Stat s = stat(ctx);
            if (s != null && s.availMb > best) best = s.availMb;
        }
        r.availAfterMb = best;
        if (r.totalMb <= 0) r.totalMb = after.totalMb;

        // 明细写进日志，车机上事后也能翻
        try {
            Logger.i("内存扫描明细：共 " + r.scanned + " 条，待清理 " + r.candidates
                    + "，已清理 " + r.killed + "，没清掉 " + r.failed + "，跳过 " + r.skipped());
            int n = 0;
            for (Entry e : list) {
                if (n++ >= 40) break;
                Logger.i("  [" + e.stateText() + "] " + e.label + "（" + e.pkg + "） " + e.reason);
            }
        } catch (Exception ignored) {
        }
        return r;
    }

    private static Set<String> runningPackages(ActivityManager am) {
        Set<String> out = new HashSet<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            if (rl != null) {
                for (ActivityManager.RunningAppProcessInfo ri : rl) {
                    if (ri == null || ri.pkgList == null) continue;
                    for (String p : ri.pkgList) if (p != null) out.add(p);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }


    public static String fmt(long mb) {
        if (mb >= 1024) return String.format("%.1f GB", mb / 1024f);
        return mb + " MB";
    }
}
