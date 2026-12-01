package com.chitu.bootmaster;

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
 */
public class Logger {

    private static final String TAG = "ChituBoot";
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
        String line = time + " " + level + " " + msg;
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
