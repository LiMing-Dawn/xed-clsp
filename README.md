# Clangd LSP for Xed-Editor

Maintained by [LiMing-Dawn](https://github.com/LiMing-Dawn/xed-clangd), based on [pnthrr/xed-clangd](https://github.com/pnthrr/xed-clangd) by pnthr (MIT as declared upstream).

## Install / configure

Import the .xed artifact into Xed community edition 3.5.1 (114) or newer.
Open the language server manager, choose limingdawn-clangd and Install, or
open extension settings and tap NDK toolchain.

- Existing NDK: enter an absolute NDK root or specific LLVM prebuilt directory.
  Xed's sandbox home aliases /home, /root and ~/ are also accepted.
- Download: choose a stable Android ARM64 version from
  HomuHomu833/android-ndk-custom GitHub releases. The archive is checked
  against published size and SHA-256, extracted into Xed's private home
  under .lsp/limingdawn-clangd/ndk, and validated before switching selection.
  No apt, terminal installation, external tar/xz executable or Ubuntu clangd.
- Enter the actual target ABI and API, e.g. aarch64-linux-android24 (default).
  Change this in toolchain settings if the project uses another target.

The NDK must contain a usable Android-host clangd, clang, clang++ and sysroot.
Private directories belonging to other apps and noexec storage may be
inaccessible. The installer probes native execution, then Android's linker64
if needed; it does not bypass filesystem permissions. Native execution on
each device is not guaranteed. Restart Xed after changing selections.
Cleanup removes every verified online installation owned by this extension and clears the selection. Manually supplied NDKs are retained. Toolchain switches and extension upgrades do not delete downloads. Ownership markers are written only for fresh verified downloads; unmarked 1.5.0 folders are conservatively retained. The extension uninstall callback also cleans marked downloads when Xed invokes it. Old Ubuntu packages are not removed automatically.

## Language service

The extension runs the selected NDK's clangd directly using Xed's native
Android process API, not PRoot. The same NDK compiler and sysroot supply
Android Bionic, libc++, JNI, Vulkan and other platform headers. The configured
target is used for C/C++ analysis (including CMake); this is an Android-focused
extension, not a Linux host toolchain. Project includes are taken only from
Android.mk and CMakeLists.txt. The static parser supports common explicit
include paths, submodule build files, definitions and language standards,
but does not fully evaluate dynamic build scripts or per-target dependencies.
No project header-directory guessing or on-disk compilation database.
Per-file commands are sent over LSP before didOpen. Diagnostic and performance
logs remain available. Changing NDK selections requires restarting Xed.
The Xed 3.5.1 host restart/stop issue remains documented in docs/.

## Build

JDK 21, Android SDK 37, Gradle wrapper. Debug and Release CI build .xed artifacts
and Debug runs unit tests. No automatic release publication.

## NDK version picker (1.5.2)

The language server Install action first offers existing NDK or online installation; only the latter fetches the version list. The list is a single-choice picker sorted newest major first. It shows one verified Android-native ARM64 archive per major NDK release, choosing the latest stable letter revision (e.g. r28c rather than r28/r28b). Beta, other host platforms and unverified assets are excluded. Already installed managed versions are labelled. Older releases may not contain a compatible clangd; installation still validates the executable and does not switch on failure. Cleanup ownership rules are unchanged.

## Download reliability (1.5.3)

Online downloads use up to three validated HTTP byte ranges, retain partial data across failures/cancellation, and fall back to a single stream if ranges are unavailable. SHA-256 and size are checked before extraction. Release metadata uses gzip when offered and a short-lived in-memory cache. Installation I/O no longer holds the LSP state lock, and UI work is cancellable and activity-aware. XZ extraction uses a heap-aware budget capped at 320 MiB, supporting the upstream 256 MiB dictionary when enough Java heap is available. Cleanup also removes the extension's partial downloads. Actual speed and device stability require testing; native clangd failures are not cured by downloader changes.

## Post-download diagnostics (1.5.4)

HomuHomu833/android-ndk-custom r30 packages use a 256 MiB LZMA2 dictionary. The previous 96 MiB limit could reject the archive after download. The installer now derives a decoder memory budget from the actual Java heap, preserves a verified archive until successful installation, reports stage-specific failures, and exposes the last recorded installation stage in the setup dialog and Xed extension logs. Low-memory devices may still require a pre-extracted NDK; no Xed security restrictions are disabled. Xed 3.5.1 reports process/network API usage but blocks only restricted APIs; Android native process compatibility is independently validated.

## Host directory aliases and extension startup (1.5.5)

HomuHomu833's rename_host creates linux-arm64 plus a linux-x86_64 compatibility symlink. The resolver now deduplicates canonical directories and prefers native ARM64 if genuinely distinct host directories are present. Missing binaries are reported by name. The language-server registration no longer eagerly creates the NDK store and records onLoad start/success/failure through the official Xed logger. Xed disables an extension if hot-load fails; the screen recording alone does not identify the exception. Security scanning remains enabled.

## ELF execution and host dependencies (1.5.6)

The ARM64 Android r29 LLVM build uses static linking (ET_EXEC). The installer now detects ELF type and never sends ET_EXEC to linker64. It tries direct execution first, then uses the already configured Xed terminal sandbox via its public API if present; no terminal, Ubuntu or other packages are installed automatically. PIE builds can retain the existing native linker path. Selection records the validated launch mode, which is also used by the language server. On devices where native execution is denied and no working Xed sandbox exists, a compatible native build or an existing supported environment is required. All failed execution modes are reported separately. Kotlin and coroutine libraries provided by Xed are compile-only and CI checks actual DEX definitions; genuine network and external process security findings remain visible.
