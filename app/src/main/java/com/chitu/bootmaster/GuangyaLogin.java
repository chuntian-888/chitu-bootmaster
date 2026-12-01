package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     net 光鸭设备码登录（OAuth device flow） GuangyaQrActivity account.guangyapan.com
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v1.9.75：光鸭云盘的设备码扫码登录（OAuth device flow，跟车机管家那套一样）。
 *
 * 实测接口（2026-11-30 直接打真接口拿到的）：
 *   1) POST https://account.guangyapan.com/v1/auth/device/code
 *      body {"scope":"user","client_id":"aMe-8VSlkrbQXpUR"}
 *      → {"device_code":"AWs...","user_code":"AWs...","expires_in":120,"interval":2,
 *         "verification_url":"https://account.guangyapan.com/__/auth/device/?client_id=...",
 *         "verification_uri_complete":"...&user_code=AWs..."}
 *      二维码内容就用 verification_uri_complete。
 *   2) POST https://account.guangyapan.com/v1/auth/token
 *      body {"grant_type":"urn:ietf:params:oauth:grant-type:device_code",
 *            "device_code":"<code>","client_id":"aMe-8VSlkrbQXpUR"}
 *      没确认时回 {"error":"authorization_pending","error_code":4050}；
 *      确认后回 {"access_token":"...","refresh_token":"..."}。
 *
 * 文件接口（api.guangyapan.com/userres/v1/*）用 Authorization: Bearer <access_token>，
 * 没 token 时回 {"code":117,"msg":"无效token"}。
 */
public class GuangyaLogin {

    public static final String DEV_URL = "https://account.guangyapan.com/v1/auth/device/code";
    public static final String TOKEN_URL = "https://account.guangyapan.com/v1/auth/token";
    public static final String ME_URL = "https://account.guangyapan.com/v1/user/me";
    public static final String CLIENT_ID = "aMe-8VSlkrbQXpUR";
    public static final String UA = "okhttp/4.9.0";

    /** 申请一个设备码；失败抛异常 */
    public static JSONObject requestCode() throws Exception {
        String body = "{\"scope\":\"user\",\"client_id\":\"" + CLIENT_ID + "\"}";
        return new JSONObject(postJson(DEV_URL, body));
    }

    /**
     * 轮询一次。返回：
     *   {"state":"pending"} / {"state":"ok","token":..,"refresh":..}
     *   / {"state":"expired"} / {"state":"denied"} / {"state":"error","msg":..}
     */
    public static JSONObject poll(String deviceCode) throws Exception {
        String body = "{\"grant_type\":\"urn:ietf:params:oauth:grant-type:device_code\","
                + "\"device_code\":\"" + deviceCode + "\","
                + "\"client_id\":\"" + CLIENT_ID + "\"}";
        String raw = postJson(TOKEN_URL, body);
        JSONObject r = new JSONObject("{}");
        JSONObject j = new JSONObject(raw == null ? "{}" : raw);
        String token = j.optString("access_token", "");
        if (!android.text.TextUtils.isEmpty(token)) {
            r.put("state", "ok");
            r.put("token", token);
            r.put("refresh", j.optString("refresh_token", ""));
            return r;
        }
        String err = j.optString("error", "");
        if ("authorization_pending".equals(err)) {
            r.put("state", "pending");
        } else if ("slow_down".equals(err)) {
            r.put("state", "pending");
        } else if ("expired_token".equals(err)) {
            r.put("state", "expired");
        } else if ("access_denied".equals(err)) {
            r.put("state", "denied");
        } else {
            r.put("state", "error");
            r.put("msg", j.optString("error_description", err));
        }
        return r;
    }

    /** 带 Bearer 调一次文件接口，body 原样传 */
    public static String call(String url, String token, String jsonBody) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(12000);
            c.setReadTimeout(18000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", UA);
            if (!android.text.TextUtils.isEmpty(token)) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            OutputStream os = c.getOutputStream();
            os.write((jsonBody == null ? "{}" : jsonBody).getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toString("UTF-8");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String postJson(String url, String body) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(12000);
            c.setReadTimeout(18000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", UA);
            OutputStream os = c.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return bos.toString("UTF-8");
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
