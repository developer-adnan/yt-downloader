#!/usr/bin/env python3
"""Local helper: receives download requests from the browser extension and runs yt-dlp + ffmpeg.
Listens only on 127.0.0.1:8765. Files are saved to ~/Downloads/YT-Tool.

POST /download  -> {"job": id}       starts a download in the background
GET  /jobs/<id> -> status, percent   polled by the popup
POST /info     {"url": ...}        title, length and cover
POST /reveal    {"job": id}          shows the finished file in Finder or File Explorer
"""
import base64
import errno
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

HOST, PORT = "127.0.0.1", 8765
WINDOWS = os.name == "nt"
# Started without a window on Windows, so yt-dlp must not open one either. Its output is always UTF-8.
RUN = {"text": True, "encoding": "utf-8", "errors": "replace",
       "creationflags": getattr(subprocess, "CREATE_NO_WINDOW", 0)}
OUT_DIR = os.path.expanduser("~/Downloads/YT-Tool")
YTDLP = shutil.which("yt-dlp") or "/opt/homebrew/bin/yt-dlp"
FFMPEG_DIR = os.path.dirname(shutil.which("ffmpeg") or "/opt/homebrew/bin/ffmpeg")
TIME_RE = re.compile(r"^\d{1,2}:\d{2}(:\d{2})?$")
# Facebook puts "9.9K views · 339 reactions | " in front of titles.
VIEWS = r"^[\d.,]+[KMB]? (views|reactions)[^|]{0,60}\| "
SITES = ("youtube.com", "youtu.be", "facebook.com", "fb.watch", "instagram.com", "tiktok.com")
JOBS = {}


def is_supported(url):
    parts = urlsplit(str(url))
    host = parts.hostname or ""
    return parts.scheme == "https" and any(host == s or host.endswith("." + s) for s in SITES)


def explain(error):
    """One readable line from yt-dlp's error."""
    low = error.lower()
    if "unable to obtain file audio codec" in low:
        return "This video has no sound, so there is no MP3 to make. Choose MP4."
    if "not a bot" in low:
        return "YouTube is asking this computer to prove it is not a bot. Try again later or on another network."
    if WINDOWS and ("cookie database" in low or "cookies database" in low or "decrypt" in low):
        return "Chrome on Windows does not let other programs read its sign-in. Turn the sign-in option off."
    if "could not find chrome cookies" in low or "operation not permitted" in low:
        return ("macOS is not letting the helper read Chrome's sign-in. In System Settings > Privacy & Security > "
                "Full Disk Access, turn on Terminal. Then run uninstall.command and start server.py from Terminal.")
    if "cookies database" in low or "decrypt" in low or "keychain" in low:
        return "Could not read the YouTube sign-in from Chrome. Allow the Mac password prompt and try again."
    if any(w in low for w in ("log in", "login", "logged-in", "cookies", "empty media response", "private")):
        return "This video is private or needs a login. Only public videos can be downloaded."
    if "ip address is blocked" in low:
        return "TikTok does not allow this video on your network or in your country."
    if "no video" in low:
        return "There is no video in this post."
    return re.sub(r"^ERROR:\s*(\[[^\]]+\]\s*)?([\w-]+:\s)?", "", error)[:200] or "Download failed"


