<p align="center">
  <img src="docs/assets/banner.jpg" alt="赤兔自启 Chitu BootMaster" width="100%">
</p>

<p align="center">
  <a href="https://github.com/chuntian-888/chitu-bootmaster-releases/releases"><b>下载</b></a> ·
  <a href="#构建">构建</a> ·
  <a href="docs/测试记录/v1.9.106_双系统实测记录.md">实测记录</a> ·
  <a href="docs/screenshots/v1.9.106/">截图</a> ·
  <a href="docs/配置与脚本/">车机脚本</a> ·
  <a href="docs/版本与安装包清单.md">版本清单</a> ·
  <a href="CHANGELOG.md">更新日志</a> ·
  <a href="LICENSE">License</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%20x86%20%7C%208.0-0aa2c0?style=flat-square&logo=android&logoColor=white" alt="platform">
  <img src="https://img.shields.io/badge/client-%E8%BD%A6%E6%9C%BA%2012.3%22-7C3AED?style=flat-square" alt="client">
  <a href="https://github.com/chuntian-888/chitu-bootmaster-releases/releases/latest"><img src="https://img.shields.io/badge/release-v1.9.241-EC4899?style=flat-square" alt="release"></a>
  <a href="https://github.com/chuntian-888/chitu-bootmaster-releases/releases"><img src="https://img.shields.io/badge/versions-211-brightgreen?style=flat-square" alt="versions"></a>
  <img src="https://img.shields.io/badge/size-0.39%20MB-FFB000?style=flat-square" alt="size">
  <img src="https://img.shields.io/badge/minSdk-21-4B5563?style=flat-square" alt="minSdk">
  <img src="https://img.shields.io/badge/build-Gradle%208.4-02303A?style=flat-square&logo=gradle&logoColor=white" alt="build">
  <img src="https://img.shields.io/badge/dependencies-0-brightgreen?style=flat-square" alt="deps">
  <img src="https://img.shields.io/badge/license-%E4%B8%AA%E4%BA%BA%E8%B0%83%E8%AF%95%E7%94%A8-lightgrey?style=flat-square" alt="license">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/%E5%AE%9E%E6%B5%8B-Android%2012%20%E2%9C%93%20%7C%20Android%2015%20%E2%9C%93-2ea043?style=for-the-badge" alt="实测">
  <img src="https://img.shields.io/badge/%E8%87%AA%E5%90%AF-BOOT__COMPLETED%20%E9%80%9A%E8%BF%87-8957e5?style=for-the-badge" alt="自启">
  <img src="https://img.shields.io/badge/%E5%8C%85%E4%BD%93-10.29%20MB%20%E2%86%92%200.42%20MB-EC4899?style=for-the-badge" alt="包体">
</p>

<h1 align="center">赤兔自启 · Chitu BootMaster</h1>

<p align="center">
  <i>哈弗赤兔 12.3 寸横屏车机的开机自启与自动化编排工具 —— 车一上电，按你编排的步骤把应用一个个拉起来</i>
</p>

---

哈弗赤兔铂金兔那台车机（Android 8.0 / x86）开机后只给一个默认桌面，想让它每次上电就自动把图库（360 环视）拉起来、等几秒、回到桌面、顺手清一遍后台，得有个东西替你做。

这个应用就是干这件事的：它监听开机广播，拿一个 1px 的临时悬浮窗抢到「可见窗口」资格绕过后台启动限制，然后严格按你写的步骤表往下跑——每一步可以是**等几秒 / 拉起某个应用 / 回桌面 / 清内存**，全程有可拖动的进度悬浮窗，跑完写一份能回看的日志。

**纯原生 Android，零第三方依赖，release 包 0.42 MB。** 为了让包体从 10.29 MB 降到 0.42 MB，v1.9.106 起把内置的 9.4 MB 等线字体删了，统一走系统 `Typeface.SANS_SERIF`。

