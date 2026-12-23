import http from "node:http";
import { timingSafeEqual } from "node:crypto";

const PORT = Number(process.env.PORT || 8787);
const OPENAI_API_KEY = process.env.OPENAI_API_KEY || "";
const GATEWAY_TOKEN = process.env.MINEREAL_GATEWAY_TOKEN || "";
const OPENAI_MODEL = process.env.OPENAI_MODEL || "gpt-6.3-astra";
const MAX_BODY_BYTES = 64 * 1024;
const MAX_OUTPUT_TOKENS = 8192;
const WINDOW_MS = 60_000;
const MAX_REQUESTS_PER_WINDOW = 20;
const clients = new Map();

if (!OPENAI_API_KEY.startsWith("sk-")) throw new Error("OPENAI_API_KEY must be configured in the server environment");
if (GATEWAY_TOKEN.length < 32) throw new Error("MINEREAL_GATEWAY_TOKEN must contain at least 32 characters");

function equalSecret(left, right) {
  const a = Buffer.from(left);
  const b = Buffer.from(right);
  return a.length === b.length && timingSafeEqual(a, b);
}

function rateLimit(address) {
  const now = Date.now();
  const entry = clients.get(address);
  if (!entry || now - entry.start >= WINDOW_MS) {
    clients.set(address, { start: now, count: 1 });
    return true;
  }
  entry.count += 1;
  if (clients.size > 1000) {
    for (const [key, value] of clients) if (now - value.start >= WINDOW_MS) clients.delete(key);
  }
  return entry.count <= MAX_REQUESTS_PER_WINDOW;
}

function send(res, status, body) {
  const data = JSON.stringify(body);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  res.end(data);
}

async function readJson(req) {
  let total = 0;
  const chunks = [];
  for await (const chunk of req) {
    total += chunk.length;
    if (total > MAX_BODY_BYTES) throw new Error("request_too_large");
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8"));
}

function extractOutputText(response) {
  const pieces = [];
  for (const item of response.output || []) {
    if (item.type !== "message") continue;
    for (const part of item.content || []) {
      if (part.type === "output_text" && typeof part.text === "string") pieces.push(part.text);
    }
  }
  return pieces.join("\n").trim();
}

const server = http.createServer(async (req, res) => {
  if (req.method !== "POST" || req.url !== "/v1/development/generate") {
    return send(res, 404, { error: "not_found" });
  }

  const authorization = req.headers.authorization || "";
  const supplied = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!equalSecret(supplied, GATEWAY_TOKEN)) return send(res, 401, { error: "unauthorized" });

  const address = req.socket.remoteAddress || "unknown";
  if (!rateLimit(address)) return send(res, 429, { error: "rate_limited" });

  let input;
  try {
    input = await readJson(req);
  } catch {
    return send(res, 400, { error: "invalid_request_body" });
  }

  const messages = Array.isArray(input.input) ? input.input : [];
  if (messages.length < 1 || messages.length > 33 ||
      messages.some(item => !["user", "assistant"].includes(item?.role) ||
        typeof item?.content !== "string" || item.content.length > 12_000)) {
    return send(res, 400, { error: "invalid_input_messages" });
  }
  if (input.model !== OPENAI_MODEL) return send(res, 400, { error: "model_not_allowed" });
  const maxOutput = Number(input.max_output_tokens || 2048);
  if (!Number.isInteger(maxOutput) || maxOutput < 1 || maxOutput > MAX_OUTPUT_TOKENS) {
    return send(res, 400, { error: "invalid_output_limit" });
  }

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 90_000);
  try {
    const upstream = await fetch("https://api.openai.com/v1/responses", {
      method: "POST",
      headers: {
        "authorization": `Bearer ${OPENAI_API_KEY}`,
        "content-type": "application/json"
      },
      body: JSON.stringify({
        model: OPENAI_MODEL,
        input: messages,
        max_output_tokens: maxOutput,
        store: false
      }),
      signal: controller.signal
    });
    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const status = upstream.status === 401 ? 502 :
        upstream.status === 429 ? 429 : 502;
      return send(res, status, {
        error: upstream.status === 429 ? "provider_rate_or_quota_limit" : "provider_request_failed",
        provider_status: upstream.status
      });
    }
    const outputText = extractOutputText(data);
    if (!outputText) return send(res, 502, { error: "empty_provider_response" });
    return send(res, 200, { output_text: outputText, model: OPENAI_MODEL });
  } catch (error) {
    return send(res, 502, { error: error?.name === "AbortError" ? "provider_timeout" : "provider_unavailable" });
  } finally {
    clearTimeout(timeout);
  }
});

server.listen(PORT, "127.0.0.1", () => {
  process.stdout.write(`MineReal development gateway listening on 127.0.0.1:${PORT}\n`);
});
