# Local model runtime integration

The Android app has a streaming runtime boundary and an ARM64 llama.cpp adapter. Model weights are not bundled; the user imports GGUF files into app-private storage.

## Model import and screening
- Import is staged in a temporary file, synced, and moved into the catalog only after the copy completes.
- The catalog checks the GGUF magic, supported header version (v2/v3), declared tensor count and metadata count, and computes SHA-256.
- Invalid GGUF files remain visible with a reason but cannot be selected or loaded; they can still be deleted.
- Header screening is not a full parser, tensor integrity check, compatibility guarantee, or benchmark. A model may pass the header check and still fail to load or exceed device memory.
- Import never silently downloads model weights.

## Runtime and device limits
- Benchmark candidate quantizations on the target device for memory, tokens/sec, heat and stability.
- Keep context length and thread count configurable within safe device budgets.
- Unload the model and pause generation on memory pressure, thermal warnings or user request.
- Never execute model output as shell commands without explicit tool policy and a constrained worker.

A placeholder backend must fail clearly rather than fabricate model responses. Text GGUF models are not video-generation models; video generation requires a separate compatible model and runtime.
