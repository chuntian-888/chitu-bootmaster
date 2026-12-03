package com.chitu.bootmaster;

// ┌─ 模块地图 ───────────────────────────────────────────────
// │ 层     v1.9.143 颜色自定义专区（探索 / 收藏 / 从专辑封面取色）
// │ 职责   让用户自己挑一套三色，套到「氛围灯配色 · 我的配色」
// │ 上游   MainActivity 高级设置的「颜色自定义专区」一行
// │ 下游   AmbientGlow.customPalette（GlowView 第 8 套配色）
// └────────────────────────────────────────────────────────────

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class PaletteStudio {

    /** 探索页：14 套三色 */
    public static final int[][] PRESETS = {
            {0xFF0E4C6E, 0xFFFF5A1F, 0xFFFFC400},   // 深蓝 · 橙 · 亮黄
            {0xFF7C8E99, 0xFF0B4A5C, 0xFFE01B24},   // 灰蓝 · 深青 · 正红
            {0xFF1FA9C4, 0xFF1A7FD4, 0xFFE01B5B},   // 湖青 · 宝蓝 · 玫红
            {0xFF9BE0FF, 0xFF6C63D6, 0xFFFF5A1F},   // 天光 · 紫罗兰 · 橙
            {0xFFEAF7FF, 0xFF0B4F5C, 0xFFFFE81F},   // 冷白 · 墨青 · 亮黄
            {0xFFD8E81F, 0xFF17C6C6, 0xFF9B51D8},   // 柠檬绿 · 青 · 紫
            {0xFF3D2BD9, 0xFF0A5C5C, 0xFF9BE01F},   // 宝蓝 · 墨绿 · 黄绿
            {0xFFE0328A, 0xFF0A5C6B, 0xFF8FD6F0},   // 玫红 · 深青 · 浅蓝
            {0xFFFF8A00, 0xFF6E7276, 0xFFB34700},   // 橙 · 石墨 · 深橙
            {0xFFFF5F4A, 0xFF123E8C, 0xFF00D8D8},   // 珊瑚 · 深蓝 · 青
            {0xFF8A9A1F, 0xFF0C4F5C, 0xFF5F8A5A},   // 橄榄 · 墨青 · 灰绿
            {0xFFFF9A1F, 0xFF2B2B9E, 0xFFFF4D5E},   // 橙 · 靛蓝 · 珊瑚红
            {0xFF9A9AB0, 0xFF3A4658, 0xFF8FA6BE},   // 灰紫 · 深蓝灰 · 淡蓝灰
            {0xFF00C2B0, 0xFF2D6BE0, 0xFF6A2BD9},   // 青绿 · 蓝 · 紫
    };

    /** 一页放几套（4 行 × 2 列），保证弹窗不用滚动就能看全 */
    private static final int PER_PAGE = 8;

    private static final float CARD_H = 76f;
    private static final float DOT = 38f;

    /** 回调：某套三色被选中（外面已经把 cfg 存好） */
    public interface Applied {
        void on(int[] colors);
    }

    private PaletteStudio() {
    }

    // ---------------- 数据 ----------------

    public static int[] parse(String hex) {
        if (hex == null || hex.trim().isEmpty()) return null;
        String[] p = hex.split(",");
        int n = 0;
        int[] tmp = new int[p.length];
        for (String one : p) {
            try {
                String q = one.trim();
                if (q.isEmpty()) continue;
                tmp[n++] = 0xFF000000 | Integer.parseInt(q, 16);
            } catch (Throwable ignore) {
            }
        }
        if (n < 3) return null;
        int[] out = new int[n];
        System.arraycopy(tmp, 0, out, 0, n);
        return out;
    }

    public static String toHex(int[] cs) {
        if (cs == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cs.length; i++) {
            if (i > 0) b.append(',');
            b.append(String.format("%06X", cs[i] & 0xFFFFFF));
        }
        return b.toString();
    }

    /** 收藏串："hex,hex,hex;hex,hex,hex;…" */
    public static List<int[]> favList(String s) {
        List<int[]> out = new ArrayList<int[]>();
        if (s == null || s.isEmpty()) return out;
        for (String one : s.split(";")) {
            int[] c = parse(one);
            if (c != null) out.add(c);
        }
        return out;
    }

    public static String favJoin(List<int[]> list) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) b.append(';');
            b.append(toHex(list.get(i)));
        }
        return b.toString();
    }

    // ---------------- 专辑封面取色 ----------------

    /** 上一次取色的失败原因：0 成功 · 1 没通知使用权 · 2 系统里没有在放的会话 · 3 会话没带封面 */
    public static int pickState = 0;
    /** 上一次取色的来源：0 媒体会话里的真封面 · 1 播放器通知里的大图 */
    public static int pickSource = 0;

    /** 读当前播放器的封面并取 3 个代表色；没授权 / 没封面返回 null，原因写进 pickState */
    public static int[] fromAlbum(Context c) {
        pickState = 0;
        try {
            ComponentName comp = AudioWatchService.listener;
            if (comp == null) {
                String enabled = android.provider.Settings.Secure.getString(
                        c.getContentResolver(), "enabled_notification_listeners");
                if (enabled == null || !enabled.contains(c.getPackageName())) {
                    pickState = 1;
                    return null;
                }
                comp = new ComponentName(c.getPackageName(), AudioWatchService.class.getName());
            }
            MediaSessionManager msm =
                    (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) {
                pickState = 1;
                return null;
            }
            List<MediaController> list = msm.getActiveSessions(comp);
            if (list == null || list.isEmpty()) {
                // v1.9.168：系统没暴露会话，但通知里刚缓存的媒体大图照旧能用（只认 5 分钟内）
                int[] nb0 = pick3FromNotice(5L * 60L * 1000L);
                if (nb0 != null) {
                    pickState = 0;
                    pickSource = 1;
                    return nb0;
                }
                pickState = 2;
                return null;
            }
            boolean sawMeta = false;
            for (MediaController mc : list) {
                if (mc == null) continue;
                MediaMetadata md = mc.getMetadata();
                if (md == null) continue;
                sawMeta = true;
                Bitmap bm = null;
                try {
                    bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                } catch (Throwable ignore) {
                }
                if (bm == null) {
                    try {
                        bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                    } catch (Throwable ignore) {
                    }
                }
                if (bm == null) {
                    try {
                        bm = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                    } catch (Throwable ignore) {
                    }
                }
                if (bm != null) {
                    int[] cs = pick3(bm);
                    if (cs != null) {
                        pickState = 0;
                        pickSource = 0;
                        return cs;
                    }
                }
            }
            pickState = sawMeta ? 3 : 2;
            // v1.9.168：会话里没带封面（不少车机播放器就报标题）→ 用它通知里的大图兜底；
            // 连会话都没暴露时，退回最近 5 分钟内缓存的媒体通知大图
            int[] nb = pick3FromNotice(sawMeta ? 30L * 60L * 1000L : 5L * 60L * 1000L);
            if (nb != null) {
                pickState = 0;
                pickSource = 1;
                return nb;
            }
            return null;
        } catch (SecurityException se) {
            pickState = 1;
            return null;
        } catch (Throwable ignore) {
            pickState = 2;
            return null;
        }
    }

    /** 用最近一条媒体通知的大图取色（会话没封面时兜底） */
    private static int[] pick3FromNotice(long maxAgeMs) {
        try {
            Bitmap bm = AudioWatchService.recentNotifArt(maxAgeMs);
            if (bm == null) return null;
            return pick3(bm);
        } catch (Throwable ignore) {
            return null;
        }
    }

    /** 取色失败时的一句人话，直接能抄给用户看 */
    public static String stateText(Context c) {
        if (pickState == 1) return "没给「通知使用权」—— 没它读不到任何播放器的封面";
        if (pickState == 2) return "系统里现在没有在放的音乐（先让播放器放一首再来取）";
        if (pickState == 3) return "这首歌的播放器没带封面图，换一首或直接用手动调色";
        return "读不到封面";
    }

    /** 一行自查：通知使用权 / 在放什么 / 带不带封面 —— 取不到色时看这行就知道卡在哪 */
    public static String selfCheck(Context c) {
        try {
            String enabled = android.provider.Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            boolean perm = enabled != null && enabled.contains(c.getPackageName());
            if (!perm) return "封面取色自查：通知使用权 没有 —— 去右边开一下，没它读不到封面";
            ComponentName comp = AudioWatchService.listener;
            if (comp == null) {
                comp = new ComponentName(c.getPackageName(), AudioWatchService.class.getName());
            }
            MediaSessionManager msm =
                    (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return "封面取色自查：这台车机没有媒体会话服务";
            List<MediaController> list = msm.getActiveSessions(comp);
            int n = list == null ? 0 : list.size();
            boolean noticeArt = AudioWatchService.recentNotifArt() != null;
            if (n == 0) {
                return noticeArt
                        ? "封面取色自查：通知使用权 有 · 现在没有在放的音乐（最近那条通知里还有大图，按它取也行）"
                        : "封面取色自查：通知使用权 有 · 但现在没有在放的音乐";
            }
            String title = null;
            boolean hasCover = false;
            for (MediaController mc : list) {
                if (mc == null) continue;
                MediaMetadata md = mc.getMetadata();
                if (md == null) continue;
                if (title == null) {
                    try {
                        android.media.MediaDescription d = md.getDescription();
                        if (d != null && d.getTitle() != null) title = d.getTitle().toString();
                    } catch (Throwable ignore) {
                    }
                }
                boolean cover = md.containsKey(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        || md.containsKey(MediaMetadata.METADATA_KEY_ART)
                        || md.containsKey(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (cover) hasCover = true;
            }
            if (title == null) return "封面取色自查：通知使用权 有 · 有 " + n + " 个在放的会话，但读不到曲目信息";
            String cover = hasCover ? "有" : (noticeArt ? "没带（有通知大图可顶）" : "没带");
            return "封面取色自查：通知使用权 有 · 在放「" + title + "」· 封面 " + cover;
        } catch (SecurityException se) {
            return "封面取色自查：通知使用权 没有 —— 去右边开一下，没它读不到封面";
        } catch (Throwable ignore) {
            return "封面取色自查：读会话出错，先确认通知使用权开着";
        }
    }


    /** 量化到 12 个色相桶，取权重最高的 3 个桶的平均色 */
    private static int[] pick3(Bitmap src) {
        try {
            int w = 48, h = 48;
            Bitmap bm = Bitmap.createScaledBitmap(src, w, h, false);
            int[] px = new int[w * h];
            bm.getPixels(px, 0, w, 0, 0, w, h);
            if (bm != src) bm.recycle();

            float[] weight = new float[12];
            float[] rs = new float[12];
            float[] gs = new float[12];
            float[] bs = new float[12];
            float[] hsv = new float[3];
            for (int p : px) {
                int a = (p >>> 24) & 0xFF;
                if (a < 128) continue;
                Color.colorToHSV(p, hsv);
                if (hsv[2] < 0.10f) continue;                     // 太黑不要
                if (hsv[1] < 0.06f && hsv[2] < 0.75f) continue;   // 灰不要
                int bin = (int) (hsv[0] / 30f) % 12;
                float wgt = 0.35f + hsv[1] * 0.9f + hsv[2] * 0.5f;
                weight[bin] += wgt;
                rs[bin] += Color.red(p) * wgt;
                gs[bin] += Color.green(p) * wgt;
                bs[bin] += Color.blue(p) * wgt;
            }

            int[] order = new int[12];
            for (int i = 0; i < 12; i++) order[i] = i;
            for (int i = 0; i < 12; i++) {
                for (int j = i + 1; j < 12; j++) {
                    if (weight[order[j]] > weight[order[i]]) {
                        int t = order[i];
                        order[i] = order[j];
                        order[j] = t;
                    }
                }
            }

            List<Integer> picked = new ArrayList<Integer>();
            for (int k = 0; k < 12 && picked.size() < 3; k++) {
                int bin = order[k];
                if (weight[bin] < 6f) continue;                   // 占比太小不要
                int col = Color.rgb(
                        (int) (rs[bin] / weight[bin]),
                        (int) (gs[bin] / weight[bin]),
                        (int) (bs[bin] / weight[bin]));
                boolean far = true;
                for (int q : picked) {
                    float[] h1 = new float[3], h2 = new float[3];
                    Color.colorToHSV(q, h1);
                    Color.colorToHSV(col, h2);
                    float d = Math.abs(h1[0] - h2[0]);
                    if (d > 180f) d = 360f - d;
                    if (d < 18f) far = false;
                }
                if (far) picked.add(col);
            }
            if (picked.isEmpty()) return null;
            // 不足三个就用主色做明暗变体，保证永远是三色
            float[] bh = new float[3];
            Color.colorToHSV(picked.get(0), bh);
            int n = 1;
            while (picked.size() < 3) {
                float[] v = new float[]{bh[0], bh[1], bh[2]};
                if (n == 1) v[2] = Math.min(1f, v[2] + 0.35f);    // 亮一档
                else v[2] = Math.max(0.25f, v[2] - 0.30f);        // 暗一档
                picked.add(Color.HSVToColor(v));
                n++;
            }
            // 封面常常一大片灰蓝：取出来再把饱和度、亮度托一下，不然三颗都像墙灰
            int[] out = new int[3];
            for (int i = 0; i < 3; i++) {
                float[] h2 = new float[3];
                Color.colorToHSV(picked.get(i), h2);
                h2[1] = Math.min(1f, Math.max(h2[1], 0.30f) * 1.35f);
                h2[2] = Math.min(1f, Math.max(h2[2], 0.62f));
                out[i] = Color.HSVToColor(h2);
            }
            return out;
        } catch (Throwable ignore) {
            return null;
        }
    }

    // ---------------- 界面 ----------------

    public static void open(final Activity act, final String curHex, final Applied applied) {
        final Dlg d = Dlg.make(act, "颜色自定义专区",
                "挑一套三色，或让正在放的专辑封面自己长出来");
        final LinearLayout body = d.content();
        final LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        final boolean[] favMode = new boolean[]{false};
        final int[] page = new int[]{0};

        final TextView tabExplore = tab(act, "探索 14 套");
        final TextView tabFav = tab(act, "收藏");
        LinearLayout tabs = new LinearLayout(act);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, Ui.px(62), 1f);
        tabs.addView(tabExplore, tlp);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(0, Ui.px(62), 1f);
        tlp2.leftMargin = Ui.px(10);
        tabs.addView(tabFav, tlp2);

        tabExplore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                favMode[0] = false;
                page[0] = 0;
                fill(act, grid, favMode, page, tabExplore, tabFav, curHex, d, applied);
            }
        });
        tabFav.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                favMode[0] = true;
                page[0] = 0;
                fill(act, grid, favMode, page, tabExplore, tabFav, curHex, d, applied);
            }
        });

        body.addView(tabs);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.px(12);
        body.addView(grid, glp);

        fill(act, grid, favMode, page, tabExplore, tabFav, curHex, d, applied);

        // v1.9.167：取色自查一行 + 「去开」—— 取不到色时，看这行就知道是没权限、没在放歌，还是播放器没带封面
        LinearLayout chkRow = new LinearLayout(act);
        chkRow.setOrientation(LinearLayout.HORIZONTAL);
        chkRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams chklp = new LinearLayout.LayoutParams(-1, -2);
        chklp.topMargin = Ui.px(10);
        final TextView chk = Ui.text(act, selfCheck(act), 17, Ui.TEXT_SUB, false);
        chk.setLineSpacing(Ui.px(4), 1f);
        chkRow.addView(chk, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView goPerm = Ui.text(act, "去开", 17, 0xFF9F8CFC, true);
        goPerm.setPadding(Ui.px(12), Ui.px(6), Ui.px(2), Ui.px(6));
        goPerm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    act.startActivity(new android.content.Intent(
                            android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable t) {
                    ToastChip.show(act, "这台车机的设置里没找到「通知使用权」页，也可用 adb 直接给");
                }
            }
        });
        chkRow.addView(goPerm);
        body.addView(chkRow, chklp);
        chk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chk.setText(selfCheck(act));
            }
        });

        d.secondary("手动调色", new Dlg.OnAct() {
            @Override
            public void on() {
                manual(act, applied, d);
            }
        });
        d.primary("从专辑封面取色", new Dlg.OnAct() {
            @Override
            public void on() {
                int[] cs = fromAlbum(act);
                chk.setText(selfCheck(act));
                if (cs == null) {
                    ToastChip.show(act, "取不到封面：" + stateText(act));
                    return;
                }
                confirmApply(act, cs, pickSource == 1
                        ? "已从播放器通知里的封面取色，用不用？"
                        : "已从正在播放的封面里取色，用不用？", applied, d);
            }
        });
        d.show();
    }

    private static TextView tab(Activity act, String label) {
        TextView t = Ui.text(act, label, 21, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        Ui.press(t);
        return t;
    }

    private static void paintTabs(TextView a, TextView b, boolean favMode) {
        if (favMode) {
            a.setBackground(Ui.pill(0x18FFFFFF, 0x22FFFFFF));
            a.setTextColor(0xFFB9B9C6);
            b.setBackground(Ui.gradPill(Ui.GRAD_COOL));
            b.setTextColor(0xFFFFFFFF);
        } else {
            a.setBackground(Ui.gradPill(Ui.GRAD_COOL));
            a.setTextColor(0xFFFFFFFF);
            b.setBackground(Ui.pill(0x18FFFFFF, 0x22FFFFFF));
            b.setTextColor(0xFFB9B9C6);
        }
    }

    private static void fill(final Activity act, final LinearLayout grid, final boolean[] favMode,
                             final int[] page, final TextView tabA, final TextView tabB,
                             final String curHex, final Dlg d, final Applied applied) {
        paintTabs(tabA, tabB, favMode[0]);
        grid.removeAllViews();
        final Config cfg = Config.load(act);
        final List<int[]> data;
        if (favMode[0]) {
            data = favList(cfg.glowFavs);
            if (data.isEmpty()) {
                TextView empty = Ui.text(act, "收藏还是空的：在「探索」页点卡片右侧的 ＋", 20, Ui.TEXT_SUB, false);
                empty.setLineSpacing(Ui.px(6), 1f);
                grid.addView(empty);
                return;
            }
        } else {
            data = new ArrayList<int[]>();
            for (int[] p : PRESETS) data.add(p);
        }

        int pages = Math.max(1, (data.size() + PER_PAGE - 1) / PER_PAGE);
        if (page[0] >= pages) page[0] = pages - 1;
        if (page[0] < 0) page[0] = 0;
        int start = page[0] * PER_PAGE;
        int end = Math.min(data.size(), start + PER_PAGE);

        for (int i = start; i < end; i += 2) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (i > start) rlp.topMargin = Ui.px(8);
            grid.addView(row, rlp);

            for (int k = 0; k < 2; k++) {
                int idx = i + k;
                if (idx >= end) {
                    View gap = new View(act);
                    LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(0, Ui.px(CARD_H), 1f);
                    if (k == 1) g.leftMargin = Ui.px(8);
                    row.addView(gap, g);
                    continue;
                }
                row.addView(card(act, data.get(idx), curHex, favMode[0], idx, grid, favMode,
                        page, tabA, tabB, d, applied), cardLp(k));
            }
        }

        if (pages > 1) {
            LinearLayout bar = new LinearLayout(act);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = Ui.px(10);
            grid.addView(bar, blp);

            TextView prev = pager(act, "‹ 上一组");
            TextView cur = Ui.text(act, (page[0] + 1) + " / " + pages, 19, Ui.TEXT_SUB, false);
            TextView next = pager(act, "下一组 ›");
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, Ui.px(52), 1f);
            bar.addView(prev, plp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.px(52), 1f);
            cur.setGravity(Gravity.CENTER);
            bar.addView(cur, clp);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, Ui.px(52), 1f);
            bar.addView(next, nlp);

            prev.setAlpha(page[0] <= 0 ? 0.35f : 1f);
            next.setAlpha(page[0] >= pages - 1 ? 0.35f : 1f);

            prev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    page[0]--;
                    fill(act, grid, favMode, page, tabA, tabB, Config.load(act).glowCustom, d, applied);
                }
            });
            next.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    page[0]++;
                    fill(act, grid, favMode, page, tabA, tabB, Config.load(act).glowCustom, d, applied);
                }
            });
        }
    }

    private static TextView pager(Activity act, String label) {
        TextView t = Ui.text(act, label, 20, 0xFFB9A6FF, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.pill(0x14FFFFFF, 0x22FFFFFF));
        Ui.press(t);
        return t;
    }

    private static LinearLayout.LayoutParams cardLp(int k) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(CARD_H), 1f);
        if (k == 1) lp.leftMargin = Ui.px(8);
        return lp;
    }

    private static View card(final Activity act, final int[] colors, final String curHex,
                             final boolean favMode, final int idx, final LinearLayout grid,
                             final boolean[] favModeArr, final int[] page,
                             final TextView tabA, final TextView tabB,
                             final Dlg d, final Applied applied) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        boolean cur = toHex(colors).equalsIgnoreCase(curHex == null ? "" : curHex);
        card.setBackground(Ui.bgStroke(cur ? 0xFF1D1A2A : 0xFF17171F, 16,
                cur ? 0x668B5CF6 : 0x1FFFFFFF, 1));
        card.setPadding(Ui.px(12), Ui.px(6), Ui.px(6), Ui.px(6));

        // 三个圆点，向左叠一点，像参考图里扣在一起的三颗
        LinearLayout dots = new LinearLayout(act);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 3; i++) {
            int c = colors[Math.min(i, colors.length - 1)];
            View dot = new View(act);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(DOT), Ui.px(DOT));
            if (i > 0) lp.leftMargin = -Ui.px(9);
            dots.addView(dot, lp);
        }
        card.addView(dots, new LinearLayout.LayoutParams(0, Ui.px(52), 1f));

        TextView plus = Ui.text(act, favMode ? "✕" : "＋", 28, favMode ? 0xFFFF8B8B : 0xFFB9A6FF, false);
        plus.setGravity(Gravity.CENTER);
        plus.setPadding(Ui.px(8), 0, Ui.px(10), 0);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Config c2 = Config.load(act);
                List<int[]> list = favList(c2.glowFavs);
                if (favMode) {
                    if (idx >= 0 && idx < list.size()) list.remove(idx);
                    c2.glowFavs = favJoin(list);
                    c2.save(act);
                    ToastChip.show(act, "已从收藏移除");
                } else {
                    String hex = toHex(colors);
                    boolean dup = false;
                    for (int[] one : list) {
                        if (toHex(one).equalsIgnoreCase(hex)) dup = true;
                    }
                    if (dup) {
                        ToastChip.show(act, "这套已经在收藏里了");
                        return;
                    }
                    if (list.size() >= 24) {
                        ToastChip.show(act, "收藏满了（24 套），先删几套");
                        return;
                    }
                    list.add(colors);
                    c2.glowFavs = favJoin(list);
                    c2.save(act);
                    ToastChip.show(act, "已收藏（" + list.size() + " 套）");
                }
                fill(act, grid, favModeArr, page, tabA, tabB, Config.load(act).glowCustom, d, applied);
            }
        });
        card.addView(plus, new LinearLayout.LayoutParams(Ui.px(56), Ui.px(48)));

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Config c2 = Config.load(act);
                c2.glowTheme = AmbientGlow.CUSTOM_INDEX;
                c2.glowCustom = toHex(colors);
                c2.glowPreset = -1;
                c2.save(act);
                AmbientGlow.setCustomFromHex(c2.glowCustom);
                AmbientGlow.applyCustomPalette(colors);   // v1.9.148：桌面那盏也当场换
                MusicWaveOverlay.refreshPalette(act);   // v1.9.146：底部律动条同步换色
                if (applied != null) applied.on(colors);
                ToastChip.show(act, "已套用这 3 个颜色");
                d.dismiss();
            }
        });
        return card;
    }

    // ---------------- 手动调色 ----------------

    private static void manual(final Activity act, final Applied applied, final Dlg parent) {
        final int[] picked = new int[]{0, 0, 0};
        final int[] step = new int[]{0};
        final Dlg d = Dlg.make(act, "手动调色", "点 3 下：第 1 个 · 第 2 个 · 第 3 个");
        LinearLayout body = d.content();
        final TextView tip = Ui.text(act, "现在点第 1 个颜色", 22, 0xFFC9B6FF, true);
        body.addView(tip);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.px(12);

        LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        body.addView(grid, glp);
        for (int band = 0; band < 4; band++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (band > 0) rlp.topMargin = Ui.px(8);
            grid.addView(row, rlp);
            for (int hue = 0; hue < 12; hue++) {
                // 手动调色盘刻意压住饱和度：和 App 其余低饱和柔光一个调子，不出霓虹
                float[] hsv = new float[]{
                        hue * 30f,
                        band == 0 ? 0.30f : (band == 1 ? 0.42f : (band == 2 ? 0.50f : 0.56f)),
                        band == 0 ? 0.56f : (band == 1 ? 0.70f : (band == 2 ? 0.84f : 0.95f))
                };
                final int col = Color.HSVToColor(hsv);
                View cell = new View(act);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.RECTANGLE);
                g.setColor(col);
                g.setCornerRadius(Ui.px(10));
                cell.setBackground(g);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.px(68), 1f);
                if (hue > 0) lp.leftMargin = Ui.px(6);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (step[0] >= 3) return;
                        picked[step[0]] = col;
                        step[0]++;
                        if (step[0] < 3) {
                            tip.setText("现在点第 " + (step[0] + 1) + " 个颜色");
                        } else {
                            int[] cs = new int[]{picked[0], picked[1], picked[2]};
                            Config c2 = Config.load(act);
                            c2.glowTheme = AmbientGlow.CUSTOM_INDEX;
                            c2.glowCustom = toHex(cs);
                            c2.glowPreset = -1;
                            c2.save(act);
                            AmbientGlow.setCustomFromHex(c2.glowCustom);
                            AmbientGlow.applyCustomPalette(cs);   // v1.9.148：桌面那盏也当场换
                            MusicWaveOverlay.refreshPalette(act);   // v1.9.146：底部律动条同步换色
                            if (applied != null) applied.on(cs);
                            ToastChip.show(act, "已套用你调的三色");
                            d.dismiss();
                            parent.dismiss();
                        }
                    }
                });
                row.addView(cell, lp);
            }
        }
        d.secondary("重来", new Dlg.OnAct() {
            @Override
            public void on() {
                step[0] = 0;
                tip.setText("现在点第 1 个颜色");
            }
        });
        d.show();
    }

    // ---------------- 取色确认 ----------------

    private static void confirmApply(Activity act, final int[] cs, String sub,
                                     final Applied applied, final Dlg parent) {
        final Dlg d = Dlg.make(act, "这套颜色", sub);
        LinearLayout body = d.content();
        LinearLayout dots = new LinearLayout(act);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < cs.length; i++) {
            View dot = new View(act);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(cs[i]);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(84), Ui.px(84));
            if (i > 0) lp.leftMargin = -Ui.px(18);
            dots.addView(dot, lp);
        }
        body.addView(dots);
        TextView hex = Ui.text(act, toHex(cs), 20, Ui.TEXT_SUB, false);
        Ui.marginTop(hex, 14);
        body.addView(hex);

        d.secondary("再取一次", new Dlg.OnAct() {
            @Override
            public void on() {
                int[] again = fromAlbum(act);
                if (again == null) {
                    ToastChip.show(act, "还是读不到封面");
                    return;
                }
                d.dismiss();
                confirmApply(act, again, "重新取到，用不用？", applied, parent);
            }
        });
        d.primary("就用这套", new Dlg.OnAct() {
            @Override
            public void on() {
                Config c2 = Config.load(act);
                c2.glowTheme = AmbientGlow.CUSTOM_INDEX;
                c2.glowCustom = toHex(cs);
                c2.glowPreset = -1;
                c2.save(act);
                AmbientGlow.setCustomFromHex(c2.glowCustom);
                AmbientGlow.applyCustomPalette(cs);   // v1.9.148：桌面那盏也当场换
                MusicWaveOverlay.refreshPalette(act);   // v1.9.146：底部律动条同步换色
                if (applied != null) applied.on(cs);
                ToastChip.show(act, "已套用封面取到的三色");
                d.dismiss();
                parent.dismiss();
            }
        });
        d.show();
    }
}
