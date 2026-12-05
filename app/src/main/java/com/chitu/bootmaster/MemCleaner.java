package com.chitu.bootmaster;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.text.TextUtils;
import com.chitu.bootmaster.Config;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/* loaded from: MemCleaner.class */
public class MemCleaner {
    public static final int ST_CAND = 0;
    public static final int ST_KILLED = 1;
    public static final int ST_FAIL = 2;
    public static final int ST_SELF = 3;
    public static final int ST_HOME = 4;
    public static final int ST_IME = 5;
    public static final int ST_SYSUI = 6;
    public static final int ST_PERSIST = 7;
    public static final int ST_FG = 8;
    public static final int ST_KEEPITEM = 9;
    public static final int ST_IDLE = 10;
    public static final int ST_SYSPKG = 11;
    public static final int ST_A11Y = 12;
    public static final int ST_USERAPP = 13;
    public static final int ST_WHITE = 14;
    public static final int ST_OEM = 15;

    /* loaded from: MemCleaner$Entry.class */
    public static class Entry {
        public String pkg = "";
        public String label = "";
        public String proc = "";
        public String reason = "";
        public int status = 0;
        public int importance = -1;
        public boolean system;
        public boolean persistent;
        public boolean alive;
        public boolean sentOnly;

        public boolean skipped() {
            return this.status == 3 || this.status == 4 || this.status == 5 || this.status == 6 || this.status == 7 || this.status == 8 || this.status == 9 || this.status == 10 || this.status == 11 || this.status == 12 || this.status == 13 || this.status == 14 || this.status == 15;
        }

        public String stateText() {
            switch (this.status) {
                case MemCleaner.ST_CAND /* 0 */:
                    return "待清理";
                case MemCleaner.ST_KILLED /* 1 */:
                    return this.sentOnly ? "已下发" : "已清理";
                case MemCleaner.ST_FAIL /* 2 */:
                    return "没清掉";
                case MemCleaner.ST_SELF /* 3 */:
                    return "跳过 · 本应用";
                case MemCleaner.ST_HOME /* 4 */:
                    return "跳过 · 桌面";
                case MemCleaner.ST_IME /* 5 */:
                    return "跳过 · 输入法";
                case MemCleaner.ST_SYSUI /* 6 */:
                    return "跳过 · 系统界面";
                case MemCleaner.ST_PERSIST /* 7 */:
                    return "跳过 · 系统常驻";
                case MemCleaner.ST_FG /* 8 */:
                    return "跳过 · 前台";
                case MemCleaner.ST_KEEPITEM /* 9 */:
                    return "跳过 · 启动项";
                case MemCleaner.ST_IDLE /* 10 */:
                default:
                    return "未在运行";
                case MemCleaner.ST_SYSPKG /* 11 */:
                    return "跳过 · 系统应用";
                case MemCleaner.ST_A11Y /* 12 */:
                    return "跳过 · 无障碍";
                case MemCleaner.ST_USERAPP /* 13 */:
                    return "跳过 · 你装的";
                case MemCleaner.ST_WHITE /* 14 */:
                    return "跳过 · 白名单";
                case MemCleaner.ST_OEM /* 15 */:
                    return "跳过 · 车机原厂";
            }
        }
    }

    /* loaded from: MemCleaner$Stat.class */
    public static class Stat {
        public long totalMb;
        public long availMb;
        public int usedPct;

        public long usedMb() {
            return Math.max(0L, this.totalMb - this.availMb);
        }
    }

    /* loaded from: MemCleaner$Result.class */
    public static class Result {
        public long totalMb;
        public long availBeforeMb;
        public long availAfterMb;
        public int candidates;
        public int killed;
        public int failed;
        public int scanned;
        public int runningCount;
        public boolean listLimited;
        public String note = "";
        public List<Entry> details = new ArrayList();

        public int skipped() {
            int n = 0;
            for (Entry e : this.details) {
                if (e.skipped()) {
                    n++;
                }
            }
            return n;
        }

        public int freedMb() {
            return (int) Math.max(0L, this.availAfterMb - this.availBeforeMb);
        }
    }

