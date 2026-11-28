# Clangd LSP for Xed-Editor

C/C++ language server extension maintained in [LiMing-Dawn/xed-clangd](https://github.com/LiMing-Dawn/xed-clangd), based on [pnthrr/xed-clangd](https://github.com/pnthrr/xed-clangd) by pnthr (MIT, as declared in the upstream manifest).

## Installation

Use the community edition of Xed-Editor (version code 114 or newer). Download the .xed extension from Actions, import it in the extension manager, then go to Settings > Editor > Manage language servers and install and enable clangd. The extension uses Xed's Linux sandbox and its package manager; clangd is not bundled in the APK.

For reliable project-wide completion and diagnostics, generate compile_commands.json (for CMake, pass -DCMAKE_EXPORT_COMPILE_COMMANDS=ON) in the project root or build directory, or configure .clangd with the correct include paths and compiler flags. Clangd's results also depend on Xed's LSP client and filesystem access. No arbitrary compiler drivers are trusted by default.

## Build

JDK 21, Android SDK platform 37, Gradle wrapper. Build the extension using:

```sh
./gradlew :app:buildExtensionDebug
./gradlew :app:buildExtensionRelease
```

The .xed archives are in output/debug and output/release. The build downloads the current official SDK and verifies its published SHA-256 digest. Both variants are CI artifacts; no automatic release publication.

Original extension ID and author are retained for compatibility.
