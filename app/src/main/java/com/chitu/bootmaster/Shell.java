package com.chitu.bootmaster;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * 拿「adb 级」权限的通道，只为了跑 dumpsys meminfo 读全机进程内存。
 *
 * 只有两条路，都不需要装东西：
 * 1. root（su）；
 * 2. 本机 ADB 自连（127.0.0.1:5555，工程模式里把 ADB 打开即可）。
 * 两条都不通就返回 NONE，界面老实说「只能看自己」，不编数字。
 */
public class Shell {

    public static final int NONE = 0;
    public static final int ROOT = 1;
    public static final int ADB = 2;

    private static int cachedRoot = -1; // -1 未知 0 没有 1 有
    private static Context appCtx;

    public static void init(Context c) {
        if (c != null) appCtx = c.getApplicationContext();
    }

    // ==================== root ====================

    /** su 能不能用（结果缓存，su 每次 fork 要 100ms 左右） */
    public static boolean hasRoot() {
        if (cachedRoot >= 0) return cachedRoot == 1;
        boolean ok = false;
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            String s = drain(p, 2500);
            ok = s != null && s.contains("uid=0");
        } catch (Throwable ignore) {
        }
        cachedRoot = ok ? 1 : 0;
        return ok;
    }

    public static void resetRootCache() {
        cachedRoot = -1;
    }

    // ==================== adb 自连 ====================

    public static boolean adbReady(Context c) {
        Context ctx = c != null ? c.getApplicationContext() : appCtx;
        if (ctx == null) return false;
        return AdbBridge.ensure(ctx);
    }

    public static String adbError() {
        return AdbBridge.lastError();
    }

    // ==================== 统一入口 ====================

    public static int channel() {
        if (hasRoot()) return ROOT;
        if (appCtx != null && AdbBridge.isConnected()) return ADB;
        return NONE;
    }

    public static String channelName() {
        int c = channel();
        if (c == ROOT) return "root";
        if (c == ADB) return "本机 ADB";
        return "";
    }

    /** 跑一条命令，返回 stdout；两条通道都不通返回 null */
    public static String exec(String cmd) {
        return exec(null, cmd);
    }

    public static String exec(Context c, String cmd) {
        if (hasRoot()) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                String s = drain(p, 8000);
                if (s != null && s.length() > 0) return s;
            } catch (Throwable e) {
                Logger.e("su 执行失败: " + e);
                cachedRoot = 0;
            }
        }
        Context ctx = c != null ? c.getApplicationContext() : appCtx;
        if (ctx != null) {
            String s = AdbBridge.exec(ctx, cmd, 8000);
            if (s != null) return s;
            Logger.e("ADB 执行失败: " + AdbBridge.lastError());
        }
        return null;
    }

    // ==================== 读输出 ====================

    private static String drain(Process p, long timeoutMs) {
        if (p == null) return null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 15);
        InputStream in = null;
        try {
            in = p.getInputStream();
            byte[] buf = new byte[8192];
            long deadline = System.currentTimeMillis() + timeoutMs;
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (System.currentTimeMillis() > deadline) break;
            }
            try {
                p.waitFor();
            } catch (Throwable ignore) {
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignore) {
            }
            try {
                p.destroy();
            } catch (Exception ignore) {
            }
        }
    }
}
