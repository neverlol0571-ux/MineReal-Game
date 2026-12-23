# Local model strategy: phone first, desktop later

This is a hardware-tiered shortlist, not a hard-coded promise that every model will run on every device. Model releases, quantizations, licenses and runtime support change; the app must validate the exact model card and actual GGUF before offering it.

## Android phone (current priority)

Target device class: Android ARM64 phone with around 12 GB physical RAM and ample persistent storage, but the actual free RAM varies. Model file size is storage (ROM) usage; loading it also consumes RAM for weights, KV cache, runtime buffers and other allocations. Keep only one heavyweight model resident by default. Storage capacity alone does not make a model runnable.

| Role | Responsibility | Model/runtime policy |
|---|---|---|
| programmer_core | Core logic, data models and algorithms | Reuse the selected coding model; no separate resident copy. |
| programmer_ui | Compose UI, state handling, accessibility and UX | Same loaded model with a UI-focused role prompt. |
| programmer_integration | Module boundaries, storage, APIs and migrations | Same loaded model with integration-focused context. |
| universal | Lead assistant, whole-task analysis, coordination and synthesis | Qwen2.5-Coder 7B Q4_K_M is the preferred quality candidate after live RAM preflight; Qwen2.5-Coder 3B Q4_K_M is the fallback. |
| tester_functional | Positive, negative, boundary and acceptance scenarios | Combine model review with deterministic JVM tests and static analysis. |
| tester_regression | Regression, reliability, privacy and trust-boundary review | Combine model review with deterministic tests; never claim execution unless CI/device tests actually ran. |
| researcher | Compare approaches using project files and model knowledge; record trade-offs and uncertainty | No invented citations or claims of external research. Network research remains unavailable until a real, explicitly enabled network executor is implemented. |

Phone selection rule: allow the user to store the 7B Q4_K_M model even when it is not currently safe to load. Before loading, measure available RAM and apply a safety margin for Android, the context/KV cache and runtime allocations. Start with a short context; benchmark load time, tokens/sec, peak process memory, thermal response and representative coding tasks. If the 7B preflight fails or Android reports memory pressure, automatically offer/use the 3B fallback without repeatedly retrying. Qwen's published GGUF catalog lists 7B Q4_K_M at about 4.68 GB, Q5_K_M at 5.44 GB and Q6_K at 6.25 GB on storage. Larger quantizations preserve more model precision but also raise RAM demand. Keep model downloads explicit; never download multi-gigabyte files silently.

## Windows desktop (future)

Use hardware tiers rather than one universal model:

- 8–16 GB system RAM, integrated graphics: small 3B–7B quantized coder; one model resident.
- 16–32 GB RAM, 8–12 GB VRAM: evaluate 7B–14B quantized coder, with context and GPU offload benchmarked.
- 32–64 GB RAM, 16–24 GB VRAM: evaluate 14B–32B class models, including Qwen coder and Devstral-family candidates when runtime/license permit.
- 64 GB+ RAM and 24 GB+ VRAM or capable unified memory: evaluate larger agentic coding models; Qwen3-Coder-Next is an 80B-total-parameter MoE model (about 48.4 GB for the published Q4_K_M GGUF) and is desktop-class; only 3B active parameters does not mean only 3B worth of weights need to be stored/resident.

These are screening tiers, not guaranteed minimum requirements. Actual quantized file size, KV cache, runtime buffers, context length and GPU backend determine whether a model fits. Keep the distinction explicit in UI: 'Место на накопителе' is the model file size; 'ОЗУ при запуске' is measured/estimated separately and can be substantially higher.

## Model selection principles

1. The seven logical roles share one native model context and run sequentially on Android; role separation is prompt, context and permission policy, not seven simultaneously loaded model copies.
2. Prefer official model cards and downloadable quantizations with clear licenses.
3. Keep model identity separate from agent identity. A role is a prompt, tools and permissions; it need not own a dedicated model copy.
4. Benchmark the user's actual project tasks rather than ranking models only by public leaderboard scores.
5. Record model version, quantization, context, backend, speed, peak memory, quality score and failure rate.
6. The universal assistant coordinates the other six roles and receives extra context only while active.
7. If a model cannot fit safely, fall back to a smaller one and explain the quality trade-off.
8. For multimodal generation, use a separate image/video model adapter; a text-only coding GGUF cannot generate images or video.
