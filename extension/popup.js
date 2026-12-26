const $ = (id) => document.getElementById(id);
const picked = (name) => document.querySelector(`input[name=${name}]:checked`).value;
const HELPER = "http://127.0.0.1:8765";
const WINDOWS = navigator.userAgent.includes("Windows");
const START_CMD = WINDOWS ? "%USERPROFILE%\\yt-helper\\install-windows.bat" : "~/yt-helper/install.command";

let tabId, video, jobId = null, following = null, start = 0, end = 0;

const fmt = (s) => {
  const p = (n) => String(n).padStart(2, "0");
  return `${p(Math.floor(s / 3600))}:${p(Math.floor(s / 60) % 60)}:${p(s % 60)}`;
};
// Accepts 90, 1:30 or 00:01:30.
const parse = (text) => {
  if (!/^\d+(:\d{1,2}){0,2}$/.test(text.trim())) return null;
  return text.trim().split(":").reduce((total, n) => total * 60 + Number(n), 0);
};

async function api(path, body) {
  const res = await fetch(HELPER + path, body && {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error);
  return data;
}

// Runs inside the YouTube page, so it cannot use anything defined above.
function readPlayer() {
  const id = new URLSearchParams(location.search).get("v")
    || location.pathname.match(/^\/(?:shorts|live)\/([\w-]+)/)?.[1];
  if (!id) return null;
  const player = document.getElementById(location.pathname.startsWith("/shorts/") ? "shorts-player" : "movie_player");
  return {
    id,
    title: player?.getVideoData?.()?.title || document.title.replace(/ - YouTube$/, ""),
    duration: Math.floor(player?.getDuration?.() || 0),
    time: Math.floor(player?.getCurrentTime?.() || 0),
  };
}
async function fromPage() {
  try {
    const [r] = await chrome.scripting.executeScript({ target: { tabId }, world: "MAIN", func: readPlayer });
    return r.result;
  } catch {
    return null; // not a YouTube page
  }
}

const YOUTUBE = /(?:youtu\.be\/|youtube\.com\/(?:watch\?(?:\S*?&)?v=|shorts\/|live\/|embed\/))([\w-]{11})(?![\w-])/;
// Pages that hold one video; feeds and profiles do not match.
const OTHER_SITES = [
  /^https:\/\/(?:[\w-]+\.)?instagram\.com\/(?:[\w.]+\/)?(?:reels?|p|tv|share)\/[\w-]+/,
  /^https:\/\/(?:[\w-]+\.)?tiktok\.com\/(?:@[^/]+\/video\/\d+|t\/\w+)/,
  /^https:\/\/v[mt]\.tiktok\.com\/\w+/,
  /^https:\/\/fb\.watch\/[\w-]+/,
  /^https:\/\/(?:[\w-]+\.)?facebook\.com\/(?:reel\/\d+|share\/(?:[vrp]\/)?\w+|watch\/?\?(?:\S*&)?v=\d+|video\.php\?|[^/]+\/(?:videos|posts)\/|groups\/[^/]+\/(?:posts|permalink)\/|story\.php\?|permalink\.php\?)/,
];
// Finds the video in a link or in text around one: { id } for YouTube, { url } for the rest.
function findVideo(text) {
  const id = text?.match(YOUTUBE)?.[1];
  if (id) return { id, url: `https://www.youtube.com/watch?v=${id}` };
  const url = text?.match(/https:\/\/\S+/)?.[0];
  return url && OTHER_SITES.some((site) => site.test(url)) ? { url } : null;
}

// Everything except YouTube is looked up by the helper.
async function fromHelper(url) {
  return { ...(await api("/info", { url })), id: url, url, other: true, pasted: true };
}

// Title and length for a pasted link, read from YouTube without opening a tab.
async function fromLink(id) {
  const watch = `https://www.youtube.com/watch?v=${id}`;
  const get = (url) => fetch(url, { credentials: "omit", signal: AbortSignal.timeout(8000) });
  const [title, duration] = await Promise.all([
    get(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent(watch)}`).then((r) => r.json()).then((d) => d.title).catch(() => null),
    get(watch).then((r) => r.text()).then((t) => Number(t.match(/"lengthSeconds":"(\d+)"/)?.[1] || 0)).catch(() => 0),
  ]);
  return { id, url: watch, title: title || "YouTube video", duration, pasted: true };
}

function askLink(error = "") {
  showMessage("Paste a video link", "YouTube, Facebook, Instagram or TikTok. Or open the video and click this icon there.");
  $("linkForm").hidden = false;
  $("link").value = "";
  $("linkError").textContent = error;
  $("link").focus();
}
async function openLink(text = $("link").value) {
  const found = findVideo(text);
  if (!found) {
    $("linkError").textContent = "That is not a link to a video.";
    return;
  }
  $("linkError").textContent = "";
  $("linkGo").disabled = true;
  $("linkGoText").textContent = "Loading…";
  try {
    video = found.id ? await fromLink(found.id) : await fromHelper(found.url);
    showVideo();
  } catch (e) {
    if (e instanceof TypeError) needHelper(() => { askLink(); $("link").value = text; openLink(); });
    else $("linkError").textContent = e.message;
  } finally {
    $("linkGo").disabled = false;
    $("linkGoText").textContent = "Continue";
  }
}
function needHelper(retry) {
  showMessage("Start the helper", `Paste this in ${WINDOWS ? "Command Prompt" : "Terminal"} once. After that it starts by itself:`, START_CMD, "Copy and check again", async () => {
    await navigator.clipboard.writeText(START_CMD);
    $("msgBtn").textContent = "Copied. Click again once it is running";
    $("msgBtn").onclick = retry;
  });
}

function showMessage(title, text, code, button, onClick) {
  $("app").hidden = true;
  $("message").hidden = false;
  $("linkForm").hidden = true;
  $("msgTitle").textContent = title;
  $("msgText").textContent = text;
  $("msgCode").hidden = !code;
  $("msgCode").textContent = code || "";
  $("msgBtn").hidden = !button;
  $("msgBtn").textContent = button || "";
  $("msgBtn").onclick = onClick;
}

function setTrim(s, e) {
  const max = video.duration;
  start = Math.max(0, Math.min(s, max - 1));
  end = Math.min(max, Math.max(e, start + 1));
  $("rStart").value = start;
  $("rEnd").value = end;
  $("tStart").value = fmt(start);
  $("tEnd").value = fmt(end);
  $("sel").style.left = `${(start / max) * 100}%`;
  $("sel").style.right = `${100 - (end / max) * 100}%`;
  const full = start === 0 && end === max;
  $("clip").textContent = full ? "Full video" : `${fmt(end - start)} selected`;
  $("reset").hidden = full;
}

function refreshFormat() {
  const mp3 = picked("format") === "mp3";
  $("mp3opts").hidden = !mp3;
  $("mp4opts").hidden = mp3;
  if (!$("go").disabled) resetButton();
}
// MP3 has a constant bitrate, so its size is known before downloading.
function mp3Size() {
  if (picked("format") !== "mp3" || !(end > start)) return "";
  const mb = ((end - start) * picked("bitrate")) / 8000;
  return ` · ${mb < 10 ? mb.toFixed(1) : Math.round(mb)} MB`;
}
function resetButton() {
  $("go").disabled = false;
  $("go").className = "primary";
  $("goText").textContent = `Download ${picked("format").toUpperCase()}${mp3Size()}`;
  $("go").onclick = download;
}
function setStatus(text, kind = "") {
  $("status").textContent = text;
  $("status").className = kind;
}
function fail(text) {
  setStatus(text, "err");
  showSignin(/not a bot/.test(text));
  resetButton();
}

async function download() {
  const trimmed = video.duration > 0 && (start > 0 || end < video.duration);
  $("go").disabled = true;
  $("goText").textContent = "Starting…";
  setStatus("");
  try {
    const { job } = await api("/download", {
      url: video.url || `https://www.youtube.com/watch?v=${video.id}`,
      format: picked("format"),
      bitrate: picked("bitrate"),
      height: picked("height"),
      signin,
      start: trimmed ? fmt(start) : "",
      end: trimmed ? fmt(end) : "",
    });
    localStorage.setItem("job", JSON.stringify({ job, video: video.id }));
    follow(job);
  } catch (e) {
    fail(e instanceof TypeError ? "The helper is not running. Close and reopen this window to start it." : e.message);
  }
}

