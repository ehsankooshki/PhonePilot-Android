# PhonePilot Relay (stage 2)

A minimal, ephemeral WebSocket relay between one PhonePilot Android device and an authorized controller.

## Security and current scope

- Phone and controller use separate bearer secrets: `PHONEPILOT_PHONE_TOKEN` and `PHONEPILOT_CONTROLLER_TOKEN`. Never share the controller secret with the phone.
- Use a randomly generated token with at least 32 bytes of entropy and store it as a Cloudflare Worker secret. Never commit it.
- Screen/UI messages are forwarded in memory only; this Worker does not write frames, UI trees, message text, or action payloads to durable storage.
- A controller cannot execute actions directly. It can only request an action; the Android app displays a local approval prompt before executing supported actions.
- Only one phone and one controller connection are supported per device ID. Reconnecting replaces the previous socket.
- The Android app now has a foreground-session WebSocket client. Pairing is manual: enter the Worker URL, device ID, and phone-only token. The token is held in memory and cleared from the input after connect is initiated.

## Routes

- `GET /health` — unauthenticated health check.
- `GET /v1/connect?device=<device-id>&role=phone|controller` — authenticated WebSocket.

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

Before production use, add one-time token enrollment/pairing, reconnect/backoff, abuse/rate controls, and a controller interface. The Worker is not deployed by this commit.
