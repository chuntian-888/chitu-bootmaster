package com.chitu.bootmaster;

// ┌─ 模块地图 ────────────────────────────────────────────────
// │ 层     core 全部参数模型 + JSON 读写（含多任务列表） MainActivity（读写）· BootService（读） filesDir 下的配置文件
// │ 职责   
// │ 上游   
// │ 下游   
// └──────────────────────────────────────────────────────────

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 全部参数模型：一项配置对应 JSON 里一个键，方便整包备份/导入。
 * v1.9.33 起支持「多任务列表」：每套编排方案是一个 Task，items 始终指向当前任务的那份步骤列表。
 */
public class Config {

    public static final String PREF_NAME = "chitu_boot_config";
    private static final String KEY_JSON = "config_json";

    /** 开机自启总开关 */
    public boolean enabled = true;
    /** 打开本应用界面后，自动执行一次当前的启动序列 */
    public boolean runOnAppOpen = false;
    /** 打开应用后先等几秒再跑，给用户留操作时间 */
    public int appOpenDelaySec = 5;
    /** 打开软件自动跑哪一套任务：任务 id，0 表示跟随当前任务 */
    public int openRunTaskId = 0;
    /** 最近一次已经给用户弹过「更新内容」的版本号，用来判断要不要再弹一次 */
    public String lastSeenVersion = "";
    /** v1.9.170：首次打开是否已经点过「阅读并同意」的免责声明；false 就一直挡住主界面 */
    public boolean agreed = false;
    // ---- v1.9.172 界面皮肤（卡片 / 按钮，两个卡面开关互斥）----
    public boolean skinGlass = false;   // 磨砂玻璃卡
    public boolean skinFrost = false;   // 毛玻璃卡（开了就压过磨砂）
    public boolean skinGlow = false;    // 主按钮柔光
    public boolean skinLiquid = false;  // 液态玻璃卡（开了就压过磨砂/毛玻璃）
    /** 开机后等待系统就绪的总延时（秒），车机冷启动较慢，建议 10~20 */
    public int globalDelaySec = 15;
    /** 两个启动项之间的间隔（秒） */
    public int launchGapSec = 3;
    /** 单项启动失败的重试次数 */
    public int retryCount = 2;
    /** 重试间隔（秒） */
    public int retryGapSec = 3;
    /** 同一系统启动周期内的重复广播去重窗口（秒） */
    public int dedupeWindowSec = 180;
    /** 已废弃：v1.9.28 起拉起方式只有普通 Intent 一种，界面已下线；字段留着兼容老配置 */
    public String launchMode = "auto";
    /** v1.9.37 已下线：开机不再主动点亮/唤醒屏幕（字段留着兼容老配置，恒为 false） */
    public boolean wakeScreen = false;
    /** v1.9.37 已下线：开机不再弹解锁页（字段留着兼容老配置，恒为 false） */
    public boolean dismissKeyguard = false;
    /** 全部启动完成后回到桌面 */
    public boolean goHomeAfter = false;
    /** 启动过程保持屏幕常亮 */
    public boolean keepScreenOn = false;
    /** 开机静音媒体音量 */
    public boolean muteMedia = false;
    /** 媒体音量目标值，-1 表示不调整 */
    public int mediaVolume = -1;
    /** 开机自动打开 WiFi（Android 8 有效） */
    public boolean wifiOn = false;
    /** 开机自动打开蓝牙（Android 8 有效） */
    public boolean bluetoothOn = false;
    /** 开机把本应用界面也拉起来（便于确认是否生效） */
    public boolean showSelf = false;
    /** 启动过程中在屏幕上显示进度悬浮窗（第 N/M 步 · 当前动作） */
    public boolean progressOverlay = true;
    /** v1.9.111：启动过程中点亮「屏幕氛围灯」——四边紫粉环流内发光，结束淡出 */
    public boolean ambientGlow = true;
    /** v1.9.112：氛围灯配色 0 极光 / 1 霓虹 / 2 单色紫 */
    public int glowTheme = 0;
    /** v1.9.116：氛围灯光带样式 0 环流 / 1 彗星 / 2 双追 / 3 镜面 / 4 彩虹 / 5 呼吸 / 6 电子流 */
    public int glowStyle = 0;
    /** v1.9.125：音乐律动 —— 播放音乐时氛围灯跟着音频能量跳，暂停就停 */
    public boolean musicPulse = false;
    /** v1.9.126：底部频谱柱 —— app 在跑就一直挂着，播歌时那排细条随音乐摆，暂停落回一条线 */
    public boolean musicWave = true;
    /** v1.9.127：律动条位置 —— 0 贴屏幕底 / 1 贴屏幕顶 */
    public int wavePos = 0;
    /** v1.9.127：律动条长度 —— 占屏幕宽度的百分比（60 / 80 / 100） */
    public int waveLen = 100;
    /** v1.9.151：律动条高度 —— 占屏幕高度的百分比（14 低 / 33 中 / 50 高，高=屏幕一半） */
    public int waveThick = 14;
    /** v1.9.152：律动条形态 —— 0 柱状（一根根分开）/ 1 波形带（顶部连成一条起伏的曲线） */
    public int waveShape = 0;
    /** v1.9.149：律动条密度（条间距）—— 0 疏 26px / 1 中 17px / 2 密 12px */
    public int waveDensity = 1;
    /** v1.9.149：律动条条宽 —— 0 细 20% / 1 中 30% / 2 粗 42%（占节距的比例，缝随之变窄） */
    public int waveBar = 1;
    /** v1.9.184：音乐频率开关 —— 开=按频谱分频段各跳各的；关=只按整体音量，整排一起起伏 */
    public boolean waveFreq = true;
    /** v1.9.257：没放音乐时要不要照样自己起伏（默认关：没歌就贴底安静待着） */
    public boolean waveAutoIdle = false;
    /** 推荐风格（0~3），-1 表示没套用过、配色和样式是手动单独调的 */
    public int glowPreset = -1;
    /** v1.9.131：氛围灯绕行方向 —— 0 顺时针 / 1 逆时针 */
    public int glowDir = 0;
    /** v1.9.131：氛围灯线宽 —— 百分比（40~220，100 为默认粗细） */
    public int glowThick = 100;
    /** v1.9.246：氛围灯光效画质。false = 省电（6 层 / 55ms，默认），true = 高画质（12 层 / 30ms） */
    public boolean glowHighQuality = false;
    /** v1.9.143：颜色自定义专区选中的三色（"RRGGBB,RRGGBB,RRGGBB"，空=没选） */
    public String glowCustom = "";
    /** v1.9.143：收藏的三色卡，多套用英文分号分隔 */
    public String glowFavs = "";
    /** v1.9.148：跟着当前播放的歌曲实时换色（切歌就重读封面，不用手动点取色） */
    public boolean followCover = false;
    /** v1.9.161：上次自动检查更新的时间戳（毫秒），0 = 从没查过 */
    public long updateCheckedAt = 0L;
    /** v1.9.161：上次自动检查发现的最新版本号（空 = 没发现新版） */
    public String updateNewest = "";
    /** 开机后自动做一次内存清理 */
    public boolean memCleanOnBoot = true;
    /** 内存清理在启动项全部拉起之后再等多少秒执行 */
    public int memCleanDelaySec = 3;
    /** 已废弃：v1.9.28 起内存清理只有普通一种，界面已下线；字段留着兼容老配置 */
    public boolean memCleanDeep = false;
    /** v1.9.177：累计释放的内存（MB），装到现在一共清出来多少，内存页环形卡展示 */
    public long memCleanedTotalMb = 0L;
    /** v1.9.177：累计清理次数与上一次清掉的进程数（这台车机释放量恒为 0，只报次数更实在） */
    public int memCleanCount = 0;
    public int memCleanApps = 0;
    /** v1.9.177：清理白名单（逗号分隔的包名）。全盘扫描后，这里的应用一律不碰 */
    public String cleanWhite = "";
    /** 白名单是否已经用「首次安装时的第三方应用」预置过：只预置一次，之后用户自己改 */
    public boolean cleanWhiteInit = false;
    /** v1.9.179：白名单里混进来的系统件是否已剔除（只做一次） */
    public boolean cleanWhitePurge = false;
    /** v1.9.50：快捷应用页绑定的应用包名，逗号分隔（顺序就是卡片顺序） */
    public String quickApps = "";
    /** v1.9.206：内存清理页「运行中的应用」整卡收起（收起时一个控件都不刷） */
    public boolean memAppsFolded = false;

