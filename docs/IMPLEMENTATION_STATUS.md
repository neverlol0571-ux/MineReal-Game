# Implementation status

## Implemented
- Native Android app shell with Jetpack Compose and read-only RAM snapshot.
- App-private workspace, local project creation and persistent task queue.
- Persistent local chat sessions and message history.
- Runtime preferences for a soft 4–8 GB memory budget, 15–60 FPS target and opt-in network-tools setting.
- Project ZIP export and import through Android's Storage Access Framework. ZIP extraction rejects path traversal and caps extracted data at 512 MiB.
- Local GGUF file import into app-private storage with SHA-256 integrity fingerprint, persistent selection, safe catalog validation and deletion.
- Lead + four resident agent role definitions and two temporary role slots.
- Live five-second RAM/process-PSS/Android thermal telemetry and a conservative adaptive workload policy (agent concurrency/token hints).
- CI workflow for debug APK assembly.

## Explicitly not implemented
- On-device LLM inference: no native backend or model execution is shipped yet.
- Agent orchestration, autonomous task execution, tool calling or agent-to-agent messaging.
- Generated-code execution, Gradle builds, APK compilation or game testing in a sandbox.
- Full Android virtual machine, companion pairing, encrypted remote-control protocol or emulator loops.
- Actual inference-aware thermal scheduler integration; the current governor only computes conservative hints for a future executor.

## Safety and correctness boundaries
- The memory budget and FPS target are preferences, not hardware reservations or performance guarantees.
- Importing a GGUF file only stores and fingerprints it; it does not load or run the model.
- Chat history is persisted locally; the current UI clearly marks that generated AI replies are unavailable.
- Project archives are imported only into app-private storage. Archive path traversal is rejected and extraction is capped at 512 MiB.
- No root access or broad personal-file permission is requested.


## Generation orchestration milestone
- Added a streaming `ModelRuntime` contract with load, cancellation and unload lifecycle.
- Added a single-flight `GenerationCoordinator` that validates model paths against the private catalog, bounds prompt history and output token limits, persists completed turns, and reports lifecycle states.
- The active backend remains `UnavailableModelRuntime`; no local answer generation is claimed yet.
- Reference Android implementation research: official llama.cpp Android example and NDK build guidance are documented in `docs/GENERATION_PIPELINE.md`. Native integration is the next major engineering block.
