# External API credentials and provider support

## Current status

MineReal-Game currently runs local GGUF models through the Android llama.cpp runtime. Game Studio now has a remote-generation adapter and a self-hosted Node.js gateway implementation under `server/development-gateway`. The Android app sends requests only to that HTTPS gateway using a separate MineReal session token; the gateway holds the upstream OpenAI key in its server environment. The gateway must still be deployed and configured before remote requests can work.

A string beginning with `sk-` resembles a secret API credential used by some API providers. The prefix and masked sample are not enough to establish that a key is genuine, active, correctly scoped, or compatible with a particular endpoint. Never test a user's key from source code, logs, commits, or chat messages.

## OpenAI-compatible authentication requirements

The OpenAI API uses HTTP Bearer authentication:

```http
Authorization: Bearer <secret>
```

A compatible integration must also configure the provider's documented base URL and model identifier. A key prefix alone does not establish compatibility with another vendor's service or an OpenAI-compatible proxy.

## Security requirements before implementation

- Do not embed a user API key in the APK, source tree, BuildConfig, resources, logs, analytics, crash reports, or model catalogue.
- Do not send a long-lived provider key directly from the Android client. The recommended production design is an authenticated MineReal-Game backend/proxy that stores the provider secret in server-side secret storage and applies per-user quotas and rate limits.
- The Android app should receive only a short-lived app session credential, never the upstream provider key.
- Keep cloud inference optional and separate from the local offline runtime. Disabling cloud access must not disable local GGUF inference.
- Treat provider, endpoint, model, permissions, quota, and billing as separate configuration/status fields. A syntactically plausible key is not proof of authorization or available credits.
- Never put a real key in tests. Use fake credentials and a local mock HTTP server for adapter tests.
- Redact credentials from all errors and request diagnostics.

## Acceptance checks for a future provider adapter

1. Explicit opt-in is required before any cloud request.
2. Provider configuration rejects non-HTTPS production endpoints.
3. Authentication is added as a Bearer header only at the trusted backend.
4. Requests have bounded timeouts, response sizes, and cancellation.
5. Handle authentication, permission, rate-limit, quota, and server errors distinctly without exposing secrets.
6. Verify model availability through provider metadata or a harmless health check performed by the backend, never by inferring validity from the key's text shape.
7. Add unit and integration tests using fake credentials before enabling the UI.

**Conclusion:** MineReal-Game supports OpenAI Responses API requests for Game Studio through the private MineReal Gateway. The actual `sk-` secret is configured server-side only; the masked or example key string supplied in chat is not tested, stored, or embedded. The gateway and Android integration are committed, but deployment and an end-to-end live request have not yet been verified.
