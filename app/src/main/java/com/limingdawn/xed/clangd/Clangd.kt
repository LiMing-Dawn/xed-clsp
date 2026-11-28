package com.limingdawn.xed.clangd

import androidx.annotation.Keep
import androidx.compose.runtime.Composable
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import com.rk.extension.ExtensionAPI
import com.rk.extension.ExtensionContext
import com.rk.file.BuiltinFileType
import com.rk.file.sandboxHomeDir
import com.rk.lsp.LspRegistry
import java.io.File

@Keep
@Suppress("unused")
class Clangd(context: ExtensionContext) : ExtensionAPI(context) {
    private var clangdServer: ClangdServer? = null
    private val store by lazy {
        NdkStore(File(sandboxHomeDir(context.appContext), ".lsp/limingdawn-clangd"),
            File(context.appContext.cacheDir, "limingdawn-clangd").apply { mkdirs() }) { context.logInfo(it) }
    }

    @Synchronized override fun onLoad() {
        if (clangdServer != null) return
        context.logInfo("[Clangd] onLoad: registering C/C++ language server")
        try {
        val extensions = (BuiltinFileType.C.extensions + BuiltinFileType.CPP.extensions)
            .map { it.lowercase() }.distinct()
        val server = ClangdServer(BuiltinFileType.CPP.icon, extensions) { store }
        LspRegistry.registerServer(server)
        clangdServer = server
        context.logInfo("[Clangd] onLoad: language server registered")
        } catch (e: Throwable) {
            runCatching { context.logError("[Clangd] onLoad failed: ${e.stackTraceToString()}") }
            throw e
        }
    }

    @Composable override fun SettingsContent() {
        Button(onClick = { context.currentActivity?.let { NdkSetup.show(it, store) } }) {
            Text("NDK toolchain")
        }
    }

    // Xed invokes onDispose for both upgrades and shutdown; only a true
    // uninstall may remove downloaded toolchains.
    override fun onUninstalled() {
        store.clean(uninstallExtension = true)
    }

    @Synchronized override fun onDispose() {
        clangdServer?.let { LspRegistry.unregisterServer(it) }
        clangdServer = null
    }
}