| | |
|---|---|
| 包名 | `com.chitu.bootmaster` |
| 架构 | x86（32 位车机 / 模拟器） |
| SDK | minSdk 21 · targetSdk 26 · compileSdk 33 |
| 当前版本 | **v1.9.231（versionCode 242）** |
| 签名 | debug 证书（仅车机调试，不上架） |
| 体积 | 413,005 字节 |

## 目录

- [能干什么](#能干什么)
- [界面](#界面)
- [实测结论](#实测结论)
- [下载与安装](#下载与安装)
- [构建](#构建)
- [技术要点](#技术要点)
- [目录结构](#目录结构)
- [资料索引](#资料索引docs)
- [License](#license)

## 能干什么

**1. 开机启动编排** —— 不是「自启一个 App」，而是多套任务、每套多步：
每一步可以是「等待 N 秒 / 拉起某个应用 / 回桌面 / 清内存」，支持拖拽调序、单步延时、失败重试、去重窗口。典型场景：开机 → 等 5 秒 → 拉图库（360 环视）→ 等 3 秒 → 回桌面 → 清一次后台。

**2. 打开软件自动执行** —— 进应用即跑一遍指定任务（60 秒内不重复），不用重启车机就能验证编排对不对。

**3. 内存清理** —— 一键清后台 + 开机自动清理，自带跳过规则（桌面、前台应用、输入法、系统常驻、本应用、开机启动项），清完给出「可清理 N 个 / 清掉 M 个 / 释放 X MB」。

**4. 快捷应用** —— 绑定常用应用卡片（横向卡片：图标 + 名称 + 包名 + 移除），点击直达；另含原厂界面一键直达（图库 / 环视、行车记录仪、车辆设置、工程模式）。

**5. 网络存储** —— 蓝奏云 / 139 / 123 / 夸克等网盘登录与目录浏览，文件直接下到 `内部存储/Download`，带任务中心与下载进度。

**6. 运行日志** —— 时间线记录每次拉起过程；落盘 `boot_log.txt` 上限 **5 MB**，超了自动清理、只留最近 1500 行（按行裁剪 + 按字节兜底，能处理「单行 11 MB」的畸形日志）。日志页顶部显示「日志文件 X ／ 上限 5 MB」。

**7. 高级设置** —— 开机等待、启动间隔、失败重试、去重窗口等参数；权限自检四项（悬浮窗 / 电池优化白名单 / 通知 / 开机自启），缺哪项直接显示「未开启」。

进度悬浮窗在**试跑、打开应用自动执行、开机流程**三种触发下都会出现，可拖动；开机流程会先挂一个 1px 临时悬浮窗，用来绕过后台启动限制（Android 8+ 的后台启动拦截）。

## 界面

| 高级设置 | 内存清理 | 运行日志 |
|---|---|---|
| ![高级设置](docs/screenshots/v1.9.106/01_高级设置_系统字体.png) | ![内存清理](docs/screenshots/v1.9.106/03_内存清理_系统字体.png) | ![运行日志](docs/screenshots/v1.9.106/04_运行日志_5MB上限.png) |

| 安卓 12：首次授权弹窗 | 安卓 12：开机自启拉起图库 | 安卓 15：14 步执行中 |
|---|---|---|
| ![授权](docs/screenshots/v1.9.106/05_安卓12_首次授权弹窗.png) | ![自启](docs/screenshots/v1.9.106/07_安卓12_开机自启拉起图库.png) | ![执行中](docs/screenshots/v1.9.106/12_安卓15_14步执行中.png) |

全部 14 张实测截图在 [`docs/screenshots/v1.9.106/`](docs/screenshots/v1.9.106)。

## 实测结论

| 环境 | 结果 | 说明 |
|---|---|---|
| 安卓 12（MuMu 手机镜像，全新安装） | ✅ 通过 | 四项权限弹窗 → 授权悬浮窗 → 试跑 1 步任务浮窗正常 → `adb reboot` 后真实开机自启成功，日志有 `BOOT_COMPLETED` 与「已挂临时悬浮窗（1px）」 |
| 安卓 15（MuMu 车机镜像，覆盖安装） | ⚠️ 功能通过 / 开机广播被镜像拦截 | 打开应用自动执行 14 步：7/14「等待 5 秒」→ 14/14 回主页，`启动成功 6/6，总耗时 53 秒`；手动补发开机广播同样跑完。真重启不自启的原因是镜像层拦截：`Skipping delivery to com.chitu.bootmaster blocked by mumu`，**非应用缺陷** |

完整记录（含日志原文与被拦截的 dumpsys 输出）：[`docs/测试记录/v1.9.106_双系统实测记录.md`](docs/测试记录/v1.9.106_双系统实测记录.md)

**已知限制**

- **真车必须加白名单**：装好后要在车机设置里把「赤兔自启」加入自启动 / 后台运行白名单，否则系统会拦掉开机广播（应用内「高级设置 → 权限自检」会显示「开机自启 未开启」）。
- **MuMu 安卓 15 镜像拦截开机广播**，只能手动补发或换安卓 12 镜像验证。
- **模拟器时钟跳变**：MuMu 重启后系统时间会回拨，日志里可能出现「总耗时 585 秒」这类异常显示，属模拟器环境问题。
- 悬浮窗等权限在部分车机上要用 `cmd appops set com.chitu.bootmaster SYSTEM_ALERT_WINDOW allow` 授权。
- debug 证书签名，升级安装需同签名；换机调试前建议先卸载旧版。

## 下载与安装

**全部安装包都发在下载专区 [chitu-bootmaster-releases](https://github.com/chuntian-888/chitu-bootmaster-releases)** —— v1.2.0 到 v1.9.150 共 143 个 APK、142 个版本，点进去按版本号下附件即可，无需登录 GitHub。

| 文件 | 版本 | 体积 | 说明 |
|---|---|---|---|
| [chitu_v1.9.231.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.231) | 1.9.231 (242) | 413,005 字节 | **当前版 · 通用包**，没点到的板块不预先加载：ADB 按需连接、应用列表就近读、弹层关闭即回收 |
| [chitu_v1.9.170.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.170) | 1.9.170 (181) | 356,351 字节 | 旧版 · 首次打开先读免责声明 + 二次确认，同意后才进主界面 |
| [chitu_v1.9.169.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.169) | 1.9.169 (180) | 354,383 字节 | 旧版 · 律动条跟专辑封面换色 |
| [chitu_v1.9.168.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.168) | 1.9.168 (179) | 353,948 字节 | 旧版 · 通知大图兜底取色 |
| [chitu_v1.9.167.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.167) | 1.9.167 (178) | 352,448 字节 | 旧版 · 封面取色自查行 +「去开」直达设置 |
| [chitu_v1.9.166.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.166) | 1.9.166 (177) | 351,033 字节 | 旧版 · 四周氛围灯整块搬进「律动条」页，高级设置页原位只留一行灰字指路 |
| [chitu_v1.9.165.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.165) | 1.9.165 (176) | 350,635 字节 | 旧版 · 「检查更新」从高级设置页底拎出来，单独挂在侧栏「赤兔自启」身份卡下面，点一下开窗并立刻查 |
| [chitu_v1.9.149_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.149) | 1.9.149 (160) | 327,367 字节 | 上一版 · 通用包，律动条可调密度与条宽（疏/标准/密 × 细/中/粗） |
| [chitu_v1.9.148_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.148) | 1.9.148 (159) | 326,431 字节 | 上一版 · 通用包，跟着歌换色：切下一首自动重读封面，灯与律动条同步换 |
| [chitu_v1.9.147_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.147) | 1.9.147 (158) | 323,414 字节 | 上一版 · 通用包，图标换成「白车 + 蓝天」：车在前、天空在后，灰度下轮廓不糊 |
| [chitu_v1.9.146_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.146) | 1.9.146 (157) | 322,803 字节 | 上一版 · 通用包，律动条跟着「我的配色」走：专辑封面取到的三色，氛围灯 / 音乐律动 / 底部律动条一起换 |
| [chitu_v1.9.145_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.145) | 1.9.145 (156) | 321,566 字节 | 上一版 · 通用包，图标保留车形、背景换成深蓝黑柔光底，转灰度反而更清楚 |
| [chitu_v1.9.144_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.144) | 1.9.144 (155) | 300,262 字节 | 上一版 · 通用包，图标换过「白环 + 闪电」（方向已弃用） |
| [chitu_v1.9.143_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.143) | 1.9.143 (154) | 503,510 字节 | 上一版 · 通用包，新增「颜色自定义专区」：14 套三色预设 + 收藏 + 专辑封面取色 + 手动调色 |
| [chitu_v1.9.140_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.140) | 1.9.140 (151) | 493,452 字节 | 上一版 · 通用包，试看 8 秒挪进「外观」组、排在「方向与厚度」下：改完样式抬眼就能点亮，不用往下滚 |
| [chitu_v1.9.139_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.139) | 1.9.139 (150) | 493,317 字节 | 上一版 · 通用包，律动条重画：80 根、条宽 3px、缝 6.7px，条距压紧连成带；常态低伏、零星冲刺；暂停仍隐身 |
| [chitu_v1.9.138_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.138) | 1.9.138 (149) | 493,261 字节 | 上一版 · 通用包，暂停判据改看播放器真实状态：状态不是「正在播放」就算没歌，0.45s 后整块淡出，连基线都不画 |
| [chitu_v1.9.137_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.137) | 1.9.137 (148) | 492,407 字节 | 上一版 · 通用包，暂停即隐身：没放歌 0.9s 后整块淡出到完全不可见（连基线都不画），恢复播放立刻淡回；含频谱能量兜底 |
| [chitu_v1.9.136_universal.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.136) | 1.9.136 (147) | 491,682 字节 | 四套 ABI 全带（x86 / x86_64 / armeabi-v7a / arm64-v8a）：车机、手机、模拟器一个包通吃 |
| [chitu_v1.9.135_x86.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.135) | 1.9.135 (146) | 484,300 字节 | 底部律动条重画：48 根细光条 + 条间柔光雾 + 峰值残影 + 行波相位 + 能量呼吸底座 |
| [chitu_v1.9.134_x86.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.134) | 1.9.134 (145) | 482,651 字节 | 氛围灯重排：方向与厚度合成一行 + 「外观 / 跟音乐」分组标题 + 说明压成一行短句 + 选律动自动开时开关视觉同步 |
| [chitu_v1.9.132_x86.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.132) | 1.9.132 (143) | 481,546 字节 | 样式备注改大白话（每条标【绕屏一圈】等标签）+ 缩略图修掉圆角裁切不再全黑 + 音乐律动「没放歌整圈淡出」+ 修冷启动开关不生效 |
| [chitu_v1.9.131_x86.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.131) | 1.9.131 (142) | 480,716 字节 | 氛围灯绕屏线补细节：绕行方向（顺/逆）+ 线条厚度 40~220% 滑条 + 线类贴边柔光 + 彗星长拖尾 |
| [chitu_v1.9.130_x86.apk](https://github.com/chuntian-888/chitu-bootmaster-releases/releases/tag/chitu-v1.9.130) | 1.9.130 (141) | 479,346 字节 | 底部律动条重做成 30 根冷白细光条：随机冲刺、顶停、慢落 + 常驻基线 |
| [`dist/chitu_v1.9.128.apk`](dist/chitu_v1.9.128.apk) | 1.9.128 (139) | 474,445 字节 | 氛围灯新增「波浪 / 波浪·双 / 波浪·上下」三类，摆幅吃音乐能量；样式列表分四组 |
| [`dist/chitu_v1.9.127.apk`](dist/chitu_v1.9.127.apk) | 1.9.127 (138) | 472,955 字节 | 律动条外观可调：位置（底/顶）、长度（60/80/100%）、厚度（薄/中/厚），改完即时生效 |
| [`dist/chitu_v1.9.126.apk`](dist/chitu_v1.9.126.apk) | 1.9.126 (137) | 470,067 字节 | 屏幕底部常驻频谱柱：播歌时一排细条随音乐摆，暂停落回一条线 |
| [`dist/chitu_v1.9.125.apk`](dist/chitu_v1.9.125.apk) | 1.9.125 (136) | 468,644 字节 | 氛围灯新增「音乐律动」独立开关 + 「律动 / 律动波」两种样式：播放时灯跟着节奏跳、暂停即停 |
| [`dist/chitu_v1.9.124.apk`](dist/chitu_v1.9.124.apk) | 1.9.124 (135) | 468,644 字节 | 设置页氛围灯预览缩小到内容区 52% / 屏高 30% 居中 + 更新弹窗去掉重复「· 」 |
| [`dist/chitu_v1.9.123.apk`](dist/chitu_v1.9.123.apk) | 1.9.123 (134) | 468,644 字节 | 氛围灯新增「跑马线」（等距短色块绕边跑）+ 周长参数改按弧长等分 + 预览框 16:9 自适应 |
| [`dist/chitu_v1.9.121.apk`](dist/chitu_v1.9.121.apk) | 1.9.121 (132) | 464,548 字节 | 氛围灯实时预览：设置页内嵌 16:9 屏幕预览 + 配色色块 + 样式迷你缩略图 |
| [`dist/chitu_v1.9.120.apk`](dist/chitu_v1.9.120.apk) | 1.9.120 (131) | 460,452 字节 | 停止按钮写成「停止」两个字：96 × 44 胶囊、位在第一行最左（驾驶位一侧） |
| [`dist/chitu_v1.9.119.apk`](dist/chitu_v1.9.119.apk) | 1.9.119 (130) | 460,452 字节 | 停按钮从最右挪到最左、直径 44，浮窗默认贴左上角 |
| [`dist/chitu_v1.9.118.apk`](dist/chitu_v1.9.118.apk) | 1.9.118 (129) | 460,452 字节 | 氛围灯转低饱和柔光：7 配色 × 11 样式 + 4 套一键风格，配色/样式改为点开选 |
| [`dist/chitu_v1.9.117.apk`](dist/chitu_v1.9.117.apk) | 1.9.117 (128) | 460,452 字节 | ADD 混合 + 10 层连续衰减 + 同色系配色，修掉彩虹色相 bug |
| [`dist/chitu_v1.9.116.apk`](dist/chitu_v1.9.116.apk) | 1.9.116 (127) | 456,356 字节 | 氛围灯 7 种样式：环流 / 彗星 / 双追 / 镜面 / 彩虹 / 呼吸 / 电子流 |
| [`dist/chitu_v1.9.115.apk`](dist/chitu_v1.9.115.apk) | 1.9.115 (126) | 456,356 字节 | 上一版，撤掉 Kotlin 回到纯 Java，包体 1.01 → 0.44 MB |
| [`dist/chitu_v1.9.114.apk`](dist/chitu_v1.9.114.apk) | 1.9.114 (125) | 1,059,141 字节 | 上一版，日志带出处坐标 + 崩溃守门人 + 区段地图 |
| [`dist/chitu_v1.9.113.apk`](dist/chitu_v1.9.113.apk) | 1.9.113 (124) | 1,055,045 字节 | 上一版，架构改为 Java + Kotlin + C++ 原生库 |
| [`dist/chitu_v1.9.112.apk`](dist/chitu_v1.9.112.apk) | 1.9.112 (123) | 448,096 字节 | 上一版，氛围灯多色环流（参考 Muviz Edge） |
| [`dist/chitu_v1.9.111.apk`](dist/chitu_v1.9.111.apk) | 1.9.111 (122) | 444,000 字节 | 上一版，新增启动过程「屏幕氛围灯」 |
| [`dist/chitu_v1.9.110.apk`](dist/chitu_v1.9.110.apk) | 1.9.110 (121) | 444,000 字节 | 上一版，侧栏底部重做为一张「身份卡」 |
| [`dist/chitu_v1.9.109.apk`](dist/chitu_v1.9.109.apk) | 1.9.109 (120) | 444,000 字节 | 上一版，「开机附加动作」里进度浮窗置顶 |
| [`dist/chitu_v1.9.108.apk`](dist/chitu_v1.9.108.apk) | 1.9.108 (119) | 444,000 字节 | 上一版，「选择操作」弹窗常用项置顶 |
| [`dist/chitu_v1.9.107.apk`](dist/chitu_v1.9.107.apk) | 1.9.107 (118) | 444,000 字节 | 上一版，进度浮窗加「停」按钮 |
| [`dist/chitu_v1.9.106.apk`](dist/chitu_v1.9.106.apk) | 1.9.106 (117) | 439,904 字节 | 上一版，字体改系统自带，包体从 10.29 MB 降到 0.42 MB |
| [`dist/chitu_v1.9.105_font-embedded.apk`](dist/chitu_v1.9.105_font-embedded.apk) | 1.9.105 (116) | 10,286,755 字节 | 上一版（内置等线字体），留作对照 / 回滚 |

MD5 与历代蓝奏云分享码见 [`docs/版本与安装包清单.md`](docs/版本与安装包清单.md)（当前版 MD5 `DA3DCA5C37460C8447CACA4A73EA8C4E`）。

```bash
adb install -r -t dist/chitu_v1.9.121.apk
```

首次打开会要求四项权限（悬浮窗、电池优化白名单、通知、开机自启），按提示逐项开启即可。

## 构建

需要 JDK 17、Android SDK（compileSdk 33、build-tools 33.0.1）。v1.9.113 起引入 Kotlin 与 C/C++ 原生库，还要：

| 组件 | 本项目用到的版本 |
|---|---|
| Kotlin Gradle Plugin | 1.9.22（`org.jetbrains.kotlin.android`） |
| NDK | 25.2.9519653 |
| CMake | 3.22.1 |

```bash
./gradlew assembleRelease     # 改过代码先 clean
# 产物 app/build/outputs/apk/release/app-release.apk（未签名）
```

签名（先 zipalign，再用 `java -jar apksigner.jar`，直接执行 jar 会报 "Cannot run a document in the middle of a pipeline"）：

```bash
zipalign -p -f 4 app-release.apk app-release-aligned.apk
java -jar $ANDROID_HOME/build-tools/33.0.1/lib/apksigner.jar sign \
  --ks ~/.android/debug.keystore --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --out chitu_vX.Y.Z.apk app-release-aligned.apk
```

`local.properties` 存放本机 SDK 路径，已被 `.gitignore` 排除，构建前自行创建（`sdk.dir=/path/to/Android/Sdk`）。

## 技术要点

- **定位体系（v1.9.114 起）**：日志每行自带 `[类名.方法名:行号]`；未捕获异常由 `CrashGuard` 落盘到 `crash_log.txt`（堆栈 + 最后 60 行日志 + 当时页面）；`MainActivity` 切成 M01–M18 十八段；每个源文件头部有「模块地图」。排查入口见 [docs/架构与排障.md](docs/架构与排障.md)。
- **氛围灯样式（v1.9.116 起，v1.9.117 重做画法，v1.9.118 转低饱和柔光）**：AmbientGlow 里 11 种包络 + 7 套低饱和配色，配置项 glowStyle（0 环流 / 1 彗星 / 2 双追 / 3 镜面 / 4 彩虹 / 5 呼吸 / 6 电子流 / 7 柔焦 / 8 流光 / 9 四角 / 10 上下）× glowTheme（0 极光 / 1 霓虹 / 2 单色紫 / 3 雾蓝 / 4 冷白 / 5 紫蓝 / 6 蓝紫青绿），另有 glowPreset（0~3 对应四套一键风格，-1 表示自定义）。画法是 ADD 混合叠 12 层递窄的光（最外约 68px 雾面、最内 2px 灯芯），饱和度压到 0.52 上限，沿径向连续衰减，30fps。

**架构（v1.9.115 起）**：纯 Java 主干（30 个类，`MainActivity` 7000 行未动）+ 一个 4 KB 的 C++ 原生库（`app/src/main/cpp/glowcore.cpp` → `libglowcore.so`，一次 JNI 算完整条边的三点取色 + 呼吸包络）。v1.9.113 曾引入 Kotlin 层做过对照，实测只为 100 行代码的语法便利付出 0.57 MB 包体（整份 kotlin-stdlib，988 个类），v1.9.115 已撤掉改回 Java，逻辑与 JNI 出口一字不差，加载失败仍回退 JVM 实现。
- **开机自启链路**：`BootReceiver` 监听 `BOOT_COMPLETED` / `QUICKBOOT_POWERON` / `MY_PACKAGE_REPLACED` → 起 `BootService`（前台服务）→ 先挂 1px 临时悬浮窗拿「可见窗口」资格 → 再拉起目标应用 → 结束后移除。
- **字体**：v1.9.106 起不再内置字体，统一 `Typeface.SANS_SERIF`（粗体用 `Typeface.create(regular, BOLD)`），assets 只剩 `qr.html` / `qr.js`。
- **日志**：内存保留 300 行；落盘 5 MB 上限，`rotateIfNeeded()` 每次写入先按行裁到 1500 行，再按字节兜底。
- **配色**：背景 `#0F0F13`、侧栏 `#15151C`、卡片 `#1A1A22` / `#232330`、强调 `#8B5CF6`、渐变 `#7C3AED → #EC4899`；横屏与竖屏两套尺寸自适应（`Ui.portrait`）。

## 目录结构

```
app/src/main/java/com/chitu/bootmaster/
  MainActivity.java       全部页面 UI（侧栏 6 页：开机启动 / 内存清理 / 快捷应用 / 网络存储 / 运行日志 / 高级设置）
  BootReceiver.java       开机广播接收（BOOT_COMPLETED / QUICKBOOT_POWERON / MY_PACKAGE_REPLACED）
  BootService.java        开机流程执行体（前台服务 + 进度悬浮窗）
  ProgressOverlay.java    进度悬浮窗（可拖动）
  MemCleaner.java         内存清理（含跳过规则）
  Config.java             任务与参数持久化
  Logger.java             运行日志（内存 300 行 + 落盘 5 MB 上限）
  NetDriveActivity.java / LanzouDriveActivity.java / GuangyaDriveActivity.java   网盘模块
  Ui.java / Fonts.java / NavIcon.java / Dlg.java / ToggleView.java / SliderBar.java  界面组件
app/src/main/assets/      qr.html / qr.js（网盘扫码登录页）
dist/                     已签名安装包（当前版 + 上版对照）
docs/                     实测记录、截图、配置与脚本、原厂清单、版本清单、横幅图
```

## 资料索引（docs/）

| 目录 / 文件 | 内容 |
|---|---|
| `docs/测试记录/` | v1.9.106 双系统（安卓 12 / 安卓 15）实测记录，含日志原文与被拦截原因 |
| `docs/screenshots/v1.9.106/` | 14 张实测截图（主界面、内存清理、日志、授权弹窗、开机自启、14 步执行） |
| `docs/配置与脚本/` | 参数说明、默认配置、车机安装 / 触发 / 抓日志 / 卸载 / 看日志 五个 .bat、使用说明与调试报告 |
| `docs/原厂清单/` | 原厂系统提取的 APK 清单与 360 相关清单（只放文本，APK 不入库） |
| `docs/版本与安装包清单.md` | 历代 versionCode、文件大小、MD5、蓝奏云分享码（v1.9.98 → v1.9.150） |
| `docs/assets/` | 仓库头图 |

> 本地调试包 `D:\哈弗赤兔车机调试包` 里还有 101 个历史安装包（1.27 GB）、358 张截图（95 MB）和原厂系统 APK（89 MB）。这些超出 GitHub 仓库容量（单文件 100 MB / 仓库建议 1 GB 内），只在本地与网盘保存，仓库内保留「当前版 + 对照版 + 关键截图 + 全部文字资料」。

## License

个人调试用途，非开源分发：允许在自己的车上安装与修改，禁止商业销售 / 随车预装 / 去除作者标识后发布；介入车机系统有风险，使用者自行承担。详见 [`LICENSE`](LICENSE)。

## 更新日志

见 [`CHANGELOG.md`](CHANGELOG.md)（v1.9.98 → v1.9.150）。





