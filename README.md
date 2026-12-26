# YT Downloader

Saves videos as MP3 (up to 320 kbps, with cover, title and artist) or MP4 (up to 4K), with trimming.
Works with public videos on YouTube, Facebook, Instagram and TikTok.

| Part | Folder | What it does |
|---|---|---|
| Mac helper | `server.py` | Runs yt-dlp and ffmpeg. Listens on this computer only (`127.0.0.1:8765`). |
| Chrome extension | `extension/` | The panel on the page. Needs the helper. |
| Android app | `android/` | Stands alone. Opens from the Share menu, and can save WhatsApp statuses you have viewed. |

## Mac helper and extension

Needs [Homebrew](https://brew.sh) and Python 3.9 or newer.

```sh
git clone https://github.com/developer-adnan/yt-downloader.git ~/yt-helper
~/yt-helper/install.command
```

This installs yt-dlp and ffmpeg, starts the helper, and starts it again at every login. Run it again to update yt-dlp.

One step is left, which Chrome only lets you do yourself: on `chrome://extensions`, turn on **Developer mode**, choose **Load unpacked** and pick the `extension` folder.

To stop the helper and its start at login, run `~/yt-helper/uninstall.command`.

Files are saved in `~/Downloads/YT-Tool`.

## Android app

Needs Android 10 or newer. To build it you need JDK 21 and the Android SDK (platform 36), with `ANDROID_HOME` set.

```sh
cd android
./gradlew testDebugUnitTest assembleRelease
```

The APKs are in `android/app/build/outputs/apk/release`. `arm64-v8a` is for most phones, `armeabi-v7a` for old 32-bit ones. Release builds are signed with your local debug key.

Files are saved in `Music/YT-Tool`, `Movies/YT-Tool` and `Pictures/YT-Tool`. Tap Change next to "Save to" to pick another folder.

From version 1.2.0 the app looks for new GitHub releases by itself. Tap Update, then Install. Updates only install if they are signed with the same key as the installed app.

WhatsApp and WA Business each need folder access once, under Statuses. Dual Apps and work profile copies cannot be read.

## Known limits

- YouTube sometimes asks for a sign-in to prove you are not a bot, usually after many downloads. Wait, or use another network.
- The extension can use the YouTube account signed in to Chrome. This is off by default, has not been tested end to end, and may get the account limited or suspended.
- Private videos and videos that need a login do not work.

## Use

Download only videos you own or have permission to save. Downloading may be against a site's terms of service.
Not affiliated with YouTube, Facebook, Instagram, TikTok or WhatsApp.
