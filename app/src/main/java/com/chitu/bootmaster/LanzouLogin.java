package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 蓝奏云账号密码登录，下发 Cookie MainActivity / 登录弹窗 pc.woozooo.com
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.net.URL;

/**
 * v1.9.71：蓝奏云「账号密码」登录（跟车机管家一个路子，不用网页登录页）。
 *
 * 实测接口：POST https://pc.woozooo.com/mlogin.php?action=login
 *   body: action=login&task=3&username=<账号/手机号>&password=<密码>
 * 返回 JSON：{"zt":1,"info":"登录成功","id":"<uid>"}，失败是 {"zt":0,"info":"密码不对","id":null}
 * 同时下发 Cookie：ylogin / phpdisk_info —— 后续所有 doupload.php 请求都靠它。
 */
public class LanzouLogin {

    public static final String LOGIN_URL = "https://pc.woozooo.com/mlogin.php?action=login";
    public static final String UA =
            "Mozilla/5.0 (Linux; Android 8.0; SM-G9500) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Mobile Safari/537.36";

    /** 返回 {"ok":true/false,"msg":"...","uid":"...","cookie":"ylogin=..; phpdisk_info=.."} */
    public static JSONObject login(String username, String password) throws Exception {
        JSONObject out = new JSONObject();
        out.put("ok", false);

        HttpURLConnection conn = null;
        try {
            String body = "action=login&task=3&username=" + URLEncoder.encode(username, "UTF-8")
                    + "&password=" + URLEncoder.encode(password, "UTF-8");
            conn = (HttpURLConnection) new URL(LOGIN_URL).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://pc.woozooo.com/login.php");

            OutputStream os = conn.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.flush();
            os.close();

            String cookie = collectCookies(conn);
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();

            String text = sb.toString().trim();
            JSONObject resp = null;
            try {
                resp = new JSONObject(text);
            } catch (Throwable ignore) {
            }
            if (resp == null) {
                out.put("msg", "接口返回不是 JSON：" + text.substring(0, Math.min(120, text.length())));
                return out;
            }
            int zt = resp.optInt("zt", 0);
            String info = resp.optString("info", "");
            String id = resp.isNull("id") ? "" : resp.optString("id", "");
            out.put("msg", info);
            out.put("uid", id);
            if (zt != 1) {
                out.put("ok", false);
                return out;
            }
            if (cookie == null || cookie.isEmpty()) {
                out.put("msg", info.isEmpty() ? "登录成功但没拿到 Cookie" : info + "（没拿到 Cookie）");
                out.put("ok", false);
                return out;
            }
            out.put("cookie", cookie);
            out.put("ok", true);
            return out;
        } catch (Throwable e) {
            out.put("msg", "网络异常：" + e.getMessage());
            return out;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 从多个 Set-Cookie 头里挑出 ylogin / phpdisk_info，拼成一条 Cookie 串 */
    private static String collectCookies(HttpURLConnection conn) {
        java.util.Map<String, java.util.List<String>> heads = conn.getHeaderFields();
        String ylogin = null, phpdisk = null;
        for (java.util.Map.Entry<String, java.util.List<String>> e : heads.entrySet()) {
            if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String raw : e.getValue()) {
                if (raw == null) continue;
                String kv = raw.split(";", 2)[0].trim();
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String name = kv.substring(0, eq).trim();
                String val = kv.substring(eq + 1).trim();
                if ("ylogin".equals(name)) ylogin = val;
                else if ("phpdisk_info".equals(name)) phpdisk = val;
            }
        }
        if (ylogin == null || phpdisk == null) return "";
        return "ylogin=" + ylogin + "; phpdisk_info=" + phpdisk;
    }
}
