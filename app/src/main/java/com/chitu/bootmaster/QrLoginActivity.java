package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 123 云盘扫码登录（云盘 App / 微信） MainActivity login.123pan.com
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v1.9.72：123 云盘的「云盘 App / 微信」扫码登录（照车机管家那套）。
 *
 * 实测接口：
 *   1) GET  https://login.123pan.com/api/user/qr-code/generate
 *      → {"code":0,"data":{"url":"https://yun.123pan.cn/wx-app-login.html","uniID":"<uuid>"}}
 *   2) GET  https://login.123pan.com/api/user/qr-code/result?uniID=<uuid>
 *      → {"code":0,"data":{"loginStatus":0,"scanPlatform":0,"login_type":0}}
 *      loginStatus 0 = 还没扫；扫码确认后状态变化，并在 data 里带回登录凭证。
 * 二维码内容 = 接口给的 url + "?uniID=" + uniID，用本地离线二维码库渲染（不联网、不依赖第三方图床）。
 */
public class QrLoginActivity extends Activity {

    public static final String GEN_URL = "https://login.123pan.com/api/user/qr-code/generate";
    public static final String RESULT_URL = "https://login.123pan.com/api/user/qr-code/result?uniID=";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Safari/537.36";

    private WebView web;
    private TextView status;
    private volatile boolean alive = true;
    private String uniID = "";
    private String qrText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SIDE);
        int pad = Ui.px(14);
        bar.setPadding(pad, Ui.px(10), pad, Ui.px(10));

        Button back = Ui.button(this, "返回", false);
        back.setAllCaps(false);
        back.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.px(150), Ui.px(62)));

        TextView title = Ui.text(this, "登录 123 云盘 · 扫码", 26, Ui.TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.px(18);
        bar.addView(title, tlp);

        Button regen = Ui.button(this, "换一张", false);
        regen.setAllCaps(false);
        regen.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        regen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startGen();
            }
        });
        bar.addView(regen, new LinearLayout.LayoutParams(Ui.px(150), Ui.px(62)));

        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        status = Ui.text(this, "正在向 123 云盘申请二维码…", 24, 0xFFFFC15E, true);
        status.setPadding(Ui.px(24), Ui.px(14), Ui.px(24), Ui.px(6));
        root.addView(status);

        TextView tip = Ui.text(this, "用「123 云盘 App」或「微信」扫这个码，手机上点确认，这边会自动跳转；"
                + "二维码几分钟内有效，过期点右上角「换一张」", 20, 0xFF9A9AAD, false);
        tip.setPadding(Ui.px(24), Ui.px(0), Ui.px(24), Ui.px(10));
        root.addView(tip);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0B1020"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (!TextUtils.isEmpty(qrText)) {
                    view.evaluateJavascript("drawQr(" + JSONObject.quote(qrText) + ")", null);
                }
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        Fonts.apply(root);

        startGen();
    }

    private void startGen() {
        status.setText("正在向 123 云盘申请二维码…");
        status.setTextColor(0xFFFFC15E);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String body = httpGet(GEN_URL);
                    final JSONObject j = new JSONObject(body);
                    final JSONObject d = j.optJSONObject("data");
                    if (j.optInt("code", -1) != 0 || d == null) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                status.setText("申请二维码失败：" + j.optString("message"));
                            }
                        });
                        return;
                    }
                    final String uid = d.optString("uniID", "");
                    final String base = d.optString("url", "");
                    if (TextUtils.isEmpty(uid) || TextUtils.isEmpty(base)) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                status.setText("接口没给 uniID / 地址");
                            }
                        });
                        return;
                    }
                    uniID = uid;
                    qrText = base + (base.contains("?") ? "&" : "?") + "uniID=" + uid;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("等待扫码……");
                            web.loadUrl("file:///android_asset/qr.html");
                        }
                    });
                    pollLoop();
                } catch (Throwable e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("网络异常：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void pollLoop() {
        String last = "";
        for (int i = 0; i < 220 && alive; i++) {  // 约 7 分钟
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignore) {
            }
            if (!alive) return;
            try {
                String body = httpGet(RESULT_URL + uniID);
                JSONObject j = new JSONObject(body);
                JSONObject d = j.optJSONObject("data");
                if (d == null) continue;
                int ls = d.optInt("loginStatus", 0);
                String desc = describe(ls);
                if (!desc.equals(last)) {
                    last = desc;
                    final String fdesc = desc;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(fdesc);
                            if (fdesc.contains("成功")) status.setTextColor(0xFF38E08A);
                        }
                    });
                }
                String token = findToken(d);
                if (!TextUtils.isEmpty(token)) {
                    getSharedPreferences("net_store", MODE_PRIVATE).edit()
                            .putString("token_123", token).apply();
                    final String fk = token;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("登录成功，已保存凭证");
                            status.setTextColor(0xFF38E08A);
                            toast("123 云盘登录成功");
                            getSharedPreferences("net_store", MODE_PRIVATE).edit()
                                    .putString("token_123", fk).apply();
                            setResult(RESULT_OK);
                            finish();
                        }
                    });
                    return;
                }
                if (ls >= 2) {
                    // 状态说成功了但没在 data 里找到 token：把原始 JSON 留个底，方便排查
                    final String raw = body.length() > 400 ? body.substring(0, 400) : body;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("已确认登录，但没解析到凭证");
                            Logger.i("123 扫码返回：" + raw);
                        }
                    });
                }
            } catch (Throwable ignore) {
            }
        }
    }

    private String describe(int ls) {
        if (ls == 0) return "等待扫码……";
        if (ls == 1) return "已扫到，请在手机上点「确认登录」";
        if (ls == 2) return "手机上已确认，正在取登录凭证…";
        return "状态 " + ls + "（可能是二维码已过期，点「换一张」）";
    }

    /** 在返回的 data 里找 JWT 风格的 token（字段名只要含 token 且值够长就认） */
    private String findToken(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                try {
                    Object v = o.get(k);
                    if (v instanceof String) {
                        String s = (String) v;
                        if (k.toLowerCase().contains("token") && s.length() >= 20 && s.split("\\.").length == 3) {
                            return s;
                        }
                    }
                    String deep = findToken(v);
                    if (!TextUtils.isEmpty(deep)) return deep;
                } catch (Throwable ignore) {
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                try {
                    String deep = findToken(a.get(i));
                    if (!TextUtils.isEmpty(deep)) return deep;
                } catch (Throwable ignore) {
                }
            }
        }
        return "";
    }

    private String httpGet(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("platform", "web");
        c.setRequestProperty("app-version", "3.0.0");
        c.setRequestProperty("Referer", "https://www.123pan.com/login");
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        c.disconnect();
        return sb.toString();
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        alive = false;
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
