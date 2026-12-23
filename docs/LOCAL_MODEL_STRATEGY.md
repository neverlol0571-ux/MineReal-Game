# Local model strategy: phone first, desktop later

This is a hardware-tiered shortlist, not a hard-coded promise that every model will run on every device. Model releases, quantizations, licenses and runtime support change; the app must validate the exact model card and actual GGUF before offering it.

## Android phone (current priority)

Target device class: Android ARM64 phone with around 12 GB physical RAM, but the actual free memory varies. Keep only one heavyweight model resident by default.

| Role | Initial model family to evaluate | Policy |
|---|---|---|
| Lead developer / principal programmer | Qwen2.5-Coder 3B Instruct Q4_K_M (about 2.1 GB weights); promote to Qwen2.5-Coder 7B Instruct Q4_K_M (about 4.68 GB weights) only when measured free RAM has enough additional headroom for KV cache and runtime buffers | 3B is the phone default. Give the lead role the largest context and scheduling priority. The 7B weights alone exceed the roughly 4 GB free RAM shown in the user's device screenshot, so it is not the safe initial choice. |
| Three programmers | Reuse the lead model sequentially; optionally a smaller Qwen2.5-Coder 3B or DeepSeek-Coder 1.3B GGUF for narrow tasks | Do not keep three copies loaded. Specialize prompts and tool permissions by role. |
| Universal assistant | DeepSeek-Coder-V2-Lite (16B total) is not a phone default; on phone use the loaded lead model rather than keeping a separate DeepSeek model resident | Do not mistake active MoE parameters for total resident model size. |
| Two testers | Reuse the lead model for code review and pair it with deterministic tests, linters and static analyzers | A language model does not replace executable tests. |
| Researcher | Use a compact general model when offline; optional network research only after explicit user opt-in | Research should be scheduled, bounded and cancellable. |

Phone selection rule: start with Qwen2.5-Coder-3B Q4_K_M and a small safe context, then benchmark load time, tokens/sec, peak process memory, thermal response and a representative coding task. The official GGUF catalog lists this quantization at about 2.1 GB; 7B Q4_K_M is about 4.68 GB before runtime overhead. See the official model cards before importing: Qwen2.5-Coder-3B-Instruct-GGUF and Qwen2.5-Coder-7B-Instruct-GGUF. Promote a larger quantization only if the device remains stable with OS headroom. The app must not auto-download a model.

## Windows desktop (future)

Use hardware tiers rather than one universal model:

- 8–16 GB system RAM, integrated graphics: small 3B–7B quantized coder; one model resident.
- 16–32 GB RAM, 8–12 GB VRAM: evaluate 7B–14B quantized coder, with context and GPU offload benchmarked.
- 32–64 GB RAM, 16–24 GB VRAM: evaluate 14B–32B class models, including Qwen coder and Devstral-family candidates when runtime/license permit.
- 64 GB+ RAM and 24 GB+ VRAM or capable unified memory: evaluate larger agentic coding models; Qwen3-Coder-Next is an 80B-total-parameter MoE model and its full weights still require substantial storage/memory despite only 3B active parameters.

These are screening tiers, not guaranteed minimum requirements. Actual quantized file size, KV cache, runtime buffers, context length and GPU backend determine whether a model fits.

## Model selection principles

1. Prefer official model cards and downloadable quantizations with clear licenses.
2. Keep model identity separate from agent identity. A role is a prompt, tools and permissions; it need not own a dedicated model copy.
3. Benchmark the user's actual project tasks rather than ranking models only by public leaderboard scores.
4. Record model version, quantization, context, backend, speed, peak memory, quality score and failure rate.
5. The lead programmer is the highest-priority role, not an always-on process. It receives extra context and memory budget only while active.
6. If a model cannot fit safely, fall back to a smaller one and explain the quality trade-off.
7. For multimodal generation, use a separate image/video model adapter; a text-only coding GGUF cannot generate images or video.
