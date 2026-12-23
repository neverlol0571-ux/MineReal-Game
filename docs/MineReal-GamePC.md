# MineReal-GamePC — Windows 10 / Windows 11 edition

> Product requirement recorded for the future desktop edition. This document is a design commitment, not a claim that the Windows app already exists.

## Product goal

MineReal-GamePC is the Windows 10 and Windows 11 edition of MineReal-Game. It provides the same three work modes (Text AI, Media AI, Game Studio), a local-first workspace, model management, and the multi-agent development team. Desktop hardware should allow larger local models and more parallel work than the phone edition when the detected machine can support it.

## First-run hardware discovery

Detect, where Windows APIs expose them:

- OS edition, version, build, architecture and available system APIs.
- Physical and logical CPU core counts, processor model, instruction-set support and current load.
- GPU names, vendor/device IDs, dedicated/shared memory, driver version, DirectX feature levels and available compute backends (for example CUDA, Vulkan or DirectML).
- Installed RAM, available RAM, memory speed/type when reliably exposed.
- All relevant storage volumes: filesystem, total/free space, SSD/HDD/NVMe classification when reliably exposed, and the volume containing model/workspace data.
- Power state, battery status on portable PCs, thermal sensors only when exposed by supported hardware.
- Runtime/backend versions and model file formats/quantizations supported by the installed runtime.

Every field must include a source and confidence/availability state. Never invent a GPU or infer a dedicated GPU from a marketing name alone.

## Automatic performance / quality tuning

Build a capability profile, then benchmark a small safe workload. Select model family, quantization, context length, GPU offload, batch size, parallel agents and cache limits from measured capacity. Optimize for a user-selected balance between quality and responsiveness.

- Presets: Quality, Balanced (default), Performance, and Custom.
- Re-evaluate after hardware/driver/runtime changes and when memory pressure or thermal conditions change.
- Never allocate all available RAM/VRAM. Keep OS, display, workspace, build tools and other applications headroom.
- Do not silently download multi-gigabyte models. Show exact size, storage destination, license and estimated memory before download.
- A failed benchmark must fall back to a safe profile, not repeatedly retry a crashing configuration.
- Persist the user's manual overrides and provide a one-click restore-to-recommended action.

## Model and agent orchestration

The desktop version can use larger coding and multimodal models when actual hardware permits. Keep model adapters separate from agent roles so models can be upgraded without changing the team design. The lead developer receives the largest context and highest scheduling priority; the other agents are loaded on demand and can share one model sequentially when resources are limited.

## Minimum product requirements

- Windows 10 22H2 and supported Windows 11 releases, x64 first.
- Hardware inventory must degrade gracefully on unsupported devices or restricted permissions.
- No root/admin requirement for ordinary model inference and workspace operations.
- Local project data by default; network providers require explicit opt-in.
- Show detected hardware, selected profile, estimated/observed memory, and why each automatic setting was chosen.
- Build and package Windows installers only after signing, update, rollback and clean-install tests are in place.

## Relationship to Android

The Android edition and PC edition share the capability-profile schema, model catalog metadata, quality/performance policy and agent-role definitions. Hardware probes and inference backends remain platform-specific. A setting is a target budget, not a promise that the operating system will reserve that resource.
