package com.pnthr.clangd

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
    private val appContext: Context,
) : ScriptedLspServer() {
    override val id = "clangd"
    override val languageName = "C/C++"
    override val serverName = "clangd"
    override val installId = "clangd language server"

    private fun stateDir(context: Context) = File(sandboxHomeDir(context), ".lsp/clangd")

    override suspend fun isInstalled(context: Context): Boolean =
        isTerminalInstalled() && File(stateDir(context), "installed").isFile

    // Offer a one-time installer migration for old installations. apt remains
    // the source of available versions; no network check on the settings UI.
    override suspend fun hasUpdate(context: Context): Boolean =
        isInstalled(context) && !File(stateDir(context), "binary").isFile

    override fun getConnectionConfig(): LspConnectionConfig {
        val configured = runCatching { File(stateDir(appContext), "binary").readText().trim() }.getOrNull()
        val binary = configured?.takeIf { it.matches(Regex("/usr/bin/clangd(-[0-9]+)?")) }
            ?: "/usr/bin/clangd"
        return LspConnectionConfig.Process(arrayOf(
            binary,
            "--background-index",
            "--enable-config",
            "--fallback-style=LLVM",
        ))
    }

    override fun getInitializationOptions(uri: URI?): Any? {
        val root = uri?.takeIf { it.scheme == "file" }?.let {
            runCatching { File(it) }.getOrNull()
        } ?: return null
        val database = CompilationDatabase.find(root) ?: return null
        return mapOf("compilationDatabasePath" to database.absolutePath)
    }
}
