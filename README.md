# Clangd LSP for Xed-Editor

C/C++ language server extension maintained by [LiMing-Dawn](https://github.com/LiMing-Dawn/xed-clangd), based on [pnthrr/xed-clangd](https://github.com/pnthrr/xed-clangd) by pnthr (MIT as declared upstream).

## Installation

Use Xed-Editor community edition version code 114 or newer. Import the .xed artifact from GitHub Actions, then install/enable limingdawn-clangd in the language server manager. The extension uses the existing Ubuntu sandbox and its package manager; clangd is not bundled in the APK. Disable other C/C++ language servers to avoid duplicate diagnostics.

## Project configuration

The extension uses clangd LSP-only compile argument mode (`--compile_args_from=lsp`). No compilation database is required, generated, or loaded by the extension or the language server's normal LSP session. Project header paths come from static parsing of Android.mk or CMakeLists.txt and are sent before each textDocument/didOpen using clangd's LSP in-memory compile command configuration. Standard library headers are resolved by clangd and the installed compiler. No recursive header directory guessing or build script execution.

Android.mk supports LOCAL_C_INCLUDES, LOCAL_EXPORT_C_INCLUDES, explicit -I/-isystem/-iquote flags in LOCAL_CFLAGS, LOCAL_CPPFLAGS and corresponding export flags, simple variables, my-dir, line continuations and explicit Android.mk includes. Explicit relative LOCAL_C_INCLUDES are resolved from the detected ndk-build project root. CMakeLists.txt supports include_directories, target_include_directories, simple set/list variables and explicit add_subdirectory declarations.

Static parsing does not fully evaluate conditional branches, arbitrary build functions, generator expressions, target-specific dependencies, all compiler definitions or NDK sysroots. Each opened document receives a compile command; the static include parser still collects project-wide declarations rather than exact per-target flags. For ambiguous build systems no inferred flags are provided. Full project-wide background indexing of unopened source files is not guaranteed in LSP-only mode, although open-file and standard library indexing remain available.

Clangd retains optional .clangd configuration for manual compiler settings, but its filesystem compilation database backend is disabled. The custom connection supplies build flags independently of Xed's initialization options. Runtime logs show the selected include directories for each opened document. Reopen the project after build configuration edits. Android toolchain paths must be accessible from the Xed sandbox. Linux standard headers do not replace the NDK sysroot.

## Runtime management

The installer selects the highest available clangd package in the configured Ubuntu repositories, installs corresponding compiler and development headers, and verifies basic standard headers. The launcher selects the highest runnable installed clangd at startup. No external apt repositories are added. The uninstall action clears the extension's state, retaining shared packages.

The package and extension ID are com.limingdawn.xed.clangd, and the LSP ID is limingdawn-clangd. A fresh log contains [limingdawn-clangd 1.4.6] and --compile_args_from=lsp. Use the Xed LSP runtime log for actual compile flags and diagnostics; standalone clangd --check does not receive the extension's initialization options.

The known Xed 3.5.1 host start/stop/restart issue is documented in docs/xed-3.5.1-restart.md. Until the host is fixed, fully close Xed and reopen the project.

## Build

JDK 21, Android SDK 37, Gradle wrapper:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:buildExtensionDebug
./gradlew :app:buildExtensionRelease
```

Archives are in output/debug and output/release. The build verifies the current official Xed SDK SHA-256 digest. CI runs the parser tests on Debug and builds both variants; no automatic release publication.

## Large translation units

Version 1.4.3 supplies a 15-second per-server timeout for completion, hover, highlight, inlay hints, signature help, definition and references using Xed's customTimeouts API. It does not delay responses that are already ready or change global settings. The host may stop clangd when the last document closes; reopening then requires a new preamble. Runtime diagnostics now include a bounded summary of error messages from publishDiagnostics, without modifying RPC messages. Diagnostic text can contain project identifiers or paths; review logs before sharing. Remaining Android-specific header errors may require actual NDK configuration; no toolchain path or flags are guessed.

## Mobile performance (1.4.4)

The launcher uses up to four workers (at most two under low available memory), background index thread priority, and in-memory preambles when host MemAvailable is at least 2 GiB; otherwise it uses disk preambles. This is a conservative device-wide heuristic, not an Android per-process memory guarantee. Completion uses clangd's auto parser mode, which may return text-based suggestions before the preamble is ready and resumes semantic completion when ready. Background indexing, diagnostics and all declared include paths remain enabled. Identical per-document commands are not resent in the same live process; build files are still reread when opening a file. The runtime log prints the selected profile. Compare cold and warm opens using Built preamble timings and completion latency. This does not change Xed's UNUSED shutdown policy or guarantee a particular speedup.

## Nested include resolution (1.4.5)

Clangd recursively follows includes using the same compile command. The static parser now resolves deferred Make include variables at module boundaries, explicitly requested all-subdir-makefiles (bounded build-script discovery only), CMake BUILD_INTERFACE paths, explicit definitions and language standards. Conflicting project-wide macro/standard values are omitted rather than arbitrarily choosing one. No header-directory scanning, arbitrary build script execution, or disk compilation database. This is still not a full module/target dependency evaluator; conditional and dynamic build configurations may need additional support. A compiler-backed CI regression exercises a three-level include chain.


## Android toolchain setup (1.4.6)

For ndk-build projects, set the actual NDK sysroot and the exact project
target (ABI and API level) once in Xed's Ubuntu terminal. Example only,
replace both values with your project's real configuration:

```sh
mkdir -p "$HOME/.lsp/limingdawn-clangd"
cat > "$HOME/.lsp/limingdawn-clangd/android-toolchain.properties" <<'EOF'
target=aarch64-linux-android24
sysroot=/home/ndk/android-ndk-r29/toolchains/llvm/prebuilt/linux-arm64/sysroot
EOF
```

The sysroot must be readable by Xed, not a private directory of another
Android app. /home and /root aliases are translated to Xed's bound home.
No NDK binary is executed and no download is started by the extension.
The configuration is validated for Android, Vulkan, libc++ and target
architecture headers. Invalid or absent configuration is logged and
does not inject guessed target flags. Close and reopen the document.
CMake Android projects may use explicit target/sysroot flags in .clangd;
ordinary Linux projects do not receive the ndk-build platform profile.
The global profile must be changed when switching to a project with a
different Android target. Compiler resource headers still come from the
installed clangd; version compatibility must be verified on device.
Unused-include warnings are not missing-header errors.
