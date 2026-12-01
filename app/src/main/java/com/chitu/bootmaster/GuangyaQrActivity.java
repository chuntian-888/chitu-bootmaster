package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 光鸭扫码登录页：申请设备码 → 画二维码 → 轮询 MainActivity GuangyaLogin · GuangyaDriveActivity
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * v1.9.75：光鸭云盘扫码登录页（照车机管家那张「请使用 光鸭云盘app 扫码登录」）。
 *
 * 流程：申请设备码 → 用 verification_uri_complete 画二维码 → 每 2 秒轮询 token，
 * pending 就继续等，拿到 access_token 就存下来并进原生目录；expires_in 到了没扫就换一张。
 * 二维码用 assets/qr.js 本地画，不联网、不依赖图床。
 */
public class GuangyaQrActivity extends Activity {

    private WebView web;
    private TextView status;
    private TextView sub;
    private volatile boolean alive = true;
    private String qrText = "";
    private String deviceCode = "";
    private int expiresIn = 120;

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
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SIDE);
        bar.setPadding(Ui.px(14), Ui.px(10), Ui.px(14), Ui.px(10));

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

        TextView title = Ui.text(this, "登录 光鸭云盘 · 扫码", 26, Ui.TEXT, true);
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

        status = Ui.text(this, "正在向光鸭申请二维码…", 24, 0xFFFFC15E, true);
        status.setPadding(Ui.px(24), Ui.px(14), Ui.px(24), Ui.px(4));
        root.addView(status);

        sub = Ui.text(this, "请使用 光鸭云盘app 扫码登录", 21, 0xFFB9B9C8, false);
        sub.setPadding(Ui.px(24), Ui.px(0), Ui.px(24), Ui.px(8));
        root.addView(sub);

        web = new WebView(this);
        web.setBackgroundColor(Ui.BG);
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
        status.setTextColor(0xFFFFC15E);
        status.setText("正在向光鸭申请二维码…");
        sub.setText("请使用 光鸭云盘app 扫码登录");
        qrText = "";
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject d = GuangyaLogin.requestCode();
                    final String code = d.optString("device_code", "");
                    final String qr = d.optString("verification_uri_complete",
                            d.optString("verification_url", ""));
                    final int exp = d.optInt("expires_in", 120);
                    if (TextUtils.isEmpty(code) || TextUtils.isEmpty(qr)) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                status.setText("接口没给设备码，稍后再试");
                            }
                        });
                        return;
                    }
                    deviceCode = code;
                    qrText = qr;
                    expiresIn = exp > 0 ? exp : 120;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("等待扫码……（" + expiresIn + " 秒内有效）");
                            web.loadUrl("file:///android_asset/qr.html");
                        }
                    });
                    pollLoop();
                } catch (Throwable e) {
                    final String m = e.getMessage();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("网络异常：" + m);
                        }
                    });
                }
            }
        }).start();
    }

    private void pollLoop() {
        String code = deviceCode;
        long endAt = System.currentTimeMillis() + expiresIn * 1000L;
        String last = "";
        while (alive && System.currentTimeMillis() < endAt) {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignore) {
            }
            if (!alive || !code.equals(deviceCode)) return;
            JSONObject r;
            try {
                r = GuangyaLogin.poll(code);
            } catch (Throwable ignore) {
                continue;
            }
            String st = r.optString("state", "pending");
            if ("ok".equals(st)) {
                final String token = r.optString("token", "");
                final String refresh = r.optString("refresh", "");
                getSharedPreferences("net_store", MODE_PRIVATE).edit()
                        .putString("token_guangya", token)
                        .putString("refresh_guangya", refresh).apply();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setTextColor(0xFF38E08A);
                        status.setText("登录成功，正在进文件列表…");
                        sub.setText("凭证已存本机，下次点光鸭直接进");
                        toast("光鸭云盘登录成功");
                        setResult(RESULT_OK);
                        // 稍等一下让用户看到「登录成功」，再进目录
                        status.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    startActivity(new android.content.Intent(GuangyaQrActivity.this,
                                            GuangyaDriveActivity.class));
                                } catch (Throwable ignore) {
                                }
                                finish();
                            }
                        }, 900);
                    }
                });
                return;
            }
            if ("expired".equals(st) || "denied".equals(st)) {
                final String what = "expired".equals(st) ? "二维码过期了，点「换一张」再来" : "手机上点了拒绝，重新扫码吧";
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setTextColor(0xFFF87171);
                        status.setText(what);
                        sub.setText("请使用 光鸭云盘app 扫码登录");
                    }
                });
                return;
            }
            if ("error".equals(st)) {
                final String msg = r.optString("msg", "接口出错");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setTextColor(0xFFF87171);
                        status.setText("登录出错：" + msg);
                    }
                });
                return;
            }
            // pending：每秒刷新倒计时，别让界面看起来卡死
            long left = (endAt - System.currentTimeMillis()) / 1000;
            final String line = "等待扫码……（" + Math.max(0, left) + " 秒内有效）";
            if (!line.equals(last)) {
                last = line;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(line);
                    }
                });
            }
        }
        if (alive) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    status.setTextColor(0xFFF87171);
                    status.setText("这份二维码到期了，点「换一张」重新申请");
                }
            });
        }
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
