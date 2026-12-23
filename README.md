# Magnitude Android

On-device GGUF inference engine for Android with automatic phone capability detection, RAM + UFS flash `mmap` streaming, and a local OpenAI-compatible API server.

## Features
- **Auto Hardware Capability Detection**: Detects ARM64 ISA (`NEON`, `FP16`, `DotProd`, `I8MM`, `SVE`), big.LITTLE core topology, `lmkd`-safe RAM budget, Vulkan GPU, UFS flash speed, and thermal state.
- **Model Catalog & Auto-Fit Solver**: Scores GGUF models against your device before downloading (`Fits in RAM` vs `Flash mmap Streaming`).
- **On-Device GGUF Engine**: Built on `llama.cpp` via Android NDK (`arm64-v8a` & `x86_64`) with `LLAMA_LOAD_MODE_MMAP` + `LLAMA_LAZY_MODE_AUTO`.
- **Local OpenAI API Server**: Runs `http://127.0.0.1:11434/v1` as an Android Foreground Service for Termux, OpenCode, Pi, Codex, and curl.
- **Auto-Update**: Checks GitHub Releases (`mexxz-01/magnitude-android`) and supports 1-tap APK download & install.

---
**Made by mexxz** • [Buy Me a Coffee](https://buymeacoffee.com/mexxz)