    public static Stat stat(Context ctx) {
        Stat s = new Stat();
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService("activity");
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.totalMb = mi.totalMem / 1048576;
            s.availMb = mi.availMem / 1048576;
            s.usedPct = (int) (((s.totalMb - s.availMb) * 100) / Math.max(1L, s.totalMb));
        } catch (Exception e) {
            s.totalMb = 1L;
            s.availMb = 0L;
            s.usedPct = 0;
        }
        return s;
    }

    public static int runningCount(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService("activity");
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            if (rl == null) {
                return 0;
            }
            return rl.size();
        } catch (Exception e) {
            return 0;
        }
    }

    public static List<Entry> scan(Context ctx, List<Config.Item> keepItems) {
        boolean limited;
        String pkg;
        List<Entry> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        ActivityManager am = (ActivityManager) ctx.getSystemService("activity");
        String self = ctx.getPackageName();
        String home = homePackage(ctx);
        String ime = defaultImePackage(ctx);
        Set<String> keep = new HashSet<>();
        if (keepItems != null) {
            for (Config.Item it : keepItems) {
                if (it != null && it.enabled && it.pkg != null && it.pkg.length() > 0) {
                    keep.add(it.pkg);
                }
            }
        }
        ensureWhiteInit(ctx);
        Config cfg = Config.load(ctx);
        Set<String> white = cfg.whiteSet();
        Set<String> a11y = a11yPackages(ctx);
        Map<String, Integer> imp = new LinkedHashMap<>();
        Map<String, String> proc = new LinkedHashMap<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            int counted = 0;
            if (rl != null) {
                for (ActivityManager.RunningAppProcessInfo ri : rl) {
                    if (ri != null && ri.pkgList != null) {
                        for (String p : ri.pkgList) {
                            if (p != null && p.length() != 0) {
                                Integer cur = imp.get(p);
                                if (cur == null || ri.importance < cur.intValue()) {
                                    imp.put(p, Integer.valueOf(ri.importance));
                                }
                                if (!proc.containsKey(p)) {
                                    proc.put(p, ri.processName);
                                }
                                counted++;
                            }
                        }
                    }
                }
            }
            limited = counted <= 1;
        } catch (Exception e) {
            Logger.e("读取运行进程失败，改用已安装应用清单: " + e);
            limited = true;
        }
        List<String> pkgs = new ArrayList<>();
        if (!limited) {
            pkgs.addAll(imp.keySet());
        } else {
            try {
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if (ai != null && (pkg = ai.packageName) != null && pkg.length() != 0 && !skipFrameworkPkg(pkg) && !isFrameworkOnly(pm, ai)) {
                        if (!pkgs.contains(pkg)) {
                            pkgs.add(pkg);
                        }
                    }
                }
            } catch (Exception e2) {
                Logger.e("全盘扫描失败: " + e2);
            }
        }
        for (String pkg2 : pkgs) {
            Entry e3 = new Entry();
            e3.pkg = pkg2;
            e3.label = labelOf(pm, pkg2);
            e3.importance = imp.containsKey(pkg2) ? imp.get(pkg2).intValue() : -1;
            e3.proc = proc.containsKey(pkg2) ? proc.get(pkg2) : "";
            e3.alive = imp.containsKey(pkg2) || !limited;
            e3.system = isSystemApp(pm, pkg2);
            e3.persistent = isPersistent(pm, pkg2) || "android".equals(pkg2);
            if (pkg2.equals(self)) {
                e3.status = 3;
                e3.reason = "本应用自己的进程，清了会把自己弄崩";
            } else if (pkg2.equals(home)) {
                e3.status = 4;
                e3.reason = "车机桌面，清掉会黑屏/回主界面重载";
            } else if (ime != null && pkg2.equals(ime)) {
                e3.status = 5;
                e3.reason = "当前输入法，清掉键盘会消失";
            } else if (pkg2.contains("systemui") || pkg2.equals("com.android.systemui")) {
                e3.status = 6;
                e3.reason = "系统界面（状态栏/导航栏），清掉会假死";
            } else if (e3.persistent) {
                e3.status = 7;
                e3.reason = "系统常驻进程，杀了系统立刻拉回，清了没意义";
            } else if (isOemCore(pkg2)) {
                e3.status = 15;
                e3.reason = "车机原厂应用（哈曼/HMI 那一套），清掉可能丢导航/环视，不做清理";
            } else if (white.contains(pkg2)) {
                e3.status = 14;
                e3.reason = "在「清理白名单」里，永远不动它";
            } else if (keep.contains(pkg2)) {
                e3.status = 9;
                e3.reason = "在「开机启动项」里，清了会把刚拉起的应用打断";
            } else if (a11y.contains(pkg2)) {
                e3.status = 12;
                e3.reason = "正在提供无障碍服务（按键映射/自动化类工具），清了会失效";
            } else if (e3.importance >= 0 && e3.importance <= 200) {
                e3.status = 8;
                e3.reason = "前台/可见进程，系统不允许清（清了也会被拉回）";
            } else if (limited) {
                e3.status = 0;
                e3.reason = e3.system ? "系统应用，读不到运行状态，按清单下发" : "第三方应用（不在白名单），读不到运行状态，按清单下发";
            } else if (e3.importance < 0) {
                e3.status = 10;
                e3.reason = "当前没有在运行，不用清";
            } else {
                e3.status = 0;
                e3.reason = importanceText(e3.importance);
            }
            out.add(e3);
        }
        Collections.sort(out, new Comparator<Entry>() { // from class: com.chitu.bootmaster.MemCleaner.1
            @Override // java.util.Comparator
            public int compare(Entry a, Entry b) {
                int ra = rank(a);
                int rb = rank(b);
                return ra != rb ? ra - rb : a.label.compareToIgnoreCase(b.label);
            }

            private int rank(Entry e4) {
                switch (e4.status) {
                    case MemCleaner.ST_CAND /* 0 */:
                        return 0;
                    case MemCleaner.ST_KILLED /* 1 */:
                        return 1;
                    case MemCleaner.ST_FAIL /* 2 */:
                        return 2;
                    default:
                        return 3;
                }
            }
        });
        return out;
    }

    public static void ensureWhiteInit(Context ctx) {
        try {
            Config cfg = Config.load(ctx);
            if (cfg.cleanWhiteInit) {
                return;
            }
            PackageManager pm = ctx.getPackageManager();
            String self = ctx.getPackageName();
            StringBuilder sb = new StringBuilder();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai != null && ai.packageName != null && !ai.packageName.equals(self) && isUserApp(pm, ai)) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(ai.packageName);
                }
            }
            cfg.cleanWhite = sb.toString();
            cfg.cleanWhiteInit = true;
            cfg.cleanWhitePurge = true;
            cfg.save(ctx);
            Logger.i("首次生成清理白名单：预置 " + cfg.whiteSet().size() + " 个应用");
        } catch (Exception e) {
            Logger.e("生成清理白名单失败: " + e);
        }
    }

    public static void purgeSystemWhite(Context ctx) {
        try {
            Config cfg = Config.load(ctx);
            PackageManager pm = ctx.getPackageManager();
            Set<String> old = cfg.whiteSet();
            if (old.isEmpty()) {
                return;
            }
            Set<String> keep = new HashSet<>();
            for (String p : old) {
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                    if (isUserApp(pm, ai)) {
                        keep.add(p);
                    }
                } catch (Exception e) {
                }
            }
            if (keep.size() == old.size()) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String s : keep) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(s);
            }
            cfg.cleanWhite = sb.toString();
            cfg.cleanWhitePurge = true;
            cfg.save(ctx);
            Logger.i("白名单已剔除系统应用：" + old.size() + " → " + keep.size());
        } catch (Exception e2) {
            Logger.e("清理白名单里的系统应用失败: " + e2);
        }
    }

    private static boolean isUserApp(PackageManager pm, ApplicationInfo ai) {
        String label;
        if (ai == null || ai.packageName == null || (ai.flags & 1) != 0 || (ai.flags & 128) != 0) {
            return false;
        }
        String pkg = ai.packageName;
        return (skipFrameworkPkg(pkg) || isOemCore(pkg) || pkg.startsWith("android.") || pkg.startsWith("com.android.") || pkg.startsWith("com.google.") || pkg.startsWith("com.qualcomm.") || pkg.startsWith("com.mediatek.") || pkg.startsWith("com.mumu.") || pkg.startsWith("com.genymobile.") || pkg.startsWith("org.chromium.") || (label = labelOf(pm, pkg)) == null || label.length() == 0 || label.equals(pkg)) ? false : true;
    }

    public static List<Entry> allApps(Context ctx) {
        List<Entry> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        String self = ctx.getPackageName();
        try {
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai != null && ai.packageName != null) {
                    String pkg = ai.packageName;
                    if (!pkg.equals(self) && isUserApp(pm, ai) && !isOemCore(pkg)) {
                        Entry e = new Entry();
                        e.pkg = pkg;
                        e.label = labelOf(pm, pkg);
                        e.system = false;
                        e.status = 10;
                        out.add(e);
                    }
                }
            }
        } catch (Exception e2) {
        }
        Collections.sort(out, new Comparator<Entry>() { // from class: com.chitu.bootmaster.MemCleaner.2
            @Override // java.util.Comparator
            public int compare(Entry a, Entry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }

    private static boolean skipFrameworkPkg(String pkg) {
        return "android".equals(pkg) || pkg.startsWith("com.android.providers.") || pkg.startsWith("com.android.internal.") || pkg.startsWith("com.android.server.") || pkg.startsWith("com.android.ons.") || pkg.endsWith(".overlay") || pkg.endsWith(".shared");
    }

    private static boolean isFrameworkOnly(PackageManager pm, ApplicationInfo ai) {
        boolean sys = ((ai.flags & 1) == 0 && (ai.flags & 128) == 0) ? false : true;
        return sys && !hasLauncher(pm, ai.packageName);
    }

    private static boolean hasLauncher(PackageManager pm, String pkg) {
        try {
            Intent it = new Intent("android.intent.action.MAIN");
            it.addCategory("android.intent.category.LAUNCHER");
            it.setPackage(pkg);
            List<ResolveInfo> rs = pm.queryIntentActivities(it, 0);
            if (rs != null) {
                if (!rs.isEmpty()) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isOemCore(String pkg) {
        return pkg.startsWith("com.harman.gwm") || pkg.startsWith("com.gwm.") || pkg.startsWith("com.haval.") || pkg.startsWith("com.greatwall.");
    }

    private static String importanceText(int imp) {
        return imp <= 100 ? "前台进程" : imp <= 200 ? "可见进程" : imp <= 300 ? "后台服务" : imp <= 400 ? "缓存进程" : "空进程";
    }

    private static String labelOf(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            if (l != null && l.length() > 0) {
                return l.toString();
            }
        } catch (Exception e) {
        }
        return pkg;
    }

    private static boolean isSystemApp(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & 1) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isPersistent(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return (ai.flags & 8) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static Set<String> a11yPackages(Context ctx) {
        String enabled = null;
        Set<String> out = new HashSet<>();
        try {
            enabled = Settings.Secure.getString(ctx.getContentResolver(), "enabled_accessibility_services");
        } catch (Exception e) {
        }
        if (enabled == null || enabled.length() == 0) {
            return out;
        }
        String[] arr = TextUtils.split(enabled, ":");
        for (String s : arr) {
            if (s != null) {
                String t = s.trim();
                if (t.length() != 0) {
                    int i = t.indexOf(47);
                    String pkg = i > 0 ? t.substring(0, i) : t;
                    if (pkg.length() > 0) {
                        out.add(pkg);
                    }
                }
            }
        }
        return out;
    }

    private static String defaultImePackage(Context ctx) {
        try {
            String v = Settings.Secure.getString(ctx.getContentResolver(), "default_input_method");
            if (v != null) {
                int i = v.indexOf(47);
                return i > 0 ? v.substring(0, i) : v;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public static List<String> candidates(Context ctx, List<Config.Item> keepItems) {
        List<String> out = new ArrayList<>();
        for (Entry e : scan(ctx, keepItems)) {
            if (e.status == 0) {
                out.add(e.pkg);
            }
        }
        return out;
    }

    public static String homePackage(Context ctx) {
        try {
            Intent i = new Intent("android.intent.action.MAIN");
            i.addCategory("android.intent.category.HOME");
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(i, 0);
            if (ri == null || ri.activityInfo == null) {
                return null;
            }
            return ri.activityInfo.packageName;
        } catch (Exception e) {
            return null;
        }
    }

    public static Result clean(Context ctx, List<Config.Item> keepItems) {
        Result r = new Result();
        Stat before = stat(ctx);
        r.totalMb = before.totalMb;
        r.availBeforeMb = before.availMb;
        Config cfg = Config.load(ctx);
        List<Entry> list = scan(ctx, keepItems != null ? keepItems : cfg.activeItems());
        r.details = list;
        r.scanned = list.size();
        r.listLimited = true;
        int running = 0;
        for (Entry e : list) {
            if (e.status != 3 && e.status != 4 && e.importance >= 0) {
                r.listLimited = false;
                running++;
            }
        }
        r.runningCount = running;
        ActivityManager am = (ActivityManager) ctx.getSystemService("activity");
        List<Entry> cand = new ArrayList<>();
        for (Entry e2 : list) {
            if (e2.status == 0) {
                cand.add(e2);
            }
        }
        r.candidates = cand.size();
        if (cand.isEmpty() && !list.isEmpty()) {
            r.note = "没有可清理的后台应用（能清的都是受保护名单里的）";
        }
        for (Entry e3 : cand) {
            try {
                am.killBackgroundProcesses(e3.pkg);
                e3.status = 1;
            } catch (Exception ex) {
                e3.status = 2;
                e3.reason = "系统拒绝清理：" + ex.getMessage();
            }
        }
        Set<String> still = runningPackages(am);
        if (!still.isEmpty()) {
            for (Entry e4 : cand) {
                if (e4.status == 1 && still.contains(e4.pkg)) {
                    e4.status = 2;
                    e4.reason = "发过清理指令，但进程还在（多为常驻服务）";
                }
            }
        }
        r.killed = 0;
        r.failed = 0;
        for (Entry e5 : cand) {
            if (e5.status == 1) {
                r.killed++;
                e5.sentOnly = r.listLimited;
                e5.reason = r.listLimited ? "已下发清理指令（读不到运行状态，无法确认是否真清掉）" : "后台进程已清掉";
            } else if (e5.status == 2) {
                r.failed++;
            }
        }
        Stat after = stat(ctx);
        long best = after.availMb;
        for (int k = 0; k < 2; k++) {
            try {
                Thread.sleep(600L);
            } catch (InterruptedException e6) {
            }
            Stat s = stat(ctx);
            if (s != null && s.availMb > best) {
                best = s.availMb;
            }
        }
        r.availAfterMb = best;
        if (r.totalMb <= 0) {
            r.totalMb = after.totalMb;
        }
        try {
            Logger.i("内存扫描明细：共 " + r.scanned + " 条，待清理 " + r.candidates + "，已清理 " + r.killed + "，没清掉 " + r.failed + "，跳过 " + r.skipped());
            int n = 0;
            for (Entry e7 : list) {
                int i = n;
                n++;
                if (i >= 40) {
                    break;
                }
                Logger.i("  [" + e7.stateText() + "] " + e7.label + "（" + e7.pkg + "） " + e7.reason);
            }
        } catch (Exception e8) {
        }
        return r;
    }

    private static Set<String> runningPackages(ActivityManager am) {
        Set<String> out = new HashSet<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            if (rl != null) {
                for (ActivityManager.RunningAppProcessInfo ri : rl) {
                    if (ri != null && ri.pkgList != null) {
                        for (String p : ri.pkgList) {
                            if (p != null) {
                                out.add(p);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
        }
        return out;
    }

    public static String fmt(long mb) {
        return mb >= 1024 ? String.format("%.1f GB", Float.valueOf(((float) mb) / 1024.0f)) : mb + " MB";
    }
}
