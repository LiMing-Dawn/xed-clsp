# Changelog

## 1.0.1

- Probe project-directory visibility in the existing Xed sandbox before LSP startup.
- Use a verified shared-storage alias when available and map compile-command paths consistently with clangd URI mapping.
- Report inaccessible project paths explicitly and correct the runtime version label.

## 1.0.0

Initial Xed CLSP release.

- Independent extension identity, package namespace and build artifacts.
- Native Android clangd with existing or online NDK selection.
- Verified resumable NDK download, extraction and launch-mode validation.
- Android.mk/CMake include handling and LSP compile arguments.
- Isolated managed NDK storage and cleanup.
- Debug/Release CI, unit tests and extension archive validation.
