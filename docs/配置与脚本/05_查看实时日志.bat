@echo off
chcp 65001 >nul
setlocal
set "ADB=adb"
where adb >nul 2>nul || set "ADB=C:\Users\chuntian\AppData\Local\Android\Sdk\platform-tools\adb.exe"

echo 实时日志（Ctrl+C 退出）。只显示本应用的关键步骤。
echo 建议：先运行本脚本，再跑 02_触发一次开机流程.bat
echo.
"%ADB%" logcat -c
"%ADB%" logcat -s ChituBoot:I AndroidRuntime:E
pause
