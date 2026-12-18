# PhonePilot Remote AI Agent Architecture

Status: architecture baseline for the next implementation phase. This document does not claim that remote ChatGPT control is already working.

## Product goal

PhonePilot is a general-purpose, user-authorized Android interaction endpoint. The user gives a natural-language task to an AI agent. The agent observes the current foreground UI, chooses a next action, executes it through Android's supported accessibility and media APIs, then observes again. There must be no per-app or per-phrase command catalog as the primary control model.

## System topology

1. Android client (PhonePilot): owns device permissions and performs screen observation and UI actions.
2. Secure session relay: maintains one paired device session, forwards requests and results, enforces authorization, expiry, sequencing, and action approvals.
3. ChatGPT tool endpoint: exposes a small set of typed device-session tools through a remote MCP server. ChatGPT remains the planner; the relay does not interpret user intent.

Proposed infrastructure: Cloudflare Worker for the remote MCP HTTP endpoint, with a Durable Object per paired device/session for serialized command coordination and the Android WebSocket connection. Android initiates the outbound connection; no inbound port on the phone is required. This is the selected design direction, not a deployed service.

## Agent interaction loop

1. get_device_state returns pairing state, foreground package, permission/capture status, and whether a user-visible session is active.
2. get_screen returns a fresh screenshot and/or accessibility snapshot from the foreground window, subject to Android capture consent and app secure-window restrictions.
3. The model interprets the observation and selects one next action.
4. perform_action sends a typed action to the Android client: tap, swipe, type, key/global action, or launch an installed app.
5. Android validates the active session and action policy, executes it, and returns an execution result.
6. The model observes again before deciding the next action. Never assume an action succeeded merely because it was requested.

The tool surface is intentionally generic. It must not grow into one tool per app or one tool per natural-language phrase.

## Initial tool contract

- get_device_state(): session and permission state; no screen content.
- get_screen(): current authorized foreground screenshot plus optional accessibility tree/text.
- perform_action(action): one typed action (tap, swipe, type_text, press_back, press_home, launch_app, scroll).
- request_user_approval(summary): create a visible approval request for a sensitive or externally consequential action; execution is blocked until approval is returned.
- end_session(): revoke the active control session and disconnect.

The model should normally issue one UI action at a time and re-observe. Batching blind sequences is discouraged.

## Android implementation boundaries

- AccessibilityService: inspect exposed nodes in the active window, perform semantic node actions, dispatch gestures, and enter text in a focused editable field.
- MediaProjection: capture the display only after the Android system consent flow; show an ongoing foreground notification while capture is active.
- Microphone/camera: separate runtime permissions and explicit, visible foreground use; not required for the first working milestone.
- The app must show connection state, active capture state, paired ChatGPT/session identity where available, a prominent stop control, and a session timeout.
- Android secure windows, protected content, permission prompts, and apps that intentionally hide accessibility content may prevent observation or interaction. No bypass is attempted.

## Safety policy

- Pairing uses a one-time, short-lived code or QR challenge. Do not embed a permanent shared secret in the APK.
- Use TLS for all network traffic; use short-lived session credentials, rotate/revoke them, and never log screenshots, message bodies, or typed content.
- The relay binds each device to an authenticated owner and accepts commands only from the paired authorized MCP session.
- Every command includes a session ID, monotonically increasing sequence number, expiry, and action type. Reject stale, duplicate, or out-of-session commands.
- Read-only observation and navigation can be allowed within an explicitly active session. Sending messages, posting, deleting, purchasing, transferring money, changing security settings, or sharing files require a clear, per-action confirmation on the phone.
- Stop/revoke must work locally even if the network is unavailable.
- Do not disable Google Play Protect or ask the user to weaken Android security to install the app.

## Delivery milestones

### M1 — Local device-control foundation
Refactor the existing local AccessibilityService into a typed action interface and add an explicit control-session state model. Add tests for action validation and service-unavailable cases.

### M2 — Screen observation
Add MediaProjection consent, a foreground capture service, a preview in PhonePilot, and screenshot delivery to the relay. Verify secure-window behavior and stop/revoke behavior.

### M3 — Secure relay
Implement per-device Durable Object sessions, one-time pairing, short-lived credentials, WebSocket reconnect, command correlation, expiry, and audit metadata without storing screen contents.

### M4 — Remote MCP tools
Expose the generic device tools through a remote MCP endpoint. Test the MCP endpoint independently before connecting ChatGPT. The availability of custom remote MCP connections in the user's ChatGPT client/account must be verified; a server alone does not create a ChatGPT connection.

### M5 — Closed-loop task execution
Exercise observation → single action → fresh observation across multiple unrelated apps. Add approval gates, timeouts, interruption recovery, and accessibility fallback behavior.

### M6 — Voice and additional device capabilities
Add voice interaction and then separately scoped microphone, camera, and file workflows. Each capability has its own permission and visible state.

## Current repository assessment

The current Android repository contains a single Activity and AccessibilityService. It has no network client, pairing flow, screenshot capture service, foreground session notification, relay, or MCP endpoint. The existing local command parser is a prototype and is not the product architecture. The current CI build for commit 69ccc288e418facdb62b8d25f59d3e42201f5674 completed successfully; this only validates the existing Android source, not the remote architecture.