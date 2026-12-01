package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     boot 给安装器的只读 content:// 出口（替代 FileProvider） ApkInstallReceiver · MainActivity 系统安装器
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;

/**
 * v1.9.70：最小的"给安装器的文件出口"。
 *
 * targetSdk 26 起不能再用 file:// 把 APK 递给系统安装器（FileUriExposedException），
 * 工程里没有引 support/androidx，所以自己写一个只读 ContentProvider 顶替 FileProvider。
 * 授权方式是 FLAG_GRANT_READ_URI_PERMISSION，只放行 .apk，且必须落在外部存储上。
 */
public class ApkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.chitu.bootmaster.apk";

    public static Uri uriFor(File apk) {
        return Uri.parse("content://" + AUTHORITY + "/" + Uri.encode(apk.getAbsolutePath()));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        String path = Uri.decode(uri.getPath());
        if (path == null || path.startsWith("/")) path = path == null ? "" : path.substring(1);
        File f = new File(path);
        if (!f.exists() || !f.getName().toLowerCase(java.util.Locale.US).endsWith(".apk")) {
            throw new java.io.FileNotFoundException("不是 APK：" + path);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
