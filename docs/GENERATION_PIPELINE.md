# Generation pipeline

## What is present
- `ModelRuntime` exposes suspendable model loading, streaming text deltas, cancellation and unload.
- `GenerationCoordinator` validates that a model is inside the app-private model catalog, limits generation to one active native context, stores user/assistant turns, and publishes explicit lifecycle states.
- Conversation context is bounded to the latest 48 messages; max output is capped at 4096 tokens at the coordinator boundary.
- Cancellation is propagated to the backend and coroutine. Native implementations must make cancel thread-safe and must not free a context while generation is using it.

## Important limitation
The repository still uses `UnavailableModelRuntime`. This is a tested integration boundary, not a working GGUF inference engine. Importing a GGUF file does not run it. An ARM64 native backend, tokenizer/context configuration, JNI implementation, and device benchmarks are still required before the app can answer locally.

## Required native backend contract
1. Validate model path against `ModelCatalog` before JNI.
2. Keep one native context per loaded model and serialize calls.
3. Stream decoded UTF-8 deltas; do not emit partial invalid UTF-8 sequences.
4. Support cooperative cancellation and deterministic context teardown.
5. Apply memory/thermal governor hints before loading and between generation batches.
6. Never silently fall back to a network model.
