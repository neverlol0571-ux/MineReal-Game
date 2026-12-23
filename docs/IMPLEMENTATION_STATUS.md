# Implementation status

## Implemented
- Explicit local memory store with isolated global and per-project namespaces, bounded entries, safe project identifiers and user-controlled deletion.
- Global notes are included in ordinary local assistant prompts; global and selected-project notes are included in agent task prompts with explicit context labels.
- Settings UI supports creating, viewing and deleting global or selected-project memory notes. Memory is never silently extracted from conversations.
- Native Android app shell with Jetpack Compose and read-only RAM snapshot.
- App-private workspace, local project creation and persistent task queue.
- Persistent local chat sessions and message history.
- Durable project task orchestration ledger with dependency gating, explicit lifecycle transitions, bounded retries, cancellation and event journaling.\n- Local role-based task runner connected to the single GGUF model context. The UI can queue work, load the selected model, execute a bounded batch of up to six tasks and persist generated results by role.
- Runtime preferences for a soft 4–8 GB memory budget, 15–60 FPS target and opt-in network-tools setting.
- Project ZIP export and import through Android's Storage Access Framework. ZIP extraction rejects path traversal and caps extracted data at 512 MiB.
- Local GGUF file import into app-private storage with SHA-256 integrity fingerprint, persistent selection, safe catalog validation and deletion.
- Lead + four resident agent role definitions and two temporary role slots.
- Project-scoped workspace file tools for bounded listing, UTF-8 text reads and writes; relative-path validation, canonical-root checks, symlink rejection, extension allowlist and per-operation size limits.
- Compose project file browser/editor for listing the project root, opening supported text files and saving bounded edits into app-private project storage.
- Local task runner now passes a bounded project file listing and small Markdown context to the model. It can apply up to six explicitly marked generated text-file blocks through the same path/extension/size checks; generated code is not executed.
- Live five-second RAM/process-PSS/Android thermal telemetry and a conservative adaptive workload policy (agent concurrency/token hints).
- Pinned llama.cpp Android JNI binding and ARM64 CMake integration.
- Kotlin adapter implementing the project's streaming `ModelRuntime` interface.
- Chat UI controls for loading/unloading a GGUF model, local token streaming and cooperative stop requests.
- Android CI configured with the required NDK and CMake versions.

## Not yet verified or not implemented
- The local memory store, dependency-aware planning, QA evidence integration, and prompt-level recovery guidance are included in PR #3.
- The expanded assistant PR requires a successful CI run for its latest commit before its APK can be considered validated. CI executes JVM unit tests and assembles an ARM64 debug APK.
- Runtime inference speed, peak memory, model compatibility, thermal behavior and stop responsiveness have not yet been measured on the target phone.
- GPU/Vulkan/Adreno acceleration is not enabled; current integration targets the ARM64 CPU backend.
- Independent simultaneous LLM agents and agent-to-agent negotiation are not implemented. Role profiles run sequentially through one model context. A local model-driven task planner now creates a bounded dependency graph and persists validated role tasks atomically.
- Model-driven multi-round tool calling, robust patch/diff application, project-wide semantic indexing and autonomous code repair loops. Current file generation uses a strict marked-block response format and applies at most six text files per task.\n- Generated-code sandbox execution, Gradle builds, APK compilation or game testing from inside the app.
- Full Android virtual machine, companion pairing, encrypted remote-control protocol or emulator loops.
- Inference-aware thermal scheduling; current governor only computes conservative workload hints.

## Safety and correctness boundaries
- The memory budget and FPS target are preferences, not hardware reservations or performance guarantees.
- GGUF files are stored in the app-private model catalog and validated before the native engine receives their paths.
- Chat history is persisted locally. Local inference does not require a cloud model or network fallback.
- Project archives are imported only into app-private storage. Archive path traversal is rejected and extraction is capped at 512 MiB.
- No root access or broad personal-file permission is requested.
- The native dependency is pinned to an exact upstream revision and its MIT license notice is retained in the repository.


## Project inspection
- Added a bounded, read-only workspace inspector that walks at most 300 files and 64 pending directories, checks common Gradle/Android project markers and reports likely missing build prerequisites.
- The inspection is static only: it does not execute project code, invoke Gradle or claim that a build succeeded.
- The main workspace screen exposes the inspection report and performs the scan off the UI thread.
- Added a second static build-readiness preflight for Android debug APK projects. It checks Gradle settings/build files, wrapper, Android plugin, compileSdk, manifest, source files and test folders without executing project scripts. The result is displayed in the project UI; it is not a build and does not claim an APK was produced.
- Extracted the build-readiness rules into a deterministic pure evaluator and added JVM unit tests for valid Android prerequisites, missing build files and truncated scans. These tests are part of the Android Gradle test source set.

