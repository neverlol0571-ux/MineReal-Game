# MineReal development gateway

This private Node.js gateway lets Game Studio use the OpenAI Responses API without placing the upstream `sk-` API key inside the Android APK.

## Requirements

- Node.js 20 or newer.
- A private server under your control.
- TLS termination at a reverse proxy (the Android app accepts HTTPS only).
- A project-scoped OpenAI API key with access to the configured model.

## Configure server-side environment

Set these variables in the server's secret/environment manager. Do not put real values in Git, an APK, or chat messages.

- `OPENAI_API_KEY`: upstream OpenAI secret. The example `sk-` string in the project is not a real credential and will not authenticate.
- `MINEREAL_GATEWAY_TOKEN`: a separate random gateway access token, at least 32 characters. Keep it private and rotate it if exposed.
- `OPENAI_MODEL`: exact model ID enabled for this project (default in code: `gpt-6.3-astra`).
- `PORT`: optional local port (default 8787).

Run `npm start`. The process binds only to `127.0.0.1`; publish it only behind an HTTPS reverse proxy. Restrict inbound traffic at the proxy/firewall.

## Android configuration

In MineReal-Game → Settings → Remote AI for Game Studio:

1. Enter the HTTPS URL of this gateway (without a path, query, or fragment).
2. Enter the same model ID configured as `OPENAI_MODEL`.
3. Enter `MINEREAL_GATEWAY_TOKEN` in the session-token field. This is **not** the OpenAI `sk-` key.
4. Save the settings and explicitly enable remote API mode.

The gateway token is stored encrypted with Android Keystore AES-GCM. The OpenAI key remains only in the server environment.

## Endpoint contract

`POST /v1/development/generate`

Request headers:
- `Authorization: Bearer <MINEREAL_GATEWAY_TOKEN>`
- `Content-Type: application/json`

Request body:
- `model`: must exactly match `OPENAI_MODEL`.
- `input`: 1–33 user/assistant text messages.
- `max_output_tokens`: 1–8192.

The gateway sends the request to `https://api.openai.com/v1/responses` with `store: false`, then returns `{ "output_text": "..." }`. It never returns the upstream key to the app.

## Limits and production notes

- The current shared gateway token is suitable only for a private, single-developer deployment. Do not distribute an APK containing a shared gateway token. For multi-user/public deployment, replace it with per-user short-lived sessions and server-side identity/rate-limit enforcement.
- The server applies a basic in-memory per-IP limit (20 requests/minute), a 64 KiB request-body cap, an 8,192 output-token cap, and a 90-second upstream timeout.
- The gateway receives prompts, task descriptions, and bounded project-file excerpts sent by Game Studio. Do not enable remote mode for private project data unless you intend to send that content to the configured provider.
- The remote adapter currently returns a complete response rather than token-by-token streaming.
- The server has not been deployed by this repository change. Remote mode becomes usable only after you deploy the gateway and configure its URL and token in the app.
