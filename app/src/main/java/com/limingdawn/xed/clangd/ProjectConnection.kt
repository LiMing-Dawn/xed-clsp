package com.limingdawn.xed.clangd

import com.rk.lsp.BaseLspConnectionProvider
import com.rk.lsp.LspLogEntry
import com.rk.lsp.LspServerInstance
import com.rk.lsp.MessageSource
import com.rk.lsp.AndroidProcessConnection
import com.rk.lsp.ProcessConnection
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Use the host's process lifecycle and logging; add per-document build flags. */
internal class ProjectConnection(
    command: Array<String>,
    instance: LspServerInstance,
    private val androidToolchain: AndroidToolchain,
    private val store: NdkStore,
) : BaseLspConnectionProvider(instance) {
    private val delegate: BaseLspConnectionProvider = if (androidToolchain.viaSandbox)
        ProcessConnection(command, instance) else AndroidProcessConnection(command, instance)
    private val root = File(instance.projectRoot.getAbsolutePath())
    @Volatile private var configuredOutput: OutputStream? = null
    @Volatile private var observedInput: InputStream? = null

    override val inputStream: InputStream get() = observedInput ?: error("Process not running")
    override val outputStream: OutputStream
        get() = configuredOutput ?: error("Process not running")
    override val isClosed: Boolean get() = delegate.isClosed

    override fun start() = synchronized(store) {
        if (configuredOutput != null && !delegate.isClosed) return
        if (configuredOutput != null) close()
        instance.addLog(LspLogEntry(MessageSource.Runtime, null, "[limingdawn-clangd 1.5.6] ${androidToolchain.launchMode} NDK: ${androidToolchain.prebuilt.path}; target=${androidToolchain.target}"))
        val selected = store.selected()
        check(selected != null && selected.root == androidToolchain.root &&
            selected.target == androidToolchain.target && selected.viaLinker == androidToolchain.viaLinker &&
            selected.viaSandbox == androidToolchain.viaSandbox) {
            "NDK selection changed; reopen the project"
        }
        store.registerConnection(this, ::close)
        try {
        delegate.start()
        observedInput = DiagnosticStream(delegate.inputStream) { line ->
            instance.addLog(LspLogEntry(MessageSource.Runtime, null, line))
        }
        configuredOutput = CompileCommandStream(delegate.outputStream, root, androidToolchain) { line ->
            instance.addLog(LspLogEntry(MessageSource.Runtime, null, line))
        }
        } catch (e: Throwable) {
            runCatching { close() }.onFailure { e.addSuppressed(it) }
            throw e
        }
        Unit
    }

    override fun close() = synchronized(store) {
        configuredOutput = null
        observedInput = null
        try { delegate.close() } finally { store.unregisterConnection(this) }
        Unit
    }
}
