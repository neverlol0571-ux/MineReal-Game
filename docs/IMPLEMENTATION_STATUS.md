# Implementation status

## Implemented
- Native Android app shell with Jetpack Compose and read-only RAM snapshot.
- App-private workspace, local project creation and persistent task queue.
- Persistent local chat sessions and message history.\n- Durable project task orchestration ledger with dependency gating, explicit lifecycle transitions, bounded retries, cancellation and event journaling. One active task claim is enforced to match the single native model context.
- Runtime preferences for a soft 4–8 GB memory budget, 15–60 FPS target and opt-in network-tools setting.
- Project ZIP export and import through Android's Storage Access Framework. ZIP extraction rejects path traversal and caps extracted data at 512 MiB.
- Local GGUF file import into app-private storage with SHA-256 integrity fingerprint, persistent selection, safe catalog validation and deletion.
- Lead + four resident agent role definitions and two temporary role slots.
- Live five-second RAM/process-PSS/Android thermal telemetry and a conservative adaptive workload policy (agent concurrency/token hints).
- Pinned llama.cpp Android JNI binding and ARM64 CMake integration.
- Kotlin adapter implementing the project's streaming `ModelRuntime` interface.
- Chat UI controls for loading/unloading a GGUF model, local token streaming and cooperative stop requests.
- Android CI configured with the required NDK and CMake versions.

## Not yet verified or not implemented
- The native ARM64 integration is still awaiting a successful CI build; an earlier CI failure exposed an overly strict CMake source-match guard, which has now been corrected and is being rebuilt.
- Runtime inference speed, peak memory, model compatibility, thermal behavior and stop responsiveness have not yet been measured on the target phone.
- GPU/Vulkan/Adreno acceleration is not enabled; current integration targets the ARM64 CPU backend.
- Autonomous LLM agent orchestration, tool calling, agent-to-agent messaging and execution of claimed project tasks. The new orchestrator persists and validates task state only; it is not yet connected to model-driven agents.
- Generated-code sandbox execution, Gradle builds, APK compilation or game testing from inside the app.
- Full Android virtual machine, companion pairing, encrypted remote-control protocol or emulator loops.
- Inference-aware thermal scheduling; current governor only computes conservative workload hints.

## Safety and correctness boundaries
- The memory budget and FPS target are preferences, not hardware reservations or performance guarantees.
- GGUF files are stored in the app-private model catalog and validated before the native engine receives their paths.
- Chat history is persisted locally. Local inference does not require a cloud model or network fallback.
- Project archives are imported only into app-private storage. Archive path traversal is rejected and extraction is capped at 512 MiB.
- No root access or broad personal-file permission is requested.
- The native dependency is pinned to an exact upstream revision and its MIT license notice is retained in the repository.
