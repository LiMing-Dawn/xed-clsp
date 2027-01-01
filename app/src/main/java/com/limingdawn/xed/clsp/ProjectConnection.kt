package com.limingdawn.xed.clsp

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
    private val command: Array<String>,
    instance: LspServerInstance,
    private val androidToolchain: AndroidToolchain,
    private val store: NdkStore,
) : BaseLspConnectionProvider(instance) {
    private var delegate: BaseLspConnectionProvider? = null
    private val root = File(instance.projectEntry.snapshot.absolutePath)
    @Volatile private var configuredOutput: OutputStream? = null
    @Volatile private var observedInput: InputStream? = null

    override val inputStream: InputStream get() = observedInput ?: error("Process not running")
    override val outputStream: OutputStream
        get() = configuredOutput ?: error("Process not running")
    override val isClosed: Boolean get() = delegate?.isClosed ?: true

    override fun start() = synchronized(store) {
        if (configuredOutput != null && !isClosed) return
        if (configuredOutput != null) close()
        instance.addLog(LspLogEntry(MessageSource.Runtime, null, "[limingdawn-clsp ${BuildConfig.VERSION_NAME}] ${androidToolchain.launchMode} NDK: ${androidToolchain.prebuilt.path}; target=${androidToolchain.target}"))
        val selected = store.selected()
        check(selected != null && selected.root == androidToolchain.root &&
            selected.target == androidToolchain.target && selected.viaLinker == androidToolchain.viaLinker &&
            selected.viaSandbox == androidToolchain.viaSandbox) {
            "NDK selection changed; reopen the project"
        }
        store.registerConnection(this, ::close)
        try {
        val log: (String) -> Unit = { line -> instance.addLog(LspLogEntry(MessageSource.Runtime, null, line)) }
        val mapping = if (androidToolchain.viaSandbox) SandboxProjectPaths.resolve(root, log) else null
        val args = if (mapping != null) command + mapping.argument else command
        val connection = if (androidToolchain.viaSandbox) ProcessConnection(args, instance)
            else AndroidProcessConnection(args, instance)
        delegate = connection
        connection.start()
        observedInput = DiagnosticStream(connection.inputStream) { line ->
            instance.addLog(LspLogEntry(MessageSource.Runtime, null, line))
        }
        configuredOutput = CompileCommandStream(connection.outputStream, root, androidToolchain, mapping) { line ->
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
        try { delegate?.close() } finally { delegate = null; store.unregisterConnection(this) }
        Unit
    }
}
