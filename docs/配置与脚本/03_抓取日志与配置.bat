@echo off
chcp 65001 >nul
setlocal
set "PKG=%~dp0"
set "ADB=adb"
where adb >nul 2>nul || set "ADB=C:\Users\chuntian\AppData\Local\Android\Sdk\platform-tools\adb.exe"

echo ==========================================
echo   赤兔启航 - 抓取车机日志与配置
echo ==========================================
if not exist "%PKG%..\05_日志" mkdir "%PKG%..\05_日志"

"%ADB%" shell mkdir -p /sdcard/Android/data/com.chitu.bootmaster/files
"%ADB%" pull /sdcard/Android/data/com.chitu.bootmaster/files/ "%PKG%..\05_日志\车机导出\"
echo.
echo 日志已保存到：05_日志\车机导出\
echo （boot_log.txt 是运行日志，config_backup.json 是参数备份）
echo.
pause
