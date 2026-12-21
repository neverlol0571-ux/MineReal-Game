# MineReal-Game

**MineReal-Game** is the local-first AI development studio by **MineReal_Studio**.

The primary product is one Android application (one main APK) for a POCO X8-class ARM64 device. The app is designed around a local model runtime, a lead developer agent, four resident helper agents, up to two temporary agents, project/chat/global memory, an isolated workspace, build and test automation, and a multi-device companion client.

## Current status

The repository now contains a working Android shell and the first local workspace layer:
- Kotlin + Jetpack Compose Android interface.
- Read-only RAM telemetry.
- App-private workspace directory and persistent project index.
- Local project creation with project metadata and README files.
- Persistent local task queue (tasks are stored, not executed yet).
- Lead developer and four resident agent role definitions, with two temporary slots planned.
- Architecture/security documentation and GitHub Actions debug-build workflow.

This is still an early foundation, **not a finished AI assistant**. Local model inference, real agent execution, safe code execution, automated builds/tests and companion connectivity remain under development. The interface clearly labels queued tasks as not yet executed.

## Device target

- Android 16 / API 36
- ARM64
- 12 GB physical RAM
- 256 GB storage

User-selected model/workspace budgets are soft ceilings. Android and other apps must retain resources; the app must adapt to memory pressure and thermal limits.

## Build

Open the repository in Android Studio with JDK 17 and Android SDK 36, or run:

```bash
gradle :app:assembleDebug
```

The CI workflow builds a debug APK and publishes it as a workflow artifact when Actions are enabled.

## Security principles

- Work in app-private storage by default.
- Import user files only through Android's Storage Access Framework.
- Never put credentials or API keys in Git.
- Never silently install or execute downloaded binaries.
- Run untrusted build/test tasks only in a separately constrained execution environment.
- App-private storage is not, by itself, a full virtual machine or security sandbox.
- Keep the trusted core immutable during self-development; validate candidate updates separately and retain rollback data.
- Use only genuinely free services and check free-tier limits before provisioning.

## Product rule

The main Android application remains a single APK. Companion clients for other devices are separate clients, not extra modules that need to be installed on the primary phone.