    /** 任务列表（多套编排方案） */
    public List<Task> tasks = new ArrayList<>();
    /** 当前正在编辑/显示的任务 id */
    public int currentTaskId = 1;
    /** 当前任务的启动项列表（始终是 currentTask.items 的同一个对象） */
    public List<Item> items = new ArrayList<>();

    /** 步骤类型：启动应用 */
    public static final int TYPE_APP = 0;
    /** 步骤类型：纯等待，不启动任何应用 */
    public static final int TYPE_WAIT = 1;
    /** 步骤类型：回到车机桌面 */
    public static final int TYPE_HOME = 2;
    /** 步骤类型：返回主页（显式拉起车机主屏幕，再补一次 HOME 兜底） */
    public static final int TYPE_LAUNCHER = 3;

    // ===== v1.9.45：Tasker 式操作清单新增的动作类型 =====
    /** 打开指定界面：pkg + extra(类名) 直接起一个 Activity */
    public static final int TYPE_COMPONENT = 4;
    /** 打开某个应用的「应用信息」页 */
    public static final int TYPE_APPINFO = 5;
    /** 打开系统设置首页 */
    public static final int TYPE_SETTINGS = 6;
    /** 打开 Wi-Fi 设置 */
    public static final int TYPE_WIFI_SET = 7;
    /** 打开蓝牙设置 */
    public static final int TYPE_BT_SET = 8;
    /** 打开声音 / 音量设置 */
    public static final int TYPE_SOUND_SET = 9;
    /** 媒体音量 +1 格 */
    public static final int TYPE_VOL_UP = 10;
    /** 媒体音量 -1 格 */
    public static final int TYPE_VOL_DOWN = 11;
    /** 媒体静音 */
    public static final int TYPE_VOL_MUTE = 12;
    /** 媒体键：播放 / 暂停 */
    public static final int TYPE_MEDIA_PP = 13;
    /** 媒体键：下一曲 */
    public static final int TYPE_MEDIA_NEXT = 14;
    /** 媒体键：上一曲 */
    public static final int TYPE_MEDIA_PREV = 15;
    /** 弹一句提示（extra 为文本） */
    public static final int TYPE_TOAST = 16;
    /** 震动一下 */
    public static final int TYPE_VIBRATE = 17;
    /** 打开最近任务（需无障碍） */
    public static final int TYPE_RECENTS = 18;
    /** 拉开通知栏（需无障碍） */
    public static final int TYPE_NOTIF = 19;
    /** 按一下返回键（需无障碍） */
    public static final int TYPE_BACK = 20;
    /** 立刻清理一次内存 */
    public static final int TYPE_MEMCLEAN = 21;
    /** 打开哈曼工程模式 */
    public static final int TYPE_ENGINEER = 22;
    /** 打开本应用界面 */
    public static final int TYPE_SELF = 23;

