package com.limingdawn.xed.clangd

import android.content.Context
import com.rk.exec.isTerminalInstalled
import com.rk.file.sandboxHomeDir
import com.rk.icons.Icon
import com.rk.lsp.LspConnectionConfig
import com.rk.lsp.ScriptedLspServer
import java.io.File
import com.rk.lsp.ConnectionProviderFactory

class ClangdServer(
    override val icon: Icon?,
    override val supportedExtensions: List<String>,
    override val installScript: File,
) : ScriptedLspServer() {
    override val id = "limingdawn-clangd"
    override val languageName = "C/C++"
    override val serverName = "limingdawn-clangd"
    override val installId = "LiMing-Dawn clangd language server"

    private fun stateDir(context: Context) = File(sandboxHomeDir(context), ".lsp/limingdawn-clangd")

    override suspend fun isInstalled(context: Context): Boolean =
        isTerminalInstalled() && File(stateDir(context), "installed").isFile

    // Offer a one-time installer migration for old installations. apt remains
    // the source of available versions; no network check on the settings UI.
    override suspend fun hasUpdate(context: Context): Boolean =
        isInstalled(context) && File(stateDir(context), "installer-revision").let {
            runCatching { it.readText().trim() }.getOrNull() != "4"
        }

    override fun getConnectionConfig(): LspConnectionConfig =
        LspConnectionConfig.Custom(ConnectionProviderFactory { instance ->
            ProjectConnection(
                arrayOf("/bin/bash", installScript.absolutePath, "--serve"),
                instance,
            )
        })
}
