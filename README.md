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

Original author attribution is retained. Since 1.3.0, this fork has its own Android package, extension ID (`com.limingdawn.xed.clangd`), LSP server ID/name (`limingdawn-clangd`), launcher and installation state. Install it as a new extension; it does not replace the original. Disable the original C/C++ server to avoid duplicate LSP sessions and diagnostics. Ubuntu clangd packages are shared, so uninstalling this fork only clears its own registration state, not the apt packages. The original extension's uninstaller may still remove shared packages. Reinstall the fork's language server if needed.


## Android NDK projects and troubleshooting

The extension cannot infer the compiler flags, ABI, Android API or dependency
paths of an arbitrary Android.mk/CMake project. Generate a compilation database
using the **same toolchain and environment** that builds your project.

For ndk-build, from the directory containing jni/Android.mk:

```sh
"$NDK/ndk-build" compile_commands.json
```

Or build and generate the database together:

```sh
"$NDK/ndk-build" GEN_COMPILE_COMMANDS_DB=true
```

For CMake enable CMAKE_EXPORT_COMPILE_COMMANDS and retain the actual Android
toolchain file, ABI and Android API settings. Ensure the database and its
absolute include/sysroot paths are accessible **inside Xed's Linux sandbox**.
A toolchain installed in another Android app's private data directory is not
automatically accessible to Xed. Do not blindly replace paths or use host
Linux headers as Android headers.

The extension respects .clangd and ordinary clangd discovery; it additionally
selects a single generated database in common nested build directories when
there is no explicit configuration. For multiple ABIs or variants choose the
correct directory explicitly in the project .clangd, for example:

```yaml
CompileFlags:
  CompilationDatabase: .cxx/Debug/<your-build-id>/<your-abi>
```

The Xed initialization options UI also supports
`{"compilationDatabasePath": "/absolute/path/to/database-directory"}`.
Restart/reopen the project after changing these settings.

Version 1.2.0 offers a one-time upgrade of the installed clangd to the newest
versioned package available in the configured apt repositories. No third-party
repositories or arbitrary compiler-driver execution are enabled. If the old
clangd remains active, restart Xed after updating.

The Xed 3.5.1 host's start/stop/restart issue is tracked separately in
docs/xed-3.5.1-restart.md. Until the host is corrected, fully close and reopen
Xed to recreate the LSP connection.


### Runtime troubleshooting

Install the renamed extension, then use the language server manager's install or update action.
Updating the extension alone does not install Linux packages. Fully close
Xed and reopen the project afterwards. A fresh log should contain
`[limingdawn-clangd 1.4.0] Selected /usr/bin/clangd-<version>` (or the unversioned
binary if that is all the sandbox has). The launcher does not install packages
while an LSP session starts.

Inside Xed's own Ubuntu terminal, inspect the actual environment:

```sh
cat /etc/os-release
dpkg --print-architecture
apt-cache policy clangd clangd-18 clangd-19 clangd-20 clangd-21 clangd-22
cd /storage/emulated/0/Codev
find . -name compile_commands.json -print
```

Use the actual build environment to generate the compilation database;
the extension cannot invent an NDK sysroot, target ABI or compiler flags.
Once it exists, verify it in the Xed sandbox using the selected clangd:

```sh
clangd --check=/storage/emulated/0/Codev/jni/native-lib.cpp --log=verbose
```

Replace clangd with the selected versioned binary if needed. Verbose logs
may contain source code; inspect before sharing. IncludeCleaner errors with
an empty resolved path have also been reported for Ubuntu clangd 18.1.3
([upstream issue](https://github.com/clangd/vscode-clangd/issues/760)).
This is not proof of the same root cause. Correct the compile flags and
paths first. We do not filter or suppress IncludeCleaner errors.


### Standard headers versus Android NDK

Version 1.3.1 installs the corresponding Ubuntu compiler and development
headers, then validates standard C/C++ headers using a syntax-only probe.
This improves ordinary Linux projects but does not substitute Linux headers
for an Android NDK sysroot. Use the language server update action to run
the new installer. If the project has no compile_commands.json, generate it
from the actual Android build. In Xed's terminal, inspect clangd's exact
compile command and diagnostic messages with:

```sh
/usr/bin/clangd-20 --check=/storage/emulated/0/Codev/jni/native-lib.cpp --log=verbose 2>&1 | grep -E 'compilation database|Compile command|fallback|file not found|IncludeCleaner|error:|All checks'
```

Change the binary and file path as appropriate. This checks the source without
building or modifying the project. The same diagnostic can be invoked with
the extension launcher and --check-file. Do not share private source lines
from verbose logs.


### Build-file include fallback (1.4.0)

If no compilation database is discovered, the extension supplies explicitly
declared include paths from Android.mk or CMakeLists.txt as clangd
initializationOptions.fallbackFlags. It never recursively guesses header
directories. Real compile commands remain authoritative.

Android.mk supports LOCAL_C_INCLUDES, LOCAL_EXPORT_C_INCLUDES, explicit
-I/-isystem/-iquote flags, simple variables, my-dir, continuation lines,
and explicitly included Android.mk files. Bare relative LOCAL_C_INCLUDES
entries with unknown NDK root are not guessed. CMake supports
include_directories, target_include_directories, simple set/list variables,
and explicitly declared add_subdirectory. Dynamic expressions, conditional
branches and build functions are not evaluated. Fallback paths are
project-wide, not exact per-target dependency resolution; use a real
compilation database for multiple targets, ambiguous build systems or
conditional/generated paths. Standard headers remain compiler-managed.

No build script is executed and no project file is generated or overwritten.
The Xed host can override initializationOptions via its settings UI;
remove stale manual options to use the automatic fallback. Reopen the
project after changing build files.