    /** 这个类型是不是「动作」类（v1.9.45 新增的那批），用于执行分支与文案 */
    public static boolean isActionType(int type) {
        return type >= TYPE_COMPONENT && type <= TYPE_SELF;
    }

    /** 步骤标题：界面列表、执行日志、进度浮窗共用这一份文案 */
    public static String itemTitle(Item it) {
        switch (it.type) {
            case TYPE_WAIT:
                return "等待 " + it.delaySec + " 秒";
            case TYPE_HOME:
                return "返回桌面";
            case TYPE_LAUNCHER:
                return "返回主页";
            case TYPE_COMPONENT:
                return "打开界面" + (TextUtils.isEmpty(it.extra) ? "" : "：" + simpleName(it.extra));
            case TYPE_APPINFO:
                return "应用信息" + (TextUtils.isEmpty(it.label) ? "" : "：" + it.label);
            case TYPE_SETTINGS:
                return "打开系统设置";
            case TYPE_WIFI_SET:
                return "打开 Wi-Fi 设置";
            case TYPE_BT_SET:
                return "打开蓝牙设置";
            case TYPE_SOUND_SET:
                return "打开声音设置";
            case TYPE_VOL_UP:
                return "媒体音量 +1 格";
            case TYPE_VOL_DOWN:
                return "媒体音量 -1 格";
            case TYPE_VOL_MUTE:
                return "媒体静音";
            case TYPE_MEDIA_PP:
                return "媒体：播放 / 暂停";
            case TYPE_MEDIA_NEXT:
                return "媒体：下一曲";
            case TYPE_MEDIA_PREV:
                return "媒体：上一曲";
            case TYPE_TOAST:
                return "提示：" + (TextUtils.isEmpty(it.extra) ? "（还没填）" : it.extra);
            case TYPE_VIBRATE:
                return "震动一下";
            case TYPE_RECENTS:
                return "打开最近任务";
            case TYPE_NOTIF:
                return "拉开通知栏";
            case TYPE_BACK:
                return "按一下返回键";
            case TYPE_MEMCLEAN:
                return "清理一次内存";
            case TYPE_ENGINEER:
                return "打开哈曼工程模式";
            case TYPE_SELF:
                return "打开本应用界面";
            default:
                return it.label;
        }
    }

