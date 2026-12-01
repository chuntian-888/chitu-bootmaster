package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 蓝奏云原生目录（登录后不再套网页） MainActivity pc.woozooo.com
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v1.9.73 蓝奏云 · 原生目录（账号密码登录后直接用，不套网页）。
 *
 * 接口（都用 POST https://pc.woozooo.com/doupload.php，带 Cookie ylogin + phpdisk_info）：
 *   task=5&folder_id=<id>  文件列表（根目录 folder_id=-1）
 *   task=3&folder_id=<id>  子文件夹列表
 *   task=22&file_id=<id>   取该文件自己的分享页（返回 is_newd 域名 + f_id），
 *                          然后把这个页面丢给 WebView 走它自己的下载逻辑，
 *                          不用我们逆向直链算法，稳定性高得多
 *   task=46&file_id=&file_name=  改名（蓝奏免费账号会回「会员限定」，原样透出）
 *   task=11&file_id=             删除文件
 */
public class LanzouDriveActivity extends Activity {

    private static final String PREF = "net_store";
    private static final String API = "https://pc.woozooo.com/doupload.php";

    private String cookie = "";
    private String uid = "";
    private String curFid = "-1";
    private final List<String> crumbs = new ArrayList<>();  // "名字\u0001folderId"
    private final List<String[]> items = new ArrayList<>();  // {name, id, "1"文件夹/"0"文件, 大小文本}

    private LinearLayout listBox;
    private TextView pathView;
    private TextView stateView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        Fonts.init(this);

