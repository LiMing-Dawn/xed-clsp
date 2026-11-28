package com.limingdawn.xed.clangd

import android.content.Context
import com.rk.exec.isTerminalInstalled
import com.rk.file.sandboxHomeDir
import com.rk.icons.Icon
import com.rk.lsp.LspConnectionConfig
import com.rk.lsp.ScriptedLspServer
import java.io.File
import java.net.URI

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
        LspConnectionConfig.Process(arrayOf(
            "/bin/bash",
            installScript.absolutePath,
            "--serve",
        ))

    override fun getInitializationOptions(uri: URI?): Any? {
        val root = uri?.takeIf { it.scheme == "file" }?.let {
            runCatching { File(it) }.getOrNull()
        } ?: return null
        val project = if (root.isFile) root.parentFile ?: return null else root
        val database = CompilationDatabase.find(project)
        if (database != null) return mapOf("compilationDatabasePath" to database.absolutePath)
        val flags = BuildIncludes.flags(project)
        android.util.Log.i("LiMingDawnClangd", "Build config fallback: ${flags.size / 2} include paths")
        return flags.takeIf { it.isNotEmpty() }?.let { mapOf("fallbackFlags" to it) }
    }
}
