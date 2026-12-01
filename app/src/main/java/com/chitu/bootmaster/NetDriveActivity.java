package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 夸克 / UC 原生目录：Cookie 直连接口 MainActivity 网盘入口 夸克 / UC 接口
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.9.69 网络存储 · 原生目录页（夸克 / UC）。
 *
 * 做法跟车机管家一样：网页里登录一次 → 拿到 Cookie → 后面不用再套网页，
 * 直接用 PC 客户端那套接口列目录、下载。Cookie 只存在本机 SharedPreferences，
 * 不保存账号密码。
 */
public class NetDriveActivity extends Activity {

    private static final String PREF = "net_store";

    private String provider = "quark";
    private String apiHost = "drive-pc.quark.cn";
    private String pr = "ucpro";
    private String fr = "pc";
    private String cookieHost = "pan.quark.cn";
    private String title = "夸克网盘";

    private String curFid = "0";
    private final List<String> crumbs = new ArrayList<>();
    private final List<String[]> items = new ArrayList<>(); // {name, fid, dir, size}

    private LinearLayout listBox;
    private TextView pathView;
    private TextView stateView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);

        provider = getIntent().getStringExtra("provider");
        if (TextUtils.isEmpty(provider)) provider = "quark";
        if ("uc".equals(provider)) {
            apiHost = "pc-api.uc.cn";
            pr = "UCBrowser";
            fr = "pc";
            cookieHost = "drive.uc.cn";
            title = "UC网盘";
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // 顶栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SIDE);
        bar.setPadding(Ui.px(14), Ui.px(10), Ui.px(14), Ui.px(10));

        Button back = smallBtn("返回", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!crumbs.isEmpty()) {
                    crumbs.remove(crumbs.size() - 1);
                    curFid = crumbs.isEmpty() ? "0" : fidOfLastCrumb();
                    load("");
                } else {
                    finish();
                }
            }
        });
        bar.addView(back, lp(Ui.px(120), Ui.px(62), 0));

        TextView t = Ui.text(this, title, 26, Ui.TEXT, true);
        t.setSingleLine(true);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refresh = smallBtn("刷新", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load("");
            }
        });
        bar.addView(refresh, lp(Ui.px(120), Ui.px(62), 10));

        Button logout = smallBtn("退出登录", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PREF, MODE_PRIVATE).edit().remove("cookie_" + provider).apply();
                toast("已清除登录态");
                finish();
            }
        });
        bar.addView(logout, lp(Ui.px(170), Ui.px(62), 10));

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 面包屑 + 状态
        pathView = Ui.text(this, "位置：根目录", 22, 0xFFB9B9C8, false);
        pathView.setSingleLine(true);
        pathView.setPadding(Ui.px(18), Ui.px(12), Ui.px(18), Ui.px(4));
        root.addView(pathView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        stateView = Ui.text(this, "正在读取目录…", 20, 0xFF8A8A9B, false);
        stateView.setPadding(Ui.px(18), 0, Ui.px(18), Ui.px(8));
        root.addView(stateView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sc = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(Ui.px(12), 0, Ui.px(12), Ui.px(24));
        sc.addView(listBox);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        Fonts.apply(root);

        load("");
    }

    // ---------------- 登录态校验（给网页登录页调用） ----------------

    /** 只做一次根目录探测：status=0 才算真登录成功（游客 Cookie 会返回 require login） */
    public static boolean checkCookie(final String provider, final String cookie) {
        if (TextUtils.isEmpty(cookie)) return false;
        String host = "uc".equals(provider) ? "pc-api.uc.cn" : "drive-pc.quark.cn";
        String pr = "uc".equals(provider) ? "UCBrowser" : "ucpro";
        String cookieHost = "uc".equals(provider) ? "drive.uc.cn" : "pan.quark.cn";
        try {
            String u = "https://" + host + "/1/clouddrive/file?pr=" + pr + "&fr=pc&uc_param_str=&pdir_fid=0"
                    + "&_page=1&_size=5&_fetch_total=0&_fetch_sub_dirs=0";
            HttpURLConnection conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("Cookie", cookie);
            conn.setRequestProperty("Referer", "https://" + cookieHost + "/");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36");
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            conn.disconnect();
            JSONObject o = new JSONObject(bos.toString("UTF-8"));
            return o.optInt("status", -1) == 0;
        } catch (Throwable e) {
            return false;
        }
    }

    // ---------------- 网络 ----------------

    private String cookie() {
        return getSharedPreferences(PREF, MODE_PRIVATE).getString("cookie_" + provider, "");
    }

    private void load(final String hint) {
        final String ck = cookie();
        if (TextUtils.isEmpty(ck)) {
            toast("没有登录态，请先在网页里登录");
            finish();
            return;
        }
        stateView.setText(TextUtils.isEmpty(hint) ? "正在读取目录…" : hint);
        final String fid = curFid;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = listFiles(fid, ck);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onList(body);
                    }
                });
            }
        }).start();
    }

    private String listFiles(String fid, String ck) {
        try {
            String u = "https://" + apiHost + "/1/clouddrive/file?pr=" + pr + "&fr=" + fr
                    + "&uc_param_str=&pdir_fid=" + URLEncoder.encode(fid, "UTF-8")
                    + "&_page=1&_size=100&_fetch_total=1&_fetch_sub_dirs=0"
                    + "&_sort=" + URLEncoder.encode("file_type:asc,updated_at:desc", "UTF-8");
            HttpURLConnection conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Cookie", ck);
            conn.setRequestProperty("Referer", "https://" + cookieHost + "/");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            return read(conn);
        } catch (Throwable e) {
            return "ERR:" + e.getClass().getSimpleName() + " " + e.getMessage();
        }
    }

    private void onList(String body) {
        if (body == null) {
            stateView.setText("读取失败");
            return;
        }
        if (body.startsWith("ERR:")) {
            stateView.setText("网络出错：" + body.substring(4));
            return;
        }
        items.clear();
        String errMsg = null;
        try {
            JSONObject o = new JSONObject(body);
            int status = o.optInt("status", -1);
            if (status != 0) {
                errMsg = o.optString("message", "");
                if (TextUtils.isEmpty(errMsg)) errMsg = "status=" + status;
            } else {
                JSONObject data = o.optJSONObject("data");
                JSONArray list = data == null ? null : data.optJSONArray("list");
                if (list != null) {
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject it = list.getJSONObject(i);
                        String name = it.optString("file_name");
                        String fid = it.optString("fid");
                        boolean dir = it.optBoolean("dir", false);
                        long size = it.optLong("size", 0);
                        items.add(new String[]{name, fid, dir ? "1" : "0", String.valueOf(size)});
                    }
                }
            }
        } catch (Throwable e) {
            errMsg = "解析失败：" + e.getMessage();
        }
        if (errMsg != null) {
            stateView.setText("接口返回异常：" + errMsg + "（多半是 Cookie 过期，点右上角「退出登录」重新登录）");
            return;
        }
        stateView.setText(items.isEmpty() ? "这个目录是空的" : ("共 " + items.size() + " 项"));
        renderPath();
        renderList();
    }

    private void renderPath() {
        StringBuilder sb = new StringBuilder("位置：根目录");
        for (String c : crumbs) sb.append(" › ").append(c.split("\u0001")[0]);
        pathView.setText(sb.toString());
    }

    private String fidOfLastCrumb() {
        String c = crumbs.get(crumbs.size() - 1);
        int p = c.indexOf('\u0001');
        return p < 0 ? "0" : c.substring(p + 1);
    }

    private void renderList() {
        listBox.removeAllViews();
        if (items.isEmpty()) return;
        for (int i = 0; i < items.size(); i++) {
            final String[] it = items.get(i);
            final boolean dir = "1".equals(it[2]);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.px(16), Ui.px(12), Ui.px(16), Ui.px(12));
            row.setBackgroundDrawable(Ui.bgStroke(Ui.CARD_2, 16, Ui.LINE, 1));

            TextView ico = Ui.text(this, dir ? "📁" : "📄", 26, Ui.TEXT, false);
            row.addView(ico);

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1f);
            mlp.leftMargin = Ui.px(12);
            TextView name = Ui.text(this, it[0], 22, Ui.TEXT, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            mid.addView(name);
            TextView sub = Ui.text(this, dir ? "文件夹" : fmtSize(Long.parseLong(it[3])), 18, 0xFF8A8A9B, false);
            mid.addView(sub);
            row.addView(mid, mlp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (dir) {
                        crumbs.add(it[0] + "\u0001" + it[1]);
                        curFid = it[1];
                        load("");
                    } else {
                        download(it[1], it[0]);
                    }
                }
            });

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = Ui.px(10);
            listBox.addView(row, rlp);
        }
    }

    // ---------------- 下载 ----------------

    private void download(final String fid, final String name) {
        final String ck = cookie();
        stateView.setText("正在取下载地址…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String r;
                try {
                    String u = "https://" + apiHost + "/1/clouddrive/file/download?pr=" + pr + "&fr=" + fr;
                    HttpURLConnection conn = (HttpURLConnection) new URL(u).openConnection();
                    conn.setRequestMethod("POST");
                    conn.setDoOutput(true);
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
                    conn.setRequestProperty("Cookie", ck);
                    conn.setRequestProperty("Referer", "https://" + cookieHost + "/");
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36");
                    OutputStream os = conn.getOutputStream();
                    os.write(("{\"fids\":[\"" + fid + "\"]}").getBytes("UTF-8"));
                    os.flush();
                    os.close();
                    r = read(conn);
                } catch (Throwable e) {
                    r = "ERR:" + e.getMessage();
                }
                final String body = r;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        enqueueDownload(body, name, ck);
                    }
                });
            }
        }).start();
    }

    private void enqueueDownload(String body, String name, String ck) {
        if (body == null || body.startsWith("ERR:")) {
            stateView.setText("取下载地址失败：" + (body == null ? "空响应" : body.substring(4)));
            return;
        }
        String url = null;
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("status", -1) != 0) {
                stateView.setText("接口返回异常：" + o.optString("message", "") + "（可能 Cookie 过期）");
                return;
            }
            JSONArray arr = o.optJSONArray("data");
            if (arr != null && arr.length() > 0) {
                JSONObject d = arr.getJSONObject(0);
                url = d.optString("download_url", "");
                if (TextUtils.isEmpty(url)) url = d.optString("url", "");
            }
        } catch (Throwable ignore) {
        }
        if (TextUtils.isEmpty(url)) {
            stateView.setText("没有拿到下载直链（该文件可能需要会员或大小受限）");
            return;
        }
        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.addRequestHeader("Cookie", ck);
            req.addRequestHeader("Referer", "https://" + cookieHost + "/");
            req.setTitle(name);
            req.setDescription("来自「赤兔自启 · " + title + "」");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(req);
                stateView.setText("已加入下载：" + name);
                toast("开始下载：" + name);
            }
        } catch (Throwable e) {
            stateView.setText("下载失败：" + e.getMessage());
        }
    }

    // ---------------- 小工具 ----------------

    private String read(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (in == null) return null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        conn.disconnect();
        return bos.toString("UTF-8");
    }

    private Button smallBtn(String txt, View.OnClickListener l) {
        Button b = Ui.button(this, txt, false);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(21));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int leftMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        if (leftMargin > 0) p.leftMargin = Ui.px(leftMargin);
        return p;
    }

    private String fmtSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", b / 1024.0 / 1024.0);
        return String.format(java.util.Locale.US, "%.2f GB", b / 1024.0 / 1024.0 / 1024.0);
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }
}
