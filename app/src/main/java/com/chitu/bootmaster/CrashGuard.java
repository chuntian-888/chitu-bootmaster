package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core 未捕获异常落盘现场：堆栈 + 最后 60 行日志 + 页面 App.onCreate filesDir/crash_log.txt · 日志页 M12
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 崩溃 / 未捕获异常的守门人（v1.9.114 新增）。
 *
 * 车机上出问题时用户只看得到「闪退」，什么都没留下。装了这个之后，任何线程
 * 没接住的异常都会在进程被杀之前落一份现场到 filesDir/crash_log.txt：
 * 时间 + 版本 + 机型 + ABI + 线程名 + 异常类型 / message + 完整堆栈 +
 * 出事前最后 60 行日志。最多保留最近 3 份，超出丢最旧的。
 *
 * 读法：日志页（M12）顶部有「上次崩溃」卡片，点开就是这份原文。
 */
public class CrashGuard {

    private static final String TAG = "ChituBoot";
    private static final String FILE_NAME = "crash_log.txt";
    private static final String SEP = "===== 崩溃记录 ";
    private static final int MAX_RECORDS = 3;
    private static File crashFile;
    private static volatile boolean installed = false;

    /** MainActivity 当前停留的页面索引，崩溃时一并记下来 */
    public static volatile int lastTab = -1;

    public static void install(Context ctx) {
        if (installed) return;
        installed = true;
        crashFile = new File(ctx.getFilesDir(), FILE_NAME);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    record(t, e);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(t, e);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
        Logger.i("崩溃守门人已安装 crash_log.txt");
    }

    private static void record(Thread t, Throwable e) throws Exception {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        e.printStackTrace(pw);
        pw.flush();
        String stack = sw.toString();

        StringBuilder sb = new StringBuilder();
        sb.append(SEP).append(time).append(" =====\n");
        sb.append("版本: ").append(BuildConfig.VERSION_NAME)
                .append("（code ").append(BuildConfig.VERSION_CODE).append("）\n");
        sb.append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" / Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("ABI: ").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?").append('\n');
        sb.append("线程: ").append(t == null ? "?" : t.getName()).append('\n');
        sb.append("页面: ").append(tabName(lastTab)).append('\n');
        sb.append("异常: ").append(e.getClass().getName())
                .append(e.getMessage() == null ? "" : ": " + e.getMessage()).append('\n');
        sb.append("堆栈:\n").append(stack).append('\n');
        sb.append("—— 出事前最后 60 行日志 ——\n").append(recentLogs(60)).append('\n');
        sb.append("===== 崩溃记录结束 =====\n\n");

        // 同步直接写，崩溃现场不能依赖异步
        synchronized (CrashGuard.class) {
            List<String> blocks = readBlocks();
            blocks.add(sb.toString());
            while (blocks.size() > MAX_RECORDS) blocks.remove(0);
            FileOutputStream fos = new FileOutputStream(crashFile, false);
            try {
                for (String b : blocks) fos.write(b.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        }
        Log.e(TAG, "捕获未处理异常: " + e);
        Logger.e("[崩溃] " + e.getClass().getSimpleName() + " @ " + (t == null ? "?" : t.getName())
                + " 页面 " + tabName(lastTab));
    }

    private static String tabName(int idx) {
        switch (idx) {
            case 0: return "开机启动(0)";
            case 1: return "内存清理(1)";
            case 2: return "快捷应用(2)";
            case 3: return "高级设置(3)";
            case 4: return "运行日志(4)";
            case 5: return "网络存储(5)";
            default: return "未知/未进入主界面(-1)";
        }
    }

    private static String recentLogs(int n) {
        List<String> all = Logger.lines();
        int from = Math.max(0, all.size() - n);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < all.size(); i++) {
            sb.append(all.get(i)).append('\n');
        }
        return sb.toString();
    }

    /** 按 "===== 崩溃记录 " 切块 */
    private static List<String> readBlocks() {
        List<String> out = new ArrayList<>();
        if (crashFile == null || !crashFile.exists()) return out;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(crashFile));
            String line;
            StringBuilder cur = null;
            while ((line = br.readLine()) != null) {
                if (line.startsWith(SEP)) {
                    if (cur != null) out.add(cur.toString());
                    cur = new StringBuilder();
                }
                if (cur != null) cur.append(line).append('\n');
            }
            if (cur != null && cur.length() > 0) out.add(cur.toString());
        } catch (Exception ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) { }
        }
        return out;
    }

    public static boolean hasCrash() {
        return crashFile != null && crashFile.exists() && crashFile.length() > 0;
    }

    /** 最近一次崩溃的首行摘要，给日志页卡片用 */
    public static String lastSummary() {
        List<String> b = readBlocks();
        if (b.isEmpty()) return "";
        String[] lines = b.get(b.size() - 1).split("\n");
        String when = lines.length > 0 ? lines[0].replace("===== 崩溃记录 ", "").replace("=====", "").trim() : "";
        String ex = "";
        for (String l : lines) {
            if (l.startsWith("异常: ")) ex = l.substring(4).trim();
        }
        return when + " · " + ex;
    }

    public static int count() {
        return readBlocks().size();
    }

    /** 最近一次崩溃的完整原文 */
    public static String lastFull() {
        List<String> b = readBlocks();
        return b.isEmpty() ? "" : b.get(b.size() - 1);
    }

    public static void clear() {
        if (crashFile != null && crashFile.exists()) crashFile.delete();
    }
}