## QA evidence and build preflight
- QA-role tasks now receive bounded excerpts of relevant root-level source, Gradle and manifest files where available, plus the recursive static BuildReadinessAnalyzer report.
- The QA prompt explicitly distinguishes static inspection from executing tests or compiling; the agent is instructed not to claim that commands ran.
- A single queue execution now allows up to 12 task transitions, enough to process the maximum 8-step planner output in one pass, subject to retries and failures.
- This remains a single-model sequential workflow. Static readiness is not a substitute for Gradle tests or an APK build.

## Local task planning
- The selected local model can turn a project goal into a bounded 2–8 step plan with role assignments and prerequisite indices.
- The parser rejects unknown roles, malformed task descriptions, duplicate or forward dependencies, oversized plans and plans without a QA stage.
- The orchestrator converts prerequisite indices to durable task IDs and writes the full plan in one ledger update. Dependencies only point to earlier tasks, preventing cycles by construction.
- Tasks remain sequential because the app uses one native model context; dependency gating prevents downstream work from starting before prerequisites complete.

## Task recovery
- Durable tasks left in `RUNNING` after Android reclaims the process are recovered to `QUEUED` at the next batch start.
- Recovery preserves the attempt counter, records an event and avoids permanently stuck tasks. It does not claim that partially generated output was completed.

## Task failure feedback loop
- Local task failures are classified into model/runtime, memory/thermal, workspace I/O, output-protocol and unknown categories.
- Retry prompts include the previous failure text plus category-specific recovery steps for memory/thermal, model runtime, workspace I/O, output protocol and unknown failures.
- Retryable failures are routed to the engineer role and capped at three total attempts. The task ledger preserves the latest error for UI diagnosis.
- Added JVM tests for classification categories and diagnostic message bounds.
- This is a prompt-level repair loop only: it does not execute generated code or claim that a project test/build passed.

## Safer multi-file agent changes
- Before applying generated file blocks, the executor snapshots all target paths and verifies that the current project state still matches the snapshot.
- If any individual write fails, it attempts to restore every target path from the pre-change snapshot instead of leaving a known partial batch.
- Rollback failure is reported explicitly; the retained snapshot remains available for manual recovery.
- This is best-effort sequential recovery, not an atomic filesystem transaction. A process/device interruption during restore can still require manual recovery.

## Static dependency graph
- Added a bounded, read-only project dependency analyzer for Kotlin/Java imports and Gradle project-module references.
- The analyzer traverses a capped workspace tree, limits source excerpts and total analysis input, and reports when the scan was truncated.
- QA tasks receive the dependency report alongside static build-readiness evidence. The report explicitly does not claim that compilation or tests were executed.
- Added JVM tests for source import edges, Gradle module dependencies and external imports.


## File-output transaction validation
- If the model emits any malformed, unsafe, duplicate or over-limit file block, the workspace executor rejects the complete batch before writing any file.
- The task runner records rejected file output as a retryable output-protocol failure instead of marking the task completed with unapplied changes.
- This avoids silently accepting a partial subset of a mixed valid/invalid model response.


## Саморазвивающийся интерфейс
- Добавлен локальный движок UI Evolution: модель предлагает только декларативные цветовые токены и градиенты в строгом JSON-формате.
- Предложения проверяются по allowlist полей, формату цветов и минимальному контрасту текста; произвольный Kotlin/XML/скрипты не исполняются.
- При включённой настройке приложение после обычного ответа локальной модели может автоматически создать новый вариант дизайна, не чаще одного раза за 12 часов.
- Тема применяется сразу к базовой палитре Compose, верхней панели, навигации и карточкам; предыдущая тема доступна для отката.
- История и настройки хранятся локально. Автообновление требует загруженную совместимую локальную модель и не выполняется непрерывно в фоне.
- Добавлены JVM-тесты проверки JSON, цветов, контраста, сохранения, интервала автообновления и отката.

## Workspace index durability
- The workspace index is no longer silently replaced with an empty catalog when JSON is malformed; reads and mutations fail with a diagnostic while preserving the original file.
- Index writes use a synced temporary file and atomic replacement, with a compatibility fallback only when atomic moves are unsupported.
- Project metadata and README creation also use temporary-file replacement. If project registration fails, only the newly created unregistered directory is removed.
- Older indexes without a task array remain readable and gain the array on the next successful mutation.
- Added regression tests for corrupt-index preservation, project/task persistence across repository recreation and legacy-index compatibility.
