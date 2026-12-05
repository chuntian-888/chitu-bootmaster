package com.chitu.bootmaster;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Debug;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「当前内存占用」的数据层：读系统内存水位 + 每个应用此刻占多少 RAM。
 *
 * 内存值的取法按可靠性从高到低：
 *   ① ActivityManager.getProcessMemoryInfo(pid).getTotalPss()  —— 官方口径，最准
 *   ② /proc/<pid>/statm 的 RSS                              —— 老 ROM 没开 hidepid 时的兜底
 *   ③ 都读不到就记 0，界面显示「—」，不编数字
 */
public class MemApps {

    public static class Row {
        public String label = "";
        public String pkg = "";
        public String proc = "";
        public long pssKb;
        public int procs = 1;
        public boolean self;
    }

    public static class Detail {
        public long totalMb;
        public long usedMb;
        public long availMb;
        public long cachedMb;
        public long swapTotalMb;
        public long swapUsedMb;
        /** 拿没拿到别人的进程（false = 这台 ROM 只肯给本应用自己的） */
        public boolean listed;
        public int procCount;
        public long pssSumKb;
        /** 数据来源："" = 只有原生接口，"root" / "本机 ADB" = 走了 shell 通道 */
        public String channel = "";
        public List<Row> rows = new ArrayList<>();
        /** 全部进程（rows 只是前 15；界面点「看全部」时用这个） */
        public List<Row> allRows = new ArrayList<>();
    }

    public static Detail read(Context ctx) {
        Detail d = new Detail();
        procMem(d);

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();

        Map<String, Row> byProc = new LinkedHashMap<>();
        Map<String, Integer> pidOf = new LinkedHashMap<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> rl = am.getRunningAppProcesses();
            d.procCount = rl == null ? 0 : rl.size();
            if (rl != null) {
                for (ActivityManager.RunningAppProcessInfo ri : rl) {
                    if (ri == null) continue;
                    String pn = ri.processName == null ? "" : ri.processName;
                    String pkg = null;
                    if (ri.pkgList != null && ri.pkgList.length > 0) pkg = ri.pkgList[0];
                    if (pkg == null) pkg = pn.contains(":") ? pn.substring(0, pn.indexOf(':')) : pn;
                    if (pkg == null || pkg.length() == 0) continue;
                    Row r = new Row();
                    r.pkg = pkg;
                    r.proc = pn;
                    r.self = pkg.equals(selfPkg);
                    r.label = label(pm, pkg);
                    byProc.put(pn, r);
                    pidOf.put(pn, ri.pid);
                }
            }
        } catch (Throwable e) {
            Logger.e("读运行进程列表失败: " + e);
        }
        d.listed = byProc.size() > 1;

        // ② 进程列表被封的 ROM：有些只封了 getRunningAppProcesses，运行服务列表还能给 pid
        if (byProc.size() <= 1) {
            try {
                List<ActivityManager.RunningServiceInfo> rs = am.getRunningServices(500);
                if (rs != null) {
                    for (ActivityManager.RunningServiceInfo ri : rs) {
                        if (ri == null || ri.process == null) continue;
                        String pn = ri.process;
                        if (byProc.containsKey(pn)) continue;
                        String pkg = null;
                        if (ri.service != null) pkg = ri.service.getPackageName();
                        if (pkg == null) pkg = pn.contains(":") ? pn.substring(0, pn.indexOf(':')) : pn;
                        if (pkg.length() == 0) continue;
                        Row r = new Row();
                        r.pkg = pkg;
                        r.proc = pn;
                        r.self = pkg.equals(selfPkg);
                        r.label = label(pm, pkg);
                        byProc.put(pn, r);
                        pidOf.put(pn, ri.pid);
                    }
                }
            } catch (Throwable e) {
                Logger.e("读运行服务列表失败: " + e);
            }
        }

        // ③ 再兜一层：直接翻 /proc（hidepid 没开的老 ROM 能翻到）
        if (byProc.size() <= 1) {
            java.io.File[] ds = new java.io.File("/proc").listFiles();
            if (ds != null) {
                int guard = 0;
                for (java.io.File f : ds) {
                    if (guard++ > 400) break;
                    String nm = f == null ? null : f.getName();
                    if (nm == null || nm.length() == 0) continue;
                    boolean num = true;
                    for (int i = 0; i < nm.length(); i++) {
                        if (!Character.isDigit(nm.charAt(i))) {
                            num = false;
                            break;
                        }
                    }
                    if (!num) continue;
                    String cl = cmdline(nm);
                    if (cl == null || cl.length() == 0) continue;
                    if (byProc.containsKey(cl)) continue;
                    String pkg = cl.contains(":") ? cl.substring(0, cl.indexOf(':')) : cl;
                    Row r = new Row();
                    r.pkg = pkg;
                    r.proc = cl;
                    r.self = pkg.equals(selfPkg);
                    r.label = label(pm, pkg);
                    byProc.put(cl, r);
                    try {
                        pidOf.put(cl, Integer.parseInt(nm));
                    } catch (Exception ignore) {
                    }
                }
            }
        }
        d.procCount = byProc.size();
        d.listed = byProc.size() > 1;

