package com.limingdawn.xed.clsp

import androidx.annotation.Keep
import androidx.compose.runtime.Composable
import com.rk.extension.ExtensionAPI
import com.rk.extension.ExtensionContext
import com.rk.file.BuiltinFileType
import com.rk.file.sandboxHomeDir
import com.rk.lsp.LspRegistry
import java.io.File

@Keep
@Suppress("unused")
class Clsp(context: ExtensionContext) : ExtensionAPI(context) {
    private var clangdServer: ClangdServer? = null
    private val store by lazy {
        NdkStore(File(sandboxHomeDir(context.appContext), ".lsp/limingdawn-clsp"),
            File(context.appContext.cacheDir, "limingdawn-clsp").apply { mkdirs() }) { context.logInfo(it) }
    }

    private var ndkSetup: NdkSetup? = null

    @Synchronized private fun setup(): NdkSetup = ndkSetup ?: NdkSetup(context, store).also { ndkSetup = it }

    @Synchronized override fun onLoad() {
        if (clangdServer != null) return
        context.logInfo("[CLSP] onLoad: registering C/C++ language server")
        try {
        val extensions = (BuiltinFileType.C.extensions + BuiltinFileType.CPP.extensions)
            .map { it.lowercase() }.distinct()
        val server = ClangdServer(BuiltinFileType.CPP.icon, extensions, { store }, { setup() })
        LspRegistry.registerServer(server)
        clangdServer = server
        context.logInfo("[CLSP] onLoad: language server registered")
        } catch (e: Throwable) {
            runCatching { context.logError("[CLSP] onLoad failed: ${e.stackTraceToString()}") }
            throw e
        }
    }

    @Composable override fun SettingsContent() {
        setup().Content()
    }

    // Xed invokes onDispose for both upgrades and shutdown; only a true
    // uninstall may remove downloaded toolchains.
    override fun onUninstalled() {
        ndkSetup?.dispose()
        store.clean(uninstallExtension = true)
    }

    @Synchronized override fun onDispose() {
        clangdServer?.let { LspRegistry.unregisterServer(it) }
        clangdServer = null
        ndkSetup?.dispose()
        ndkSetup = null
    }
}
