package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 光鸭云盘原生目录：列文件 / 下载 MainActivity 网盘入口 api.guangyapan.com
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
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.9.75：光鸭云盘原生目录（扫码登录拿到 access_token 之后用）。
 *
 * 文件接口都走 api.guangyapan.com/userres/v1/*，认证是 Authorization: Bearer <access_token>，
 * 没 token 回 {"code":117,"msg":"无效token"}（已实测）。
 *   POST /file/get_file_list    body {"pageSize":50,"orderBy":3,"sortType":1,"parentId":"<id>"}
 *       真返回 {"msg":"success","data":{"total":n,"list":[{"fileId","fileName","fileSize","resType",...}]}}
 *       文件夹 resType=2、文件 resType=1（实测）
 *   POST /get_res_download_url  body {"fileId":"<id>"}
 *       非会员下大文件会被服务端挡：{"code":254,"msg":"网页端非会员下载文件大小超过限制…"}，原话透出来
 *
 * 列表字段名是按真实返回定的（fileName/fileId/fileSize/resType），认不出结构还会把原文前 300 字
 * 摆在页面上兜底，不会白屏。
 */
public class GuangyaDriveActivity extends Activity {

    private static final String API = "https://api.guangyapan.com/userres/v1";
    private static final String LIST_URL = API + "/file/get_file_list";
    private static final String DL_URL = API + "/get_res_download_url";

    private String token = "";
    private LinearLayout listBox;
    private TextView crumb;
    private TextView stateView;

