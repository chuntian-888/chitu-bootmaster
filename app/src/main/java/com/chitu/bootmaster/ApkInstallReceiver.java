package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 下载完成 → 发一条可点「安装」的通知 系统 DownloadManager 广播 ApkProvider → 系统安装器
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.util.Locale;

/**
 * v1.9.70：下载完成 → 直接给一条「点我安装」通知。
 *
 * 网盘里点了某个 APK，下载一结束系统就会发 DOWNLOAD_COMPLETE；
 * 这里把它接住，做成一条可点的通知，点一下就是系统安装界面，
 * 不用再去 Download 目录里翻文件。
 */
public class ApkInstallReceiver extends BroadcastReceiver {

    public static final String CHANNEL = "apk_install";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id <= 0) return;
            DownloadManager dm = (DownloadManager) ctx.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return;
            Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id));
            if (cur == null) return;
            String title = "";
            String uriStr = "";
            int status = -1;
            try {
                if (cur.moveToFirst()) {
                    int iT = cur.getColumnIndex(DownloadManager.COLUMN_TITLE);
                    int iS = cur.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    int iU = cur.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                    title = iT >= 0 ? cur.getString(iT) : "";
                    status = iS >= 0 ? cur.getInt(iS) : -1;
                    uriStr = iU >= 0 ? cur.getString(iU) : "";
                }
            } finally {
                cur.close();
            }
            if (status != DownloadManager.STATUS_SUCCESSFUL) return;
            if (title == null || !title.toLowerCase(Locale.US).endsWith(".apk")) return;
            if (uriStr == null || uriStr.isEmpty()) return;

            File apk = new File(Uri.parse(uriStr).getPath());
            if (!apk.exists()) return;

            Uri contentUri = ApkProvider.uriFor(apk);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(contentUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            PendingIntent pi = PendingIntent.getActivity(ctx, (int) id, install,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "安装包下载", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("网盘里下载完成的 APK，点通知直接安装");
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(ctx, CHANNEL);
            else b = new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("下载完成：" + title)
                    .setContentText("点这里直接安装")
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            nm.notify((int) (id % 100000), b.build());
            Logger.i("下载完成，已发出安装通知：" + title);
        } catch (Throwable e) {
            Logger.i("安装通知失败：" + e.getMessage());
        }
    }
}