        cookie = getSharedPreferences(PREF, MODE_PRIVATE).getString("cookie_lanzou", "");
        uid = getSharedPreferences(PREF, MODE_PRIVATE).getString("lanzou_uid", "");
        // v1.9.77：网页登录没有 uid，从 Cookie 里的 ylogin= 取（Referer 要带 u=）
        if (TextUtils.isEmpty(uid) && !TextUtils.isEmpty(cookie)) {
            try {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("ylogin=([0-9]+)").matcher(cookie);
                if (m.find()) uid = m.group(1);
            } catch (Throwable ignore) {
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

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
                    curFid = crumbs.isEmpty() ? "-1" : fidOfLastCrumb();
                    load("");
                } else {
                    finish();
                }
            }
        });
        bar.addView(back, lp(Ui.px(120), Ui.px(62), 0));

        TextView t = Ui.text(this, "蓝奏云", 26, Ui.TEXT, true);
        t.setSingleLine(true);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button up = smallBtn("上传", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickUpload();
            }
        });
        bar.addView(up, lp(Ui.px(120), Ui.px(62), 10));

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
                getSharedPreferences(PREF, MODE_PRIVATE).edit()
                        .remove("cookie_lanzou").remove("lanzou_uid").apply();
                toast("已清除蓝奏云登录态");
                finish();
            }
        });
        bar.addView(logout, lp(Ui.px(170), Ui.px(62), 10));

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pathView = Ui.text(this, "位置：根目录", 22, 0xFFB9B9C8, false);
        pathView.setSingleLine(true);
        pathView.setPadding(Ui.px(18), Ui.px(12), Ui.px(18), Ui.px(4));
        root.addView(pathView, new LinearLayout.LayoutParams(-1, -2));

        stateView = Ui.text(this, "正在读取目录…", 20, 0xFF8A8A9B, false);
        stateView.setPadding(Ui.px(18), 0, Ui.px(18), Ui.px(8));
        root.addView(stateView, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sc = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(Ui.px(12), 0, Ui.px(12), Ui.px(24));
        sc.addView(listBox);
        root.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        Fonts.apply(root);

        if (TextUtils.isEmpty(cookie)) {
            stateView.setText("还没登录蓝奏云，先回网络存储页登录一次");
        } else {
            load("");
        }
    }

    // ---------------- 读目录 ----------------

    private void load(final String hint) {
        if (TextUtils.isEmpty(cookie)) return;
        stateView.setText(TextUtils.isEmpty(hint) ? "正在读取目录…" : hint);
        final String fid = curFid;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String files = post("task=5&folder_id=" + fid);
                // v1.9.77：文件夹列表是 task=47（task=3 是「删文件夹」，之前写错，幸亏根目录删不动）
                final String folders = post("task=47&folder_id=" + fid);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onList(files, folders);
                    }
                });
            }
        }).start();
    }

    private void onList(String files, String folders) {
        if (files != null && files.startsWith("ERR:")) {
            stateView.setText("网络出错：" + files.substring(4));
            return;
        }
        items.clear();
        String err = null;
        try {
            // 文件夹优先：task=3
            JSONObject fo = folders == null ? null : new JSONObject(folders);
            if (fo != null) {
                int zt = fo.optInt("zt", 0);
                // zt=1 有子文件夹；zt=2 表示"当前这层没有子文件夹"（正常，不是错）
                if (zt != 1 && zt != 2 && TextUtils.isEmpty(err)) {
                    err = fo.optString("info", "");
                }
                collect(fo, true);
            }

            JSONObject fi = files == null ? null : new JSONObject(files);
            if (fi != null) {
                int zt = fi.optInt("zt", -1);
                if (zt != 1) {
                    String info = fi.optString("info", "zt=" + zt);
                    if (info.contains("login")) {
                        err = "登录态失效（" + info + "），回网络存储页重新登录一次";
                    } else {
                        err = info;
                    }
                } else {
                    collect(fi, false);
                }
            }
        } catch (Throwable e) {
            err = "解析失败：" + e.getMessage();
        }
        if (!TextUtils.isEmpty(err)) {
            stateView.setText("接口返回：" + err);
            renderPath();
            renderList();
            return;
        }
        stateView.setText(items.isEmpty() ? "这个目录是空的" : ("共 " + items.size() + " 项 · 点文件出操作菜单，点文件夹进下一层"));
        renderPath();
        renderList();
    }

    /** 把 {"text":[...]} 里的条目收进来；folderOnly=true 只收文件夹 */
    private void collect(JSONObject o, boolean folderOnly) {
        if (o == null) return;
        JSONArray arr = o.optJSONArray("text");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            String folId = it.optString("fol_id", "");
            if (!TextUtils.isEmpty(folId)) {
                add(folId, it.optString("name", "未命名文件夹"), "1", "文件夹", "");
                continue;
            }
            if (folderOnly) continue;
            String id = it.optString("id", "");
            if (TextUtils.isEmpty(id)) continue;
            String name = it.optString("name_all", "");
            if (TextUtils.isEmpty(name)) name = it.optString("name", "未命名文件");
            add(id, name, "0", it.optString("size", ""),
                    it.optString("time", ""));
        }
    }

    private void add(String id, String name, String dir, String size, String time) {
        for (String[] s : items) if (s[1].equals(id)) return;
        String sub = size;
        if (!TextUtils.isEmpty(time)) sub = TextUtils.isEmpty(size) ? time : (size + " · " + time);
        items.add(new String[]{name, id, dir, sub});
    }

    // ---------------- 渲染 ----------------

    private void renderPath() {
        StringBuilder sb = new StringBuilder("位置：根目录");
        for (String c : crumbs) sb.append(" › ").append(c.split("\u0001")[0]);
        pathView.setText(sb.toString());
    }

    private String fidOfLastCrumb() {
        String c = crumbs.get(crumbs.size() - 1);
        int p = c.indexOf('\u0001');
        return p < 0 ? "-1" : c.substring(p + 1);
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

            // 等线里没有 emoji，用「夹 / 件」小方块代替 📁/📄
            TextView icon = Ui.text(this, dir ? "夹" : "件", 20, dir ? 0xFFFFFFFF : 0xFF9A9AAD, true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(dir ? Ui.grad(new int[]{0xFF8B5CF6, 0xFF22D3EE}, 10)
                    : Ui.bgStroke(Ui.CARD_2, 10, Ui.LINE, 1));
            row.addView(icon, new LinearLayout.LayoutParams(Ui.px(44), Ui.px(44)));

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1f);
            mlp.leftMargin = Ui.px(12);
            TextView name = Ui.text(this, it[0], 22, Ui.TEXT, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            mid.addView(name);
            TextView sub = Ui.text(this, dir ? "文件夹" : (TextUtils.isEmpty(it[3]) ? "文件" : it[3]), 18, 0xFF8A8A9B, false);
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
                        fileMenu(it[1], it[0]);
                    }
                }
            });

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = Ui.px(10);
            listBox.addView(row, rlp);
        }
    }

    // ---------------- 文件操作 ----------------

    /** v1.9.78：照车机管家那套八项：安装 / 下载 / 删除 / 改名 / 移动 / 分享 / 描述 / 返回 */
    private void fileMenu(final String fileId, final String name) {
        final String[] ops = {"安装", "下载", "删除", "改名", "移动", "分享", "描述", "返回"};
        final boolean isApk = name != null && name.toLowerCase().endsWith(".apk");
        final Dlg d = Dlg.make(this, name, isApk ? "这个是安装包，点「安装」就直接进下载→安装那条流程。" : null);
        d.grid(ops, new Dlg.OnIndex() {
            @Override
            public void on(int idx) {
                switch (idx) {
                    case 0:
                    case 1:
                        d.dismiss();
                        openFile(fileId, name);
                        break;
                    case 2:
                        d.dismiss();
                        confirmDelete(fileId, name);
                        break;
                    case 3:
                        d.dismiss();
                        rename(fileId, name);
                        break;
                    case 4:
                        d.dismiss();
                        startMove(fileId, name);
                        break;
                    case 5:
                        d.dismiss();
                        share(fileId, name);
                        break;
                    case 6:
                        d.dismiss();
                        editDesc(fileId, name);
                        break;
                    default:
                        d.dismiss();
                        break;
                }
            }
        });
        d.note("「安装 / 下载」会打开这个文件自己的下载页，下完落在 Download，APK 会直接弹安装通知。"
                + "\n「移动」是先选目标文件夹再搬；「分享」给你外链和提取码；「描述」是文件说明，只允许改一次。");
        d.show();
    }

    /** task=46 type=1：先问接口这个文件当前叫什么（改名弹窗里预填） */
    private String oldName(final String fileId) {
        String body = post("task=46&file_id=" + fileId + "&type=1");
        try {
            JSONObject o = new JSONObject(body == null ? "{}" : body);
            if (o.optInt("zt", 0) == 1) return o.optString("info", "");
        } catch (Throwable ignore) {
        }
        return "";
    }

    /** 取该文件自己的分享页，交给 WebView 走官方下载逻辑（下载完成会触发一键安装通知） */
    private void openFile(final String fileId, final String name) {
        stateView.setText("正在取该文件的下载页…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = post("task=22&file_id=" + fileId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String url = null;
                        String pwd = "";
                        try {
                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                            if (o.optInt("zt", 0) == 1) {
                                // v1.9.78：真实结构是 info 对象（is_newd / f_id / pwd），不是 text 数组
                                JSONObject info = o.optJSONObject("info");
                                if (info != null) {
                                    String host = info.optString("is_newd", "");
                                    String fid = info.optString("f_id", "");
                                    pwd = info.optString("pwd", "");
                                    if (!TextUtils.isEmpty(host) && !TextUtils.isEmpty(fid)) {
                                        if (!host.startsWith("http")) host = "https://" + host;
                                        url = host + "/" + fid;
                                    }
                                }
                            } else {
                                stateView.setText("取下载页失败：" + o.optString("info", ""));
                            }
                        } catch (Throwable ignore) {
                        }
                        if (url == null) {
                            if (stateView.getText().toString().startsWith("正在取")) {
                                stateView.setText("没拿到这个文件的下载页（可能已被删除或受限）");
                            }
                            return;
                        }
                        // v1.9.81：不再跳到网页页，后台用一个隐形 WebView 走完页面那套，
                        // 直链拿到后在本页自己下，进度弹窗就在目录页上
                        stateView.setText("共 " + items.size() + " 项 · 点文件出操作菜单，点文件夹进下一层");
                        startQuietDownload(url, pwd, name);
                    }
                });
            }
        }).start();
    }

    private void rename(final String fileId, final String oldName) {
        final Dlg d = Dlg.make(this, "重命名", "免费账号改名会回「会员限定」，那是蓝奏云那边限的，接口原话会透出来。");
        final EditText e = d.input("新名字", oldName, false);
        d.secondary("取消", null);
        d.primary("确定", new Dlg.OnAct() {
            @Override
            public void on() {
                final String newName = e.getText().toString().trim();
                if (TextUtils.isEmpty(newName) || newName.equals(oldName)) {
                    d.dismiss();
                    return;
                }
                d.dismiss();
                toast("正在改名…");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String body = post("task=46&file_id=" + fileId
                                + "&file_name=" + enc(newName) + "&type=2");
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                boolean ok = false;
                                String info = "";
                                try {
                                    JSONObject o = new JSONObject(body == null ? "{}" : body);
                                    ok = o.optInt("zt", 0) == 1;
                                    info = o.optString("info", "");
                                } catch (Throwable ignore) {
                                }
                                if (ok) {
                                    toast("已改名");
                                    load("");
                                } else {
                                    toast("改名失败：" + (TextUtils.isEmpty(info) ? "接口没给原因" : info));
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        d.show();
    }

    private void confirmDelete(final String fileId, final String name) {
        Dlg.danger(this, "删除文件", "确定删掉「" + name + "」？删了就找不回来了。", "删掉", new Dlg.OnAct() {
            @Override
            public void on() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        // v1.9.78：删文件是 task=6（之前误用 task=11，那是「写文件描述」）
                        final String body = post("task=6&file_id=" + fileId);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                        boolean ok = false;
                                        String info = "";
                                        try {
                                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                                            ok = o.optInt("zt", 0) == 1;
                                            info = o.optString("info", "");
                                        } catch (Throwable ignore) {
                                        }
                                        if (ok) {
                                            toast("已删除");
                                            load("");
                                        } else {
                                            toast("删除失败：" + (TextUtils.isEmpty(info) ? "接口没给原因" : info));
                                        }
                            }
                        });
                    }
                }).start();
            }
        });
    }

    /** v1.9.78：移动——先 task=19 取可选的文件夹（含根目录），再 task=20 搬过去 */
    private void startMove(final String fileId, final String name) {
        stateView.setText("正在取可选的文件夹…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = post("task=19&file_id=" + fileId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        final java.util.List<String[]> targets = new java.util.ArrayList<>();
                        try {
                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                            JSONArray arr = o.optJSONArray("info");
                            if (o.optInt("zt", 0) == 1 && arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    JSONObject it = arr.optJSONObject(i);
                                    if (it == null) continue;
                                    String fid = it.optString("folder_id", "");
                                    String fn = it.optString("folder_name", "未命名");
                                    if (!TextUtils.isEmpty(fid)) targets.add(new String[]{fn, fid});
                                }
                            }
                        } catch (Throwable ignore) {
                        }
                        load("");
                        if (targets.isEmpty()) {                            Dlg.info(LanzouDriveActivity.this, "没有可搬的地方",
                                    "接口没返回可用文件夹。根目录也搬不了的话，先在网页版建一个文件夹再试。", "知道了");
                            return;
                        }
                        final Dlg d = Dlg.make(LanzouDriveActivity.this, "移到哪里",
                                "「" + name + "」搬到下面哪个文件夹？根目录在最上面。");
                        for (int i = 0; i < targets.size(); i++) {
                            final String fid = targets.get(i)[1];
                            final String fn = targets.get(i)[0];
                            d.item(fn, i, new Dlg.OnIndex() {
                                @Override
                                public void on(int idx) {
                                    d.dismiss();
                                    doMove(fileId, fid, name, fn);
                                }
                            });
                        }
                        d.secondary("取消", null);
                        d.show();
                    }
                });
            }
        }).start();
    }

    private void doMove(final String fileId, final String folderId, final String name, final String folderName) {
        toast("正在搬到「" + folderName + "」…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = post("task=20&folder_id=" + folderId + "&file_id=" + fileId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        boolean ok = false;
                        String info = "";
                        try {
                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                            ok = o.optInt("zt", 0) == 1;
                            info = o.optString("info", "");
                        } catch (Throwable ignore) {
                        }
                        if (ok) {
                            toast("已移到「" + folderName + "」");
                            load("");
                        } else {
                            toast("移动失败：" + (TextUtils.isEmpty(info) ? "接口没给原因" : info));
                        }
                    }
                });
            }
        }).start();
    }

    /** 分享：task=22 给外链和提取码，原样摆出来 */
    private void share(final String fileId, final String name) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = post("task=22&file_id=" + fileId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String url = "";
                        String pwd = "";
                        try {
                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                            JSONObject info = o.optJSONObject("info");
                            if (o.optInt("zt", 0) == 1 && info != null) {
                                String host = info.optString("is_newd", "");
                                String fid = info.optString("f_id", "");
                                pwd = info.optString("pwd", "");
                                if (!TextUtils.isEmpty(host) && !TextUtils.isEmpty(fid)) {
                                    if (!host.startsWith("http")) host = "https://" + host;
                                    url = host + "/" + fid;
                                }
                            }
                        } catch (Throwable ignore) {
                        }
                        if (TextUtils.isEmpty(url)) {
                            Dlg.info(LanzouDriveActivity.this, "没拿到外链",
                                    "接口没给链接（可能这个文件是私有的或被限）。", "知道了");
                            return;
                        }
                        Dlg.info(LanzouDriveActivity.this, "分享「" + name + "」",
                                "外链：" + url
                                        + (TextUtils.isEmpty(pwd) ? "" : "\n\n提取码：" + pwd)
                                        + "\n\n免费号的外链固定带提取码，这是蓝奏云那边给的，去不掉。", "知道了");
                    }
                });
            }
        }).start();
    }

    /** 描述：task=12 读，task=11 写（只允许改一次） */
    private void editDesc(final String fileId, final String name) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String body = post("task=12&file_id=" + fileId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String cur = "";
                        try {
                            JSONObject o = new JSONObject(body == null ? "{}" : body);
                            if (o.optInt("zt", 0) == 1) cur = o.optString("info", "");
                        } catch (Throwable ignore) {
                        }
                        final Dlg d = Dlg.make(LanzouDriveActivity.this, "文件描述",
                                "「" + name + "」的描述，蓝奏云只允许改一次。");
                        final EditText e = d.input("写点说明", cur, false);
                        d.secondary("取消", null);
                        d.primary("保存", new Dlg.OnAct() {
                            @Override
                            public void on() {
                                final String desc = e.getText().toString().trim();
                                d.dismiss();
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        final String res = post("task=11&file_id=" + fileId + "&desc=" + enc(desc));
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                boolean ok = false;
                                                String info = "";
                                                try {
                                                    JSONObject o = new JSONObject(res == null ? "{}" : res);
                                                    ok = o.optInt("zt", 0) == 1;
                                                    info = o.optString("info", "");
                                                } catch (Throwable ignore) {
                                                }
                                                toast(ok ? "描述已保存" : ("保存失败：" + (TextUtils.isEmpty(info) ? "接口没给原因" : info)));
                                            }
                                        });
                                    }
                                }).start();
                            }
                        });
                        d.show();
                    }
                });
            }
        }).start();
    }

    // ---------------- v1.9.81 隐形解析 + 本页下载 ----------------

    private WebView hw;
    private Dialog dlDlg;
    private ProgressBar dlBar;
    private Button dlBtn;
    private TextView dlInfo;
    private volatile boolean dlCancel;
    private volatile boolean dlStarted;
    private int pumpTry;
    private String dlPwd;
    private String dlFileName;
    private String dlCode;
    private String[] dlHosts;
    private int dlHostIdx;
    private String dlShareUrl;

    /** 在后台拿直链并自己下，界面上只出进度弹窗，不跳网页 */
    private void startQuietDownload(final String shareUrl, final String pwd, final String name) {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE",
                    "android.permission.READ_EXTERNAL_STORAGE"}, 9011);
            toast("先给一下存储权限，再点一次");
            return;
        }
        if (dlDlg != null && dlDlg.isShowing()) return;
        dlCancel = false;
        dlPwd = pwd;
        dlFileName = name;
        dlShareUrl = shareUrl;
        showDlDialog(name);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (dlInfo != null) dlInfo.setText("正在向蓝奏云要直链…");
                        }
                    });
                    String link = resolveLanzouLink(shareUrl);
                    if (dlCancel) return;
                    if (link != null && link.startsWith("WV:")) {
                        resolveViaWebView(link.substring(3), dlFileName);
                        return;
                    }
                    if (link == null || link.length() == 0) {
                        failQuiet("蓝奏云没给出下载地址（文件可能被删，或分享失效了）");
                        return;
                    }
                    android.util.Log.i("LZQ", "direct " + link);
                    startStream(link, dlFileName);
                } catch (final Throwable e) {
                    failQuiet("要直链失败：" + e.getMessage());
                }
            }
        }).start();
    }

    /** v1.9.91：车机管家走的就是这套：UA 伪装成蓝奏云 App，浏览器 UA 会被「非会员不能分享apk」挡住 */
    private static final String LZ_UA = "lanZouY-disk-app";

    private String resolveLanzouLink(String shareUrl) throws Exception {
        if (java.net.CookieHandler.getDefault() == null) {
            java.net.CookieHandler.setDefault(new java.net.CookieManager());
        }
        android.net.Uri u = android.net.Uri.parse(shareUrl);
        String host = u.getScheme() + "://" + u.getHost();
        // 1. 分享页里找内嵌框架 /fn?xxx
        String page = httpGet(shareUrl, null);
        android.util.Log.i("LZQ", "s1 share=" + shareUrl + " len=" + (page == null ? -1 : page.length()));
        if (page == null) return null;
        String fn = match1(page, "src=\"(/fn\\?[^\"]+)\"");
        if (fn == null) fn = match1(page, "(/fn\\?[A-Za-z0-9_\\-+/=]+)");
        android.util.Log.i("LZQ", "s2 fn=" + fn);
        if (fn == null) return null;
        String fnUrl = host + fn;
        // 2. /fn 页里找签名和 ajaxfiles.php?file=xxx
        String fnPage = httpGet(fnUrl, shareUrl);
        android.util.Log.i("LZQ", "s3 fnlen=" + (fnPage == null ? -1 : fnPage.length()));
        if (fnPage == null) return null;
        String fid = match1(fnPage, "ajaxfiles\\.php\\?file=(\\d+)");
        String sign = match1(fnPage, "wp_sign\\s*=\\s*'([^']+)'");
        String ajax = match1(fnPage, "ajaxdata\\s*=\\s*'([^']*)'");
        android.util.Log.i("LZQ", "s4 fid=" + fid + " sign=" + (sign == null ? "null" : "ok") + " ajax=" + ajax);
        if (fid == null || sign == null) return null;
        String encAjax = java.net.URLEncoder.encode(ajax == null ? "" : ajax, "UTF-8");
        String body = "action=downprocess&websignkey=" + encAjax + "&signs=" + encAjax
                + "&sign=" + java.net.URLEncoder.encode(sign, "UTF-8") + "&websign=&kd=1&ves=1";
        // 3. 换出中转地址
        String r1 = httpPost(host + "/ajaxfiles.php?file=" + fid, body, fnUrl);
        android.util.Log.i("LZQ", "s5 ret=" + r1);
        if (r1 == null) return null;
        String dom = match1(r1, "\"dom\"\\s*:\\s*\"([^\"]+)\"");
        String mid = match1(r1, "\"url\"\\s*:\\s*\"([^\"]+)\"");
        if (dom == null || mid == null) return null;
        String midUrl = dom + "/file/" + mid;
        // 4. 中转站：本身就是文件就直接下，否则走它自己的验证脚本
        String ct = httpType(midUrl, fnUrl);
        android.util.Log.i("LZQ", "s6 ct=" + ct);
        if (ct != null && (ct.contains("octet-stream") || ct.contains("application/zip")
                || ct.contains("application/vnd.android"))) {
            return midUrl;
        }
        String midPage = httpGet(midUrl, fnUrl);
        if (midPage == null) return midUrl;
        String f2 = match1(midPage, "'file'\\s*:\\s*'([^']+)'");
        if (f2 == null) f2 = match1(midPage, "file\\s*:\\s*'([^']+)'");
        String s2 = match1(midPage, "'sign'\\s*:\\s*'([^']+)'");
        if (s2 == null) s2 = match1(midPage, "sign\\s*:\\s*'([^']+)'");
        android.util.Log.i("LZQ", "s7 len=" + midPage.length() + " f2len=" + (f2 == null ? -1 : f2.length()) + " s2len=" + (s2 == null ? -1 : s2.length()) + " s2=" + s2);
        if (f2 == null || s2 == null) return "WV:" + midUrl;
        String ajaxBase = midUrl.substring(0, midUrl.indexOf("/file/") + "/file/".length());
        String r2 = httpPost(ajaxBase + "ajax.php",
                "file=" + java.net.URLEncoder.encode(f2, "UTF-8")
                        + "&el=2&sign=" + java.net.URLEncoder.encode(s2, "UTF-8"), midUrl);
        android.util.Log.i("LZQ", "s8 ret=" + r2);
        if (r2 == null) return "WV:" + midUrl;
        String real = match1(r2, "\"url\"\\s*:\\s*\"(https?:[^\"]+)\"");
        return real == null ? ("WV:" + midUrl) : real;
    }

    /** v1.9.101：WebView 跑验证页 —— 先自己点「验证并下载」，再轮询真链；一轮不成自动重来一次 */
    private String dlMid;
    private int dlRound;

    private void resolveViaWebView(String midUrl, String name) {
        dlMid = midUrl;
        dlRound = 0;
        dlStarted = false;
        startWvRound("正在过蓝奏云的验证页（最多等 30 秒）…");
    }

    private void startWvRound(final String tip) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    buildHiddenWv();
                    if (dlInfo != null) dlInfo.setText(tip);
                    hw.loadUrl(dlMid);
                    hw.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!dlStarted && !dlCancel) clickVerify();
                        }
                    }, 1500);
                } catch (Throwable e) {
                    failQuiet("验证页没打开：" + e.getMessage());
                }
            }
        });
    }

    private void buildHiddenWv() {
        if (hw != null) {
            hw.stopLoading();
            return;
        }
        hw = new WebView(LanzouDriveActivity.this);
        android.webkit.WebSettings ws = hw.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setUserAgentString(LZ_UA);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        hw.setAlpha(0f);
        hw.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                android.util.Log.i("LZQ", "wv finish " + url);
            }
        });
        hw.setDownloadListener(new android.webkit.DownloadListener() {
            @Override
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                android.util.Log.i("LZQ", "dl " + url.substring(0, Math.min(60, url.length())) + " mime=" + mime + " len=" + len);
                if (dlStarted) return;
                dlStarted = true;
                hw.stopLoading();
                startStream(url, dlFileName);
            }
        });
        android.widget.FrameLayout root = (android.widget.FrameLayout) getWindow().getDecorView();
        root.addView(hw, new android.widget.FrameLayout.LayoutParams(1, 1));
    }

    private void clickVerify() {
        if (hw == null || dlCancel || dlStarted) return;
        hw.evaluateJavascript("(function(){try{if(typeof down_r==='function'){down_r(2);return 'r2';}}catch(e){var s2=e.message;}"
                + "try{if(typeof down_r==='function'){down_r(1);return 'r1';}}catch(e2){}return 'no';})()",
                new android.webkit.ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        android.util.Log.i("LZQ", "click " + v + " round=" + dlRound);
                        pollLink(0);
                    }
                });
    }

    private void pollLink(final int n) {
        if (hw == null || dlCancel || dlStarted) return;
        if (n > 15) {
            nextRound();
            return;
        }
        hw.evaluateJavascript("(function(){var a=document.querySelector('#go a');"
                + "if(!a){var all=document.querySelectorAll('a[href]');"
                + "for(var i=0;i<all.length;i++){if(all[i].href.indexOf('.apk')>-1){a=all[i];break;}}}"
                + "return a?a.href:'N';})()",
                new android.webkit.ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        String s = v == null ? "" : v;
                        try {
                            Object o = new org.json.JSONTokener(s).nextValue();
                            if (o instanceof String) s = (String) o;
                        } catch (Throwable ignore) {
                        }
                        android.util.Log.i("LZQ", "poll#" + n + " -> " + s);
                        if (s.startsWith("http")) {
                            dlStarted = true;
                            startStream(s, dlFileName);
                            return;
                        }
                        hw.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                pollLink(n + 1);
                            }
                        }, 700);
                    }
                });
    }

    private void nextRound() {
        if (dlStarted || dlCancel) return;
        if (dlRound == 0) {
            dlRound = 1;
            startWvRound("第一轮没成，正在重试第二轮（再等 15 秒）…");
        } else {
            failQuiet("蓝奏云验证页连着两轮都没给下载地址，过一会儿再点一次");
        }
    }
    private String match1(String src, String regex) {
        if (src == null) return null;
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(src);
            if (m.find()) return m.group(1);
        } catch (Throwable ignore) {
        }
        return null;
    }

    private String httpGet(String url, String referer) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", LZ_UA);
        if (referer != null) c.setRequestProperty("Referer", referer);
        if (c.getResponseCode() != 200) return null;
        java.io.InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0 && bos.size() < 4 * 1024 * 1024) bos.write(buf, 0, n);
        in.close();
        c.disconnect();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private String httpType(String url, String referer) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            c.setRequestMethod("HEAD");
            c.setRequestProperty("User-Agent", LZ_UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            String ct = c.getContentType();
            c.disconnect();
            return ct;
        } catch (Throwable e) {
            return null;
        }
    }

    private String httpPost(String url, String body, String referer) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", LZ_UA);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        if (referer != null) c.setRequestProperty("Referer", referer);
        byte[] b = body.getBytes("UTF-8");
        c.setRequestProperty("Content-Length", String.valueOf(b.length));
        java.io.OutputStream os = c.getOutputStream();
        os.write(b);
        os.flush();
        os.close();
        int code = c.getResponseCode();
        java.io.InputStream in = code == 200 ? c.getInputStream() : c.getErrorStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bos.size() < 1024 * 1024) bos.write(buf, 0, n);
            in.close();
        }
        c.disconnect();
        return new String(bos.toByteArray(), "UTF-8");
    }
    private void pumpQuiet() {
        if (hw == null || dlCancel) return;
        if (pumpTry > 6) {
            swapHost("这一路没出下载按钮");
            return;
        }
        pumpTry++;
        String js = "(function(){"
                // v1.9.89：蓝奏云对免费账号已经封了 apk 分享，页面会弹出 #divnone 说明
                + "var dn=document.getElementById('divnone');"
                + "if(dn&&getComputedStyle(dn).display!='none'){"
                + "var f=dn.querySelector('.fbox');"
                + "var t=f?f.innerText:dn.innerText;"
                + "if(t&&t.replace(/\\s/g,'')!=='')return 'BLOCK:'+t.replace(/\\s+/g,' ').substring(0,60);}"
                + "var i=document.getElementById('pwd');"
                + "if(i&&!i.value){i.value=" + escapeJs(dlPwd) + ";}"
                + "var a=document.querySelector('#downajax a, .mh a, #mla a');"
                + "if(a&&a.href&&a.href.indexOf('http')==0&&a.href.indexOf('/tp/')==-1){if(!window.__lzq){window.__lzq=1;try{Lzq.take(a.href);}catch(e){}}return 'GO';}"
                + "var dd=document.getElementById('ddown');"
                + "if(dd&&dd.href&&dd.href.indexOf('/tp/')>-1){if(!window.__lzq){window.__lzq=1;location.href=dd.href;}return 2;}"
                + "if(typeof pwd==='function'){pwd();return 3;}"
                + "if(typeof down_p==='function'){down_p();return 4;}"
                + "return 0;})()";
        try {
            hw.evaluateJavascript(js, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    String plain = value == null ? "" : value;
                    android.util.Log.i("LZQ", "pump#" + pumpTry + " -> " + plain + " url=" + hw.getUrl());
                    // v1.9.89：先把 JSON 串解回文本，再判断是不是被蓝奏云拦了
                    try {
                        Object o = new org.json.JSONTokener(plain).nextValue();
                        if (o instanceof String) plain = (String) o;
                    } catch (Throwable ignore) {
                    }
                    if (plain.startsWith("BLOCK:")) {
                        swapHost("这条线路被挡：" + plain.substring(6));
                    }
                }
            });
        } catch (Throwable ignore) {
        }
        hw.postDelayed(new Runnable() {
            @Override
            public void run() {
                pumpQuiet();
            }
        }, 900);
    }

    private String escapeJs(String s) {
        try {
            return org.json.JSONObject.quote(s == null ? "" : s);
        } catch (Throwable e) {
            return "\"\"";
        }
    }

    private String currentShareUrl() {
        String host = (dlHosts != null && dlHostIdx < dlHosts.length) ? dlHosts[dlHostIdx] : null;
        if (host == null) return dlShareUrl;
        return "https://" + host + "/" + dlCode;
    }

    /** v1.9.90：同一条分享换蓝奏云的其它线路再试，部分域名不拦 apk */
    private void swapHost(String why) {
        if (hw == null || dlCancel) return;
        try {
            hw.stopLoading();
        } catch (Throwable ignore) {
        }
        if (dlHosts != null && dlHostIdx + 1 < dlHosts.length) {
            dlHostIdx++;
            pumpTry = 0;
            android.util.Log.i("LZQ", "swap#" + dlHostIdx + " -> " + currentShareUrl() + " [" + why + "]");
            if (dlInfo != null) {
                dlInfo.setText("换个线路再试（" + (dlHostIdx + 1) + "/" + dlHosts.length + "）");
                dlInfo.setTextColor(0xFFB9B9C8);
            }
            try {
                hw.loadUrl(currentShareUrl());
            } catch (Throwable ignore) {
            }
            hw.postDelayed(new Runnable() {
                @Override
                public void run() {
                    pumpQuiet();
                }
            }, 1500);
        } else {
            failQuiet("蓝奏云这几个线路都试过了，都拿不到直链\n（免费账号现在不让分享 apk，换网盘或从电脑拷过去）");
        }
    }

    private String shareCode(String url) {
        try {
            String s = url;
            int q = s.indexOf('?');
            if (q > 0) s = s.substring(0, q);
            while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
            int i = s.lastIndexOf('/');
            return i >= 0 ? s.substring(i + 1) : s;
        } catch (Throwable e) {
            return "";
        }
    }

    private String[] shareHosts(String url) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String prefix = "wwavx.";
        String orig = null;
        try {
            orig = android.net.Uri.parse(url).getHost();
            if (orig != null && orig.contains(".")) {
                int dot = orig.indexOf('.');
                prefix = orig.substring(0, dot + 1);
            }
        } catch (Throwable ignore) {
        }
        String[] cand = new String[]{"lanzouj.com", "lanzouo.com", "lanzoue.com",
                "lanzoux.com", "lanzouq.com", "lanzouch.com"};
        for (String c : cand) out.add(prefix + c);
        // 原分享域名放最后：它多半就是被封的那条（lanzouc）
        if (orig != null && !out.contains(orig)) out.add(orig);
        return out.toArray(new String[0]);
    }

    /** v1.9.89：拿不到直链就收场，别让用户对着「准备中」干等 */
    private void failQuiet(final String msg) {
        dlCancel = true;
        if (hw != null) {
            try {
                hw.stopLoading();
                hw.setVisibility(View.GONE);
            } catch (Throwable ignore) {
            }
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (dlInfo != null) {
                    dlInfo.setText(msg);
                    dlInfo.setTextColor(0xFFFF8A8A);
                }
                if (dlBar != null) dlBar.setVisibility(View.GONE);
                if (dlBtn != null) dlBtn.setText("关闭");
            }
        });
    }

    private void showDlDialog(final String name) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.px(36), Ui.px(30), Ui.px(36), Ui.px(26));
        card.setBackground(Ui.grad(new int[]{0xFF21212D, 0xFF15151B}, 28));

        TextView t = Ui.text(this, name, 27, 0xFFFFFFFF, true);
        t.setSingleLine(true);
        card.addView(t, new LinearLayout.LayoutParams(-2, -2));

        dlInfo = Ui.text(this, "准备中…", 22, 0xFFB9B9C8, false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = Ui.px(12);
        card.addView(dlInfo, ilp);

        dlBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        dlBar.setMax(100);
        dlBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF8B5CF6));
        dlBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A48));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.px(18));
        blp.topMargin = Ui.px(18);
        card.addView(dlBar, blp);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.px(22);
        Button cancel = Ui.button(this, "取消下载", false);
        dlBtn = cancel;
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlCancel = true;
                if (hw != null) hw.stopLoading();
                if (dlDlg != null) dlDlg.dismiss();
                toast("已取消");
            }
        });
        row.addView(cancel, new LinearLayout.LayoutParams(Ui.px(320), Ui.px(76)));
        card.addView(row, rlp);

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
    }

    /** 真正拉流写盘：带 WebView 的 Cookie + UA，进度回填到弹窗 */
    private void startStream(final String url, final String name) {
        final String ua = LZ_UA;
        final String ck = android.webkit.CookieManager.getInstance().getCookie(url);
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                File tmp = null;
                try {
                    File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_DOWNLOADS), "");
                    if (!dir.exists()) dir.mkdirs();
                    tmp = new File(dir, name + ".part");
                    File target = new File(dir, name);
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(25000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", ua);
                    if (!TextUtils.isEmpty(ck)) c.setRequestProperty("Cookie", ck);
                    c.connect();
                    long total = c.getContentLength();
                    InputStream in = c.getInputStream();
                    java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp);
                    byte[] buf = new byte[8192];
                    long done = 0;
                    long lastUi = 0;
                    while (true) {
                        if (dlCancel) break;
                        int n = in.read(buf);
                        if (n <= 0) break;
                        fos.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi > 120) {
                            lastUi = now;
                            final long d = done;
                            final int pct = total > 0 ? (int) (d * 100 / total) : -1;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (dlBar != null && pct >= 0) dlBar.setProgress(pct);
                                    if (dlInfo != null)
                                        dlInfo.setText((pct < 0 ? "下载中" : "下载中 " + pct + "%   ") + d);
                                }
                            });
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
                    if (!tmp.renameTo(target)) throw new java.io.IOException("落盘失败");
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

    // ---------------- 小工具 ----------------

    @Override
    protected void onDestroy() {
        try {
            if (hw != null) {
                hw.stopLoading();
                hw.destroy();
                hw = null;
            }
            if (dlDlg != null && dlDlg.isShowing()) dlDlg.dismiss();
        } catch (Throwable ignore) {
        }
        super.onDestroy();
    }

    private String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable e) {
            return s;
        }
    }

    private String post(String form) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(API).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(18000);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Cookie", cookie);
            conn.setRequestProperty("Referer", "https://pc.woozooo.com/mydisk.php?item=files&action=index&u=" + uid);
            conn.setRequestProperty("User-Agent", LanzouLogin.UA);
            OutputStream os = conn.getOutputStream();
            os.write(form.getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toString("UTF-8");
        } catch (Throwable e) {
            return "ERR:" + e.getClass().getSimpleName() + " " + e.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }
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

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    // ===== v1.9.99：蓝奏云上传（选本机文件 → html5up.php） =====
    private static final int REQ_PICK = 3001;
    private static final String UA_WEB =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private void pickUpload() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_PICK);
        } catch (Throwable e) {
            toast("打不开文件选择器：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri u = data.getData();
        String nm = u.getLastPathSegment() == null ? "upload.bin" : u.getLastPathSegment();
        int k = nm.lastIndexOf('/');
        if (k >= 0) nm = nm.substring(k + 1);
        final String name = nm;
        final File dst = new File(getCacheDir(), name);
        try {
            InputStream in = getContentResolver().openInputStream(u);
            OutputStream out = new java.io.FileOutputStream(dst);
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            in.close();
            out.close();
        } catch (Throwable e) {
            toast("读不到这个文件：" + e.getMessage());
            return;
        }
        uploadToLanzou(dst, name);
    }

    private void uploadToLanzou(final File f, final String name) {
        final String fol = curFid == null ? "-1" : curFid;
        if (stateView != null) stateView.setText("正在上传 " + name + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg = null;
                try {
                    String ck = android.webkit.CookieManager.getInstance()
                            .getCookie("https://pc.woozooo.com");
                    if (ck == null || !ck.contains("phpdisk_info")) ck = cookie;
                    String bd = "----WV" + System.currentTimeMillis();
                    String ct = "application/vnd.android.package-archive";
                    long size = f.length();
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new URL("https://pc.woozooo.com/html5up.php?task=1").openConnection();
                    c.setDoOutput(true);
                    c.setRequestMethod("POST");
                    c.setChunkedStreamingMode(8192);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(120000);
                    c.setRequestProperty("Cookie", ck);
                    c.setRequestProperty("User-Agent", UA_WEB);
                    c.setRequestProperty("Referer", "https://pc.woozooo.com/mydisk.php");
                    c.setRequestProperty("Origin", "https://pc.woozooo.com");
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + bd);
                    OutputStream out = c.getOutputStream();
                    String[] heads = {
                            "folder_id", fol, "task", "1", "id", "WU_FILE_0",
                            "name", name, "type", ct,
                            "lastModifiedDate", new java.util.Date(f.lastModified()).toString(),
                            "size", String.valueOf(size)
                    };
                    for (int i = 0; i < heads.length; i += 2) {
                        out.write(("--" + bd + "\r\nContent-Disposition: form-data; name=\""
                                + heads[i] + "\"\r\n\r\n" + heads[i + 1] + "\r\n").getBytes("UTF-8"));
                    }
                    out.write(("--" + bd + "\r\nContent-Disposition: form-data; name=\"upload_file\"; filename=\""
                            + name + "\"\r\nContent-Type: " + ct + "\r\n\r\n").getBytes("UTF-8"));
                    InputStream in = new java.io.FileInputStream(f);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                    out.write(("\r\n--" + bd + "--\r\n").getBytes("UTF-8"));
                    out.flush();
                    out.close();
                    int code = c.getResponseCode();
                    InputStream rs = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] rb = new byte[4096];
                    int rn;
                    while ((rn = rs.read(rb)) > 0) bo.write(rb, 0, rn);
                    rs.close();
                    String resp = new String(bo.toByteArray(), "UTF-8");
                    android.util.Log.i("LZQ", "up ret=" + resp);
                    if (resp.contains("\"zt\":1")) {
                        msg = "上传成功：" + name;
                    } else {
                        String info = match1(resp, "\"info\"\\s*:\\s*\"([^\"]*)\"");
                        msg = "上传被拒：" + (info == null ? resp : info);
                    }
                } catch (Throwable e) {
                    msg = "上传出错：" + e.getMessage();
                }
                final String m = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        toast(m);
                        if (m != null && m.startsWith("上传成功")) load("");
                        else if (stateView != null) stateView.setText(m);
                    }
                });
            }
        }).start();
    }
}