async function follow(job) {
  jobId = following = job;
  $("go").disabled = true;
  for (;;) {
    let state;
    try {
      state = await api(`/jobs/${job}`);
    } catch {
      if (following !== job) return;
      localStorage.removeItem("job");
      return fail("Lost contact with the helper. Try the download again.");
    }
    if (following !== job) return; // another video was opened meanwhile
    if (state.status === "error") {
      localStorage.removeItem("job");
      return fail(state.error.replace(/^ERROR:\s*(\[[^\]]+\]\s*)?([\w-]{11}:\s*)?/, ""));
    }
    if (state.status === "done") {
      setStatus("Saved in Downloads/YT-Tool", "ok");
      $("status").title = state.name;
      $("go").disabled = false;
      $("goText").textContent = WINDOWS ? "Show in folder" : "Show in Finder";
      $("go").onclick = () => api("/reveal", { job: jobId }).catch((e) => fail(e.message));
      return;
    }
    const known = state.status === "downloading" && state.percent !== null;
    $("go").className = known ? "primary" : "primary busy";
    $("fill").style.width = known ? `${state.percent}%` : "";
    $("goText").textContent = state.status === "converting" ? "Converting…"
      : known ? `Downloading ${Math.round(state.percent)}%` : "Downloading…";
    setStatus("You can close this. The download continues.");
    await new Promise((r) => setTimeout(r, 500));
  }
}

