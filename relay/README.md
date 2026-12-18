# PhonePilot Relay (stage 2)

A minimal, ephemeral WebSocket relay between one PhonePilot Android device and an authorized controller.

## Security and current scope

- All non-health routes require `Authorization: Bearer <PHONEPILOT_SHARED_TOKEN>`.
- Use a randomly generated token with at least 32 bytes of entropy and store it as a Cloudflare Worker secret. Never commit it.
- Screen/UI messages are forwarded in memory only; this Worker does not write frames, UI trees, message text, or action payloads to durable storage.
- A controller cannot execute actions directly. It can only request an action; the Android app must display a local approval prompt and return an approval result before execution is implemented.
- Only one phone and one controller connection are supported per device ID. Reconnecting replaces the previous socket.
- This is a relay scaffold, not yet connected to the Android app or ChatGPT.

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
2. Set the secret: `npx wrangler secret put PHONEPILOT_SHARED_TOKEN`.
3. Deploy: `npm run deploy`.

Before connecting a real phone, implement the Android WebSocket client, token enrollment/pairing, local approval UI, reconnect/backoff, and message-size/rate limits. The relay is intentionally not enabled in production by this commit.