    /** 步骤副标题 */
    public static String itemSub(Item it) {
        switch (it.type) {
            case TYPE_WAIT:
                return "这一段不启动任何应用";
            case TYPE_HOME:
                return "回到车机主界面";
            case TYPE_LAUNCHER:
                return "拉起车机主屏幕，再补一次 HOME 兜底";
            case TYPE_COMPONENT:
                return it.pkg + (TextUtils.isEmpty(it.extra) ? "" : (" / " + it.extra));
            case TYPE_APPINFO:
                return it.pkg;
            case TYPE_SETTINGS:
                return "系统设置的首页";
            case TYPE_WIFI_SET:
                return "直接进 Wi-Fi 开关页";
            case TYPE_BT_SET:
                return "直接进蓝牙开关页";
            case TYPE_SOUND_SET:
                return "声音 / 音量页";
            case TYPE_VOL_UP:
            case TYPE_VOL_DOWN:
            case TYPE_VOL_MUTE:
                return "只动媒体音量，不影响铃声和导航";
            case TYPE_MEDIA_PP:
            case TYPE_MEDIA_NEXT:
            case TYPE_MEDIA_PREV:
                return "给正在播放的播放器发媒体键";
            case TYPE_TOAST:
                return "执行到这一步时弹一句提示";
            case TYPE_VIBRATE:
                return "震 300 毫秒";
            case TYPE_RECENTS:
            case TYPE_NOTIF:
            case TYPE_BACK:
                return "需要无障碍服务，去「高级设置 · 自检」里开";
            case TYPE_MEMCLEAN:
                return "按「内存清理」页的规则清一次";
            case TYPE_ENGINEER:
                return "com.harman.gwm.hmi.engineermode";
            case TYPE_SELF:
                return "把本应用界面拉到前台";
            default:
                return it.pkg;
        }
    }

    private static String simpleName(String cls) {
        if (TextUtils.isEmpty(cls)) return "";
        int p = cls.lastIndexOf('.');
        return p >= 0 && p < cls.length() - 1 ? cls.substring(p + 1) : cls;
    }

    /** 一套编排方案 */
    public static class Task {
        public int id = 1;
        public String name = "任务一";
        /** 是否参与开机执行。多套同时打开时会按顺序依次跑 */
        public boolean enabled = true;
        public List<Item> items = new ArrayList<>();

        public Task() {
        }
    }

    public static class Item {
        public String pkg = "";
        public String label = "";
        /** 步骤类型，见 TYPE_APP / TYPE_WAIT / TYPE_HOME / TYPE_LAUNCHER */
        public int type = TYPE_APP;
        public boolean enabled = true;
        public int delaySec = 0;
        public int order = 0;
        /** 记录该应用是否系统应用，仅用于界面展示 */
        public boolean system = false;
        /** v1.9.45：动作附带的字符串参数（组件类名 / 提示文本） */
        public String extra = "";
        /** 运行期临时字段：这一项属于哪套任务，只用于日志分组，不落盘 */
        public String group = "";

        public Item() {
        }

