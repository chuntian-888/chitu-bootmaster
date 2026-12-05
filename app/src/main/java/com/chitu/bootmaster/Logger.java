package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core 滚动日志：每行带 [类.方法:行]，5 MB 自动轮转 全部模块 boot_log.txt · 日志页 M12
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 简单日志：内存保留最近 300 行 + 落盘到 filesDir/boot_log.txt，
 * 方便开机后回来查看"到底哪一步没起来"。
 *
 * v1.9.106：落盘日志超过 5 MB 自动清理 —— 保留最近 1500 行重新写回，
 * 免得长期开着车机把内部存储撑满。
 *
 * v1.9.114：每行自动带上「出处」——[类名.方法名:行号]，调用点一行不用改，
 * 出问题时把这一行丢进编辑器跳过去就行。行格式：
 * <pre>
 * 12-02 09:15:03 I [BootService.setStep:412] 第 3/14 步 · 打开 WiFi
 * </pre>
 * 这套坐标配合 docs/架构与排障.md 的「症状 → 区段」表使用。
 */
public class Logger {

    private static final String TAG = "ChituBoot";

    /** v1.9.114：是否在每行日志前标注调用出处。个别高频日志可临时关掉。 */
    private static boolean withCaller = true;

    public static void setWithCaller(boolean on) {
        withCaller = on;
    }
    private static final Object LOCK = new Object();
    private static final List<String> MEM = new ArrayList<>();
    private static File logFile;

    /** 落盘日志上限：5 MB */
    public static final long MAX_FILE_BYTES = 5L * 1024L * 1024L;
    /** 触发清理后保留的行数（够覆盖最近几次开机） */
    private static final int KEEP_LINES_ON_ROTATE = 1500;

    public static void init(Context ctx) {
        if (logFile != null) return;
        logFile = new File(ctx.getFilesDir(), "boot_log.txt");
        // 把历史日志载入内存，界面重启后还能看到上一次开机的记录
        if (logFile.exists()) {
            BufferedReader br = null;
            try {
                br = new BufferedReader(new FileReader(logFile));
                String line;
                while ((line = br.readLine()) != null) {
                    MEM.add(line);
                }
            } catch (Exception ignored) {
            } finally {
                try { if (br != null) br.close(); } catch (Exception ignored) { }
            }
            trim();
        }
    }

    public static void i(String msg) {
        write("I", msg);
    }

    public static void w(String msg) {
        write("W", msg);
    }

    public static void e(String msg) {
        write("E", msg);
    }

    private static void write(String level, String msg) {
        String time = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String caller = withCaller ? caller() : "";
        String line = time + " " + level + " " + caller + msg;
        Log.i(TAG, line);
        synchronized (LOCK) {
            MEM.add(line);
            trim();
            if (logFile != null) {
                FileOutputStream fos = null;
                try {
                    fos = new FileOutputStream(logFile, true);
                    fos.write((line + "\n").getBytes("UTF-8"));
                } catch (Exception ignored) {
                } finally {
                    try { if (fos != null) fos.close(); } catch (Exception ignored) { }
                }
                rotateIfNeeded();
            }
        }
    }

