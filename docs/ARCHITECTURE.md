# MineReal-Game architecture

## Product boundary
One primary Android application/APK. The companion controller is a separate client for other devices and communicates with the primary device through an authenticated, encrypted session.

## Layers
- Android shell: Compose UI, navigation, permissions and lifecycle.
- Agent orchestration: one lead agent, four resident helper slots, up to two temporary slots.
- Model runtime: local quantized model adapter; no model is bundled until device benchmarks and licenses are checked.
- Memory: global knowledge, per-project memory, per-chat history; versioned and exportable.
- Workspace: app-private project storage and controlled import/export.
- Sandbox: untrusted build/test execution must run in a separately constrained process/environment. App-private storage alone is not a security sandbox.
- Device manager: read-only telemetry first; adaptive scheduling respects Android thermal and background-execution policies.
- Build/test: reproducible builds, automated checks, device/emulator test adapters.
- Self-development: candidate changes are built and tested separately; promotion requires passing checks and rollback metadata.

## Safety invariants
1. No access to arbitrary personal files. Imports use Android's Storage Access Framework.
2. No silent installation or execution of downloaded binaries.
3. No credentials in source code, logs, prompts, or Git history.
4. Network access is explicit and auditable; remote actions use least privilege.
5. The agent cannot modify the currently running trusted core in place.
6. Free-tier services only; costs and limits are checked before provisioning.
7. Do not promise unlimited memory, unrestricted background execution, or a full second Android OS on an unrooted phone.

## Device target
POCO X8, Android 16, ARM64, 12 GB physical RAM, 256 GB storage. User-configurable model/workspace budgets are soft ceilings, not reservations. Android and other apps retain priority.
