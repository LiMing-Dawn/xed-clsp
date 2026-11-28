# Changelog

## 1.0.0 — Unreleased

Initial Xed CLSP release in development. Keep versionName and manifest version at 1.0.0 and versionCode at 1 until the maintainer approves testing and publication. Identify development builds by Git commit SHA and CI run, not by incrementing the release version.

- Independent extension identity, package namespace and build artifacts.
- Native Android clangd with existing or online NDK selection.
- Verified resumable NDK download, extraction and launch-mode validation.
- Android.mk/CMake include handling and LSP compile arguments.
- Isolated managed NDK storage and cleanup.
- Probe project-directory visibility in the Xed sandbox and use verified shared-storage aliases.
- Map client document URIs explicitly, including Java single-slash file URIs.
- Preserve source text and recalculate LSP frame lengths; align document and compile-command identities.
- Enable dependency shrinking without obfuscation or optimization of extension code.
- Debug/Release CI, unit tests, extension archive validation and DEX size/class statistics.
- Document host scanner performance issues and legitimate network/process findings.