    /**
     * v1.9.114：从调用栈里取出第一个「Logger 之外」的帧，格式 [类.方法:行]。
     * 匿名内部类会显示成 MainActivity$12 这种，同样能定位。
     * 拿不到就返回空串，不影响日志本体。
     */
    private static String caller() {
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            String self = Logger.class.getName();
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn == null) continue;
                if (cn.equals(self) || cn.startsWith(self + "$")) continue;
                String simple = cn.substring(cn.lastIndexOf('.') + 1);
                String m = e.getMethodName();
                // 跳过 BootService.log / 其它类的 say 这类「纯转发」包装，
                // 否则所有流程日志都会定位到包装器本身，等于没定位。
                if (m.equals("log") || m.equals("say")) continue;
                return "[" + simple + "." + m + ":" + e.getLineNumber() + "] ";
            }
        } catch (Throwable ignored) { }
        return "";
    }

    /** 落盘文件超过 5 MB 就自动清：只留最近 1500 行，重写整个文件 */
    private static void rotateIfNeeded() {
        if (logFile == null || !logFile.exists()) return;
        long len = logFile.length();
        if (len <= MAX_FILE_BYTES) return;
        List<String> all = new ArrayList<>();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(logFile));
            String l;
            while ((l = br.readLine()) != null) all.add(l);
        } catch (Exception ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) { }
        }
        int from = Math.max(0, all.size() - KEEP_LINES_ON_ROTATE);
        // 二次兜底：行数够少但单行特别长（比如异常堆栈被挤成一行）时按字节再砍，
        // 保证清完一定落回 5 MB 以下，否则每写一行都要重写一遍整个文件。
        long keepBytes = 0;
        for (int k = from; k < all.size(); k++) keepBytes += (long) all.get(k).length() * 2L; // 按 UTF-8 粗估
        while (from < all.size() && keepBytes > MAX_FILE_BYTES) {
            keepBytes -= (long) all.get(from).length() * 2L;
            from++;
        }
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(logFile, false);
            for (int k = from; k < all.size(); k++) {
                fos.write((all.get(k) + "\n").getBytes("UTF-8"));
            }
            String note = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date())
                    + " I 日志超过 5 MB，已自动清理，只保留最近 " + KEEP_LINES_ON_ROTATE + " 行\n";
            fos.write(note.getBytes("UTF-8"));
        } catch (Exception ignored) {
        } finally {
            try { if (fos != null) fos.close(); } catch (Exception ignored) { }
        }
        MEM.add(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date())
                + " I 日志超过 5 MB，已自动清理");
        trim();
        Log.i(TAG, "日志文件超过 5 MB，已自动清理（原 " + (len / 1024L / 1024L) + " MB）");
    }

    /** 当前落盘日志大小（字节），给界面显示用 */
    public static long fileBytes() {
        synchronized (LOCK) {
            return (logFile != null && logFile.exists()) ? logFile.length() : 0L;
        }
    }

    private static void trim() {
        while (MEM.size() > 300) {
            MEM.remove(0);
        }
    }

    /** v1.9.245：内存紧张时把内存里的日志压到 n 行（磁盘文件不动，历史照样能翻） */
    public static void trimTo(int n) {
        synchronized (LOCK) {
            while (MEM.size() > n) {
                MEM.remove(0);
            }
        }
    }

    /** 供界面显示 */
    public static List<String> lines() {
        synchronized (LOCK) {
            return new ArrayList<>(MEM);
        }
    }

    public static void clear(Context ctx) {
        synchronized (LOCK) {
            MEM.clear();
            File f = new File(ctx.getFilesDir(), "boot_log.txt");
            if (f.exists()) f.delete();
            write("I", "日志已清空");
        }
    }

    public static String dump() {
        StringBuilder sb = new StringBuilder();
        synchronized (LOCK) {
            for (String s : MEM) sb.append(s).append('\n');
        }
        return sb.toString();
    }

    /** 导出到公共目录，便于用 adb pull 取回电脑分析 */
    public static File export(Context ctx) {
        File dir = new File(Environment.getExternalStorageDirectory(), "ChituBoot");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "boot_log_" + System.currentTimeMillis() + ".txt");
        PrintWriter pw = null;
        try {
            pw = new PrintWriter(new FileOutputStream(out));
            pw.println("设备: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
            pw.println("系统: Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ")");
            pw.println("ABI: " + (android.os.Build.SUPPORTED_ABIS.length > 0 ? android.os.Build.SUPPORTED_ABIS[0] : "?"));
            pw.println("--------------------------------------------------");
            pw.println(dump());
        } catch (Exception e) {
            Logger.e("导出日志失败: " + e);
            return null;
        } finally {
            try { if (pw != null) pw.close(); } catch (Exception ignored) { }
        }
        return out;
    }
}
