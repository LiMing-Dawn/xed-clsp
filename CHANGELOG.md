# Changelog

## 1.0.1 — 2027-01-01

- Adapt project root handling to the current Xed SDK; require Xed 3.5.2 (version code 115).
- Embed existing-NDK and online-install options in the extension settings and use Material 3 dialogs.
- Localize settings and installation progress with English and Chinese resources.
- Validate localized resource parity in CI and keep Debug/Release archive checks.
- Run the scheduled SDK compatibility build monthly instead of daily.

## 1.0.0

Initial Xed CLSP development version.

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
