# 1.5.6

- Detect ARM64 ELF executable type; avoid linker64 for static ET_EXEC and reuse the existing Xed sandbox when needed.
- Record validated execution mode, use it for LSP, and retain all probe errors.
- Stop bundling host-provided Kotlin/coroutine runtime; validate DEX class definitions in CI.
- Add ELF header regression test. Security scanning remains unchanged.

# 1.5.5

- Deduplicate NDK host directory aliases by canonical path; prefer native ARM64 for distinct host toolchains.
- Report missing toolchain files and unexpected archive layout explicitly.
- Defer NDK state initialization until needed and log registration failures through Xed's official logger.
- Add regression tests for upstream symlink layout and missing clangd.

# 1.5.4

- Fix XZ memory budget incompatibility with upstream 256 MiB dictionary, subject to actual available heap.
- Retain verified archives across extraction/validation failures and verify again before reuse.
- Persist installation stages and errors, show last status and use official Xed logging.
- Reduce extraction and cleanup memory churn and stop interrupted probes.
- Add verified archive reuse and extraction regression tests.

# 1.5.3

- Restore two-way install entry; fetch versions only for online installation.
- Add bounded parallel HTTP transfers, resume, retry, single-stream fallback and progress speed.
- Separate installation locking from LSP state, bound extraction memory, cancel safely on activity destruction.
- Clean partial downloads with managed NDK cleanup.

# 1.5.2

- Open the NDK version picker directly from Install, with a custom path alternative.
- Show one recommended stable native ARM64 archive per major NDK version, sorted newest first.
- Fetch release pages dynamically and mark installed versions.
- Add regression tests for revision selection and platform filtering.

# 1.5.1

- Track ownership of new verified online NDK installs.
- Clean owned downloads when uninstalling the language server or extension; preserve user-supplied and unmarked legacy directories.
- Add explicit cleanup action and symlink-safe removal regression tests.

# 1.5.0

- Replace Ubuntu apt-based runtime with selected native Android NDK clangd, compiler and sysroot.
- Add existing-path and online version selection, verified download/extraction and native execution probe.
- Add extension settings entry for switching NDKs; preserve previously selected toolchain on failure.
- Retain LSP-only compile arguments, diagnostics and performance options.

# 1.4.6

- Add explicit Android NDK platform profile for ndk-build projects, validating real sysroot and architecture headers before adding target and libc++ flags.
- Report missing or invalid toolchain configuration; keep ordinary Linux projects unchanged.
- Add platform selection and validation tests.

# 1.4.5

- Resolve deferred Android.mk include variables and explicitly requested submodule build files.
- Support CMake BUILD_INTERFACE paths, explicit definitions and language standards.
- Include resolved compiler flags in LSP commands and runtime logs.
- Add compiler-backed nested-header regression test.

# 1.4.4

- Adapt worker count and preamble storage to device memory, and prioritize interactive work over background indexing.
- Use clangd automatic completion parser mode for cold starts.
- Avoid resending unchanged compile commands in a live session; retain updates when build config changes.
- Add runtime-profile and command deduplication regression tests.

# 1.4.3

- Use per-server 15-second request timeouts for large native AST initialization.
- Summarize actual compiler errors from publishDiagnostics in runtime logs without altering protocol data.
- Add diagnostic stream regression test.

# 1.4.2

- Send per-document compile commands over LSP before didOpen, independent of initialization URI and host settings.
- Log resolved include directories in Xed runtime logs.
- Resolve explicit ndk-build relative include paths from the project root.
- Test fragmented LSP frames and verify untouched messages remain byte-identical.

# 1.4.1

- Remove filesystem compilation database discovery and select clangd LSP-only compile argument mode.
- Use build-file include flags regardless of existing compilation database files.
- Retain compiler standard headers and optional manual clangd config.
- Remove standalone check-file launcher mode because it bypasses LSP initialization flags.
- Fix Release CI task selection: parser tests run in Debug; both variants package normally.

# 1.4.0

- Read explicit Android.mk and CMakeLists.txt include declarations for clangd fallback flags; no recursive header directory guessing.
- Preserve real compilation databases and compiler-managed standard headers.
- Add parser unit tests to CI. Static parsing does not evaluate arbitrary build scripts or conditional targets.

# 1.3.1

- Install the matching Ubuntu compiler and libc development headers alongside clangd; validate standard C/C++ includes before marking installation complete.
- Improve generated database discovery when the initialization URI points into a native source directory.
- Add a verbose single-file diagnostic mode. Android NDK flags still need to come from the actual project build.

# 1.3.0

- Assign independent Android package, extension ID, Kotlin namespace, LSP ID/name and installation state.
- Retain upstream attribution and shared sandbox packages on uninstall.
- Update CI archive identity validation.

# 1.2.1

- Resolve the highest usable installed clangd binary inside Xed's Linux sandbox at launch, with a versioned stderr marker.
- Reoffer installer migration and print the actual selected apt package.
- Handle file initialization URIs when discovering compilation databases.
- Document reproducible NDK and IncludeCleaner troubleshooting without suppressing diagnostics.

# 1.2.0

- Discover unambiguous nested compilation databases while preserving explicit configuration.
- Migrate older installations to the latest clangd package available in the configured apt repositories.
- Document NDK compilation database generation and Xed 3.5.1 host restart patch.

# 1.1.0

- Migrate to Xed-Editor 3.5.1 extension and LSP lifecycle API.
- Preserve the original extension ID and C/C++ language server integration.
- Enable clangd background indexing and project configuration.
- Validate installer success before marking installation complete.
- Verify the official SDK digest, fix variant-specific extension packaging and add CI.