        // ④ 原生接口只给得到自己时，用 root / 本机 ADB 跑 dumpsys meminfo 读全机
        if (!d.listed) {
            if (fillByShell(ctx, d)) return d;
        }

        if (!byProc.isEmpty()) {
            List<String> keys = new ArrayList<>(byProc.keySet());
            int[] pids = new int[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                Integer p = pidOf.get(keys.get(i));
                pids[i] = p == null ? 0 : p;
            }
            try {
                Debug.MemoryInfo[] mis = am.getProcessMemoryInfo(pids);
                if (mis != null) {
                    for (int i = 0; i < Math.min(mis.length, keys.size()); i++) {
                        if (mis[i] != null) byProc.get(keys.get(i)).pssKb = mis[i].getTotalPss();
                    }
                }
            } catch (Throwable e) {
                Logger.e("读 PSS 失败: " + e);
            }
            // 自己这一行改读内核口径：/proc/self/smaps_rollup 的 Pss 最准，
            // 和 dumpsys meminfo 对得上；官方 getTotalPss 在部分 ROM 上会偏大
            long selfPss = selfPssKb();
            if (selfPss > 0) {
                for (String k : keys) {
                    Row r = byProc.get(k);
                    if (r.self && selfPkg.equals(r.proc)) {
                        r.pssKb = selfPss;
                        break;
                    }
                }
            }
            // 兜底：官方口径给 0 时试 /proc（未开 hidepid 的 ROM 能读）
            for (String k : keys) {
                Row r = byProc.get(k);
                if (r.pssKb > 0) continue;
                Integer p = pidOf.get(k);
                if (p != null && p > 0) r.pssKb = statmRssKb(p);
            }
        }

        // 同一个应用可能有好几个进程，合成一行
        Map<String, Row> agg = new LinkedHashMap<>();        for (Row r : byProc.values()) {
            Row a = agg.get(r.pkg);
            if (a == null) {
                a = new Row();
                a.pkg = r.pkg;
                a.label = r.label;
                a.proc = r.proc;
                a.self = r.self;
                a.pssKb = r.pssKb;
                a.procs = 1;
                agg.put(r.pkg, a);
            } else {
                a.pssKb += r.pssKb;
                a.procs++;
            }
        }

        List<Row> all = new ArrayList<>(agg.values());
        Collections.sort(all, new Comparator<Row>() {
            @Override
            public int compare(Row x, Row y) {
                if (y.pssKb != x.pssKb) return y.pssKb > x.pssKb ? 1 : -1;
                return x.label.compareTo(y.label);
            }
        });

