# Xed 3.5.1: language server instance not found

Host commit: [d4ea0650](https://github.com/Xed-Editor/Xed-Editor/commit/d4ea0650).

The host [LspServerInstance.getWrapper()](https://github.com/Xed-Editor/Xed-Editor/blob/d4ea0650/core/main/src/main/java/com/rk/lsp/LspServerInstance.kt)
queries only server.supportedExtensions.firstOrNull(), regardless of which
extension the wrapper is registered under. The connector creates definitions
with the opened file's extension. For clangd, a C++ file may therefore be
connected while lookup for the first extension (c) fails.

Suggested host change: search the project's registered wrappers for the
server across supported extensions, instead of just the first extension.
See the adjacent patch. It is intentionally not applied to the upstream
host from this extension repository. It must be tested with mixed C/C++
files and multiple projects. If no wrapper exists, the host should retain
its existing error reporting.

Workaround: fully close Xed and reopen the project, instead of using the
broken start/stop/restart controls. This does not fix host code.