def video_info(url):
    """Title, length and cover for sites the popup cannot read by itself."""
    proc = subprocess.run([YTDLP, "--encoding", "utf-8", "--no-playlist", "--playlist-items", "1", "--dump-json", url],
                          capture_output=True, timeout=60, **RUN)
    if proc.returncode or not proc.stdout.strip():
        errors = [l for l in proc.stderr.splitlines() if l.startswith("ERROR")]
        raise ValueError(explain(errors[-1] if errors else ""))
    data = json.loads(proc.stdout.splitlines()[0])
    cover = ""
    try:  # sent along as data, because these sites block their pictures on other pages
        request = urllib.request.Request(data["thumbnail"], headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(request, timeout=8) as res:
            kind = res.headers.get_content_type()
            if kind.startswith("image/"):
                cover = f"data:{kind};base64," + base64.b64encode(res.read(5_000_000)).decode()
    except Exception:
        pass
    seconds = data.get("duration")
    if not seconds and data.get("formats"):  # Instagram does not say; the file itself does
        probe = subprocess.run([os.path.join(FFMPEG_DIR, "ffprobe"), "-v", "error", "-show_entries", "format=duration",
                                "-of", "csv=p=0", data["formats"][-1]["url"]], capture_output=True, timeout=15, **RUN)
        seconds = float(probe.stdout) if re.fullmatch(r"[\d.]+\s*", probe.stdout) else 0
    title = re.sub(VIEWS, "", data.get("title") or "Video")
    return {"title": title, "duration": round(seconds or 0), "cover": cover}


def build_command(req):
    cmd = [YTDLP, "--encoding", "utf-8", "--no-playlist", "--playlist-items", "1",
           "--replace-in-metadata", "title", VIEWS, "", "--ffmpeg-location", FFMPEG_DIR,
           "--print", "after_move:FILE %(filepath)s",
           "--progress", "--newline",
           "--progress-template", "download:PROG %(info.vcodec)s %(progress._percent_str)s",
           "--progress-template", "postprocess:POST"]
    # Only when the user switched it on in the popup: answer YouTube's "sign in" with their own Chrome login.
    host = urlsplit(req["url"]).hostname or ""
    if req.get("signin") is True and host.endswith(("youtube.com", "youtu.be")):
        cmd += ["--cookies-from-browser", "chrome"]
    if req.get("format", "mp3") == "mp3":
        bitrate = min(int(req.get("bitrate", 320)), 320)
        tag = f"{bitrate}kbps"
        # TikTok lists the post's music track separately; the video itself has the sound people hear.
        source = "b/ba" if "tiktok.com/" in req["url"] else "ba/b"
        cmd += ["-f", source, "-x", "--audio-format", "mp3", "--audio-quality", f"{bitrate}K",
                # Cover picture, title and artist inside the file, for music players.
                "--parse-metadata", "%(title)s:%(meta_title)s", "--embed-metadata", "--embed-thumbnail", "--convert-thumbnails", "jpg"]
    else:
        height = int(req.get("height", 2160))  # 2160 = 4K, 1440, 1080, 720 ...
        tag = f"max{height}p"
        cmd += ["-f", "bv*+ba/b",
                # "res" is the shorter side, so upright videos get the right quality too.
                # At equal quality prefer H.264 + AAC, which every Mac and phone can play.
                "-S", f"res:{height},fps,vcodec:h264,acodec:aac", "--remux-video", "mp4", "--merge-output-format", "mp4"]
    start, end = req.get("start", ""), req.get("end", "")
    if start or end:
        if not (TIME_RE.match(start) and TIME_RE.match(end)):
            raise ValueError("Trim time is not valid")
        cmd += ["--download-sections", f"*{start}-{end}", "--force-keyframes-at-cuts"]
        tag += f" {start}-{end}".replace(":", ".")
    # Quality and trim go in the name, so a different choice never reuses an old file.
    cmd += ["-o", os.path.join(OUT_DIR, f"%(title).150B [%(id)s] {tag}.%(ext)s"), req["url"]]
    return cmd


def run_job(job, cmd, is_mp4):
    error = ""
    try:
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, **RUN)
        for line in proc.stdout:
            line = line.strip()
            if line.startswith("PROG "):
                match = re.search(r"(\S+)\s+([\d.]+)%", line)
                if match:
                    pct = float(match.group(2))
                    if is_mp4:  # the video stream comes first, then the much smaller audio
                        pct = 90 + pct * 0.1 if match.group(1) == "none" else pct * 0.9
                    job["percent"] = max(job["percent"] or 0, round(pct, 1))
            elif line.startswith("POST"):
                job["status"] = "converting"
            elif line.startswith("FILE "):
                job["file"] = line[5:]
            elif line.startswith("ERROR"):
                error = line
        if proc.wait() == 0 and job["file"]:
            job["name"] = os.path.basename(job["file"])
            job["status"] = "done"
            return
    except Exception as exc:
        error = str(exc)
    job["error"] = explain(error)
    job["status"] = "error"


def reveal(path):
    if WINDOWS:  # needs exactly this quoting, which a list of arguments would change
        subprocess.Popen(f'explorer /select,"{os.path.normpath(path)}"')
    else:
        subprocess.run(["open", "-R", path])


class Server(ThreadingHTTPServer):
    allow_reuse_address = not WINDOWS  # on Windows this would let two helpers share the port


class Handler(BaseHTTPRequestHandler):
    def log_request(self, code="-", size="-"):
        if self.command != "GET":  # the popup asks for progress twice a second
            super().log_request(code, size)

    def _json(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.startswith("/jobs/"):
            job = JOBS.get(self.path[len("/jobs/"):])
            return self._json(200, job) if job else self._json(404, {"error": "job not found"})
        self._json(200, {"status": "ok"})

    def do_POST(self):
        # Browsers always send Origin on POST: refuse ordinary websites, allow the extension.
        origin = self.headers.get("Origin", "")
        if origin and not origin.startswith("chrome-extension://"):
            return self._json(403, {"error": "origin not allowed"})
        try:
            req = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))))
            if self.path == "/reveal":
                job = JOBS.get(req.get("job"))
                if not job or not job["file"] or not os.path.exists(job["file"]):
                    return self._json(404, {"error": "File not found"})
                reveal(job["file"])
                return self._json(200, {"status": "ok"})
            if self.path not in ("/download", "/info"):
                return self._json(404, {"error": "not found"})
            if not is_supported(req.get("url")):
                return self._json(400, {"error": "Only YouTube, Facebook, Instagram and TikTok links work"})
            if self.path == "/info":
                return self._json(200, video_info(req["url"]))
            cmd = build_command(req)
            os.makedirs(OUT_DIR, exist_ok=True)
            job_id = uuid.uuid4().hex
            job = JOBS[job_id] = {"status": "downloading", "percent": None,
                                  "file": None, "name": None, "error": None}
            threading.Thread(target=run_job, args=(job, cmd, req.get("format") == "mp4"),
                             daemon=True).start()
            self._json(200, {"job": job_id})
        except Exception as exc:  # keep the server alive on bad input
            self._json(400, {"error": str(exc)})


if __name__ == "__main__":
    if sys.stdout is None or sys.stderr is None:  # pythonw has no window to print to
        sys.stdout = sys.stderr = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "helper.log"), "w",
                                       encoding="utf-8", buffering=1)
    try:
        server = Server((HOST, PORT), Handler)
        print(f"YT helper running on http://{HOST}:{PORT}  (saving to {OUT_DIR})", flush=True)
        server.serve_forever()
    except OSError as exc:
        if exc.errno not in (errno.EADDRINUSE, errno.EACCES):
            raise
        if WINDOWS:
            raise SystemExit("The helper is already running, or another program uses port 8765.")
        raise SystemExit("The helper is already running, there is nothing more to start.\n"
                         f"To restart it from here:  kill $(lsof -tiTCP:{PORT} -sTCP:LISTEN); python3 server.py")
