import { DurableObject } from "cloudflare:workers";

interface Env {
  PHONEPILOT_RELAY: DurableObjectNamespace<PhonePilotRelay>;
  PHONEPILOT_PHONE_TOKEN: string;
  PHONEPILOT_CONTROLLER_TOKEN: string;
}

const json = (value: unknown, status = 200) =>
  new Response(JSON.stringify(value), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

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
    case "home":
      return true;
    case "tap":
      return point(action.x, action.y);
    case "swipe":
      return point(action.from_x, action.from_y) && point(action.to_x, action.to_y) &&
        (action.duration_ms === undefined || (typeof action.duration_ms === "number" && Number.isInteger(action.duration_ms) && action.duration_ms >= 80 && action.duration_ms <= 2000));
    case "type_text":
      return typeof action.text === "string" && action.text.length > 0 && action.text.length <= 500;
    case "click_text":
      return typeof action.text === "string" && action.text.trim().length > 0 && action.text.length <= 120;
    case "launch_app":
      return typeof action.package_name === "string" && /^[A-Za-z0-9_.]{3,200}$/.test(action.package_name);
    default:
      return false;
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
    if (url.pathname !== "/v1/connect" || request.method !== "GET") return json({ error: "not_found" }, 404);
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return json({ error: "websocket_required" }, 426);

    const deviceId = url.searchParams.get("device");
    const role = url.searchParams.get("role");
    if (!deviceId || !/^[a-zA-Z0-9_-]{8,80}$/.test(deviceId)) return json({ error: "invalid_device_id" }, 400);
    if (role !== "phone" && role !== "controller") return json({ error: "invalid_role" }, 400);
    const expectedToken = role === "phone" ? env.PHONEPILOT_PHONE_TOKEN : env.PHONEPILOT_CONTROLLER_TOKEN;
    if (!authorized(request, expectedToken)) return json({ error: "unauthorized" }, 401);
    const id = env.PHONEPILOT_RELAY.idFromName(deviceId);
    return env.PHONEPILOT_RELAY.get(id).fetch(request);
  }
};

export class PhonePilotRelay extends DurableObject<Env> {
  private phone?: WebSocket;
  private controller?: WebSocket;

  async fetch(request: Request): Promise<Response> {
    const role = new URL(request.url).searchParams.get("role");
    if (role !== "phone" && role !== "controller") return json({ error: "invalid_role" }, 400);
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
      if (now - windowStartedAt >= 60_000) {
        windowStartedAt = now;
        messagesInWindow = 0;
      }
      messagesInWindow++;
      const messageLimit = role === "phone" ? 75 : 30;
      if (messagesInWindow > messageLimit) {
        this.closeSocket(server, 4429, "rate_limited");
        return;
      }
      if (typeof event.data !== "string" || event.data.length > 1_500_000) {
        this.closeSocket(server, 1009, "message_too_large");
        return;
      }
      let message: Record<string, unknown>;
      try { message = JSON.parse(event.data) as Record<string, unknown>; }
      catch { server.send(JSON.stringify({ type: "error", error: "invalid_json" })); return; }

      if (role === "phone") {
        if (message.type === "screen" &&
            message.encoding === "base64" && message.mime === "image/jpeg" &&
            typeof message.data === "string" && message.data.length <= 1_200_000 &&
            now - lastScreenAt >= 750) {
          lastScreenAt = now;
          this.send(this.controller, { ...message, source: "phone" });
        } else if (message.type === "ui_state" &&
            typeof message.text === "string" && message.text.length <= 30_000) {
          this.send(this.controller, { ...message, source: "phone" });
        } else if ((message.type === "action_result" || message.type === "approval_result") &&
            validRequestId(message.request_id)) {
          this.send(this.controller, { ...message, source: "phone" });
        } else {
          server.send(JSON.stringify({ type: "error", error: "invalid_or_unsupported_phone_message" }));
        }
      } else {
        if (message.type === "get_state" && validRequestId(message.request_id)) {
          this.send(this.phone, { type: "get_state", request_id: message.request_id });
        } else if (message.type === "request_action" &&
            validRequestId(message.request_id) && validAction(message.action)) {
          // The phone app must show a local approval prompt before executing any action.
          this.send(this.phone, { type: "approval_required", request_id: message.request_id, action: message.action });
        } else {
          server.send(JSON.stringify({ type: "error", error: "invalid_or_unsupported_controller_message" }));
        }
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
