#!/bin/bash
# Stops the helper and its start at login. Your downloads, yt-dlp and ffmpeg stay.
LABEL="app.ytdownloader.helper"
launchctl bootout "gui/$UID/$LABEL" 2>/dev/null
rm -f "$HOME/Library/LaunchAgents/$LABEL.plist"
echo "The helper is stopped and no longer starts at login."
echo "To remove the extension, open chrome://extensions and press Remove."
