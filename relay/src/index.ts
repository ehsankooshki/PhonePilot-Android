import { DurableObject } from "cloudflare:workers";

interface Env {
  PHONEPILOT_RELAY: DurableObjectNamespace<PhonePilotRelay>;
  PHONEPILOT_PHONE_TOKEN: string;
  PHONEPILOT_CONTROLLER_TOKEN: string;
}

const json = (value: unknown, status = 200) =>
  new Response(JSON.stringify(value), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

const controllerHtml = String.raw`<!doctype html>
<html lang="fa" dir="rtl">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>PhonePilot Controller</title>
<style>
:root{color-scheme:dark;font-family:system-ui,sans-serif;background:#0b1220;color:#e8edf7}
*{box-sizing:border-box}body{margin:0;padding:18px;max-width:980px;margin-inline:auto}
h1{font-size:25px;margin:0 0 5px}p{color:#aab6ca;line-height:1.7}
.panel{background:#121d30;border:1px solid #263650;border-radius:16px;padding:15px;margin:14px 0}
input,button{font:inherit;border-radius:10px;padding:11px;border:1px solid #344763;background:#0d1728;color:#f4f7fc}
input{width:100%;margin:5px 0 10px}button{cursor:pointer;background:#203d64;margin:4px}button:disabled{opacity:.45;cursor:not-allowed}
.row{display:flex;gap:8px;flex-wrap:wrap}.row>*{flex:1}
#status{font-size:14px;color:#c4d5ef}#screen{display:block;width:100%;max-height:65vh;object-fit:contain;background:#05080e;border-radius:10px;cursor:crosshair}
#tree{white-space:pre-wrap;max-height:230px;overflow:auto;direction:auto;color:#d4deed;font-size:13px}
small{color:#98a8bf}.warn{color:#ffd58b}
</style></head>
<body>
<h1>PhonePilot</h1><p>پنل کنترل آزمایشی گوشی. هر فرمان روی خود گوشی نیازمند تأیید شماست. توکن فقط در حافظه همین صفحه استفاده می‌شود.</p>
<section class="panel">
<label>شناسه دستگاه</label><input id="device" autocomplete="off" placeholder="Device ID">
<label>توکن کنترل‌کننده (نه توکن گوشی)</label><input id="token" type="password" autocomplete="off" placeholder="Controller token">
<div class="row"><button id="connect">اتصال پنل</button><button id="disconnect" disabled>قطع اتصال</button></div>
<div id="status" role="status">هنوز متصل نیست.</div>
</section>
<section class="panel">
<h3>نمایش صفحه گوشی</h3><p class="warn">برای ارسال تصویر، مشاهده صفحه باید در برنامه اندروید فعال شده باشد.</p>
<img id="screen" alt="نمای زنده صفحه گوشی">
<div class="row"><button id="refresh" disabled>دریافت وضعیت صفحه</button><button id="back" disabled>بازگشت</button><button id="home" disabled>خانه</button></div>
<small>برای درخواست لمس، روی تصویر صفحه کلیک کنید؛ مختصات به گوشی فرستاده می‌شود و قبل از اجرا تأیید می‌خواهد.</small>
</section>
<section class="panel">
<h3>فرمان متنی</h3>
<input id="text" placeholder="متن برای کلیک یا تایپ">
<div class="row"><button id="clickText" disabled>انتخاب متن روی صفحه</button><button id="typeText" disabled>درخواست تایپ متن</button></div>
<input id="package" placeholder="شناسه برنامه، مانند org.telegram.messenger">
<button id="launch" disabled>درخواست باز کردن برنامه</button>
</section>
<section class="panel"><h3>متن قابل‌دسترسی صفحه</h3><pre id="tree">هنوز داده‌ای دریافت نشده است.</pre></section>
<section class="panel"><h3>نتیجه عملیات</h3><pre id="events">—</pre></section>
<script>
(()=> {
 const $=id=>document.getElementById(id);
 let ws=null, connected=false;
 const setStatus=s=>$("status").textContent=s;
 const setEnabled=v=>["refresh","back","home","clickText","typeText","launch"].forEach(id=>$(id).disabled=!v);
 const log=s=>{$("events").textContent=(s+"\n"+$("events").textContent).slice(0,3500)};
 const req=(action)=>{if(!ws||ws.readyState!==WebSocket.OPEN)return;ws.send(JSON.stringify({type:"request_action",request_id:crypto.randomUUID().replaceAll("-",""),action}));log("درخواست تأیید روی گوشی: "+action.kind)};
 async function connect(){
  const device=$("device").value.trim(), token=$("token").value;
  if(!/^[A-Za-z0-9_-]{8,80}$/.test(device)||token.length<24){setStatus("شناسه دستگاه یا توکن معتبر نیست.");return}
  $("connect").disabled=true;
  try{
   const response=await fetch("/v1/ticket",{method:"POST",headers:{"content-type":"application/json","authorization":"Bearer "+token},body:JSON.stringify({device_id:device})});
   const data=await response.json();
   if(!response.ok||!data.ticket)throw new Error(data.error||"صدور مجوز اتصال ناموفق بود.");
   const scheme=location.protocol==="https:"?"wss:":"ws:";
   ws=new WebSocket(scheme+"//"+location.host+"/v1/connect?device="+encodeURIComponent(device)+"&role=controller&ticket="+encodeURIComponent(data.ticket));
   ws.onopen=()=>{connected=true;$("disconnect").disabled=false;setEnabled(true);setStatus("پنل متصل شد.");$("token").value="";$("token").disabled=true};
   ws.onmessage=e=>{let m;try{m=JSON.parse(e.data)}catch{return}
    if(m.type==="screen"&&m.encoding==="base64"&&m.mime==="image/jpeg")$("screen").src="data:image/jpeg;base64,"+m.data;
    else if(m.type==="ui_state")$("tree").textContent=m.text||"";
    else if(m.type==="action_result")log("نتیجه اجرا: "+(m.success?"موفق":"ناموفق"));
    else if(m.type==="approval_result")log("درخواست "+(m.approved?"تأیید شد":"رد شد"));
    else if(m.type==="error")log("خطا: "+m.error);
   };
   ws.onclose=()=>{connected=false;setEnabled(false);$("disconnect").disabled=true;$("connect").disabled=false;$("token").disabled=false;setStatus("اتصال پنل بسته شد.")};
   ws.onerror=()=>setStatus("خطا در اتصال WebSocket.");
  }catch(e){setStatus(e.message);$("connect").disabled=false}
 }
 $("connect").onclick=connect;
 $("disconnect").onclick=()=>{ws?.close();ws=null;setEnabled(false);$("connect").disabled=false;$("token").disabled=false;$("disconnect").disabled=true};
 $("refresh").onclick=()=>{if(ws?.readyState===WebSocket.OPEN)ws.send(JSON.stringify({type:"get_state",request_id:crypto.randomUUID().replaceAll("-","")}))};
 $("back").onclick=()=>req({kind:"back"});$("home").onclick=()=>req({kind:"home"});
 $("clickText").onclick=()=>{const t=$("text").value.trim();if(t)req({kind:"click_text",text:t})};
 $("typeText").onclick=()=>{const t=$("text").value;if(t)req({kind:"type_text",text:t})};
 $("launch").onclick=()=>{const p=$("package").value.trim();if(p)req({kind:"launch_app",package_name:p})};
 $("screen").onclick=e=>{const img=$("screen");if(!img.naturalWidth)return;const r=img.getBoundingClientRect();const x=Math.round((e.clientX-r.left)*img.naturalWidth/r.width);const y=Math.round((e.clientY-r.top)*img.naturalHeight/r.height);req({kind:"tap",x,y})};
 window.addEventListener("beforeunload",()=>ws?.close());
})();
</script></body></html>`;

function validRequestId(value: unknown): value is string {
  return typeof value === "string" && /^[A-Za-z0-9_-]{8,80}$/.test(value);
}

function validAction(value: unknown): value is Record<string, unknown> {
  if (!value || typeof value !== "object" || Array.isArray(value)) return false;
  const action = value as Record<string, unknown>;
  const point = (x: unknown, y: unknown) =>
    typeof x === "number" && Number.isFinite(x) && x >= 0 && x <= 10000 &&
    typeof y === "number" && Number.isFinite(y) && y >= 0 && y <= 10000;
  switch (action.kind) {
    case "back":
    case "home": return true;
    case "tap": return point(action.x, action.y);
    case "swipe": return point(action.from_x, action.from_y) && point(action.to_x, action.to_y) &&
      (action.duration_ms === undefined || (typeof action.duration_ms === "number" && Number.isInteger(action.duration_ms) && action.duration_ms >= 80 && action.duration_ms <= 2000));
    case "type_text": return typeof action.text === "string" && action.text.length > 0 && action.text.length <= 500;
    case "click_text": return typeof action.text === "string" && action.text.trim().length > 0 && action.text.length <= 120;
    case "launch_app": return typeof action.package_name === "string" && /^[A-Za-z0-9_.]{3,200}$/.test(action.package_name);
    default: return false;
  }
}

function authorized(request: Request, expected: string | undefined): boolean {
  const value = request.headers.get("authorization") || "";
  const supplied = value.startsWith("Bearer ") ? value.slice(7) : "";
  return !!expected && supplied.length > 0 && supplied === expected;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/health" && request.method === "GET") {
      return json({ service: "phonepilot-relay", status: "ok", protocol: 1, mode: "ephemeral-readonly-until-approved" });
    }
    if (url.pathname === "/controller" && request.method === "GET") {
      return new Response(controllerHtml, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff", "referrer-policy": "no-referrer", "content-security-policy": "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'self' ws: wss:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" } });
    }
    if (url.pathname === "/v1/ticket" && request.method === "POST") {
      if (!authorized(request, env.PHONEPILOT_CONTROLLER_TOKEN)) return json({ error: "unauthorized" }, 401);
      let body: { device_id?: unknown };
      try { body = await request.json() as { device_id?: unknown }; } catch { return json({ error: "invalid_json" }, 400); }
      if (typeof body.device_id !== "string" || !/^[A-Za-z0-9_-]{8,80}$/.test(body.device_id)) return json({ error: "invalid_device_id" }, 400);
      const id = env.PHONEPILOT_RELAY.idFromName(body.device_id);
      return env.PHONEPILOT_RELAY.get(id).fetch("https://internal/issue-ticket", { method: "POST" });
    }
    if (url.pathname !== "/v1/connect" || request.method !== "GET") return json({ error: "not_found" }, 404);
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return json({ error: "websocket_required" }, 426);

    const deviceId = url.searchParams.get("device");
    const role = url.searchParams.get("role");
    if (!deviceId || !/^[a-zA-Z0-9_-]{8,80}$/.test(deviceId)) return json({ error: "invalid_device_id" }, 400);
    if (role !== "phone" && role !== "controller") return json({ error: "invalid_role" }, 400);
    if (role === "phone" && !authorized(request, env.PHONEPILOT_PHONE_TOKEN)) return json({ error: "unauthorized" }, 401);
    if (role === "controller" && !url.searchParams.get("ticket")) return json({ error: "ticket_required" }, 401);
    const id = env.PHONEPILOT_RELAY.idFromName(deviceId);
    return env.PHONEPILOT_RELAY.get(id).fetch(request);
  }
};