function showArt() {
  const art = (name) => `https://i.ytimg.com/vi/${video.id}/${name}.jpg`;
  const cover = $("cover");
  if (video.other) {
    cover.onload = cover.onerror = null;
    cover.hidden = !video.cover;
    cover.src = video.cover;
    const image = video.cover ? `url("${video.cover}")` : "";
    $("backdrop").firstElementChild.style.backgroundImage = image;
    document.querySelectorAll("#strip div").forEach((el) => { el.style.backgroundImage = image; });
    return;
  }
  cover.hidden = false;
  // Older videos have no large cover; YouTube then sends a 120px placeholder.
  const fallback = () => { cover.onload = cover.onerror = null; cover.src = art("hqdefault"); };
  cover.onload = () => { if (cover.naturalWidth <= 120) fallback(); };
  cover.onerror = fallback;
  cover.src = art("maxresdefault");
  $("backdrop").firstElementChild.style.backgroundImage = `url("${art("mqdefault")}")`;
  // Real frames YouTube takes from about 1/4, 1/2 and 3/4 of the way through.
  document.querySelectorAll("#strip div").forEach((el, i) => { el.style.backgroundImage = `url("${art(`mq${i + 1}`)}")`; });
}

async function init() {
  signin = Boolean((await chrome.storage?.local.get("signin"))?.signin);
  showSignin(false); // on every screen, so it can always be turned off
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  tabId = tab.id;
  video = await fromPage();
  if (video) return showVideo();
  askLink();
  // The open page is a Facebook, Instagram or TikTok video: load it straight away.
  if (findVideo(tab.url)) openLink(tab.url);
}

async function showVideo() {
  try {
    await api("/");
  } catch {
    return needHelper(showVideo);
  }
  await loadChoices();
  showSignin(false);
  $("message").hidden = true;
  $("app").hidden = false;
  // A pasted video is not playing anywhere, so it has no current time.
  $("nowStart").hidden = $("nowEnd").hidden = Boolean(video.pasted);
  $("otherLink").hidden = !video.pasted;
  setStatus("");
  $("title").textContent = video.title;
  showArt();
  $("length").textContent = video.duration ? fmt(video.duration) : "";
  $("trim").hidden = video.duration < 2; // live streams have no fixed length
  if (video.duration >= 2) {
    $("rStart").max = $("rEnd").max = video.duration;
    setTrim(0, video.duration);
  }
  $("go").disabled = false;
  refreshFormat();
  const last = JSON.parse(localStorage.getItem("job") || "null");
  if (last?.video === video.id) {
    const state = await api(`/jobs/${last.job}`).catch(() => null);
    if (state && state.status !== "error") follow(last.job);
  }
}

