# Local model runtime integration

The Android app has a streaming runtime boundary and an ARM64 llama.cpp adapter. Model weights are not bundled; the user imports GGUF files into app-private storage.

## Model import and screening
- Import is staged in a temporary file, synced, and moved into the catalog only after the copy completes.
- The catalog checks the GGUF magic, supported header version (v2/v3), declared tensor count and metadata count, and computes SHA-256.
- Invalid GGUF files remain visible with a reason but cannot be selected or loaded; they can still be deleted.
- Header screening is not a full parser, tensor integrity check, compatibility guarantee, or benchmark. A model may pass the header check and still fail to load or exceed device memory.
- Import never silently downloads model weights.

## Memory mapping and runtime limits
- The Android adapter is based on the pinned upstream llama.cpp Android example. Its model loader uses llama.cpp model parameters; keep memory mapping enabled for file-backed GGUF weights where supported by the pinned backend.
- mmap does not turn storage into RAM and does not guarantee that a model larger than available RAM will run. It allows file-backed weight pages to be faulted in on demand and reclaimed by the OS when possible.
- KV cache, active tensor pages, compute buffers, native context and the Android process still require physical RAM.
- Do not compare GGUF file size directly with free RAM as a hard compatibility test. Treat it as an advisory signal only; validate with actual load, generation, memory-pressure and thermal tests.
- Benchmark candidate quantizations on the target device for memory, tokens/sec, heat and stability.
- Keep context length and thread count configurable within safe device budgets.
- Unload the model and pause generation on memory pressure, thermal warnings or user request.
- Never execute model output as shell commands without explicit tool policy and a constrained worker.

A placeholder backend must fail clearly rather than fabricate model responses. Text GGUF models are not video-generation models; video generation requires a separate compatible model and runtime.
