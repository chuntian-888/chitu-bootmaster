@echo off
chcp 65001 >nul
setlocal
set "ADB=adb"
where adb >nul 2>nul || set "ADB=C:\Users\chuntian\AppData\Local\Android\Sdk\platform-tools\adb.exe"

echo ==========================================
echo   赤兔启航 - 触发一次开机启动流程
echo ==========================================
echo.
echo 说明：不需要真的重启车机，这个命令会让程序以为"刚开机"，
echo       按当前配置完整跑一遍启动流程（含开机等待时间）。
echo.
"%ADB%" shell am broadcast -a com.chitu.bootmaster.TRIGGER -p com.chitu.bootmaster
echo.
echo 已发送。等流程跑完后，打开应用「运行日志」页看每一步结果。
echo 建议同时打开本目录的 05_查看实时日志.bat 观察过程。
echo.
pause
