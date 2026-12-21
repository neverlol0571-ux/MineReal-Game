# Implementation status

## Implemented in the Android foundation
- Native Android application shell using Kotlin and Jetpack Compose.
- Read-only RAM telemetry from Android ActivityManager.
- App-private workspace directory and atomic-ish JSON index persistence.
- Local project creation with per-project metadata and README.
- Persistent local task queue records.
- Declared lead + four resident agent roles and two temporary role slots.
- CI workflow for assembling a debug APK.

## Not implemented yet
- Local LLM inference and model download/quantization management.
- Actual agent execution, tool calling, agent-to-agent messaging and learning.
- Safe execution of generated code, Gradle builds, games or APKs.
- Full Android-like virtual environment.
- Companion pairing, encrypted remote-control protocol and clients.
- Automated emulator/device test loops.
- Thermal telemetry and adaptive scheduling.

A queued task is currently persisted locally only. It is not executed by an AI model yet. The UI and status labels must preserve this distinction.
