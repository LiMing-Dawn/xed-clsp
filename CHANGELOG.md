# Changelog

## 1.0.3

- Enable ordinary dependency shrinking in Debug and Release packages, without obfuscation or optimization of extension code.
- Validate package contents and report DEX class counts and size in CI.
- Document Xed 3.5.1 scanner and report-dialog performance issues and the remaining legitimate network/process findings.
- Preserve the device-verified 1.0.2 C/C++ path mapping and diagnostics.

## 1.0.2

- Map client document URIs explicitly before clangd receives them, including Java single-slash file URIs.
- Keep source text intact and recalculate LSP frame lengths after mapping.
- Ensure document and in-memory compilation-command identities agree; retain clangd reverse URI mapping for responses.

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
