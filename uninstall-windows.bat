@echo off
rem Stops the helper and its start at login. Downloads, Python, yt-dlp and ffmpeg stay.
setlocal
set "HERE=%~dp0"
powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -like 'python*' -and $_.CommandLine -and $_.CommandLine.Contains($env:HERE + 'server.py') } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
del "%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\YT Downloader helper.lnk" 2>nul
echo The helper is stopped. To remove the extension, open chrome://extensions and press Remove.
pause
