package com.limingdawn.xed.clangd

import android.content.Context
import com.rk.icons.Icon
import com.rk.lsp.LspConnectionConfig
import com.rk.lsp.LspServer
import android.app.Activity
import java.io.File
import com.rk.lsp.ConnectionProviderFactory
import io.github.rosemoe.sora.lsp.requests.Timeouts

internal class ClangdServer(
    override val icon: Icon?,
    override val supportedExtensions: List<String>,
    private val store: NdkStore,
) : LspServer() {
    override val id = "limingdawn-clangd"
    override val languageName = "C/C++"
    override val serverName = "limingdawn-clangd"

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

    override suspend fun isInstalled(context: Context): Boolean = store.selected() != null
    override suspend fun hasUpdate(context: Context): Boolean = false
    override fun install(activity: Activity) = NdkSetup.show(activity, store)
    override fun update(activity: Activity) = NdkSetup.show(activity, store)
    override fun uninstall(activity: Activity) {
        android.app.AlertDialog.Builder(activity)
            .setTitle("Disconnect NDK?")
            .setMessage("Only the selected toolchain setting is removed. NDK files are retained.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Disconnect") { _, _ -> store.clear() }
            .show()
    }

    override fun getConnectionConfig(): LspConnectionConfig =
        LspConnectionConfig.Custom(ConnectionProviderFactory { instance ->
            val ndk = store.selected() ?: error("Configure an Android NDK in extension settings")
            val workers = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            val available = runCatching {
                File("/proc/meminfo").useLines { lines ->
                    lines.firstOrNull { it.startsWith("MemAvailable:") }
                        ?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull() ?: 0L
                }
            }.getOrDefault(0L)
            val pch = if (available >= 2097152L) "memory" else "disk"
            val count = if (available < 1048576L) workers.coerceAtMost(2) else workers
            ProjectConnection(ndk.command(store.home, store.cache, listOf(
                "--compile_args_from=lsp", "--background-index", "--background-index-priority=background",
                "-j=$count", "--pch-storage=$pch", "--completion-parse=auto", "--enable-config", "--fallback-style=LLVM",
            )), instance, ndk)
        })
}
