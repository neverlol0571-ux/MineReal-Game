# MineReal-Game

MineReal_Studio's local-first Android AI development studio.

## Current foundation
- Kotlin + Jetpack Compose Android application.
- Private project workspace, persistent task queue and ZIP import/export.
- Local chat history.
- Explicit global and project-scoped memory stored locally, with separate context injection and user-controlled deletion.
- GGUF model catalog with SHA-256 fingerprinting and private storage.
- Pinned llama.cpp JNI integration for on-device ARM64 inference.
- Model load/unload controls and streaming local chat UI.
- RAM/thermal telemetry and advisory resource settings.
- Network tools disabled by default.

## Build requirements
- JDK 17
- Android SDK 36
- Android NDK 29.0.13113456
- CMake 3.31.6
- Gradle 8.14.3
- ARM64 Android device / `arm64-v8a` ABI

The native build retrieves the pinned llama.cpp source revision through CMake FetchContent. The APK does not include a language model; import a compatible GGUF file in the app. Runtime inference is local.

## Current limitations
The native integration has been committed, but its first CI build and on-device runtime tests are still pending. No token-speed or memory guarantees are made. GPU acceleration, autonomous agent orchestration, project task execution, code sandboxing, APK builds and companion control are not yet implemented.

All project data and imported model files are stored in the app-private directory. Memory and FPS settings are advisory, not guarantees.
