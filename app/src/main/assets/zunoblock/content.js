/* Zuno Shield - cosmetic filtering + relays the tab's blocked count to the app. */
"use strict";

const SELECTORS = [
  "ins.adsbygoogle", "[id^='google_ads_']", "[id^='div-gpt-ad']", "[class*='adsbygoogle']",
  "iframe[src*='doubleclick.net']", "iframe[src*='googlesyndication']", "iframe[id^='google_ads']",
  "[data-ad-slot]", "[data-ad-client]", "[data-google-query-id]", "[data-ad]", "[data-adunit]",
  ".ad-banner", ".ad-container", ".ad-slot", ".ad-wrapper", ".adsbox", ".adbox", ".ad-unit",
  ".advertisement", ".advert", ".sponsored-ad", ".banner-ad", ".top-ad", ".sidebar-ad",
  "#ad-banner", "#ad-container", "#ad_wrapper", "#adbox", "#advertisement", "#top-ad",
  ".taboola", "[id^='taboola-']", ".trc_related_container", ".OUTBRAIN", "[data-widget-id^='AR_']",
  "amp-ad", "amp-embed[type='taboola']", "amp-sticky-ad", ".mgid-widget", "[id^='mgid_']",
  ".revcontent", "[id^='rc-widget']", ".sticky-ad", ".adhesion-ad", ".ad-sticky"
];

let lastCount = -1;
function report(count) {
  if (count === lastCount) return;
  lastCount = count;
  browser.runtime.sendNativeMessage("zunoshield", { type: "blocked", count, url: location.href })
    .catch(() => {});
}

function injectCss() {
  const style = document.createElement("style");
  style.id = "zuno-shield";
  style.textContent = SELECTORS.join(",\n") + " { display: none !important; }";
  (document.head || document.documentElement).appendChild(style);
}

browser.runtime.sendMessage({ type: "hello", url: location.href }).then((state) => {
  if (!state) return;
  if (state.cosmetic) {
    if (document.documentElement) injectCss();
    else document.addEventListener("DOMContentLoaded", injectCss, { once: true });
  }
  pullRefreshEnabled = state.pullRefresh !== false;
  report(state.count);
}).catch(() => {});

/* Pull-to-refresh: a downward drag that starts at the very top (with nothing scrolled)
 * and ends past the threshold tells the app to reload the page. */
let pullRefreshEnabled = true;
let pullStartY = null;
const PULL_THRESHOLD = 160;
window.addEventListener("touchstart", (e) => {
  pullStartY = (e.touches.length === 1 && window.scrollY <= 0) ? e.touches[0].clientY : null;
}, { passive: true });
window.addEventListener("touchend", (e) => {
  const startY = pullStartY;
  pullStartY = null;
  if (!pullRefreshEnabled || startY === null || window.scrollY > 0) return;
  const dy = e.changedTouches[0].clientY - startY;
  if (dy > PULL_THRESHOLD) {
    browser.runtime.sendNativeMessage("zunoshield", { type: "pull-refresh", url: location.href }).catch(() => {});
  }
}, { passive: true });
window.addEventListener("touchcancel", () => { pullStartY = null; }, { passive: true });


/* Page theme color for the system status bar: the site's <meta name="theme-color"> when
 * present (media-matched), else the html/body background. Reported on load and whenever
 * a page swaps its meta at runtime. */
let lastTheme = undefined;
function normalizeColor(raw) {
  if (!raw) return null;
  const css = String(raw).trim().toLowerCase();
  const hex = /^#([0-9a-f]{3,8})$/.exec(css);
  if (hex) {
    let h = hex[1];
    if (h.length === 3 || h.length === 4) h = h.split("").map((c) => c + c).join("");
    if (h.length === 8) h = h.slice(0, 6);
    return h.length === 6 ? "#" + h : null;
  }
  const rgb = /^rgba?\(\s*(\d+)\D+(\d+)\D+(\d+)(?:\D+([\d.]+))?\)/.exec(css);
  if (rgb) {
    if (rgb[4] !== undefined && parseFloat(rgb[4]) < 0.05) return null;
    return "#" + [rgb[1], rgb[2], rgb[3]].map((n) => (+n).toString(16).padStart(2, "0")).join("");
  }
  try {
    const ctx = document.createElement("canvas").getContext("2d");
    ctx.fillStyle = "#000000";
    ctx.fillStyle = css;
    if (ctx.fillStyle !== "#000000") return normalizeColor(ctx.fillStyle);
  } catch (e) { /* fall through */ }
  return null;
}
function pageThemeColor() {
  const metas = document.querySelectorAll('meta[name="theme-color"]');
  for (const m of metas) {
    const media = m.getAttribute("media");
    if (media && !window.matchMedia(media).matches) continue;
    const hex = normalizeColor(m.getAttribute("content"));
    if (hex) return hex;
  }
  for (const el of [document.documentElement, document.body]) {
    if (!el) continue;
    const bg = normalizeColor(getComputedStyle(el).backgroundColor);
    if (bg) return bg;
  }
  return null;
}
function reportTheme(force) {
  let color = null;
  try { color = pageThemeColor(); } catch (e) { return; }
  // force: the app clears the tint on every page start, so load/pageshow (incl. back-forward
  // cache restores, where this script's state survives) must resend even an unchanged color.
  if (color === lastTheme && !force) return;
  lastTheme = color;
  browser.runtime.sendNativeMessage("zunoshield", { type: "theme", color, url: location.href }).catch(() => {});
}
// Coalesce DOM churn: SPAs mutate constantly, and each check runs getComputedStyle.
let themeTimer = 0;
function scheduleTheme() {
  if (themeTimer) return;
  themeTimer = setTimeout(() => { themeTimer = 0; reportTheme(false); }, 300);
}
reportTheme(false);
document.addEventListener("DOMContentLoaded", () => reportTheme(false), { once: true });
window.addEventListener("load", () => reportTheme(true), { once: true });
window.addEventListener("pageshow", (e) => { if (e.persisted) reportTheme(true); });
if (document.documentElement) {
  // Only what can change the result: <meta theme-color> swaps (head subtree) and
  // class/style flips on <html>/<body> (dark-mode toggles) — not every DOM mutation.
  const themeObserver = new MutationObserver(scheduleTheme);
  const watchRoot = (el) => themeObserver.observe(el, { attributes: true, attributeFilter: ["class", "style", "data-theme"] });
  watchRoot(document.documentElement);
  const watchHead = () => {
    if (document.head) themeObserver.observe(document.head, { subtree: true, childList: true, attributes: true, attributeFilter: ["content", "media"] });
    if (document.body) watchRoot(document.body);
  };
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", watchHead, { once: true });
  else watchHead();
}

browser.runtime.onMessage.addListener((msg) => {
  if (msg && msg.type === "count") report(msg.count);
  if (msg && msg.type === "pull-refresh-config") pullRefreshEnabled = !!msg.enabled;
});
