package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     网络 更新检查（没有自己的服务器，直接读 GitHub Releases）
// │ 职责   拉最新一版的版本号 / 更新说明 / APK 地址，跟本机比一下谁新
// │ 上游   MainActivity 高级设置里的「检查更新」
// │ 下游   GitHub API（主）· jsDelivr 上的 version.json（兜底）· 蓝奏云（备用下载）
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v1.9.160：检查更新。
 *
 * 没有服务器也能做——发布本身就是「GitHub Release + 蓝奏云」，那就直接拿 GitHub 当版本接口：
 *   1. 主路：GET api.github.com/repos/.../releases/latest，匿名可用（每小时 60 次，一天查几次完全够）；
 *   2. 兜底：GitHub 抽风或被限速时，改读 jsDelivr 上的 version.json（CDN 加速，国内一般比 api.github.com 顺）；
 *   3. 下载：优先 GitHub Release 里的 APK 附件；下不动就让用户点蓝奏云。
 * 全程不需要任何 token，也不暴露任何私密信息。
 */
public final class Updater {

    public static final String REPO = "chuntian-888/chitu-bootmaster-releases";
    public static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String JSON_CDN = "https://cdn.jsdelivr.net/gh/" + REPO + "@main/version.json";
    public static final String PAGE = "https://github.com/" + REPO + "/releases/latest";
    public static final String LANZOU_HOME = "https://wwavx.lanzouc.com";

    /** 检查结果：成功时 version / notes / apkUrl 有值，失败时 error 有值 */
    public static final class Info {
        public String version = "";
        public String notes = "";
        public String apkUrl = "";
        public String lanzou = "";
        public String tag = "";
        public long apkSize = 0;
        public String source = "";
        public String error = "";
    }

    public interface Cb {
        void done(Info info);
    }

    private Updater() {
    }

    /** 后台线程拉一次，结果回主线程 */
    public static void check(final Context ctx, final Cb cb) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                Info info = fetch();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(info);
                    }
                });
            }
        }, "chitu-update").start();
    }

    private static Info fetch() {
        Info info = new Info();
        try {
            String body = get(API, 9000);
            JSONObject o = new JSONObject(body);
            info.tag = o.optString("tag_name", "");
            info.version = clean(info.tag);
            info.notes = o.optString("body", "");
            JSONArray as = o.optJSONArray("assets");
            if (as != null) {
                for (int i = 0; i < as.length(); i++) {
                    JSONObject a = as.optJSONObject(i);
                    if (a == null) continue;
                    String u = a.optString("browser_download_url", "");
                    if (u.toLowerCase().endsWith(".apk")) {
                        info.apkUrl = u;
                        info.apkSize = a.optLong("size", 0);
                        break;
                    }
                }
            }
            if (!info.version.isEmpty()) {
                info.source = "GitHub API";
                return info;
            }
            info.error = "GitHub 返回的版本号看不懂：" + info.tag;
        } catch (Throwable e) {
            info.error = "GitHub 访问失败（" + e.getMessage() + "）";
        }

        // —— 兜底：jsDelivr 上的 version.json，字段由发版脚本同步 ——
        try {
            String body = get(JSON_CDN, 8000);
            JSONObject o = new JSONObject(body);
            info.version = o.optString("versionName", "");
            info.notes = o.optString("notes", "");
            info.apkUrl = o.optString("apk", "");
            info.apkSize = o.optLong("size", 0);
            info.lanzou = o.optString("lanzou", "");
            if (!info.version.isEmpty()) {
                info.error = "";
                info.source = "jsDelivr";
                return info;
            }
            info.error = info.error + "；version.json 里也没有版本号";
        } catch (Throwable e2) {
            info.error = info.error + "；jsDelivr 也失败（" + e2.getMessage() + "）";
        }
        return info;
    }

    /** chitu-v1.9.160 / v1.9.160 → 1.9.160 */
    private static String clean(String tag) {
        String s = tag == null ? "" : tag.trim();
        if (s.startsWith("chitu-v")) s = s.substring(7);
        else if (s.startsWith("v")) s = s.substring(1);
        return s;
    }

    /** a 比 b 新返回 true；按 . 分段比数字，段数不同按 0 补齐 */
    public static boolean newer(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? num(x[i]) : 0;
            int yi = i < y.length ? num(y[i]) : 0;
            if (xi != yi) return xi > yi;
        }
        return false;
    }

    private static int num(String s) {
        try {
            String d = s.replaceAll("[^0-9]", "");
            return d.isEmpty() ? 0 : Integer.parseInt(d);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String get(String url, int timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "chitu-bootmaster-updater");
        c.setRequestProperty("Accept", "application/json");
        int code = c.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code);
        InputStream in = c.getInputStream();
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    // ================= v1.9.163：应用内直接下载（不走通知栏） =================

    /** 下载进度回调：step 回主线程，ok / fail 也回主线程 */
    public interface Dl {
        void step(int pct, long got, long total);

        void ok(java.io.File apk);

        void fail(String msg);
    }

    /**
     * 自己下载 APK 到指定文件，边下边报进度，下完改名成正式文件。
     * 走的是 GitHub Release 的附件直链（会 302 到 objects.githubusercontent.com，HttpURLConnection 自己跟）。
     * 先写 .part，成功后改名，失败就把半成品删掉，不留垃圾。
     */
    public static void download(final String url, final java.io.File dst, final long sizeHint, final Dl cb) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File tmp = new java.io.File(dst.getParentFile(), dst.getName() + ".part");
                try {
                    if (dst.getParentFile() != null && !dst.getParentFile().exists()) {
                        dst.getParentFile().mkdirs();
                    }
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(12000);
                    c.setReadTimeout(20000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", "chitu-bootmaster-updater");
                    int code = c.getResponseCode();
                    if (code != 200) throw new IOException("HTTP " + code);
                    long total = c.getContentLength();
                    if (total <= 0) total = sizeHint;   // 302 到 objects.githubusercontent.com 后常拿不到长度，用发布清单里的字节数兜底
                    InputStream in = c.getInputStream();
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                    byte[] buf = new byte[8192];
                    long got = 0;
                    int last = -1;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n);
                        got += n;
                        int pct = total > 0 ? (int) (got * 100 / total) : -1;
                        if (pct != last) {
                            last = pct;
                            final int pp = pct;
                            final long gg = got;
                            final long tt = total;
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    cb.step(pp, gg, tt);
                                }
                            });
                        }
                    }
                    fo.flush();
                    fo.close();
                    in.close();
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) throw new IOException("下载完整但改名失败");
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.ok(dst);
                        }
                    });
                } catch (Throwable e) {
                    try {
                        if (tmp.exists()) tmp.delete();
                    } catch (Throwable ignored) {
                    }
                    final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.fail("下载失败（" + m + "）");
                        }
                    });
                }
            }
        }, "chitu-download").start();
    }
}
