# Local model runtime integration

The Android app currently defines a backend contract but does not bundle model weights or native inference.

## Required next integration
- Build a pinned llama.cpp Android ARM64 JNI backend (or another audited on-device runtime).
- Keep model files in app-private storage and verify SHA-256 before loading.
- Import model files through Android document picker; do not silently download large weights.
- Benchmark candidate quantizations on the target device for memory, tokens/sec, heat and stability.
- Keep context length and thread count configurable within safe device budgets.
- Unload the model and pause generation on memory pressure, thermal warnings or user request.
- Never execute model output as shell commands without explicit tool policy and a constrained worker.

The ModelRuntime interface is the boundary for that implementation. A placeholder backend must fail clearly rather than fabricate model responses.