    /** 当前目录 id（根目录 ""） */
    private String curId = "";
    private final List<String[]> stack = new ArrayList<>();   // [id, name]
    /** 当前列表里的文件：id / name / isDir / size */
    private final List<String[]> files = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);
        token = getSharedPreferences("net_store", MODE_PRIVATE).getString("token_guangya", "");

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
                if (stack.isEmpty()) {
                    finish();
                } else {
                    stack.remove(stack.size() - 1);
                    curId = stack.isEmpty() ? "" : stack.get(stack.size() - 1)[0];
                    load();
                }
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.px(150), Ui.px(62)));

        TextView title = Ui.text(this, "光鸭云盘", 26, Ui.TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.px(18);
        bar.addView(title, tlp);

        Button refresh = Ui.button(this, "刷新", false);
        refresh.setAllCaps(false);
        refresh.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });
        bar.addView(refresh, new LinearLayout.LayoutParams(Ui.px(128), Ui.px(62)));

        Button logout = Ui.button(this, "退出登录", false);
        logout.setAllCaps(false);
        logout.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(22));
        logout.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Dlg.danger(GuangyaDriveActivity.this, "退出光鸭登录",
                        "会把本机的 access_token 清掉，云盘里的文件不动。下次要再扫一次码。", "退出", new Dlg.OnAct() {
                            @Override
                            public void on() {
                                getSharedPreferences("net_store", MODE_PRIVATE).edit()
                                        .remove("token_guangya").remove("refresh_guangya").apply();
                                toast("已清掉光鸭登录态");
                                finish();
                            }
                        });
            }
        });
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.px(160), Ui.px(62));
        llp.leftMargin = Ui.px(10);
        bar.addView(logout, llp);
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        crumb = Ui.text(this, "位置：根目录", 21, 0xFFB9B9C8, false);
        crumb.setPadding(Ui.px(24), Ui.px(12), Ui.px(24), 0);
        root.addView(crumb);

        stateView = Ui.text(this, "", 20, 0xFF9A9AAD, false);
        stateView.setPadding(Ui.px(24), Ui.px(6), Ui.px(24), Ui.px(6));
        root.addView(stateView);

        ScrollView sv = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(Ui.px(20), Ui.px(6), Ui.px(20), Ui.px(20));
        sv.addView(listBox, new LinearLayout.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        Fonts.apply(root);

        if (TextUtils.isEmpty(token)) {
            stateView.setText("没有光鸭登录凭证，回网络存储页点光鸭重新扫码");
            return;
        }
        load();
    }

    private void load() {
        stateView.setText("正在读取目录…");
        listBox.removeAllViews();
        crumb.setText("位置：" + path());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String body;
                try {
                    body = GuangyaLogin.call(LIST_URL, token,
                            "{\"pageSize\":50,\"orderBy\":3,\"sortType\":1,\"parentId\":\"" + curId + "\"}");
                } catch (Throwable e) {
                    body = "ERR:" + e.getMessage();
                }
                final String raw = body;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        render(raw);
                    }
                });
            }
        }).start();
    }

    private String path() {
        if (stack.isEmpty()) return "根目录";
        StringBuilder sb = new StringBuilder("根目录");
        for (String[] s : stack) sb.append("  ›  ").append(s[1]);
        return sb.toString();
    }

    private void render(String raw) {
        files.clear();
        if (raw == null) {
            stateView.setText("接口没返回内容");
            return;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("ERR")) {
            stateView.setText("网络出错：" + trimmed.substring(3));
            return;
        }
        try {
            JSONObject j = new JSONObject(trimmed);
            // 真接口成功时没有 code 字段，是 {"msg":"success","data":{"total":n,"list":[...]}}；
            // 失败才带 code（117 无效token、254 网页端非会员下载限制、112 参数错误…）
            int code = j.optInt("code", 0);
            String msg = j.optString("msg", "");
            if (code != 0) {
                stateView.setText("接口回 code=" + code + "：" + (TextUtils.isEmpty(msg) ? "没给原因" : msg)
                        + (code == 117 ? "（凭证失效，退出登录后重新扫码）" : ""));
                return;
            }
            JSONArray arr = null;
            JSONObject data = j.optJSONObject("data");
            if (data != null) arr = data.optJSONArray("list");
            if (arr == null) arr = findList(j.opt("data"));
            if (arr == null) {
                stateView.setText("返回结构还没认出来，下面这行是原文前 300 字：\n"
                        + (trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed));
                return;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = first(o, "fileName", "name", "file_name", "title");
                String id = first(o, "fileId", "file_id", "resId", "res_id", "id");
                if (TextUtils.isEmpty(name) || TextUtils.isEmpty(id)) continue;
                // 实测：文件夹 resType=2（没有 fileSize/ext），文件 resType=1
                int resType = o.optInt("resType", 0);
                boolean dir = resType == 2
                        || (!o.has("fileSize") && TextUtils.isEmpty(o.optString("ext", "")));
                long size = o.optLong("fileSize", o.optLong("size", 0));
                files.add(new String[]{id, name, dir ? "1" : "0", String.valueOf(size)});
            }
            if (files.isEmpty()) {
                stateView.setText("这个目录是空的");
            } else {
                stateView.setText("共 " + files.size() + " 项 · 文件夹点进去，文件点了问你要不要下载");
            }
            buildRows();
        } catch (Throwable e) {
            stateView.setText("解析失败：" + e.getMessage() + "\n原文前 300 字：\n"
                    + (trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed));
        }
    }

    /** 在 data 里找第一个「装的都是对象」的数组，字段名不对也能先把列表画出来 */
    private JSONArray findList(Object node) {
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            if (a.length() == 0) return a;
            if (a.optJSONObject(0) != null) return a;
            for (int i = 0; i < a.length(); i++) {
                JSONArray deep = findList(a.opt(i));
                if (deep != null) return deep;
            }
        } else if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                JSONArray deep = findList(o.opt(it.next()));
                if (deep != null) return deep;
            }
        }
        return null;
    }

    private String first(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (!TextUtils.isEmpty(v) && !"null".equals(v)) return v;
        }
        return "";
    }

    private void buildRows() {
        listBox.removeAllViews();
        for (int i = 0; i < files.size(); i++) {
            final String[] f = files.get(i);
            boolean dir = "1".equals(f[2]);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.bgStroke(Ui.CARD, 16, Ui.LINE, 1));
            row.setPadding(Ui.px(20), Ui.px(16), Ui.px(18), Ui.px(16));

            // 等线里没有 emoji，别用 📁/📄，画个小方块写「夹 / 件」更稳
            TextView icon = Ui.text(this, dir ? "夹" : "件", 20, dir ? 0xFFFFFFFF : 0xFF9A9AAD, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(dir ? Ui.grad(new int[]{0xFF8B5CF6, 0xFF22D3EE}, 10)
                    : Ui.bgStroke(Ui.CARD_HI, 10, Ui.LINE, 1));
            row.addView(icon, new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView nm = Ui.text(this, f[1], 23, Ui.TEXT, dir);
            nm.setMaxLines(2);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(nm);
            if (!dir) {
                TextView sz = Ui.text(this, fmtSize(Long.parseLong(f[3])), 19, 0xFF9A9AAD, false);
                Ui.marginTop(sz, 4);
                col.addView(sz);
            }
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("1".equals(f[2])) {
                        stack.add(new String[]{f[0], f[1]});
                        curId = f[0];
                        load();
                    } else {
                        askDownload(f);
                    }
                }
            });
            Ui.press(row);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rlp.topMargin = Ui.px(10);
            listBox.addView(row, rlp);
        }
    }

    private void askDownload(final String[] f) {
        final Dlg d = Dlg.make(this, f[1], "下到车机 Download 目录");
        d.item("下载到本机", 0, new Dlg.OnIndex() {
            @Override
            public void on(int idx) {
                d.dismiss();
                download(f);
            }
        });
        d.secondary("取消", null);
        d.show();
    }

    private void download(final String[] f) {
        toast("正在取下载地址…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String url = null;
                String err = null;
                try {
                    String body = GuangyaLogin.call(DL_URL, token, "{\"fileId\":\"" + f[0] + "\"}");
                    JSONObject j = new JSONObject(body == null ? "{}" : body);
                    if (j.optInt("code", -1) != 0) {
                        err = "接口回 " + j.optInt("code", -1) + " " + j.optString("msg", "");
                    } else {
                        url = findUrl(j.opt("data"));
                    }
                } catch (Throwable e) {
                    err = e.getMessage();
                }
                final String u = url;
                final String er = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!TextUtils.isEmpty(u)) {
                            enqueue(u, f[1]);
                        } else {
                            // 不弹一闪而过的 toast：光鸭限制类错误（比如 254 非会员）要停在这儿让人看清
                            Dlg.info(GuangyaDriveActivity.this, "这个文件下不了",
                                    (TextUtils.isEmpty(er) ? "接口没给直链" : er)
                                            + "\n\n这句是光鸭服务端回的，跟车机管家弹的一模一样；账号侧的限制（非会员 / 大文件要走客户端），"
                                            + "换小文件或开会员才放行。", "知道了");
                        }
                    }
                });
            }
        }).start();
    }

    private String findUrl(Object node) {
        if (node instanceof String) {
            String s = (String) node;
            if (s.startsWith("http") && s.length() > 10) return s;
        } else if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String deep = findUrl(o.opt(it.next()));
                if (!TextUtils.isEmpty(deep)) return deep;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String deep = findUrl(a.opt(i));
                if (!TextUtils.isEmpty(deep)) return deep;
            }
        }
        return "";
    }

    private void enqueue(String url, String name) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setTitle(name);
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            req.addRequestHeader("User-Agent", GuangyaLogin.UA);
            if (!TextUtils.isEmpty(token)) req.addRequestHeader("Authorization", "Bearer " + token);
            dm.enqueue(req);
            toast("已加入下载：" + name);
        } catch (Throwable e) {
            toast("下载失败：" + e.getMessage());
        }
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
