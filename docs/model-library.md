# MineReal-Game model library

## Product structure

The app exposes four independent catalog sections:

- **Text** — ordinary conversation, reasoning, translation, summarization and writing.
- **Media** — image generation/editing, video generation, audio, speech and vision. Entries must declare the required runtime/backend; a GGUF text model is not assumed to generate images or video.
- **Game** — game-specific coding, gameplay logic, world/NPC/dialogue generation, asset assistance, testing and optimization. This category is intentionally broad and can contain many model variants.
- **Agent helpers** — models available to the main developer agent as specialist assistants.

The main developer model is a distinct selection (requested default ID: `f16-7b`). The developer can enable up to seven installed helper agents. Each helper has an independent on/off toggle. Disabling a model only detaches it from the active team; it does not delete or recompress its downloaded weights.

## Per-model metadata

Every catalog record must provide, where the publisher exposes it:

- display name, publisher, stable ID and category;
- parameter count in billions (for example, 7B = 7.0);
- exact quantization (Q2_K, Q3_K, Q4_K_M, Q5_K_M, Q6_K, Q8_0, F16, BF16, etc.);
- exact artifact byte size, architecture, GGUF/runtime format and context length;
- estimated memory requirements (advisory, not a compatibility guarantee);
- supported languages, capabilities and recommended roles;
- license, official source, HTTPS download URL and SHA-256 digest.

Do not invent sizes, quantizations, RAM requirements, checksums or download links. If a publisher does not publish a value, show it as unknown rather than guessing. The catalogue schema is designed for hundreds of records, while the initial catalogue should only include entries whose metadata and artifacts can be verified.

## Packaging and lifecycle

A small catalogue/manifest and app code ship in the APK. Large model weights do not. They are downloaded only after the user chooses a model. Optional compression is evaluated per artifact; repeated ZIP wrapping is not a meaningful size strategy for already-quantized GGUF files and increases install complexity.

Download lifecycle:
1. User taps Download and sees exact expected size and free-space check.
2. Stream to a temporary file with progress and cancellation.
3. Verify SHA-256 against the trusted manifest.
4. Validate GGUF header and supported architecture/runtime.
5. Atomically move into private model storage and mark Installed.
6. Only Installed models can be enabled. Off keeps the model on disk; Delete is a separate explicit action.

A downloaded model is never silently removed when switched off. The model library can grow to hundreds of metadata entries without placing hundreds of weight files in the APK.

## Agent execution and resource safety

The main developer agent selects up to seven enabled helpers based on task requirements and their declared capabilities. The device must not load every selected model into RAM simultaneously by default. The runtime scheduler should load a helper when its turn starts, unload or release it when appropriate, and obey memory/thermal preflight. UI selection count is not a promise of simultaneous inference. F16 7B is a requested model identity, not proof that a particular F16 artifact will fit the device; its exact artifact and memory profile must be checked before activation.

## Status

The Kotlin metadata and selection primitives are implemented in `ModelLibrary.kt`. They validate catalogue records, filter by category/search, enforce a maximum of seven installed helper selections, and distinguish installation state from the on/off toggle. `ModelArtifactDownloader.kt` now provides a cancellable coroutine-based HTTPS download path with redirect restrictions, exact-size enforcement, SHA-256 verification, GGUF header screening and atomic installation into a caller-supplied private directory. The Android manifest now permits network access for this explicit download feature; network tools remain opt-in elsewhere. A signed remote catalogue, persistent install registry, user-facing download/toggle UI, and runtime orchestration still need implementation and testing.
