@echo off
rem Sets up everything on Windows: tools, the helper, and starting it at every login. Safe to run again.
setlocal
set "HERE=%~dp0"
cd /d "%HERE%"

where winget >nul 2>nul
if errorlevel 1 (
  echo winget is missing. Install "App Installer" from the Microsoft Store, then run this again.
  pause
  exit /b 1
)

echo 1/3  Checking Python, yt-dlp and ffmpeg
winget install -e --id Python.Python.3.13 --accept-source-agreements --accept-package-agreements
winget install -e --id yt-dlp.yt-dlp --accept-source-agreements --accept-package-agreements

rem This window still has the old PATH. Read the new one.
for /f "usebackq delims=" %%P in (`powershell -NoProfile -Command "[Environment]::GetEnvironmentVariable('Path','User') + ';' + [Environment]::GetEnvironmentVariable('Path','Machine')"`) do set "PATH=%%P;%PATH%"

where ffmpeg >nul 2>nul
if errorlevel 1 winget install -e --id Gyan.FFmpeg --accept-source-agreements --accept-package-agreements
where yt-dlp >nul 2>nul
if errorlevel 1 goto restart

set "PYW="
for /f "usebackq delims=" %%P in (`py -3 -c "import os, sys; print(os.path.join(os.path.dirname(sys.executable), 'pythonw.exe'))"`) do set "PYW=%%P"
if not defined PYW goto restart
if not exist "%PYW%" goto restart

echo 2/3  Starting the helper, now and at every login
powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -like 'python*' -and $_.CommandLine -and $_.CommandLine.Contains($env:HERE + 'server.py') } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
powershell -NoProfile -Command "$s = (New-Object -ComObject WScript.Shell).CreateShortcut([Environment]::GetFolderPath('Startup') + '\YT Downloader helper.lnk'); $s.TargetPath = $env:PYW; $s.Arguments = '-B ' + [char]34 + $env:HERE + 'server.py' + [char]34; $s.WorkingDirectory = $env:HERE; $s.Save()"
start "" "%PYW%" -B "%HERE%server.py"
curl -fs --retry 15 --retry-delay 1 --retry-connrefused http://127.0.0.1:8765/ >nul
if errorlevel 1 (
  echo The helper did not start. Details may be in "%HERE%helper.log"
  pause
  exit /b 1
)

echo 3/3  Extension
echo The helper is running and will start by itself from now on.
echo.
echo One step is left, which Chrome only lets you do yourself:
echo   Open chrome://extensions, turn on Developer mode, press Load unpacked and choose:
echo   %HERE%extension
start "" explorer "%HERE%extension"
pause
exit /b 0

:restart
echo The tools were installed, but Windows does not see them yet. Restart the computer and run this again.
pause
exit /b 1
