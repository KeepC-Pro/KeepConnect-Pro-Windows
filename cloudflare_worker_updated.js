// KeepConnect Pro — 100% Android + Windows Dual-Compatible Worker (https://kpc115.justwellplay.com)
// ✅ Android routes UNCHANGED:
//    - GET  /v1/fetch?proto=...  (exact original HMAC-SHA256 + vipenc:// AES-256-GCM encryption)
//    - GET  /v1/push             (Push announcements for Android + Windows)
//    - GET  /push-send           (Exact original Persian Push Notification Admin Panel + Windows Update tab)
//    - *    /v1/push-admin       (Push Admin API)
// ✅ Dedicated Windows 1-Click routes (ZERO conflict with Android):
//    - GET  /v1/win-fetch?proto=amneziawg|stormdns|vless|openvpn|all
//    - GET  /amnezia  |  /amneziawg  |  /stormdns  |  /vless  |  /openvpn  |  /ovpn  |  /all
//    - GET  /v1/update           (Windows in-app auto-updater manifest)
//    - *    /v1/update-admin     (Windows update manifest admin API)

const enc = new TextEncoder();
const dec = new TextDecoder();

const JSON_HDR = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store",
  "x-content-type-options": "nosniff"
};

const json = (obj, status = 200) => new Response(JSON.stringify(obj), { status, headers: JSON_HDR });

function safeEq(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const ba = enc.encode(a), bb = enc.encode(b);
  if (ba.length !== bb.length) return false;
  let d = 0;
  for (let i = 0; i < ba.length; i++) d |= ba[i] ^ bb[i];
  return d === 0;
}

async function hmacHex(secret, msg) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(msg));
  return [...new Uint8Array(sig)].map(b => b.toString(16).padStart(2, "0")).join("");
}

function toB64Url(bytes) {
  let bin = "";
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_");
}

function fromB64Utf8(str) {
  try {
    let s = str.replace(/\s+/g, "").replace(/-/g, "+").replace(/_/g, "/");
    if (s.length % 4 === 2) s += "==";
    else if (s.length % 4 === 3) s += "=";
    const bin = atob(s);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return dec.decode(out);
  } catch { return null; }
}

async function encryptVip(plain, salt) {
  const keyHash = await crypto.subtle.digest("SHA-256", enc.encode(salt));
  const aesKey = await crypto.subtle.importKey("raw", keyHash, { name: "AES-GCM" }, false, ["encrypt"]);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, tagLength: 128 }, aesKey, enc.encode(plain)));
  const combined = new Uint8Array(12 + ct.length);
  combined.set(iv, 0);
  combined.set(ct, 12);
  return "vipenc://" + toB64Url(combined);
}

function parseLines(raw) {
  let t = (raw || "").trim().replace(/^\uFEFF/, "");
  if (!t) return [];
  // Raw multi-line .ovpn profile -> compact single-line ovpn:// URI
  if (t.includes("remote ") && (t.includes("<ca>") || t.includes("dev tun") || t.includes("dev tap"))) {
    return ["ovpn://" + toB64Url(enc.encode(t)).replace(/=+$/, "") + "#KeepConnect%20OpenVPN"];
  }
  if (t.startsWith("{") && t.endsWith("}")) {
    try { return [JSON.stringify(JSON.parse(t))]; } catch {}
  }
  if (!t.includes("://") && !t.startsWith("{") && !t.includes("[Interface]")) {
    const d = fromB64Utf8(t);
    if (d && (d.includes("://") || d.includes("[Interface]") || d.includes("remote ") || d.trim().startsWith("{"))) {
      t = d.trim();
      if (t.includes("remote ") && (t.includes("<ca>") || t.includes("dev tun"))) {
        return ["ovpn://" + toB64Url(enc.encode(t)).replace(/=+$/, "") + "#KeepConnect%20OpenVPN"];
      }
      if (t.startsWith("{") && t.endsWith("}")) {
        try { return [JSON.stringify(JSON.parse(t))]; } catch {}
      }
    }
  }
  return t.split(/\r?\n|\|\|/).map(l => l.trim()).filter(l => l && !l.startsWith("#") && !l.startsWith("//"));
}

