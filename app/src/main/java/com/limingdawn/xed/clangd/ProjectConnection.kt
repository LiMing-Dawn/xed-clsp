package com.limingdawn.xed.clangd

import com.rk.lsp.BaseLspConnectionProvider
import com.rk.lsp.LspLogEntry
import com.rk.lsp.LspServerInstance
import com.rk.lsp.MessageSource
import com.rk.lsp.AndroidProcessConnection
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Use the host's process lifecycle and logging; add per-document build flags. */
internal class ProjectConnection(
    command: Array<String>,
    instance: LspServerInstance,
    private val androidToolchain: AndroidToolchain,
) : BaseLspConnectionProvider(instance) {
    private val delegate = AndroidProcessConnection(command, instance)
    private val root = File(instance.projectRoot.getAbsolutePath())
    private var configuredOutput: OutputStream? = null
    private var observedInput: InputStream? = null

    override val inputStream: InputStream get() = observedInput ?: error("Process not running")
    override val outputStream: OutputStream
        get() = configuredOutput ?: error("Process not running")
    override val isClosed: Boolean get() = delegate.isClosed

    override fun start() {
        if (configuredOutput != null && !delegate.isClosed) return
        if (configuredOutput != null) close()
        instance.addLog(LspLogEntry(MessageSource.Runtime, null, "[limingdawn-clangd 1.5.0] Native NDK: ${androidToolchain.prebuilt.path}; target=${androidToolchain.target}"))
        delegate.start()
        observedInput = DiagnosticStream(delegate.inputStream) { line ->
            instance.addLog(LspLogEntry(MessageSource.Runtime, null, line))
        }
        configuredOutput = CompileCommandStream(delegate.outputStream, root, androidToolchain) { line ->
            instance.addLog(LspLogEntry(MessageSource.Runtime, null, line))
        }
    }

    override fun close() {
        configuredOutput = null
        observedInput = null
        delegate.close()
    }
}
