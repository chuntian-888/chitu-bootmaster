package com.chitu.bootmaster;

import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.os.storage.StorageManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 「应用占用空间」的数据层：APK 本体 / 缓存 / 数据 / 总占用。
 *
 * Android 8.0 起只能走 StorageStatsManager，且必须拿到「使用情况访问权限」(PACKAGE_USAGE_STATS)。
 * 没权限时 queryStatsForUid 会抛 SecurityException，这里吞掉并记 0，由界面提示去开权限。
 */
public class AppStats {

    public static class App {
        public String pkg = "";
        public String label = "";
        public long apkBytes;
        public long cacheBytes;
        public long dataBytes;
        public boolean system;

        public long total() {
            return apkBytes + cacheBytes + dataBytes;
        }
    }

    /** 有没有「使用情况访问权限」 */
    public static boolean hasAccess(Context ctx) {
        try {
            AppOpsManager aom = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (aom == null) return false;
            String op = Build.VERSION.SDK_INT >= 29 ? AppOpsManager.OPSTR_GET_USAGE_STATS : "android:get_usage_stats";
            int mode = aom.checkOpNoThrow(op, Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 全量读一遍（调用方放后台线程） */
    public static List<App> list(Context ctx) {
        List<App> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT < 26) return out;
        PackageManager pm = ctx.getPackageManager();
        StorageStatsManager ssm = (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE);
        if (ssm == null) return out;

        List<ApplicationInfo> ais;
        try {
            ais = pm.getInstalledApplications(0);
        } catch (Throwable e) {
            Logger.e("取已装应用失败: " + e);
            return out;
        }
        int own = Process.myUid();
        for (ApplicationInfo ai : ais) {
            if (ai == null || ai.packageName == null) continue;
            App a = new App();
            a.pkg = ai.packageName;
            a.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            try {
                CharSequence cs = pm.getApplicationLabel(ai);
                a.label = cs == null ? a.pkg : cs.toString();
            } catch (Throwable ignore) {
                a.label = a.pkg;
            }
            try {
                java.util.UUID uuid = ai.storageUuid != null ? ai.storageUuid : StorageManager.UUID_DEFAULT;
                StorageStats st = ssm.queryStatsForUid(uuid, ai.uid);
                if (st != null) {
                    a.apkBytes = st.getAppBytes();
                    a.dataBytes = st.getDataBytes();
                    a.cacheBytes = st.getCacheBytes();
                }
            } catch (Throwable e) {
                if (ai.uid != own) {
                    // 没权限时每个包都会抛，不刷日志（只记一次在调用方）
                }
            }
            out.add(a);
        }
        return out;
    }
}