function matchProto(line, proto) {
  if (!proto || proto === "all") return true;
  const low = line.toLowerCase();
  if (proto === "vless") return low.startsWith("vless://");
  if (proto === "stormdns") return /^(stormdns|storm|sdns|cottendns|whitedns|soar):\/\//.test(low);
  if (proto === "amneziawg" || proto === "amnezia") return /^(amneziawg|awg|wireguard|wg|vpn):\/\//.test(low);
  if (proto === "openvpn" || proto === "ovpn") return /^(openvpn|ovpn):\/\//.test(low) || (low.includes("remote ") && low.includes("dev tun"));
  if (proto === "slipstream") return low.startsWith("slipstream://");
  if (proto === "hysteria2") return /^(hysteria2|hy2|hysteria):\/\//.test(low);
  if (proto === "hydra") return low.startsWith("hydra://") || (low.startsWith("{") && low.includes('"fronts"'));
  return low.startsWith(proto + "://");
}

async function loadXuiLines(env) {
  const base = (env.XUI_SUB_BASE || "").trim().replace(/\/+$/, "");
  const subIds = (env.FREE_SUB_ID || "").split(/[,\s]+/).map(s => s.trim()).filter(Boolean);
  if (subIds.length === 0) return [];

  if (env.KPC_KV) {
    const cached = await env.KPC_KV.get("cache:xui_sub", "json");
    if (cached && Array.isArray(cached.lines) && cached.lines.length > 0) return cached.lines;
  }

  const xuiLines = [];
  for (const item of subIds) {
    const targetUrl = /^https?:\/\//i.test(item) ? item : (base ? `${base}/${encodeURIComponent(item)}` : "");
    if (!targetUrl) continue;
    try {
      const r = await fetch(targetUrl, {
        headers: { "User-Agent": "v2rayNG/1.8.23" },
        cf: { cacheTtl: 0, cacheEverything: false }
      });
      if (r.ok) xuiLines.push(...parseLines(await r.text()));
    } catch {}
  }

  if (env.KPC_KV && xuiLines.length > 0) {
    await env.KPC_KV.put("cache:xui_sub", JSON.stringify({ lines: xuiLines }), { expirationTtl: 60 });
  }
  return xuiLines;
}

async function loadFreePool(env, includeOpenVpn = false) {
  const lines = await loadXuiLines(env);
  const envKeys = ["FREE_EXTRA", "STORMDNS_CONFIG", "AWG_CONFIG", "SLIPSTREAM_CONFIG", "HY2_CONFIG", "VLESS_CONFIG", "HYDRA_CONFIG"];
  if (includeOpenVpn) {
    envKeys.push("OPENVPN_CONFIG", "OVPN_CONFIG");
  }
  for (const key of envKeys) {
    if (env[key]) lines.push(...parseLines(env[key]));
  }
  if (env.KPC_KV) {
    const kvExtra = await env.KPC_KV.get("free_configs");
    if (kvExtra) lines.push(...parseLines(kvExtra));
    if (includeOpenVpn) {
      for (const kvKey of ["ovpn_config", "openvpn_config", "awg_config", "stormdns_config", "vless_config"]) {
        const val = await env.KPC_KV.get(kvKey);
        if (val) lines.push(...parseLines(val));
      }
    }
  }
  return [...new Set(lines)];
}

async function handlePush(env) {
  let raw = "";
  if (env.KPC_KV) {
    raw = ((await env.KPC_KV.get("push_message")) || "").trim();
  }
  if (!raw && env.PUSH_NOTIF) {
    raw = String(env.PUSH_NOTIF).trim();
  }
  if (!raw) return json({ messages: [] }, 200);
  if (raw.startsWith("{") || raw.startsWith("[")) {
    return new Response(raw, { status: 200, headers: JSON_HDR });
  }
  const parts = raw.split("|").map(s => s.trim());
  if (parts.length >= 3 && parts[0] && parts[1] && parts[2]) {
    return json({
      messages: [{
        id: parts[0],
        enabled: true,
        title: parts[1],
        title_fa: parts[1],
        body: parts[2],
        body_fa: parts[2],
        action_url: parts[3] || ""
      }]
    }, 200);
  }
  return json({ messages: [] }, 200);
}

async function handleAppUpdate(env) {
  if (env.KPC_KV) {
    const raw = await env.KPC_KV.get("windows_update");
    if (raw) return new Response(raw, { status: 200, headers: JSON_HDR });
  }
  return json({
    versionCode: 120,
    versionName: "v1.2.0",
    downloadUrl: "",
    sha256: "",
    changelogEn: "KeepConnect Pro Windows v1.2.0 is up to date.",
    changelogFa: "نسخه KeepConnect Pro Windows v1.2.0 به‌روز است.",
    mandatory: false
  }, 200);
}

