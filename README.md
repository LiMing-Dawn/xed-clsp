# Xed CLSP

Native Android C/C++ language intelligence for [Xed-Editor](https://github.com/Xed-Editor/Xed-Editor), powered by clangd from an Android-host NDK.

[![Build](https://github.com/LiMing-Dawn/xed-clsp/actions/workflows/build.yml/badge.svg)](https://github.com/LiMing-Dawn/xed-clsp/actions/workflows/build.yml)

## Features

- C/C++ completion, diagnostics, hover, navigation and background indexing through clangd.
- Android NDK compiler, Bionic, libc++, JNI and platform headers.
- Use an existing Android-host NDK or install one online from [android-ndk-custom](https://github.com/HomuHomu833/android-ndk-custom).
- Online version picker selects one verified stable ARM64 archive per NDK major version.
- Resumable parallel downloads with size and SHA-256 verification, in-process extraction and executable validation.
- Static Android.mk and CMakeLists.txt parsing; per-file compile arguments sent over LSP without generating a compilation database.
- No automatic Ubuntu, PRoot, apt or terminal package installation.

## Installation

Requires Xed Community Edition 3.5.2 (version code 115, with the new project snapshot API) or newer and a compatible Android-host NDK. Online downloads currently target ARM64 devices.

1. Download the Release artifact from [Actions](https://github.com/LiMing-Dawn/xed-clsp/actions/workflows/build.yml) after a successful build and extract the outer Actions ZIP.
2. Import `com.limingdawn.xed.clsp.xed` using Xed's extension manager.
3. Open the extension settings (NDK setup is embedded directly in the page), or choose `limingdawn-clsp` in the language server manager.
4. Enter an existing NDK directory (absolute path, /home, /root or ~/ aliases), or load online versions and select an NDK version. Both options are available directly in settings.
5. Set the project target ABI/API (default `aarch64-linux-android24`) and restart Xed.

## Toolchain and limitations

The NDK must contain compatible clangd, clang, clang++ and sysroot. CLSP tries direct execution and, for appropriate ELF types, Android's linker; static executables can use an existing configured Xed terminal sandbox as a fallback. Android filesystem permissions and execution restrictions still apply. Native execution is not guaranteed on every device.

Managed online NDKs are stored under `.lsp/limingdawn-clsp/ndk`. Cleanup removes only verified installations owned by CLSP and its partial downloads; manually selected NDKs are retained. CLSP has a new extension ID and storage namespace: older installations and their NDKs are not automatically migrated or deleted.

Build script parsing supports common explicit include paths, definitions, language standards and submodules, not full dynamic CMake/Make evaluation or arbitrary per-target dependencies. Xed's security scanner remains enabled. See [host restart notes](docs/xed-3.5.1-restart.md) for the known host issue.

## Build

JDK 21, Android SDK 37, Gradle wrapper.

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:buildExtensionRelease
```

Output: `output/release/com.limingdawn.xed.clsp.xed`. CI builds Debug and Release, runs unit tests and validates the package, entry class and absence of duplicate host Kotlin/coroutine definitions. Release artifacts use test signing; CI does not automatically publish to the marketplace.

## Marketplace

Official publishing instructions: [Xed documentation](https://xed-editor.github.io/Xed-Docs/docs/extensions/publishing.html).

## Maintainer

[LiMing-Dawn](https://github.com/LiMing-Dawn). See [NOTICE](NOTICE) for historical attribution and licensing notes.

### Security review and package size

CLSP downloads NDK archives from the documented upstream and starts a selected clangd executable. Xed may report these network and process operations during installation. The extension does not disable or modify Xed's security scanner. Both build variants use ordinary dependency shrinking without obfuscation; CI reports DEX size and verifies that the unused 7z implementation is not packaged. See [scanner notes](docs/xed-security-scan.md).
