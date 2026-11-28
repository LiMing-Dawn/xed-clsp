package com.limingdawn.xed.clangd

import androidx.annotation.Keep
import com.rk.extension.ExtensionAPI
import com.rk.extension.ExtensionContext
import com.rk.file.BuiltinFileType
import com.rk.file.persistentTempDir
import com.rk.lsp.LspRegistry
import java.io.File

@Keep
@Suppress("unused")
class Clangd(context: ExtensionContext) : ExtensionAPI(context) {
    private var clangdServer: ClangdServer? = null

    override fun onLoad() {
        if (clangdServer != null) return
        val script = File(persistentTempDir(context.appContext), "limingdawn-xed-clangd-lsp.sh")
        context.assets.open("limingdawn-xed-clangd-lsp.sh").use { input ->
            script.outputStream().use { output -> input.copyTo(output) }
        }
        val extensions = (BuiltinFileType.C.extensions + BuiltinFileType.CPP.extensions)
            .map { it.lowercase() }.distinct()
        val server = ClangdServer(BuiltinFileType.CPP.icon, extensions, script)
        LspRegistry.registerServer(server)
        clangdServer = server
    }

    override fun onDispose() {
        clangdServer?.let { LspRegistry.unregisterServer(it) }
        clangdServer = null
    }
}