export class PhonePilotRelay extends DurableObject<Env> {
  private phone?: WebSocket;
  private controller?: WebSocket;
  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/issue-ticket" && request.method === "POST") {
      const now = Date.now();
      const bytes = crypto.getRandomValues(new Uint8Array(32));
      const ticket = Array.from(bytes, b => b.toString(16).padStart(2, "0")).join("");
      await this.ctx.storage.put("ticket:" + ticket, now + 60_000);
      return json({ ticket, expires_in: 60 });
    }
    const role = url.searchParams.get("role");
    if (role !== "phone" && role !== "controller") return json({ error: "invalid_role" }, 400);
    if (role === "controller") {
      const ticket = url.searchParams.get("ticket") || "";
      const key = "ticket:" + ticket;
      const expires = await this.ctx.storage.transaction(async txn => {
        const value = await txn.get<number>(key);
        await txn.delete(key);
        return value;
      });
      if (typeof expires !== "number" || expires <= Date.now()) return json({ error: "invalid_or_expired_ticket" }, 401);
    }
    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    server.accept();

    if (role === "phone") {
      this.closeSocket(this.phone, 4001, "phone_reconnected");
      this.phone = server;
    } else {
      this.closeSocket(this.controller, 4001, "controller_reconnected");
      this.controller = server;
    }

    let windowStartedAt = Date.now();
    let messagesInWindow = 0;
    let lastScreenAt = 0;
    server.addEventListener("message", (event) => {
      const now = Date.now();
      if (now - windowStartedAt >= 60_000) { windowStartedAt = now; messagesInWindow = 0; }
      messagesInWindow++;
      if (messagesInWindow > (role === "phone" ? 75 : 30)) { this.closeSocket(server, 4429, "rate_limited"); return; }
      if (typeof event.data !== "string" || event.data.length > 1_500_000) { this.closeSocket(server, 1009, "message_too_large"); return; }
      let message: Record<string, unknown>;
      try { message = JSON.parse(event.data) as Record<string, unknown>; }
      catch { server.send(JSON.stringify({ type: "error", error: "invalid_json" })); return; }

      if (role === "phone") {
        if (message.type === "screen" && message.encoding === "base64" && message.mime === "image/jpeg" &&
            typeof message.data === "string" && message.data.length <= 1_200_000 && now - lastScreenAt >= 750) {
          lastScreenAt = now; this.send(this.controller, { ...message, source: "phone" });
        } else if (message.type === "ui_state" && typeof message.text === "string" && message.text.length <= 30_000) {
          this.send(this.controller, { ...message, source: "phone" });
        } else if ((message.type === "action_result" || message.type === "approval_result") && validRequestId(message.request_id)) {
          this.send(this.controller, { ...message, source: "phone" });
        } else server.send(JSON.stringify({ type: "error", error: "invalid_or_unsupported_phone_message" }));
      } else {
        if (message.type === "get_state" && validRequestId(message.request_id)) this.send(this.phone, { type: "get_state", request_id: message.request_id });
        else if (message.type === "request_action" && validRequestId(message.request_id) && validAction(message.action)) {
          this.send(this.phone, { type: "approval_required", request_id: message.request_id, action: message.action });
        } else server.send(JSON.stringify({ type: "error", error: "invalid_or_unsupported_controller_message" }));
      }
    });

    server.addEventListener("close", () => {
      if (role === "phone" && this.phone === server) this.phone = undefined;
      if (role === "controller" && this.controller === server) this.controller = undefined;
    });
    server.addEventListener("error", () => {
      if (role === "phone" && this.phone === server) this.phone = undefined;
      if (role === "controller" && this.controller === server) this.controller = undefined;
    });
    server.send(JSON.stringify({ type: "connected", role, protocol: 1 }));
    return new Response(null, { status: 101, webSocket: client });
  }

  private send(socket: WebSocket | undefined, message: unknown): void {
    if (!socket || socket.readyState !== WebSocket.OPEN) return;
    try { socket.send(JSON.stringify(message)); } catch { /* peer disconnected */ }
  }

  private closeSocket(socket: WebSocket | undefined, code: number, reason: string): void {
    try { socket?.close(code, reason); } catch { /* already closed */ }
  }
}