async function handlePushAdmin(request, env) {
  const secret = (env.ADMIN_SECRET || "").trim();
  if (!secret) return json({ ok: false, error: "ADMIN_SECRET not set in Cloudflare Secrets" }, 500);
  if (!env.KPC_KV) return json({ ok: false, error: "KPC_KV binding not found" }, 500);

  const hdr = (request.headers.get("x-admin-secret") || "").trim();
  if (!safeEq(hdr, secret)) return json({ ok: false, error: "رمز اشتباه است" }, 401);

  if (request.method === "GET") {
    const cur = await env.KPC_KV.get("push_message", "json");
    const msg = cur?.messages?.[0] || null;
    return json({ ok: true, current: msg }, 200);
  }

  if (request.method === "DELETE") {
    await env.KPC_KV.delete("push_message");
    return json({ ok: true, current: null }, 200);
  }

  if (request.method === "POST") {
    const b = await request.json();
    const title = String(b.title || "").trim();
    const body = String(b.body || "").trim();
    const actionUrl = String(b.action_url || "").trim();
    if (!title || !body) return json({ ok: false, error: "عنوان و متن پیام الزامی است" }, 400);

    const msgObj = {
      id: "push_" + Date.now(),
      enabled: true,
      title,
      title_fa: title,
      body,
      body_fa: body,
      action_url: actionUrl.startsWith("https://") ? actionUrl : "",
      sent_at: new Date().toISOString()
    };
    await env.KPC_KV.put("push_message", JSON.stringify({ messages: [msgObj] }));
    return json({ ok: true, current: msgObj }, 200);
  }

  return json({ ok: false, error: "Method not allowed" }, 405);
}

async function handleUpdateAdmin(request, env) {
  const secret = (env.ADMIN_SECRET || "").trim();
  if (!secret) return json({ ok: false, error: "ADMIN_SECRET not set in Cloudflare Secrets" }, 500);
  if (!env.KPC_KV) return json({ ok: false, error: "KPC_KV binding not found" }, 500);

  const hdr = (request.headers.get("x-admin-secret") || "").trim();
  if (!safeEq(hdr, secret)) return json({ ok: false, error: "رمز اشتباه است" }, 401);

  if (request.method === "GET") {
    const cur = await env.KPC_KV.get("windows_update", "json");
    return json({ ok: true, current: cur || null }, 200);
  }

  if (request.method === "POST") {
    const b = await request.json();
    const upd = {
      versionCode: Number(b.versionCode || 120),
      versionName: String(b.versionName || "v1.2.0").trim(),
      downloadUrl: String(b.downloadUrl || "").trim(),
      sha256: String(b.sha256 || "").trim().toLowerCase(),
      changelogFa: String(b.changelogFa || "").trim(),
      changelogEn: String(b.changelogEn || "").trim(),
      mandatory: Boolean(b.mandatory)
    };
    await env.KPC_KV.put("windows_update", JSON.stringify(upd));
    return json({ ok: true, current: upd }, 200);
  }

  return json({ ok: false, error: "Method not allowed" }, 405);
}

