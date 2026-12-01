@echo off
chcp 65001 >nul
setlocal
set "ADB=adb"
where adb >nul 2>nul || set "ADB=C:\Users\chuntian\AppData\Local\Android\Sdk\platform-tools\adb.exe"

echo 即将卸载「赤兔启航」(com.chitu.bootmaster)，配置与日志会一起清除。
pause
"%ADB%" uninstall com.chitu.bootmaster
pause
