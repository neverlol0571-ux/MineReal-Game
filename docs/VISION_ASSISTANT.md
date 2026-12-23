# MineReal Vision — standalone Android application

## Stage 1 scope

The `:vision` module builds as a separate Android application with application ID
`studio.minereal.vision`. It is intentionally isolated from the MineReal-Game
developer app and can be installed independently.

The first version performs on-device image labeling and OCR using bundled ML Kit
models. It supports selecting a photo, detecting likely object/category labels,
extracting visible text with both Latin and Cyrillic OCR models, and answering simple questions grounded in those results.
It does not upload photos and declares no INTERNET permission.

## Model honesty and limitations

This stage is a useful local computer-vision baseline, not a full vision-language
model. Image labels and OCR cannot reliably answer questions about spatial
relationships, subtle actions, visual jokes, charts, or details absent from the
returned detections. The answer layer explicitly reports this limitation rather
than inventing observations.

## Planned multimodal model evaluation

A later stage should benchmark a compact vision-language model on the target
ARM64 phone, including model and projector files, peak resident memory, cold-load
time, tokens/second, image resolution, and answer quality. Candidates include
SmolVLM2-class compact models and Qwen-VL-class models in GGUF where supported by
the pinned llama.cpp MTMD runtime. Do not select a model by parameter count alone.
The model must be downloaded separately from the APK, with checksum validation,
licence review, cancellation/resume, and a clear storage estimate.

## Build and test

- `gradle :vision:testDebugUnitTest`
- `gradle :vision:assembleDebug`

The app uses the Android system photo picker and bundled on-device ML Kit models.
