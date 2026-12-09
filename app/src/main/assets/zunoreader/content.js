/* Zuno Reader - extracts the article body of a page and swaps it in as a clean,
 * simplified reading view. Communicates with the app over a per-tab native port:
 * the app posts {type:"toggle"}, this script replies {type:"available"|"state"}. */
"use strict";

const BAD_CLASS = /(nav|menu|footer|header|sidebar|comment|share|social|related|recommend|promo|advert|cookie|banner|popup|breadcrumb|pagination)/i;
const REMOVE_TAGS = "script, style, noscript, iframe, svg, video, audio, form, button, nav, header, footer, aside, select, textarea";

let active = false;
let saved = null; // { html, scrollY, title }

function textOf(node) {
  return (node && node.textContent ? node.textContent : "").replace(/\s+/g, " ").trim();
}

function linkTextLength(el) {
  let n = 0;
  el.querySelectorAll("a").forEach((a) => { n += textOf(a).length; });
  return n;
}

function classAndId(el) {
  const cls = typeof el.className === "string" ? el.className : "";
  return cls + " " + (el.id || "");
}

function scoreElement(el) {
  const text = textOf(el);
  if (text.length < 200) return -1;
  const linkDensity = linkTextLength(el) / Math.max(1, text.length);
  const commas = (text.match(/,/g) || []).length;
  const sentences = (text.match(/[.!?]\s/g) || []).length;
  let score = text.length * (1 - linkDensity) + commas * 8 + sentences * 12;
  if (BAD_CLASS.test(classAndId(el))) score *= 0.25;
  return score;
}

/** Finds the best article container in a clone of the document. Returns {title, html} or null. */
function extractArticle() {
  const doc = document.cloneNode(true);
  doc.querySelectorAll(REMOVE_TAGS).forEach((n) => n.remove());

  let best = null;
  let bestScore = 0;
  doc.querySelectorAll("article, section, main, div").forEach((el) => {
    const s = scoreElement(el);
    if (s > bestScore) { bestScore = s; best = el; }
  });
  if (!best || bestScore < 600) return null;

  // Keep only readable blocks (paragraphs, headings, quotes, lists, figures), dropping
  // leftover link lists and tiny fragments.
  const keep = [];
  best.querySelectorAll("p, h1, h2, h3, h4, blockquote, pre, li, figure").forEach((el) => {
    const t = textOf(el);
    if (el.tagName === "LI") {
      if (t.length >= 20) keep.push(el);
    } else if (el.tagName === "FIGURE") {
      if (el.querySelector("img")) keep.push(el);
    } else if (t.length >= 40 || /^H[1-4]$/.test(el.tagName)) {
      keep.push(el);
    }
  });
  if (!keep.length) {
    keep.push(best);
  }
  const titleEl = doc.querySelector("article h1, h1");
  const title = textOf(titleEl) || textOf(document.title) || location.hostname;
  const html = keep.map((el) => el.outerHTML).join("\n");
  return { title, html, score: bestScore };
}

const READER_CSS = `
#zuno-reader { color-scheme: light dark; max-width: 700px; margin: 0 auto; padding: 28px 22px 64px;
  font-family: Georgia, 'Times New Roman', serif; font-size: 19px; line-height: 1.65; }
#zuno-reader h1 { font-size: 1.55em; line-height: 1.25; margin: 0 0 0.5em; }
#zuno-reader .zuno-reader-source { font-family: sans-serif; font-size: 0.72em; opacity: 0.65; margin: 0 0 1.6em; }
#zuno-reader p { margin: 0 0 1.1em; }
#zuno-reader img { max-width: 100%; height: auto; }
#zuno-reader a { color: inherit; text-decoration: underline; }
#zuno-reader blockquote { margin: 0 0 1.1em; padding-left: 1em; border-left: 3px solid currentColor; opacity: 0.85; }
#zuno-reader pre { white-space: pre-wrap; font-size: 0.82em; overflow-x: auto; }
#zuno-reader { background: #ffffff; color: #1a1a1a; }
@media (prefers-color-scheme: dark) { #zuno-reader { background: #16161a; color: #e8e6e3; } }
`;

function enterReader() {
  const article = extractArticle();
  if (!article) return false;
  saved = {
    html: document.body ? document.body.innerHTML : "",
    scrollY: window.scrollY,
    title: document.title,
  };
  const style = document.createElement("style");
  style.id = "zuno-reader-style";
  style.textContent = READER_CSS;
  (document.head || document.documentElement).appendChild(style);
  document.body.innerHTML = "";
  const wrap = document.createElement("div");
  wrap.id = "zuno-reader";
  const h = document.createElement("h1");
  h.textContent = article.title;
  const src = document.createElement("p");
  src.className = "zuno-reader-source";
  src.textContent = location.hostname;
  const body = document.createElement("div");
  body.innerHTML = article.html;
  wrap.appendChild(h);
  wrap.appendChild(src);
  wrap.appendChild(body);
  document.body.appendChild(wrap);
  document.title = article.title;
  window.scrollTo(0, 0);
  active = true;
  return true;
}

function exitReader() {
  if (!saved) return false;
  const style = document.getElementById("zuno-reader-style");
  if (style) style.remove();
  document.body.innerHTML = saved.html;
  document.title = saved.title;
  window.scrollTo(0, saved.scrollY);
  saved = null;
  active = false;
  return true;
}

let port = null;
try {
  port = browser.runtime.connectNative("zunoreader");
  port.onMessage.addListener((msg) => {
    if (!msg || msg.type !== "toggle") return;
    const ok = active ? exitReader() : enterReader();
    port.postMessage({ type: "state", active, ok });
  });
  port.onDisconnect.addListener(() => { port = null; });
} catch (e) { /* native side unavailable; reader stays dormant */ }

function announceAvailability() {
  if (!port) return;
  const article = extractArticle();
  port.postMessage({ type: "available", ok: !!article });
}

if (document.readyState === "complete") {
  setTimeout(announceAvailability, 300);
} else {
  window.addEventListener("load", () => setTimeout(announceAvailability, 300), { once: true });
}
