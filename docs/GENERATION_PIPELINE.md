# Generation pipeline

## Native inference integration
- The app now packages the official llama.cpp Android JNI example binding, pinned to upstream commit `f685afc53a2a937365b2e3436a59dd7a2749f6d3`.
- CMake fetches that exact source revision and builds the Android native `ai-chat` library for `arm64-v8a`; the app does not fetch models or call a hosted inference API.
- Kotlin `LlamaCppModelRuntime` adapts the upstream engine to the project's `ModelRuntime` contract.
- The model catalog still copies GGUF files into app-private storage and validates paths before the coordinator calls the runtime.
- The chat UI now exposes model load/unload, local token streaming, and a stop action.
- Native model access is serialized by the upstream single-threaded inference dispatcher.
- Chat history is mirrored across requests. Switching to a different chat rebuilds the native context from a bounded transcript to avoid cross-session context leakage.

## Build requirements
- JDK 17
- Android SDK 36
- Android NDK `29.0.13113456`
- CMake `3.31.6`
- Android ABI `arm64-v8a`
- Internet is required at build time for CMake FetchContent to retrieve the pinned llama.cpp source. Runtime inference itself is local and does not require network access.

## Current limits
- The backend is CPU/ARM64 oriented; no Vulkan or Adreno GPU inference path is enabled.
- The app currently builds only the `arm64-v8a` ABI.
- Output is capped at 1024 tokens by the adapter even though the coordinator supports a larger general limit.
- Model load time, memory use, token speed, thermal behavior, and cancellation must still be validated on the target phone with real GGUF files.
- The Android CI build has to pass before this integration can be considered build-verified.
- Project tasks can now be executed through bounded role prompts (lead, architect, engineer, QA, security) using the one local model context. Results and state transitions are persisted in the private task ledger.\n- This is sequential role-based execution, not five simultaneous independent agents. It does not yet edit project files, execute generated code, run Gradle, build APKs or test games.

## Operational safeguards
1. The coordinator validates every selected model path against the app-private catalog before loading.
2. One native model context is used at a time.
3. Network tools remain disabled by default; llama.cpp inference does not silently fall back to a cloud model.
4. The memory budget and FPS preference are advisory. Android retains control of process memory and CPU scheduling.
5. Native generation cancellation requests the upstream engine's cooperative stop and unload path; the device must be tested for responsiveness under load.
