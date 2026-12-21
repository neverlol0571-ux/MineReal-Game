# MineReal-Game

MineReal_Studio's local-first Android AI development studio foundation.

## Current capabilities
- Native Kotlin + Jetpack Compose Android shell.
- Local project workspace and persistent task queue.
- Persistent chat history (AI inference not connected yet).
- Project ZIP import/export through Android document picker.
- GGUF model-file import with SHA-256 fingerprinting (model execution not connected).
- Configurable soft memory budget (4–8 GB), target FPS (15–60), and opt-in network setting.

## Build
Open in Android Studio with JDK 17 and Android SDK 36, or use the included GitHub Actions workflow.

## Important status
This is an actively developed foundation, not a finished autonomous AI agent. No local LLM backend, autonomous task execution, untrusted-code runner, APK builder, or companion control app is implemented yet. The UI does not claim otherwise.

All project data and imported model files are stored in the app-private directory. The memory and FPS settings are targets only, not guarantees.
