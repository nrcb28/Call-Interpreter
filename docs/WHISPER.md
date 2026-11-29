# Whisper Android experimental

Build with JDK 17, Android SDK 35, NDK 27.2.12479018, CMake 3.22.1 and Gradle 8.9:
```sh
gradle -PenableWhisper=true :app:assembleDebug
```
This optional build fetches whisper.cpp v1.7.6 at build time and uses CPU inference for arm64-v8a / x86_64. The normal build contains no Whisper native library. Source: https://github.com/ggml-org/whisper.cpp/tree/v1.7.6. Pin the verified source commit and audit model licenses before release. No weights are bundled. Obtain multilingual ggml-tiny.bin or ggml-base.bin and verify SHA-256 by a trusted channel. Do not select .en variants. Import via Android document picker. Select an authorized PCM16 WAV up to 20 seconds and 4 MiB. The native engine detects acoustic language and returns a transcript; no audio upload. File inference, not streaming, no phone-call capture. Model compatibility is verified by native load, not by hash alone. Cancellation of an active native call is not immediate; do not run during a call. Verify memory, CPU, UTF-8 output, model format and 16 KiB page support before distributing.

0.6: optional direct speech-to-English mode for WAV and live chunked face-to-face when destination en. Uses Whisper native translate flag, not an external MT model. Output is translation only, not the original transcript; validate quality, hallucinations and performance on device.
