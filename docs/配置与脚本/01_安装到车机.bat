@echo off
chcp 65001 >nul
setlocal
set "PKG=%~dp0"
set "ADB=adb"
where adb >nul 2>nul || set "ADB=C:\Users\chuntian\AppData\Local\Android\Sdk\platform-tools\adb.exe"

echo ==========================================
echo   赤兔启航 - 安装到车机
echo ==========================================
echo.
"%ADB%" devices
echo.
echo 请确认上面列出的设备是车机（USB 连接或 adb connect 的无线设备）。
echo 若出现多个设备，安装时会提示需要 -s 指定设备序列号。
echo.
pause

"%ADB%" install -r "%PKG%..\01_安装包\赤兔启航_v1.2.0_x86车机版.apk"
echo.
echo 安装完成。接下来：
echo   1) 在车机桌面找到「赤兔启航」并打开
echo   2) 打开「开机自启」总开关，勾选要随机启动的应用
echo   3) 回到「总控台」点「模拟开机启动」验证一遍
echo   4) 打开悬浮窗权限、电池优化白名单（关于页有快捷按钮）
echo.
pause