const PUSH_UI_HTML = `<!doctype html>
<html lang="fa" dir="rtl">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>مدیریت نوتیفیکیشن و آپدیت KeepConnect</title>
<style>
  body{margin:0;background:#010B13;color:#E2E8F0;font-family:tahoma,sans-serif;padding:16px}
  .box{max-width:480px;margin:20px auto;background:#051421;border:1px solid #163044;border-radius:14px;padding:18px;display:grid;gap:12px}
  h2{margin:0;color:#2DD4BF;font-size:17px}
  h3{margin:10px 0 0;color:#38BDF8;font-size:14px;border-top:1px solid #163044;padding-top:12px}
  label{font-size:12px;color:#94A3B8;display:block;margin-bottom:4px}
  input,textarea,button{width:100%;box-sizing:border-box;border-radius:9px;padding:10px 12px;font-family:inherit;font-size:13px}
  input,textarea{background:#010B13;color:#F8FAFC;border:1px solid #1E3A52}
  button{background:#1B4D3E;border:1px solid #2DD4BF;color:#fff;font-weight:700;cursor:pointer}
  button.red{background:#3A1215;border-color:#F87171;color:#FCA5A5}
  .row{display:flex;gap:8px}
  .card{background:#010B13;border:1px solid #132A3C;border-radius:9px;padding:10px;font-size:12px;line-height:1.7}
  .ok{color:#4ADE80}.err{color:#FCA5A5}.muted{color:#64748B;font-size:11px}
</style>
</head>
<body>
<div class="box">
  <h2>🔔 ارسال نوتیفیکیشن به همه کاربران (اندروید و ویندوز)</h2>
  <div>
    <label>رمز مدیریت (ADMIN_SECRET)</label>
    <input id="sec" type="password" placeholder="رمز ادمین را وارد کنید..." onchange="savePass()"/>
  </div>
  <div>
    <label>عنوان پیام</label>
    <input id="title" placeholder="مثلاً: سرورهای جدید اضافه شد"/>
  </div>
  <div>
    <label>متن پیام</label>
    <textarea id="body" rows="4" placeholder="متن دلخواهتان را اینجا بنویسید..."></textarea>
  </div>
  <div>
    <label>لینک کلیک‌خور (اختیاری - با https://)</label>
    <input id="url" dir="ltr" placeholder="https://t.me/..."/>
  </div>
  <div class="row">
    <button onclick="sendPush()">🚀 ارسال به همه</button>
    <button class="red" style="width:45%" onclick="clearPush()">🗑 حذف پیام فعال</button>
  </div>
  <div id="st" class="muted"></div>
  <div id="cur" class="card" style="display:none"></div>

  <h3>⬆ انتشار آپدیت نسخه ویندوز (/v1/update)</h3>
  <div class="row">
    <div style="flex:1"><label>Version Code</label><input id="vc" dir="ltr" placeholder="121"/></div>
    <div style="flex:1"><label>Version Name</label><input id="vn" dir="ltr" placeholder="v1.2.1"/></div>
  </div>
  <div><label>لینک دانلود فایل نصبی (.exe)</label><input id="durl" dir="ltr" placeholder="https://.../KeepConnectPro-1.2.1.exe"/></div>
  <div><label>SHA-256 (اختیاری)</label><input id="sha" dir="ltr" placeholder="64-char sha256"/></div>
  <div><label>توضیحات تغییرات (Changelog)</label><textarea id="cl" rows="2" placeholder="تغییرات نسخه جدید..."></textarea></div>
  <button onclick="saveUpdate()">💾 ثبت نسخه جدید ویندوز</button>
  <div id="ust" class="muted"></div>
</div>
<script>
const $ = id => document.getElementById(id);
$("sec").value = localStorage.getItem("kpc_push_sec") || "";
function savePass(){ localStorage.setItem("kpc_push_sec", $("sec").value.trim()); loadCur(); }
function showSt(msg, ok){ $("st").className = ok ? "ok" : "err"; $("st").textContent = msg; }
function renderCur(m){
  if(!m){ $("cur").style.display="none"; return; }
  $("cur").style.display="block";
  $("cur").innerHTML = "<b>پیام فعال فعلی:</b><br/>" + m.title + "<br/>" + m.body + (m.action_url ? "<br/><span dir='ltr'>" + m.action_url + "</span>" : "");
}
async function loadCur(){
  const s = $("sec").value.trim(); if(!s) return;
  try{
    const r = await fetch("/v1/push-admin", { headers: { "x-admin-secret": s } });
    const j = await r.json();
    if(r.ok && j.ok){ renderCur(j.current); if(j.current){ $("title").value = j.current.title || ""; $("body").value = j.current.body || ""; $("url").value = j.current.action_url || ""; } }
  }catch{}
  try{
    const r2 = await fetch("/v1/update-admin", { headers: { "x-admin-secret": s } });
    const j2 = await r2.json();
    if(r2.ok && j2.ok && j2.current){ $("vc").value = j2.current.versionCode || ""; $("vn").value = j2.current.versionName || ""; $("durl").value = j2.current.downloadUrl || ""; $("sha").value = j2.current.sha256 || ""; $("cl").value = j2.current.changelogFa || ""; }
  }catch{}
}
async function sendPush(){
  const s = $("sec").value.trim();
  if(!s) return showSt("ابتدا رمز را وارد کنید", false);
  localStorage.setItem("kpc_push_sec", s);
  showSt("در حال ارسال...", true);
  try{
    const r = await fetch("/v1/push-admin", {
      method: "POST",
      headers: { "content-type": "application/json", "x-admin-secret": s },
      body: JSON.stringify({ title: $("title").value, body: $("body").value, action_url: $("url").value })
    });
    const j = await r.json();
    if(!r.ok || !j.ok) return showSt("خطا: " + (j.error || r.status), false);
    renderCur(j.current);
    showSt("✓ نوتیفیکیشن با موفقیت ثبت و برای همه کاربران فعال شد!", true);
  }catch(e){ showSt("خطا: " + e.message, false); }
}
async function clearPush(){
  const s = $("sec").value.trim();
  if(!s) return showSt("ابتدا رمز را وارد کنید", false);
  try{
    const r = await fetch("/v1/push-admin", { method: "DELETE", headers: { "x-admin-secret": s } });
    const j = await r.json();
    if(!r.ok || !j.ok) return showSt("خطا: " + (j.error || r.status), false);
    renderCur(null); $("title").value=""; $("body").value=""; $("url").value="";
    showSt("✓ پیام فعال پاک شد.", true);
  }catch(e){ showSt("خطا: " + e.message, false); }
}
async function saveUpdate(){
  const s = $("sec").value.trim();
  if(!s){ $("ust").className="err"; $("ust").textContent="ابتدا رمز را وارد کنید"; return; }
  try{
    const r = await fetch("/v1/update-admin", {
      method: "POST",
      headers: { "content-type": "application/json", "x-admin-secret": s },
      body: JSON.stringify({ versionCode: Number($("vc").value), versionName: $("vn").value, downloadUrl: $("durl").value, sha256: $("sha").value, changelogFa: $("cl").value, changelogEn: $("cl").value })
    });
    const j = await r.json();
    $("ust").className = (r.ok && j.ok) ? "ok" : "err";
    $("ust").textContent = (r.ok && j.ok) ? "✓ آپدیت ویندوز ثبت شد!" : ("خطا: " + (j.error || r.status));
  }catch(e){ $("ust").className="err"; $("ust").textContent="خطا: "+e.message; }
}
if($("sec").value) loadCur();
</script>
</body>
</html>`;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    // ==================== SHARED PUSH & WINDOWS UPDATE ROUTES ====================
    if (path === "/v1/push" && request.method === "GET") {
      return handlePush(env);
    }

    if (path === "/push-send" && request.method === "GET") {
      return new Response(PUSH_UI_HTML, {
        status: 200,
        headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" }
      });
    }

    if (path === "/v1/push-admin") {
      return handlePushAdmin(request, env);
    }

    if (path === "/v1/update" && request.method === "GET") {
      return handleAppUpdate(env);
    }

    if (path === "/v1/update-admin") {
      return handleUpdateAdmin(request, env);
    }

    // ==================== DEDICATED WINDOWS 1-CLICK ROUTES (NO CONFLICT WITH ANDROID) ====================
    const winDirectMap = {
      "/amnezia": "amneziawg",
      "/amneziawg": "amneziawg",
      "/awg": "amneziawg",
      "/stormdns": "stormdns",
      "/vless": "vless",
      "/openvpn": "openvpn",
      "/ovpn": "openvpn",
      "/all": "all"
    };

    if (request.method === "GET" && (path === "/v1/win-fetch" || winDirectMap[path])) {
      const proto = (winDirectMap[path] || url.searchParams.get("proto") || "all").trim().toLowerCase();
      const pool = await loadFreePool(env, true);
      const filtered = pool.filter(l => matchProto(l, proto));
      if (filtered.length === 0) {
        return json({ ok: false, error: `No configs found for ${proto}` }, 404);
      }
      return json({ ok: true, proto, count: filtered.length, configs: filtered, payload: filtered.join("\n") }, 200);
    }

    // ==================== ORIGINAL ANDROID /v1/fetch (100% UNCHANGED) ====================
    if (path !== "/v1/fetch" || request.method !== "GET") {
      return new Response("OK", { status: 200 });
    }

    const salt = (env.VIP_MASTER_SALT || "").trim();
    if (!salt) return json({ ok: false, error: "Server not configured" }, 500);

    const proto = (url.searchParams.get("proto") || "all").trim().toLowerCase();
    const code = (request.headers.get("x-kpc-code") || "").trim().toUpperCase();
    const devId = (request.headers.get("x-kpc-dev") || "").trim().toLowerCase();
    const ts = (request.headers.get("x-kpc-ts") || "").trim();
    const sig = (request.headers.get("x-kpc-sig") || "").trim().toLowerCase();

    if (!code || !devId || !ts || !sig) return json({ ok: false, error: "Forbidden" }, 403);
    if (Math.abs(Math.floor(Date.now() / 1000) - Number(ts)) > 600) {
      return json({ ok: false, error: "Request expired" }, 401);
    }

    const expected = await hmacHex(salt, `${code}|${devId}|${ts}|${proto}`);
    if (!safeEq(sig, expected)) return json({ ok: false, error: "Forbidden" }, 403);

    const pool = await loadFreePool(env, false);
    const filtered = pool.filter(l => matchProto(l, proto));
    if (filtered.length === 0) {
      return json({ ok: false, error: `No configs found for ${proto}` }, 404);
    }

    const payload = await encryptVip(filtered.join("\n"), salt);
    return json({ ok: true, payload, userinfo: "", devicesUsed: 0, maxDevices: 0 }, 200);
  }
};