        for (Row r : all) {
            if (d.rows.size() >= 12) break;
            d.rows.add(r);
            d.pssSumKb += r.pssKb;
        }
        int withVal = 0;
        for (Row r : d.rows) if (r.pssKb > 0) withVal++;
        Logger.i("应用内存：进程 " + d.procCount + " · 列出 " + d.rows.size() + " · 有数值 " + withVal);
        return d;
    }

    // ==================== 系统内存水位 ====================
    private static void procMem(Detail d) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/meminfo"));
            long total = 0, free = 0, avail = 0, cached = 0, buffers = 0, swapT = 0, swapF = 0;
            String ln;
            while ((ln = br.readLine()) != null) {
                int i = ln.indexOf(':');
                if (i <= 0) continue;
                String k = ln.substring(0, i).trim();
                String rest = ln.substring(i + 1).trim();
                int sp = rest.indexOf(' ');
                String num = sp > 0 ? rest.substring(0, sp) : rest;
                long v;
                try {
                    v = Long.parseLong(num);
                } catch (Exception ignore) {
                    continue;
                }
                if ("MemTotal".equals(k)) total = v;
                else if ("MemFree".equals(k)) free = v;
                else if ("MemAvailable".equals(k)) avail = v;
                else if ("Cached".equals(k)) cached = v;
                else if ("Buffers".equals(k)) buffers = v;
                else if ("SwapTotal".equals(k)) swapT = v;
                else if ("SwapFree".equals(k)) swapF = v;
            }
            if (avail <= 0) avail = free + cached + buffers;
            d.totalMb = total / 1024;
            d.availMb = avail / 1024;
            d.usedMb = Math.max(0, d.totalMb - d.availMb);
            d.cachedMb = (cached + buffers) / 1024;
            d.swapTotalMb = swapT / 1024;
            d.swapUsedMb = Math.max(0, (swapT - swapF) / 1024);
        } catch (Throwable e) {
            Logger.e("读 /proc/meminfo 失败: " + e);
        } finally {
            try {
                if (br != null) br.close();
            } catch (Exception ignore) {
            }
        }
    }

    // ==================== root / Shizuku 通道读全机 ====================

    /**
     * 跑一条 dumpsys meminfo，把「Total PSS by process」段解析成逐应用行。
     * 成功返回 true（d.rows / pssSumKb / procCount 都填好）。
     */
    static boolean fillByShell(Context ctx, Detail d) {
        String raw = Shell.exec(ctx, "dumpsys meminfo");
        if (raw == null || raw.length() < 200) return false;

        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();

        Map<String, Row> agg = new LinkedHashMap<>();
        boolean in = false;
        int procCount = 0;
        String[] lines = raw.split("\n");
        for (String ln : lines) {
            if (ln == null) continue;
            String t = ln.trim();
            if (t.startsWith("Total PSS by process:")) {
                in = true;
                continue;
            }
            if (!in) continue;
            if (t.length() == 0) continue;
            if (t.startsWith("Total ") || t.startsWith("Free RAM")
                    || t.startsWith("Used RAM") || t.startsWith("Lost RAM")) break;

            int ck = t.indexOf("K:");
            if (ck <= 0) continue;
            long kb;
            try {
                kb = Long.parseLong(t.substring(0, ck).replace(",", "").trim());
            } catch (Exception e) {
                continue;
            }
            // 不到 1MB 的多半是 HAL 空壳进程，列出来只有「0 MB」，直接不展示
            if (kb < 1024) continue;
            String rest = t.substring(ck + 2).trim();
            int pi = rest.lastIndexOf("(pid");
            String proc = pi > 0 ? rest.substring(0, pi).trim() : rest;
            if (proc.length() == 0) continue;
            procCount++;

            String pkg = proc.contains(":") ? proc.substring(0, proc.indexOf(':')) : proc;
            Row a = agg.get(pkg);
            if (a == null) {
                a = new Row();
                a.pkg = pkg;
                a.proc = proc;
                a.pssKb = kb;
                a.procs = 1;
                a.self = pkg.equals(selfPkg);
                a.label = label(pm, pkg);
                agg.put(pkg, a);
            } else {
                a.pssKb += kb;
                a.procs++;
            }
        }
        if (agg.isEmpty()) {
            Logger.i("shell 通道没解析出进程段");
            return false;
        }

        List<Row> all = new ArrayList<>(agg.values());
        Collections.sort(all, new Comparator<Row>() {
            @Override
            public int compare(Row x, Row y) {
                if (y.pssKb != x.pssKb) return y.pssKb > x.pssKb ? 1 : -1;
                return x.label.compareTo(y.label);
            }
        });

        d.rows.clear();
        d.allRows.clear();
        d.pssSumKb = 0;
        d.procCount = procCount;
        d.listed = true;
        d.channel = Shell.channelName();
        for (Row r : all) {
            if (d.rows.size() >= 15) break;
            d.rows.add(r);
            d.pssSumKb += r.pssKb;
        }
        d.allRows.addAll(all);
        Logger.i("应用内存：走 " + d.channel + " · 进程 " + procCount + " · 列出 " + d.rows.size());
        return true;
    }

    /** 自己进程的 PSS（KB）：先 smaps_rollup，老内核没有就汇总 smaps，都读不到返回 0 */
    private static long selfPssKb() {
        long v = sumPss("/proc/self/smaps_rollup");
        if (v <= 0) v = sumPss("/proc/self/smaps");
        return v;
    }

    private static long sumPss(String path) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            long s = 0;
            boolean any = false;
            String ln;
            while ((ln = br.readLine()) != null) {
                if (!ln.startsWith("Pss:")) continue;
                String t = ln.substring(4).trim();
                int sp = t.indexOf(' ');
                if (sp > 0) t = t.substring(0, sp);
                try {
                    s += Long.parseLong(t);
                    any = true;
                } catch (Exception ignore) {
                }
            }
            return any ? s : 0;
        } catch (Throwable e) {
            return 0;
        } finally {
            try {
                if (br != null) br.close();
            } catch (Exception ignore) {
            }
        }
    }

    private static long statmRssKb(int pid) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/" + pid + "/statm"));
            String ln = br.readLine();
            if (ln == null) return 0;
            String[] p = ln.trim().split("\\s+");
            if (p.length < 2) return 0;
            long pages = Long.parseLong(p[1]);
            return pages * 4; // 4KB 一页，换算成 KB
        } catch (Throwable e) {
            return 0;
        } finally {
            try {
                if (br != null) br.close();
            } catch (Exception ignore) {
            }
        }
    }

    private static String cmdline(String pid) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/" + pid + "/cmdline"));
            String ln = br.readLine();
            if (ln == null) return null;
            int z = ln.indexOf('\0');
            if (z >= 0) ln = ln.substring(0, z);
            return ln.trim();
        } catch (Throwable e) {
            return null;
        } finally {
            try {
                if (br != null) br.close();
            } catch (Exception ignore) {
            }
        }
    }

    private static String label(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null && cs.length() > 0) return cs.toString();
        } catch (Throwable ignore) {
        }
        return pkg;
    }
}