        public Item(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    // ---------------- 任务列表 ----------------

    /** 首次读取或数据损坏时，保证至少有一套任务 */
    public void ensureTasks() {
        if (tasks == null) tasks = new ArrayList<>();
        if (tasks.isEmpty()) {
            Task t = new Task();
            t.id = 1;
            t.name = "任务一";
            t.items = items == null ? new ArrayList<Item>() : items;
            if (t.items == null) t.items = new ArrayList<>();
            tasks.add(t);
            currentTaskId = 1;
        }
        if (taskById(currentTaskId) == null) currentTaskId = tasks.get(0).id;
        bindCurrent();
    }

    /** 把 items 指到当前任务上，两处永远是同一个 List */
    public void bindCurrent() {
        Task t = taskById(currentTaskId);
        if (t == null) return;
        if (t.items == null) t.items = new ArrayList<>();
        items = t.items;
    }

    public Task taskById(int id) {
        for (Task t : tasks) if (t.id == id) return t;
        return null;
    }

    public Task currentTask() {
        Task t = taskById(currentTaskId);
        return t == null ? (tasks.isEmpty() ? null : tasks.get(0)) : t;
    }

    public String currentTaskName() {
        Task t = currentTask();
        return t == null ? "任务一" : t.name;
    }

    public int nextTaskId() {
        int max = 0;
        for (Task t : tasks) if (t.id > max) max = t.id;
        return max + 1;
    }

    public Task addTask(String name) {
        ensureTasks();
        Task t = new Task();
        t.id = nextTaskId();
        t.name = TextUtils.isEmpty(name) ? ("任务" + t.id) : name;
        t.enabled = true;
        tasks.add(t);
        return t;
    }

    public void removeTask(int id) {
        ensureTasks();
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).id == id) {
                tasks.remove(i);
                break;
            }
        }
        if (tasks.isEmpty()) {
            Task t = new Task();
            t.id = 1;
            t.name = "任务一";
            tasks.add(t);
        }
        if (taskById(currentTaskId) == null) currentTaskId = tasks.get(0).id;
        bindCurrent();
    }

    // ---------------- 序列化 ----------------

    private static JSONArray itemsToJson(List<Item> list) {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        for (Item it : list) {
            JSONObject io = new JSONObject();
            try {
                io.put("pkg", it.pkg);
                io.put("label", it.label);
                io.put("type", it.type);
                io.put("enabled", it.enabled);
                io.put("delaySec", it.delaySec);
                io.put("order", it.order);
                io.put("system", it.system);
                io.put("extra", it.extra);
            } catch (Exception ignored) {
            }
            arr.put(io);
        }
        return arr;
    }

    private static Item itemFromJson(JSONObject io, int idx) {
        if (io == null) return null;
        Item it = new Item();
        it.pkg = io.optString("pkg", "");
        it.label = io.optString("label", "");
        it.type = io.optInt("type", TYPE_APP);
        it.enabled = io.optBoolean("enabled", true);
        it.delaySec = io.optInt("delaySec", 0);
        it.order = io.optInt("order", idx);
        it.system = io.optBoolean("system", false);
        it.extra = io.optString("extra", "");
        return it;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            // 落盘前把当前编辑列表锁回当前任务
            Task cur = taskById(currentTaskId);
            if (cur != null) cur.items = items;

            o.put("enabled", enabled);
            o.put("runOnAppOpen", runOnAppOpen);
            o.put("appOpenDelaySec", appOpenDelaySec);
            o.put("openRunTaskId", openRunTaskId);
            o.put("lastSeenVersion", lastSeenVersion);
            o.put("globalDelaySec", globalDelaySec);
            o.put("launchGapSec", launchGapSec);
            o.put("retryCount", retryCount);
            o.put("retryGapSec", retryGapSec);
            o.put("dedupeWindowSec", dedupeWindowSec);
            o.put("launchMode", launchMode);
            o.put("wakeScreen", wakeScreen);
            o.put("dismissKeyguard", dismissKeyguard);
            o.put("goHomeAfter", goHomeAfter);
            o.put("keepScreenOn", keepScreenOn);
            o.put("muteMedia", muteMedia);
            o.put("mediaVolume", mediaVolume);
            o.put("wifiOn", wifiOn);
            o.put("bluetoothOn", bluetoothOn);
            o.put("showSelf", showSelf);
            o.put("progressOverlay", progressOverlay);
            o.put("ambientGlow", ambientGlow);
            o.put("glowTheme", glowTheme);
        o.put("glowStyle", glowStyle);
        o.put("glowPreset", glowPreset);
        o.put("glowDir", glowDir);
        o.put("glowThick", glowThick);
        o.put("glowHighQuality", glowHighQuality);
        o.put("glowCustom", glowCustom == null ? "" : glowCustom);
        o.put("agreed", agreed);
        o.put("skinGlass", skinGlass);
        o.put("skinFrost", skinFrost);
        o.put("skinGlow", skinGlow);
        o.put("skinLiquid", skinLiquid);
        o.put("glowFavs", glowFavs == null ? "" : glowFavs);
        o.put("followCover", followCover);
        o.put("updateCheckedAt", updateCheckedAt);
        o.put("updateNewest", updateNewest == null ? "" : updateNewest);
        o.put("musicPulse", musicPulse);
        o.put("musicWave", musicWave);
        o.put("wavePos", wavePos);
        o.put("waveLen", waveLen);
        o.put("waveThick", waveThick);
        o.put("waveShape", waveShape);
        o.put("waveDensity", waveDensity);
        o.put("waveBar", waveBar);
        o.put("waveFreq", waveFreq);
        o.put("waveAutoIdle", waveAutoIdle);
            o.put("memCleanOnBoot", memCleanOnBoot);
            o.put("memCleanDelaySec", memCleanDelaySec);
            o.put("memCleanDeep", memCleanDeep);
            o.put("memCleanedTotalMb", memCleanedTotalMb);
            o.put("memCleanCount", memCleanCount);
            o.put("memCleanApps", memCleanApps);
            o.put("cleanWhite", cleanWhite);
            o.put("cleanWhiteInit", cleanWhiteInit);
            o.put("cleanWhitePurge", cleanWhitePurge);
            o.put("quickApps", quickApps);
            o.put("memAppsFolded", memAppsFolded);

            o.put("currentTaskId", currentTaskId);
            JSONArray ta = new JSONArray();
            for (Task t : tasks) {
                JSONObject to = new JSONObject();
                to.put("id", t.id);
                to.put("name", t.name);
                to.put("enabled", t.enabled);
                to.put("items", itemsToJson(t.items));
                ta.put(to);
            }
            o.put("tasks", ta);

            // 顶层 items 仍写当前任务，老版本读起来不会丢步骤
            o.put("items", itemsToJson(items));
        } catch (Exception e) {
            Logger.e("Config.toJson 失败: " + e);
        }
        return o;
    }

    public static Config fromJson(JSONObject o) {
        Config c = new Config();
        if (o == null) {
            c.ensureTasks();
            return c;
        }
        c.enabled = o.optBoolean("enabled", c.enabled);
        c.runOnAppOpen = o.optBoolean("runOnAppOpen", c.runOnAppOpen);
        c.appOpenDelaySec = o.optInt("appOpenDelaySec", c.appOpenDelaySec);
        c.openRunTaskId = o.optInt("openRunTaskId", c.openRunTaskId);
        c.lastSeenVersion = o.optString("lastSeenVersion", c.lastSeenVersion);
        c.globalDelaySec = o.optInt("globalDelaySec", c.globalDelaySec);
        c.launchGapSec = o.optInt("launchGapSec", c.launchGapSec);
        c.retryCount = o.optInt("retryCount", c.retryCount);
        c.retryGapSec = o.optInt("retryGapSec", c.retryGapSec);
        c.dedupeWindowSec = o.optInt("dedupeWindowSec", c.dedupeWindowSec);
        c.launchMode = o.optString("launchMode", c.launchMode);
        // 唤醒屏幕 / 自动解锁已下线：老配置里即便是 true 也强制关掉
        c.wakeScreen = false;
        c.dismissKeyguard = false;
        c.goHomeAfter = o.optBoolean("goHomeAfter", c.goHomeAfter);
        c.keepScreenOn = o.optBoolean("keepScreenOn", c.keepScreenOn);
        c.muteMedia = o.optBoolean("muteMedia", c.muteMedia);
        c.mediaVolume = o.optInt("mediaVolume", c.mediaVolume);
        c.wifiOn = o.optBoolean("wifiOn", c.wifiOn);
        c.bluetoothOn = o.optBoolean("bluetoothOn", c.bluetoothOn);
        c.showSelf = o.optBoolean("showSelf", c.showSelf);
        c.progressOverlay = o.optBoolean("progressOverlay", c.progressOverlay);
        c.ambientGlow = o.optBoolean("ambientGlow", c.ambientGlow);
        c.glowTheme = o.optInt("glowTheme", c.glowTheme);
        c.glowStyle = o.optInt("glowStyle", c.glowStyle);
        c.glowPreset = o.optInt("glowPreset", c.glowPreset);
        c.glowDir = o.optInt("glowDir", c.glowDir);
        c.glowThick = o.optInt("glowThick", c.glowThick);
        c.glowHighQuality = o.optBoolean("glowHighQuality", c.glowHighQuality);
        c.glowCustom = o.optString("glowCustom", "");
        AmbientGlow.setCustomFromHex(c.glowCustom);   // v1.9.143：读到配置就同步「我的配色」
        c.glowFavs = o.optString("glowFavs", "");
        c.followCover = o.optBoolean("followCover", c.followCover);
        c.agreed = o.optBoolean("agreed", c.agreed);
        c.skinGlass = o.optBoolean("skinGlass", c.skinGlass);
        c.skinFrost = o.optBoolean("skinFrost", c.skinFrost);
        c.skinGlow = o.optBoolean("skinGlow", c.skinGlow);
        c.skinLiquid = o.optBoolean("skinLiquid", c.skinLiquid);
        c.updateCheckedAt = o.optLong("updateCheckedAt", c.updateCheckedAt);
        c.updateNewest = o.optString("updateNewest", "");
        c.musicPulse = o.optBoolean("musicPulse", c.musicPulse);
        c.musicWave = o.optBoolean("musicWave", c.musicWave);
        c.wavePos = o.optInt("wavePos", c.wavePos);
        c.waveLen = o.optInt("waveLen", c.waveLen);
        c.waveThick = o.optInt("waveThick", c.waveThick);
        c.waveShape = o.optInt("waveShape", c.waveShape);
        c.waveDensity = o.optInt("waveDensity", c.waveDensity);
        c.waveBar = o.optInt("waveBar", c.waveBar);
        c.waveFreq = o.optBoolean("waveFreq", c.waveFreq);
        c.waveAutoIdle = o.optBoolean("waveAutoIdle", c.waveAutoIdle);
        c.memCleanOnBoot = o.optBoolean("memCleanOnBoot", c.memCleanOnBoot);
        c.memCleanDelaySec = o.optInt("memCleanDelaySec", c.memCleanDelaySec);
        c.memCleanDeep = o.optBoolean("memCleanDeep", c.memCleanDeep);
        c.memCleanedTotalMb = o.optLong("memCleanedTotalMb", c.memCleanedTotalMb);
        c.memCleanCount = o.optInt("memCleanCount", c.memCleanCount);
        c.memCleanApps = o.optInt("memCleanApps", c.memCleanApps);
        c.cleanWhite = o.optString("cleanWhite", c.cleanWhite);
        c.cleanWhiteInit = o.optBoolean("cleanWhiteInit", c.cleanWhiteInit);
        c.cleanWhitePurge = o.optBoolean("cleanWhitePurge", c.cleanWhitePurge);
        c.quickApps = o.optString("quickApps", "");
        c.memAppsFolded = o.optBoolean("memAppsFolded", false);

        // 老版本只有顶层 items：先按单任务读出来
        List<Item> legacy = new ArrayList<>();
        JSONArray arr = o.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                Item it = itemFromJson(arr.optJSONObject(i), i);
                if (it != null && (it.type != TYPE_APP || !TextUtils.isEmpty(it.pkg))) legacy.add(it);
            }
        }

        c.tasks = new ArrayList<>();
        JSONArray ta = o.optJSONArray("tasks");
        if (ta != null) {
            for (int i = 0; i < ta.length(); i++) {
                JSONObject to = ta.optJSONObject(i);
                if (to == null) continue;
                Task t = new Task();
                t.id = to.optInt("id", i + 1);
                t.name = to.optString("name", "任务" + (i + 1));
                t.enabled = to.optBoolean("enabled", true);
                t.items = new ArrayList<>();
                JSONArray ia = to.optJSONArray("items");
                if (ia != null) {
                    for (int k = 0; k < ia.length(); k++) {
                        Item it = itemFromJson(ia.optJSONObject(k), k);
                        if (it != null && (it.type != TYPE_APP || !TextUtils.isEmpty(it.pkg))) t.items.add(it);
                    }
                }
                c.tasks.add(t);
            }
        }
        if (c.tasks.isEmpty()) {
            Task t = new Task();
            t.id = 1;
            t.name = "任务一";
            t.items = legacy;
            c.tasks.add(t);
        }
        // 用户可能已删掉 tasks 字段却留着 currentTaskId
        c.currentTaskId = o.optInt("currentTaskId", c.tasks.get(0).id);
        c.ensureTasks();
        return c;
    }

    public void sortItems() {
        Collections.sort(items, COMPARATOR);
    }

    private static final Comparator<Item> COMPARATOR = new Comparator<Item>() {
        @Override
        public int compare(Item a, Item b) {
            return a.order - b.order;
        }
    };

    /** 参与开机启动的项，按顺序返回（只含当前任务） */
    public List<Item> activeItems() {
        sortItems();
        List<Item> sorted = new ArrayList<>();
        for (Item it : items) {
            if (!it.enabled) continue;
            if (it.type == TYPE_APP && TextUtils.isEmpty(it.pkg)) continue;
            sorted.add(it);
        }
        return sorted;
    }

    /** 指定某套任务的执行序列（id 不存在时退回 activePlan），用于「打开软件自动跑一次」指定任务 */
    public List<Item> planOfTask(int taskId) {
        ensureTasks();
        Task t = taskId > 0 ? taskById(taskId) : null;
        if (t == null || t.items == null) return activePlan();
        List<Item> sorted = new ArrayList<>(t.items);
        Collections.sort(sorted, COMPARATOR);
        List<Item> out = new ArrayList<>();
        boolean first = true;
        for (Item it : sorted) {
            if (!it.enabled) continue;
            if (it.type == TYPE_APP && TextUtils.isEmpty(it.pkg)) continue;
            it.group = first ? t.name : "";
            first = false;
            out.add(it);
        }
        return out;
    }

    /** 这套任务启用后实际会跑的步数 */
    public int stepCountOfTask(int taskId) {
        return planOfTask(taskId).size();
    }

    /** 全部已启用任务合并后的完整执行序列，每套任务的第一步带上任务名，供日志分组 */
    public List<Item> activePlan() {
        List<Item> out = new ArrayList<>();
        ensureTasks();
        for (Task t : tasks) {
            if (!t.enabled) continue;
            List<Item> sorted = new ArrayList<>(t.items);
            Collections.sort(sorted, COMPARATOR);
            boolean first = true;
            for (Item it : sorted) {
                if (!it.enabled) continue;
                if (it.type == TYPE_APP && TextUtils.isEmpty(it.pkg)) continue;
                it.group = t.name;
                if (first) {
                    first = false;
                } else {
                    it.group = "";
                }
                out.add(it);
            }
        }
        return out;
    }

    /** 全部步骤（含停用），按执行顺序返回，用于编排界面展示（只含当前任务） */
    public List<Item> orderedItems() {
        sortItems();
        return new ArrayList<>(items);
    }

    public Item findItem(String pkg) {
        for (Item it : items) {
            if (pkg.equals(it.pkg)) return it;
        }
        return null;
    }

    public Item ensureItem(String pkg, String label) {
        Item it = findItem(pkg);
        if (it == null) {
            it = new Item(pkg, label);
            it.order = items.size();
            items.add(it);
        } else if (!TextUtils.isEmpty(label)) {
            it.label = label;
        }
        return it;
    }

    // ---------------- 读写 ----------------

    /** 白名单包名集合 */
    public Set<String> whiteSet() {
        Set<String> s = new HashSet<>();
        if (cleanWhite == null || cleanWhite.length() == 0) return s;
        for (String p : cleanWhite.split(",")) {
            String x = p.trim();
            if (x.length() > 0) s.add(x);
        }
        return s;
    }

    public void save(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sp.edit().putString(KEY_JSON, toJson().toString()).apply();
    }

    public static Config load(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String s = sp.getString(KEY_JSON, null);
        if (TextUtils.isEmpty(s)) {
            Config c = new Config();
            c.ensureTasks();
            return c;
        }
        try {
            return fromJson(new JSONObject(s));
        } catch (Exception e) {
            Logger.e("读取配置失败，使用默认值: " + e);
            Config c = new Config();
            c.ensureTasks();
            return c;
        }
    }
}

