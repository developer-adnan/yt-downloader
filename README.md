<div align="center">

<img src="docs/hero.png" alt="YT Downloader on Android: the downloads list, the trim popup and saved statuses" width="100%">

<br><br>

[![Download for Android](https://img.shields.io/badge/Download_for_Android-E0101F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/developer-adnan/yt-downloader/releases/latest/download/YT-Downloader.apk) [![Mac guide](https://img.shields.io/badge/Mac_guide-0071E3?style=for-the-badge&logo=apple&logoColor=white)](#mac) [![Windows guide](https://img.shields.io/badge/Windows_guide-5A45C4?style=for-the-badge)](#windows)

[![Latest version](https://img.shields.io/github/v/release/developer-adnan/yt-downloader?label=version&color=0071E3)](https://github.com/developer-adnan/yt-downloader/releases/latest)

Save public videos from **YouTube, Facebook, Instagram and TikTok** as MP3 or MP4.

</div>

## Features

| Feature | What you get |
|---|---|
| 🎵 **MP3** | Up to 320 kbps, with cover picture, title and artist inside the file |
| 🎬 **MP4** | Up to 4K, when the video has it |
| ✂️ **Trim** | Keep only the part you want |
| 💾 **Remembers** | Your last format and quality, for each site |
| 🌗 **Light and dark** | Follows your phone or computer |
| 💬 **WhatsApp statuses** | WhatsApp and WA Business, Android only |

## Which one do I need?

| You have | Install |
|---|---|
| Android phone | [The Android app](#android). It needs nothing else. |
| Mac | [The Mac helper and the Chrome extension](#mac) |
| Windows PC | [The Windows helper and the Chrome extension](#windows) |

On a computer, the extension is the panel you see. The helper runs in the background and does the downloading. It only accepts requests from the same computer.

---

## Android

Needs Android 10 or newer.

1. On the phone, download **[YT-Downloader.apk](https://github.com/developer-adnan/yt-downloader/releases/latest/download/YT-Downloader.apk)**.
2. Open the file. If Android asks, allow installing from this source.
3. In YouTube, Facebook, Instagram or TikTok, tap **Share** on a video and choose **YT Downloader**.

The app tells you when a new version is out. Tap **Update**, then **Install**.

<details>
<summary><b>It says "App not installed"</b></summary>

<br>

1. Try the [32-bit file](https://github.com/developer-adnan/yt-downloader/releases/latest/download/YT-Downloader-old-phones-32bit.apk). Some low-cost phones need it.
2. Check that the phone has Android 10 or newer, and about 500 MB free.
3. If YT Downloader is already on the phone, uninstall it first. This clears the list in the app; saved files stay.

</details>

<details>
<summary><b>Saving WhatsApp statuses</b></summary>

<br>

1. View the status in WhatsApp first. Only then is the file on your phone.
2. In YT Downloader, open **Statuses** and pick WhatsApp or WA Business.
3. The first time, tap **Choose folder**, **Use this folder**, then **Allow**. Each of the two needs this once.

Copies made with Dual Apps or a work profile cannot be read, because Android keeps them apart.

</details>

---

## Mac

Needs [Homebrew](https://brew.sh) and Google Chrome.

**1. Install the helper.** Paste this in Terminal:

```sh
git clone https://github.com/developer-adnan/yt-downloader.git ~/yt-helper
~/yt-helper/install.command
```

It installs yt-dlp and ffmpeg, starts the helper, and starts it again at every login.

**2. [Add the extension to Chrome](#add-the-extension-to-chrome).**

To remove the helper, run `~/yt-helper/uninstall.command`.

---

## Windows

Needs Windows 10 or 11 and Google Chrome.

> [!NOTE]
> Windows support is new and has not been tested on a real Windows PC yet. If a step fails, please [open an issue](https://github.com/developer-adnan/yt-downloader/issues) with the message you see.

**1. Get the files.** [Download the ZIP](https://github.com/developer-adnan/yt-downloader/archive/refs/heads/main.zip) and extract it. Rename the folder inside from `yt-downloader-main` to `yt-helper`, and move it into your user folder, so you have `C:\Users\YourName\yt-helper`.

**2. Install the helper.** Double-click **`install-windows.bat`** in that folder. If Windows shows "Windows protected your PC", choose **More info**, then **Run anyway**.

It installs Python, yt-dlp and ffmpeg, starts the helper, and starts it again at every login. If it asks you to restart the computer, do that and run it once more.

**3. [Add the extension to Chrome](#add-the-extension-to-chrome).**

To remove the helper, run `uninstall-windows.bat`.

---

## Add the extension to Chrome

The same on Mac and Windows. Chrome only lets you do this yourself.

1. Open `chrome://extensions`.
2. Turn on **Developer mode**, at the top right.
3. Press **Load unpacked** and choose the `extension` folder inside `yt-helper`.
4. Press the puzzle icon in the toolbar and pin **YT Downloader**.

Then open a video and press the YT Downloader icon. On any other page, you can paste a link instead.

Keep the `yt-helper` folder where it is. The helper and the extension both run from it.

---

## Where files go

| Device | Folder |
|---|---|
| Android | `Music/YT-Tool`, `Movies/YT-Tool` and `Pictures/YT-Tool`. Tap **Change** next to "Save to" to pick another. |
| Mac and Windows | `YT-Tool` inside your Downloads folder |

## When something does not work

| Problem | What to do |
|---|---|
| YouTube asks to prove you are not a bot | Wait a while or use another network. This often follows many downloads. |
| The extension says "Start the helper" | Run the installer again. |
| Downloads from a site stopped working | Mac and Windows: run the installer again to update yt-dlp. Android: tap **Update engine** at the bottom of Downloads. |
| "Private or needs a login" | Only public videos can be downloaded. |

The Mac extension can also use the YouTube account signed in to Chrome. This is off by default, has not been tested end to end, and may get the account limited or suspended.

<details>
<summary><b>For developers</b></summary>

<br>

| Path | What it is |
|---|---|
| `server.py` | The helper. Runs yt-dlp and ffmpeg, listens on `127.0.0.1:8765` |
| `extension/` | Chrome extension, Manifest V3 |
| `android/` | Android app, Kotlin and Compose |

To build the Android app you need JDK 21 and the Android SDK (platform 36), with `ANDROID_HOME` set:

```sh
cd android
./gradlew testDebugUnitTest assembleRelease
```

The APKs are in `android/app/build/outputs/apk/release`. Release builds are signed with your local debug key, and an update only installs over an app signed with the same key.

</details>

---

<div align="center">
Download only videos you own or have permission to save. Downloading may be against a site's terms of service.

Not affiliated with YouTube, Facebook, Instagram, TikTok or WhatsApp.

Screenshots show sample content: open movies by the Blender Foundation (CC BY) and a NASA video.

</div>
