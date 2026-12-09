/* Zuno Logins - detects login forms, captures submitted credentials for the app to
 * offer saving, and fills saved credentials on request over a per-tab native port. */
"use strict";

let port = null;
try {
  port = browser.runtime.connectNative("zunologins");
  port.onMessage.addListener((msg) => {
    if (!msg) return;
    if (msg.type === "fill") fillLogin(msg.username || "", msg.password || "");
    if (msg.type === "check") announceLoginFields();
  });
  port.onDisconnect.addListener(() => { port = null; });
} catch (e) { /* native side unavailable; stays dormant */ }

function findFields() {
  const pw = document.querySelector('input[type="password"]');
  if (!pw || pw.disabled) return null;
  const scope = pw.form || document;
  let user = scope.querySelector('input[autocomplete="username"]')
    || scope.querySelector('input[type="email"]')
    || scope.querySelector('input[type="text"], input:not([type])');
  if (user === pw) user = null;
  return { pw, user };
}

function setValue(el, value) {
  if (!el) return;
  const proto = el.tagName === "TEXTAREA" ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
  const setter = Object.getOwnPropertyDescriptor(proto, "value") && Object.getOwnPropertyDescriptor(proto, "value").set;
  if (setter) setter.call(el, value);
  else el.value = value;
  el.dispatchEvent(new Event("input", { bubbles: true }));
  el.dispatchEvent(new Event("change", { bubbles: true }));
}

function fillLogin(username, password) {
  const fields = findFields();
  if (!fields) return;
  if (username && fields.user) setValue(fields.user, username);
  if (password) setValue(fields.pw, password);
}

function announceLoginFields() {
  if (!findFields()) return;
  browser.runtime.sendNativeMessage("zunologins", { type: "login-fields", url: location.href }).catch(() => {});
}

let lastSentKey = "";
function captureLogin() {
  const fields = findFields();
  if (!fields || !fields.pw.value) return;
  const username = fields.user ? fields.user.value : "";
  const key = location.href + "|" + username + "|" + fields.pw.value.length;
  if (key === lastSentKey) return;
  lastSentKey = key;
  browser.runtime.sendNativeMessage("zunologins", {
    type: "login",
    url: location.href,
    username,
    password: fields.pw.value,
  }).catch(() => {});
}

document.addEventListener("submit", () => setTimeout(captureLogin, 60), true);
document.addEventListener("click", (e) => {
  const t = e.target;
  const isSubmit = t && (t.type === "submit"
    || (t.tagName === "BUTTON" && t.type !== "button")
    || (t.getAttribute && t.getAttribute("role") === "button"));
  if (isSubmit) setTimeout(captureLogin, 900);
}, true);

window.addEventListener("load", () => setTimeout(announceLoginFields, 400));
document.addEventListener("DOMContentLoaded", () => setTimeout(announceLoginFields, 600));
