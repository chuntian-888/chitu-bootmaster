# 赤兔自启（Chitu BootMaster）

哈弗赤兔（12.3 寸横屏 / x86 32 位）车机用的开机自启 + 后台管理工具。纯原生 Android，无第三方依赖，release 包约 0.4 MB。

- 包名：`com.chitu.bootmaster`
- 架构：x86 32 位（`armeabi-v7a` 之外的模拟器/车机 x86 环境）
- minSdk 21 / targetSdk 26 / compileSdk 33
- 当前版本：**v1.9.106（versionCode 117）**

## 功能

- **开机启动**：多套任务编排，每套可编排「等几秒 → 拉应用 → 等几秒 → 回桌面」，支持拖拽调序、单步延时、失败重试。
- **打开软件自动执行**：进应用即跑一遍指定任务（60 秒内不重复），方便不用重启车机就验证编排。
- **内存清理**：一键清后台 + 开机自动清理；自带跳过规则（桌面、前台、输入法、系统常驻、本应用、开机启动项）。
- **快捷应用**：绑定常用应用卡片，点击直达；另含原厂界面一键直达（图库/环视、行车记录仪、车辆设置、工程模式）。
- **网络存储**：蓝奏云 / 139 / 123 / 夸克等网盘登录与目录浏览，文件直接下到 `内部存储/Download`；带任务中心与下载进度。
- **运行日志**：时间线记录每次拉起过程；落盘 `boot_log.txt` 上限 5 MB，超了自动清理只留最近 1500 行。
- **高级设置**：开机等待、启动间隔、失败重试、去重窗口等参数；权限自检（悬浮窗、电池优化白名单、通知、开机自启）。
- 进度悬浮窗（可拖动）在试跑、自动执行、开机流程三种触发下都会出现；开机流程会先挂 1px 临时悬浮窗绕过后台启动限制。

## 构建

```bash
# 需要 JDK 17 与 Android SDK（compileSdk 33、build-tools 33.0.1）
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk（未签名，需 zipalign + apksigner 自行签名）
```

`local.properties` 存放本机 SDK 路径，已被 `.gitignore` 排除，构建前自行创建：

```
sdk.dir=/path/to/Android/Sdk
```

## 安装

`dist/chitu_v1.9.106.apk` 为已签名安装包（debug 证书签名，仅供车机调试）：

```bash
adb install -r -t chitu_v1.9.106.apk
```

真车装好后需要在车机设置里把「赤兔自启」加入**自启动 / 后台运行白名单**，否则系统会拦掉开机广播（应用内「高级设置 → 权限自检」会显示「开机自启 未开启」）。

## 目录

```
app/src/main/java/com/chitu/bootmaster/
  MainActivity.java      全部页面 UI（侧栏 6 页：开机启动/内存清理/快捷应用/网络存储/运行日志/高级设置）
  BootReceiver.java      开机广播接收（BOOT_COMPLETED / QUICKBOOT_POWERON / MY_PACKAGE_REPLACED）
  BootService.java       开机启动流程执行体（前台服务 + 进度悬浮窗）
  ProgressOverlay.java   进度悬浮窗
  MemCleaner.java        内存清理
  Config.java            任务与参数持久化
  Logger.java            运行日志（内存 300 行 + 落盘 5MB 上限）
  Ui.java / Fonts.java / NavIcon.java / Dlg.java / ToggleView.java / SliderBar.java   界面组件
  NetDriveActivity.java / LanzouDriveActivity.java / GuangyaDriveActivity.java        网盘模块
```

## 版本记录

见 `CHANGELOG.md`。
