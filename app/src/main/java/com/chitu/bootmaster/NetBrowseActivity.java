package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 网盘网页登录浏览：WebView + 持久 Cookie MainActivity 网盘入口 各网盘网页版
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.app.DownloadManager;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v1.9.66 网络存储 · 网页登录浏览页。
 *
 * 思路：蓝奏云 / 123 / 夸克 / UC 这类网盘都没有公开可用且稳定的开放接口，
 * 但它们的网页版本登录后就能正常浏览、下载，所以这里直接用系统 WebView
 * 打开网页版 —— 用户在这里登录一次，Cookie 会一直保留在应用里，
 * 下次再进直接就是已登录状态，点文件就是走系统下载。
 */
public class NetBrowseActivity extends Activity {

    private WebView web;
    private TextView titleView;
    private String homeUrl;
    private String provider;   // v1.9.69：夸克 / UC 登录完可转原生目录
    private String cookieHost; // 取 Cookie 的域名
    private boolean lsInjected = false; // v1.9.72：localStorage 里的 token 只注入一次
    private String lzPwd;               // v1.9.79：蓝奏云提取码，页面加载完自动填 + 提交
    private int lzStep = 0;
    private int lzTry = 0;
    private String lzName;              // 分享页给的原始文件名

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);

        homeUrl = getIntent().getStringExtra("url");
        lzPwd = getIntent().getStringExtra("lz_pwd");
        lzName = getIntent().getStringExtra("lz_name");
        provider = getIntent().getStringExtra("provider");
        if (TextUtils.isEmpty(provider)) provider = null;
        cookieHost = "pan.quark.cn";
        if ("uc".equals(provider)) cookieHost = "drive.uc.cn";
        if ("lanzou".equals(provider)) cookieHost = "pc.woozooo.com";
        if ("139".equals(provider)) cookieHost = "yun.139.com";
        if ("xunlei".equals(provider)) cookieHost = "pan.xunlei.com";
        String title = getIntent().getStringExtra("title");
        if (TextUtils.isEmpty(homeUrl)) {
            toast("没有可打开的地址");
            finish();
            return;
        }
        if (TextUtils.isEmpty(title)) title = "网络存储";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // ---------- 顶栏 ----------
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SIDE);
        int pad = Ui.px(14);
        bar.setPadding(pad, Ui.px(10), pad, Ui.px(10));

        Button back = Ui.button(this, "返回", false);
        back.setAllCaps(false);
        back.setSingleLine(true);
        back.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null && web.canGoBack()) web.goBack();
                else finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.px(150), Ui.px(62)));

        titleView = Ui.text(this, title, 26, Ui.TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.px(16);
        bar.addView(titleView, tlp);

        Button home = Ui.button(this, "主页", false);
        home.setAllCaps(false);
        home.setSingleLine(true);
        home.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        home.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null) web.loadUrl(homeUrl);
            }
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.px(130), Ui.px(62));
        hlp.leftMargin = Ui.px(10);
        bar.addView(home, hlp);

        Button refresh = Ui.button(this, "刷新", false);
        refresh.setAllCaps(false);
        refresh.setSingleLine(true);
        refresh.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null) web.reload();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(Ui.px(130), Ui.px(62));
        rlp.leftMargin = Ui.px(10);
        bar.addView(refresh, rlp);

        Button clear = Ui.button(this, "退出登录", false);
        clear.setAllCaps(false);
        clear.setSingleLine(true);
        clear.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(21));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CookieManager cm = CookieManager.getInstance();
                cm.removeAllCookies(null);
                cm.flush();
                toast("已清除网页登录状态");
                if (web != null) web.loadUrl(homeUrl);
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.px(170), Ui.px(62));
        clp.leftMargin = Ui.px(10);
        bar.addView(clear, clp);

        // v1.9.69：登录完成后把 Cookie 收下，转到原生目录页（夸克 / UC）
        if ("quark".equals(provider) || "uc".equals(provider) || "lanzou".equals(provider)) {
            Button done = Ui.button(this, "我已登录", true);
            done.setAllCaps(false);
            done.setSingleLine(true);
            done.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(21));
            done.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CookieManager.getInstance().flush();
                    final String ck = CookieManager.getInstance().getCookie("https://" + cookieHost);
                    if (TextUtils.isEmpty(ck)) {
                        toast("还没检测到登录状态，先在页面里登录一次");
                        return;
                    }
                    // v1.9.76：蓝奏云官网现在有防爬，改走网页登录，Cookie 收下后进原生目录
                    if ("lanzou".equals(provider)) {
                        getSharedPreferences("net_store", MODE_PRIVATE).edit()
                                .putString("cookie_lanzou", ck)
                                .putString("lanzou_uid", "").apply();
                        toast("已保存蓝奏云登录态，转到文件列表");
                        try {
                            startActivity(new Intent(NetBrowseActivity.this, LanzouDriveActivity.class));
                        } catch (Throwable ignore) {
                        }
                        finish();
                        return;
                    }
                    toast("正在校验登录状态…");
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final boolean ok = NetDriveActivity.checkCookie(provider, ck);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (!ok) {
                                        toast("还没登录成功（现在只是游客状态），登录完成后再点一次");
                                        return;
                                    }
                                    getSharedPreferences("net_store", MODE_PRIVATE).edit()
                                            .putString("cookie_" + provider, ck).apply();
                                    toast("已保存登录态，转到文件列表");
                                    Intent it = new Intent(NetBrowseActivity.this, NetDriveActivity.class);
                                    it.putExtra("provider", provider);
                                    startActivity(it);
                                    finish();
                                }
                            });
                        }
                    }).start();
                }
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.px(170), Ui.px(62));
            dlp.leftMargin = Ui.px(10);
            bar.addView(done, dlp);
        }

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 网页 ----------
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setUserAgentString(s.getUserAgentString() + " ChituBoot/1.9.66");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        try {
            cm.setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignore) {
        }

        // v1.9.71：账号密码登录拿到的 Cookie 直接塞进 WebView，进来就是已登录的文件页
        String inject = getIntent().getStringExtra("inject_cookie");
        if (!TextUtils.isEmpty(inject)) {
            try {
                String host = Uri.parse(homeUrl).getHost();
                if (!TextUtils.isEmpty(host)) cm.setCookie("https://" + host, inject);
                cm.setCookie("https://pc.woozooo.com", inject);
                cm.setCookie("https://woozooo.com", inject);
                cm.flush();
            } catch (Throwable ignore) {
            }
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // 只拦非 http(s) 的（比如 intent://、market://），交给系统
                if (url != null && !url.startsWith("http")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        return true;
                    } catch (Throwable ignore) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // v1.9.72：把扫码拿到的 token 塞进 localStorage（123 网页版从这一项读登录态），再刷一次
                String key = getIntent().getStringExtra("inject_ls_key");
                String val = getIntent().getStringExtra("inject_ls_val");
                if (!TextUtils.isEmpty(key) && !TextUtils.isEmpty(val) && !lsInjected) {
                    lsInjected = true;
                    try {
                        view.evaluateJavascript("localStorage.setItem(" + org.json.JSONObject.quote(key)
                                + "," + org.json.JSONObject.quote(val) + ");", null);
                        view.reload();
                        return;
                    } catch (Throwable ignore) {
                    }
                }
                if (titleView != null && !TextUtils.isEmpty(view.getTitle())) {
                    titleView.setText(view.getTitle());
                }
                // v1.9.79：蓝奏云分享页自动填提取码、点「下载」（网页自己那个 down_p()），链接再由 DownloadListener 接住。
                // 页面会重载/弹密码框，所以要反复试几次，不能只做一遍。
                if ("lanzou".equals(provider) && !TextUtils.isEmpty(lzPwd)) {
                    lzTry = 0;
                    pumpLanzou(view);
                }
                CookieManager.getInstance().flush();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String t) {
                if (titleView != null && !TextUtils.isEmpty(t)) titleView.setText(t);
            }
        });

        // 网页里点「下载」直接落到系统的 Download 目录
        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                try {
                    String name = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType);
                    if (!TextUtils.isEmpty(lzName)) name = lzName;
                    // v1.9.80：蓝奏云改自己下，才有「下载中 37% 11279337 + 取消下载」这个进度弹窗
                    if ("lanzou".equals(provider)) {
                        startOwnDownload(url, name);
                        return;
                    }
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimeType);
                    req.addRequestHeader("User-Agent", userAgent);
                    String cookie = CookieManager.getInstance().getCookie(url);
                    if (!TextUtils.isEmpty(cookie)) req.addRequestHeader("Cookie", cookie);
                    if (!TextUtils.isEmpty(homeUrl)) req.addRequestHeader("Referer", homeUrl);
                    lzTry = 99;
                    req.setTitle(name);
                    req.setDescription("来自「赤兔自启 · 网络存储」");
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                    DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                    if (dm != null) {
                        dm.enqueue(req);
                        toast("开始下载：" + name);
                    } else {
                        toast("系统下载服务不可用");
                    }
                } catch (Throwable e) {
                    toast("下载失败：" + e.getMessage());
                }
            }
        });

        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        Fonts.apply(root);

        web.loadUrl(homeUrl);
        Logger.i("网络存储：打开网页 " + homeUrl);
    }

    private Dialog dlDlg;
    private volatile boolean dlCancel;
    private ProgressBar dlBar;
    private TextView dlTitle2;
    private TextView dlInfo;

    /** v1.9.80：自己下，带「下载中 37%  11279337」和「取消下载」的进度弹窗（照车机管家那张） */
    private void startOwnDownload(final String url, final String name) {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE",
                    "android.permission.READ_EXTERNAL_STORAGE"}, 9010);
            toast("先给一下存储权限，再点一次下载");
            return;
        }
        if (dlDlg != null && dlDlg.isShowing()) return;
        dlCancel = false;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.px(36), Ui.px(30), Ui.px(36), Ui.px(26));
        card.setBackground(Ui.grad(new int[]{0xFF21212D, 0xFF15151B}, 28));

        dlTitle2 = Ui.text(this, name, 27, 0xFFFFFFFF, true);
        dlTitle2.setSingleLine(true);
        card.addView(dlTitle2, new LinearLayout.LayoutParams(-2, -2));

        dlInfo = Ui.text(this, "", 22, 0xFFB9B9C8, false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2);
        ilp.topMargin = Ui.px(12);
        card.addView(dlInfo, ilp);

        dlBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        dlBar.setMax(100);
        dlBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF8B5CF6));
        dlBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A48));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.px(18));
        blp.topMargin = Ui.px(18);
        card.addView(dlBar, blp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(22);
        Button cancel = Ui.button(this, "取消下载", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlCancel = true;
                if (dlDlg != null) dlDlg.dismiss();
                toast("已取消");
            }
        });
        btnRow.addView(cancel, new LinearLayout.LayoutParams(Ui.px(320), Ui.px(76)));
        card.addView(btnRow, rlp);

        dlDlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dlDlg.setContentView(card);
        dlDlg.setCancelable(false);
        android.view.Window w = dlDlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(Math.min(Ui.screenW - Ui.px(160), Ui.px(760)), -2);
            w.setDimAmount(0.7f);
        }
        dlDlg.show();

        final String uaNow = web == null ? "Mozilla/5.0" : web.getSettings().getUserAgentString();
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                File tmp = null;
                try {
                    final File dir = new File(Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS), "");
                    if (!dir.exists()) dir.mkdirs();
                    tmp = new File(dir, name + ".part");
                    File target = new File(dir, name);
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(25000);
                    c.setInstanceFollowRedirects(true);
                    String ua = uaNow;
                    c.setRequestProperty("User-Agent", ua);
                    String ck = CookieManager.getInstance().getCookie(url);
                    if (!TextUtils.isEmpty(ck)) c.setRequestProperty("Cookie", ck);
                    if (!TextUtils.isEmpty(homeUrl)) c.setRequestProperty("Referer", homeUrl);
                    c.connect();
                    long total = c.getContentLength();
                    final long totalL = total;
                    InputStream in = c.getInputStream();
                    FileOutputStream fos = new FileOutputStream(tmp);
                    byte[] buf = new byte[8192];
                    long done = 0;
                    int lastPct = -1;
                    long lastUi = 0;
                    while (true) {
                        if (dlCancel) break;
                        int n = in.read(buf);
                        if (n <= 0) break;
                        fos.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi > 120 || n < 8192) {
                            lastUi = now;
                            final long d = done;
                            final int pct = totalL > 0 ? (int) (d * 100 / totalL) : -1;
                            if (pct != lastPct) {
                                lastPct = pct;
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (dlBar != null) dlBar.setProgress(pct < 0 ? 0 : pct);
                                        if (dlInfo != null)
                                            dlInfo.setText((pct < 0 ? "下载中" : "下载中 " + pct + "%   ") + d);
                                    }
                                });
                            } else {
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (dlInfo != null && pct >= 0)
                                            dlInfo.setText("下载中 " + pct + "%   " + d);
                                    }
                                });
                            }
                        }
                    }
                    fos.flush();
                    fos.close();
                    in.close();
                    if (dlCancel) {
                        tmp.delete();
                        return;
                    }
                    if (target.exists()) target.delete();
                    if (!tmp.renameTo(target)) {
                        throw new IOException("落盘失败");
                    }
                    final File ok = target;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (dlDlg != null) dlDlg.dismiss();
                            toast("下载完成：" + ok.getName() + "（" + ok.length() + " 字节）");
                            if (ok.getName().toLowerCase().endsWith(".apk")) installApkFile(ok);
                        }
                    });
                } catch (final Throwable e) {
                    if (tmp != null) tmp.delete();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (dlDlg != null) dlDlg.dismiss();
                            toast("下载失败：" + e.getMessage());
                        }
                    });
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    private void installApkFile(File apk) {
        try {
            Uri uri = ApkProvider.uriFor(apk);
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setDataAndType(uri, "application/vnd.android.package-archive");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
        } catch (Throwable e) {
            toast("拉起安装器失败：" + e.getMessage());
        }
    }

    /** v1.9.79：反复往分享页里填密码、点 down_p()，有直链就点下去，最多试 15 次 */
    private void pumpLanzou(final WebView v) {
        if (v == null || lzTry > 15) return;
        lzTry++;
        String js = "(function(){"
                + "var i=document.getElementById('pwd');"
                + "if(i&&!i.value){i.value=" + org.json.JSONObject.quote(lzPwd) + ";}"
                + "var a=document.querySelector('#downajax a, .mh a, #mla a');"
                + "if(a&&a.href&&a.href.indexOf('http')==0){if(!window.__lzc){window.__lzc=1;location.href=a.href;}return 'go';}"
                + "var dd=document.getElementById('ddown');"
                + "if(dd&&dd.href&&dd.href.indexOf('/tp/')>-1){if(!window.__lzc){window.__lzc=1;location.href=dd.href;}return 'tp';}"
                + "if(typeof pwd==='function'){pwd();return 'pwd';}"
                + "if(typeof down_p==='function'){down_p();return 'submit';}"
                + "return 'wait';})()";
        try {
            v.evaluateJavascript(js, null);
        } catch (Throwable ignore) {
        }
        v.postDelayed(new Runnable() {
            @Override
            public void run() {
                pumpLanzou(v);
            }
        }, 900);
    }

    private void toast(String s) {        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.stopLoading();
                web.destroy();
            }
        } catch (Throwable ignore) {
        }
        super.onDestroy();
    }
}