// Optional: download with the YouTube account that is signed in to Chrome. Off until the user turns it on.
let signin = false;
function showSignin(blocked) {
  // Chrome on Windows does not let other programs read its sign-in.
  $("signin").hidden = !signin && !(!WINDOWS && blocked && !video?.other);
  $("signinText").textContent = signin
    ? "Downloads use the YouTube account signed in to Chrome."
    : "You can download with the YouTube account signed in to Chrome. YouTube may limit or suspend accounts used this way, so a spare account is safer. Your Mac will ask for its password so the helper can read Chrome's cookies.";
  $("signinBtn").textContent = signin ? "Turn off" : "Use my YouTube sign-in";
}
$("signinBtn").addEventListener("click", () => {
  signin = !signin;
  chrome.storage?.local.set({ signin });
  showSignin(false);
  changed();
});

// Each site remembers its own last format and quality. A site used for the first time starts at MP3 320.
const siteOf = (url) => /instagram|tiktok|facebook|fb\.watch/.exec(new URL(url).hostname)?.[0].replace("fb.watch", "facebook") || "youtube";
const CHOICES = { format: "mp3", bitrate: "320", height: "1080" };
async function loadChoices() {
  const site = siteOf(video.url || "https://www.youtube.com");
  const saved = { ...CHOICES, ...(await chrome.storage?.local.get(site))?.[site] };
  for (const name of Object.keys(CHOICES)) {
    const option = document.querySelector(`input[name=${name}][value="${saved[name]}"]`);
    if (option) option.checked = true;
  }
}
function saveChoices() {
  const site = siteOf(video.url || "https://www.youtube.com");
  chrome.storage?.local.set({ [site]: Object.fromEntries(Object.keys(CHOICES).map((name) => [name, picked(name)])) });
}

// Changing any choice after a finished download brings the Download button back.
function changed() {
  if (!$("go").disabled) { setStatus(""); resetButton(); }
}
document.querySelectorAll("input[type=radio]").forEach((el) => el.addEventListener("change", () => { refreshFormat(); changed(); saveChoices(); }));
$("rStart").addEventListener("input", () => { setTrim(Math.min(+$("rStart").value, end - 1), end); changed(); });
$("rEnd").addEventListener("input", () => { setTrim(start, Math.max(+$("rEnd").value, start + 1)); changed(); });
$("tStart").addEventListener("change", () => { setTrim(Math.min(parse($("tStart").value) ?? start, end - 1), end); changed(); });
$("tEnd").addEventListener("change", () => { setTrim(start, parse($("tEnd").value) ?? end); changed(); });
$("reset").addEventListener("click", () => { setTrim(0, video.duration); changed(); });
$("nowStart").addEventListener("click", async () => { const p = await fromPage(); if (p) { setTrim(p.time, end > p.time ? end : video.duration); changed(); } });
$("nowEnd").addEventListener("click", async () => { const p = await fromPage(); if (p) { setTrim(start < p.time ? start : 0, p.time); changed(); } });
$("linkForm").addEventListener("submit", (e) => { e.preventDefault(); openLink(); });
// Pasting a valid link is enough, no second click needed.
$("link").addEventListener("paste", () => setTimeout(() => { if (findVideo($("link").value)) openLink(); }));
$("otherLink").addEventListener("click", () => { following = null; askLink(); });

// Inside the floating panel: tell the page how tall to make it, and let Escape close it.
if (location.search === "?panel") {
  const report = () => parent.postMessage({ height: Math.ceil(document.body.getBoundingClientRect().height) }, "*");
  new ResizeObserver(report).observe(document.body);
  addEventListener("keydown", (e) => { if (e.key === "Escape") parent.postMessage({ close: true }, "*"); });
}

init();
