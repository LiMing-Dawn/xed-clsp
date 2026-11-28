package com.limingdawn.xed.clangd

import android.content.Context
import com.rk.exec.isTerminalInstalled
import com.rk.file.sandboxHomeDir
import com.rk.icons.Icon
import com.rk.lsp.LspConnectionConfig
import com.rk.lsp.ScriptedLspServer
import java.io.File
import com.rk.lsp.ConnectionProviderFactory
import io.github.rosemoe.sora.lsp.requests.Timeouts

class ClangdServer(
    override val icon: Icon?,
    override val supportedExtensions: List<String>,
    override val installScript: File,
) : ScriptedLspServer() {
    override val id = "limingdawn-clangd"
    override val languageName = "C/C++"
    override val serverName = "limingdawn-clangd"
    override val installId = "LiMing-Dawn clangd language server"

    // Large native translation units can take several seconds to build their first AST.
    override val customTimeouts: Map<Timeouts, Int> = mapOf(
        Timeouts.DOC_HIGHLIGHT to 15000,
        Timeouts.HOVER to 15000,
        Timeouts.INLAY_HINT to 15000,
        Timeouts.COMPLETION to 15000,
        Timeouts.SIGNATURE to 15000,
        Timeouts.DEFINITION to 15000,
        Timeouts.REFERENCES to 15000,
    )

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
                AndroidToolchain(sandboxHomeDir()),
            )
        })
}
