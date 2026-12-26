#!/bin/bash
# Sets up everything on a Mac: tools, the helper, and starting it at every login. Safe to run again.
set -euo pipefail
cd "$(dirname "$0")"
DIR="$PWD"
LABEL="app.ytdownloader.helper"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
LOG="$HOME/Library/Logs/yt-helper.log"
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"

command -v brew >/dev/null || { echo "Homebrew is missing. Install it from https://brew.sh, then run this again."; exit 1; }
python3 -c 'import sys; sys.exit(sys.version_info < (3, 9))' 2>/dev/null || { echo "Python 3.9 or newer is missing. Run: xcode-select --install"; exit 1; }

echo "1/3  Checking yt-dlp and ffmpeg"
brew install --quiet yt-dlp   # also updates it, because YouTube changes often
command -v ffmpeg >/dev/null || brew install --quiet ffmpeg

echo "2/3  Starting the helper, now and at every login"
launchctl bootout "gui/$UID/$LABEL" 2>/dev/null || true
# A copy started by hand would keep the port busy.
for pid in $(lsof -tiTCP:8765 -sTCP:LISTEN || true); do
  case "$(ps -o command= -p "$pid")" in *server.py*) kill "$pid" ;; *) echo "Another program is using port 8765 (process $pid)."; exit 1 ;; esac
done
mkdir -p "$HOME/Library/LaunchAgents" "$HOME/Library/Logs"
python3 - "$PLIST" "$LABEL" "$DIR" "$LOG" "$(command -v python3)" <<'PY'
import plistlib, sys
path, label, folder, log, python = sys.argv[1:]
with open(path, "wb") as f:
    plistlib.dump({
        "Label": label,
        "ProgramArguments": [python, "-B", folder + "/server.py"],
        "WorkingDirectory": folder,
        "EnvironmentVariables": {"PATH": "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"},
        "RunAtLoad": True,
        "KeepAlive": True,
        "StandardOutPath": log,
        "StandardErrorPath": log,
    }, f)
PY
# macOS needs a moment to finish removing the old copy.
for _ in 1 2 3 4 5; do launchctl bootstrap "gui/$UID" "$PLIST" 2>/dev/null && break; sleep 1; done
for _ in $(seq 20); do curl -fs http://127.0.0.1:8765/ >/dev/null && ok=1 && break; sleep .5; done
[ "${ok:-}" ] || { echo "The helper did not start. Details: $LOG"; exit 1; }

echo "3/3  Extension"
echo "The helper is running and will start by itself from now on."
if [ "${1:-}" != "--quiet" ]; then
  echo
  echo "One step is left, which Chrome only lets you do yourself:"
  echo "  Turn on Developer mode, press Load unpacked and choose:  $DIR/extension"
  echo "  Already added? Press the reload arrow on its card."
  open -a "Google Chrome" "chrome://extensions" 2>/dev/null || true
  open -R "$DIR/extension"
fi
