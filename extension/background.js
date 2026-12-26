// Shows the panel as a floating rounded window over the page. Chrome's own popup window cannot have round corners.
chrome.action.onClicked.addListener(async (tab) => {
  try {
    await chrome.scripting.executeScript({ target: { tabId: tab.id }, func: togglePanel, args: [chrome.runtime.getURL("popup.html?panel")] });
  } catch {
    // Chrome's own pages (new tab, settings, web store) do not allow this: use the normal popup there.
    await chrome.action.setPopup({ tabId: tab.id, popup: "popup.html" });
    await chrome.action.openPopup().catch(() => {});
    await chrome.action.setPopup({ tabId: tab.id, popup: "" });
  }
});

// Runs inside the page, so it cannot use anything defined above.
function togglePanel(src) {
  const ID = "yt-downloader-panel";
  const open = document.getElementById(ID);
  if (open) return open.dispatchEvent(new Event("close-panel"));

  const frame = document.createElement("iframe");
  frame.id = ID;
  frame.src = src;
  frame.title = "YT Downloader";
  frame.allow = "clipboard-write";
  const set = (styles) => { for (const [k, v] of Object.entries(styles)) frame.style.setProperty(k, v, "important"); };
  set({
    all: "initial", position: "fixed", top: "14px", right: "18px", width: "360px", height: "0px", "max-height": "calc(100vh - 28px)",
    border: "0", "border-radius": "32px", "z-index": "2147483647", opacity: "0", transform: "translateY(-14px) scale(.96)", "transform-origin": "top right",
    "box-shadow": "0 0 0 1px rgba(255,255,255,.28), 0 24px 70px rgba(0,0,0,.45)",
    transition: matchMedia("(prefers-reduced-motion: reduce)").matches ? "none" : "opacity .18s, transform .28s cubic-bezier(.3,1.3,.5,1), height .2s",
  });
  const close = () => {
    removeEventListener("message", onMessage);
    removeEventListener("pointerdown", close, true);
    removeEventListener("keydown", onKey, true);
    set({ opacity: "0", transform: "translateY(-14px) scale(.96)" });
    setTimeout(() => frame.remove(), 180);
  };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  const onMessage = (e) => {
    if (e.source !== frame.contentWindow) return;
    if (e.data?.close) close();
    if (e.data?.height) set({ height: `${e.data.height}px`, opacity: "1", transform: "none" });
  };
  addEventListener("message", onMessage);
  addEventListener("pointerdown", close, true); // clicks inside the panel do not reach the page
  addEventListener("keydown", onKey, true);
  frame.addEventListener("close-panel", close);
  document.documentElement.append(frame);
}
