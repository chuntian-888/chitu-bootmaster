package com.chitu.bootmaster;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.chitu.bootmaster.adb.AdbBase64;
import com.chitu.bootmaster.adb.AdbConnection;
import com.chitu.bootmaster.adb.AdbCrypto;
import com.chitu.bootmaster.adb.AdbStream;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 本机 ADB 自连：车机工程模式里把 ADB 打开（adbd 在本机 5555 上监听），
 * App 自己作为 adb 客户端连 127.0.0.1:5555，握手成功就能跑 shell 命令。
 *
 * 不需要 root、不需要装任何授权器。第一次连上时系统会弹一次「允许 USB 调试」，
 * 点「允许」以后这台机器的密钥就记下了，之后开机自动连。
 */
public class AdbBridge {

    private static final AdbBase64 B64 = new AdbBase64() {
        @Override
        public String encodeToString(byte[] data) {
            return Base64.encodeToString(data, Base64.NO_WRAP);
        }
    };

    private static AdbConnection conn;
    private static AdbCrypto crypto;
    private static String lastErr = "";

    public static String lastError() {
        return lastErr == null ? "" : lastErr;
    }

    public static boolean isConnected() {
        return conn != null;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("chitu_adb", Context.MODE_PRIVATE);
    }

    /** 工程模式里 ADB 的端口，默认 5555 */
    public static int port(Context c) {
        int p = 5555;
        try {
            p = sp(c).getInt("port", 5555);
        } catch (Throwable ignore) {
        }
        if (p <= 0 || p > 65535) p = 5555;
        return p;
    }

    public static void setPort(Context c, int p) {
        try {
            sp(c).edit().putInt("port", p).apply();
        } catch (Throwable ignore) {
        }
        close();
    }

    public static synchronized void close() {
        try {
            if (conn != null) conn.close();
        } catch (Throwable ignore) {
        }
        conn = null;
    }

    private static synchronized AdbCrypto crypto(Context c) throws Exception {
        if (crypto != null) return crypto;
        File k = new File(c.getFilesDir(), "chitu_adb_key");
        File p = new File(c.getFilesDir(), "chitu_adb_key.pub");
        if (k.exists() && p.exists()) {
            try {
                crypto = AdbCrypto.loadAdbKeyPair(B64, k, p);
                return crypto;
            } catch (Throwable e) {
                lastErr = "密钥读不出来：" + e;
            }
        }
        crypto = AdbCrypto.generateAdbKeyPair(B64);
        try {
            crypto.saveAdbKeyPair(k, p);
        } catch (Throwable ignore) {
        }
        return crypto;
    }

    /** 候选地址：先回环，再各网卡自己的 IP（有些车机 adbd 只监听 wlan0） */
    private static java.util.List<String> hosts() {
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add("127.0.0.1");
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                java.net.NetworkInterface ni = nis.nextElement();
                if (ni == null || !ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    java.net.InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) {
                        String h = a.getHostAddress();
                        if (h != null && !out.contains(h)) out.add(h);
                    }
                }
            }
        } catch (Throwable ignore) {
        }
        return out;
    }

    /** 候选端口：设置里那个优先，再补车机工程模式常见的几个 */
    private static java.util.List<Integer> ports(Context c) {
        java.util.LinkedHashSet<Integer> s = new java.util.LinkedHashSet<>();
        s.add(port(c));
        s.add(5555);
        s.add(5556);
        s.add(5554);
        return new java.util.ArrayList<>(s);
    }

    /** 连本机 adbd；waitMs 是等握手（含系统授权框）的时间 */
    public static synchronized boolean connect(Context c, long waitMs) {
        if (conn != null) return true;
        AdbCrypto cr;
        try {
            cr = crypto(c);
        } catch (Throwable e) {
            lastErr = "密钥生成失败：" + e;
            return false;
        }
        boolean any = false;
        for (String h : hosts()) {
            for (int p : ports(c)) {
                Socket sock = new Socket();
                try {
                    sock.connect(new InetSocketAddress(h, p), 600);
                } catch (Throwable e) {
                    try {
                        sock.close();
                    } catch (Throwable ignore) {
                    }
                    continue;
                }
                any = true;
                // 第一个连得上的就当是 adbd：给它足够时间（可能要等你在车机上点「允许调试」）
                if (handshake(c, sock, cr, waitMs)) return true;
                return false;
            }
        }
        if (!any) lastErr = "车机上没找到开着的 ADB 口（先到工程模式里「启用ADB」）";
        return false;
    }

    private static boolean handshake(Context c, Socket sock, AdbCrypto cr, long waitMs) {
        final AdbConnection nc;
        try {
            nc = AdbConnection.create(sock, cr);
        } catch (Throwable e) {
            lastErr = "创建连接失败：" + e.getMessage();
            try {
                sock.close();
            } catch (Throwable ignore) {
            }
            return false;
        }
        final String[] err = new String[]{null};
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    nc.connect();
                } catch (Throwable e) {
                    err[0] = String.valueOf(e.getMessage());
                }
            }
        }, "adb-conn");
        t.setDaemon(true);
        t.start();
        try {
            t.join(waitMs);
        } catch (InterruptedException ignore) {
        }
        String at = sock.getInetAddress() == null ? "" : sock.getInetAddress().getHostAddress()
                + ":" + sock.getPort();
        if (t.isAlive()) {
            lastErr = "连上了 " + at + "，但没握手成功：车机要是弹了「允许调试」，点一下允许再重试";
            try {
                sock.close();
            } catch (Throwable ignore) {
            }
            return false;
        }
        if (err[0] != null) {
            lastErr = at + " 握手失败：" + err[0];
            try {
                sock.close();
            } catch (Throwable ignore) {
            }
            return false;
        }
        conn = nc;
        String probe = exec(c, "echo chitu_ok", 4000);
        if (probe == null || probe.indexOf("chitu_ok") < 0) {
            if (lastErr.length() == 0) lastErr = "连上了但执行不了命令";
            close();
            return false;
        }
        lastErr = "";
        return true;
    }

    public static boolean ensure(Context c) {
        return isConnected() || connect(c, 20000);
    }

    /** 跑一条 shell 命令，返回输出；失败返回 null 并把原因记在 lastError() */
    public static String exec(Context c, String cmd, long waitMs) {
        if (!ensure(c)) return null;
        if (cmd == null || cmd.length() == 0) return "";
        AdbStream s = null;
        try {
            s = conn.open("shell:" + cmd);
            final AdbStream fs = s;
            final ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 15);
            Thread rt = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] d;
                        while ((d = fs.read()) != null) {
                            synchronized (bos) {
                                bos.write(d);
                            }
                        }
                    } catch (Throwable ignore) {
                    }
                }
            }, "adb-read");
            rt.setDaemon(true);
            rt.start();
            try {
                rt.join(waitMs);
            } catch (InterruptedException ignore) {
            }
            if (rt.isAlive()) {
                lastErr = "命令执行超时";
                try {
                    fs.close();
                } catch (Throwable ignore) {
                }
            }
            byte[] out;
            synchronized (bos) {
                out = bos.toByteArray();
            }
            return new String(out, "UTF-8");
        } catch (Throwable e) {
            lastErr = "执行失败：" + e.getMessage();
            close();
            return null;
        } finally {
            try {
                if (s != null) s.close();
            } catch (Throwable ignore) {
            }
        }
    }
}
