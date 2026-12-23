# External API providers

MineReal-Game has a foundation for optional OpenAI-compatible chat-completions endpoints.

## Providers
- OpenAI: https://api.openai.com/v1
- DeepSeek: https://api.deepseek.com/v1
- OpenRouter: https://openrouter.ai/api/v1
- Custom HTTPS endpoint: POST /chat/completions with Bearer authentication.

Model IDs are configurable; defaults are convenience values and may change at the provider.

## Credential handling
- API keys are encrypted with AES-256-GCM; the encryption key is generated and held by Android Keystore.
- Only ciphertext is stored in app-private SharedPreferences.
- Credentials are never written to project files, backups, logs, analytics or Git.
- HTTPS is required. Certificate validation is not disabled.
- Keys remain on the device and are not synced.
- Revoking a provider key at the provider immediately invalidates it.
- API use may incur provider charges. Set provider-side spending limits and review usage.
- The local GGUF runtime remains separate and usable without network access or an API key.

## Integration status
The client currently sends a single user prompt to /chat/completions. Settings UI, connection testing, chat-history routing, agent-role routing and tool calls are not yet integrated. Do not describe remote multi-agent orchestration as complete until that work is implemented and tested.
