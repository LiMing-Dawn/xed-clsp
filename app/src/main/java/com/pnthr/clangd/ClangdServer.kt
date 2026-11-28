package com.pnthr.clangd

import android.content.Context
import com.rk.exec.isTerminalInstalled
import com.rk.file.sandboxHomeDir
import com.rk.icons.Icon
import com.rk.lsp.LspConnectionConfig
import com.rk.lsp.ScriptedLspServer
import java.io.File

class ClangdServer(
    override val icon: Icon?,
    override val supportedExtensions: List<String>,
    override val installScript: File,
) : ScriptedLspServer() {
    override val id = "clangd"
    override val languageName = "C/C++"
    override val serverName = "clangd"
    override val installId = "clangd language server"

    override suspend fun isInstalled(context: Context): Boolean =
        isTerminalInstalled() && File(sandboxHomeDir(context), ".lsp/clangd/installed").isFile

    // Package updates are managed by the sandbox's apt; no cached version claim.
    override suspend fun hasUpdate(context: Context): Boolean = false

    override fun getConnectionConfig(): LspConnectionConfig =
        LspConnectionConfig.Process(arrayOf(
            "/usr/bin/clangd",
            "--background-index",
            "--enable-config",
            "--fallback-style=LLVM",
        ))
}
