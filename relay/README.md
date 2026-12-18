# PhonePilot Relay (stage 2)

A minimal, ephemeral WebSocket relay between one PhonePilot Android device and an authorized controller.

## Security and current scope

- Phone and controller use separate bearer secrets: `PHONEPILOT_PHONE_TOKEN` and `PHONEPILOT_CONTROLLER_TOKEN`. Never share the controller secret with the phone.
- Use a randomly generated token with at least 32 bytes of entropy and store it as a Cloudflare Worker secret. Never commit it.
- Screen/UI messages are forwarded in memory only; this Worker does not write frames, UI trees, message text, or action payloads to durable storage.
- A controller cannot execute actions directly. It can only request an action; the Android app displays a local approval prompt before executing supported actions.
- Only one phone and one controller connection are supported per device ID. Reconnecting replaces the previous socket.
- The Android relay client retries transient disconnects with exponential backoff (2 seconds up to 60 seconds); explicit disconnect, stopping screen capture, or closing the activity cancels retries and clears the in-memory token. Authentication failures do not retry.
- Relay payloads are type-checked and size-limited. Controller actions are restricted to the supported action schema, and the Android app independently checks bounds and text lengths before showing a local approval dialog.
- Per-connection message limits are 75/minute for the phone and 30/minute for the controller; screen frames are additionally throttled to at most one every 750 ms. Rate-limit closures require a fresh manual connection.
- The Android app has a foreground-session WebSocket client. Pairing is currently manual: enter the Worker URL, device ID, and phone-only token. The token is held in memory and cleared from the input after connect is initiated.
- `/controller` serves a browser control panel. It obtains a 60-second, single-use WebSocket ticket by POSTing the controller bearer token to `/v1/ticket`; the browser WebSocket API cannot set Authorization headers. The controller token is never placed in the WebSocket URL or stored in browser storage. The ticket is short-lived and consumed on connection.
- The browser panel can view screen frames and accessible UI text, request state refresh, and request back/home/tap/click-text/type-text/launch-app actions. The phone must approve every requested action locally. This is a manual control UI, not an AI agent yet.

## Routes

- `GET /health` — unauthenticated health check.
- `GET /controller` — browser control panel.
- `POST /v1/ticket` — controller-token-authenticated, per-device one-time WebSocket ticket issuance; JSON body `{ "device_id": "..." }`.
- `GET /v1/connect?device=<device-id>&role=phone` — phone-token-authenticated WebSocket.
- `GET /v1/connect?device=<device-id>&role=controller&ticket=<one-time-ticket>` — controller WebSocket using a one-time ticket.

Phone messages accepted: `screen`, `ui_state`, `action_result`, `approval_result`.
Controller messages accepted: `get_state`, `request_action`.

## Local checks

```sh
npm install --no-audit --no-fund
npm run typecheck
npm run dev
```

## Deploy

1. Create a high-entropy token locally; do not put it in source control.
2. Set the secret: `npx wrangler secret put PHONEPILOT_PHONE_TOKEN\nnpx wrangler secret put PHONEPILOT_CONTROLLER_TOKEN`.
3. Deploy: `npm run deploy`.

Still required before production: automated one-time phone enrollment and per-device credentials, controller/phone token provisioning and revocation, stronger abuse controls, AI orchestration (if desired), and end-to-end testing on a physical Android device. The Worker is not deployed by this commit. The controller panel is a manual test/control interface only.
