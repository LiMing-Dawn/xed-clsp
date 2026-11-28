package com.limingdawn.xed.clsp

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URI

/**
 * Preserve LSP framing and requests. Immediately before didOpen, submit the
 * compile command for that document via clangd's in-memory configuration API.
 * No on-disk compilation database and no execution of project build scripts.
 */
internal class CompileCommandStream(
    private val sink: OutputStream,
    private val projectRoot: File,
    private val androidToolchain: AndroidToolchain? = null,
    private val mapping: ProjectPathMapping? = null,
    private val log: (String) -> Unit,
) : OutputStream() {
    private val header = ByteArrayOutputStream()
    private var body: ByteArrayOutputStream? = null
    private var remaining = 0
    private var suffix = 0
    private val gson = Gson()
    // Avoid resending identical commands within one live clangd process.
    private val sentCommands = object : LinkedHashMap<String, List<String>>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 512
    }

    @Synchronized
    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    @Synchronized
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > bytes.size - length) throw IndexOutOfBoundsException()
        var pos = offset
        val end = offset + length
        while (pos < end) {
            val payload = body
            if (payload == null) {
                val b = bytes[pos++].toInt() and 255
                header.write(b)
                suffix = (suffix shl 8) or b
                if (header.size() > 16384) throw IOException("LSP header too large")
                if (suffix == 0x0d0a0d0a) {
                    val lengths = header.toString("US-ASCII").split("\r\n")
                        .filter { it.substringBefore(':').equals("Content-Length", ignoreCase = true) }
                    val size = lengths.singleOrNull()?.substringAfter(':')?.trim()?.toIntOrNull()
                        ?: throw IOException("Invalid LSP Content-Length")
                    if (size !in 1..(64 * 1024 * 1024)) throw IOException("Unsupported LSP message length")
                    remaining = size
                    body = ByteArrayOutputStream(minOf(size, 8192))
                }
            } else {
                val count = minOf(remaining, end - pos)
                payload.write(bytes, pos, count)
                pos += count
                remaining -= count
                if (remaining == 0) {
                    val data = payload.toByteArray()
                    val injected = runCatching { commandForOpen(data) }.onFailure {
                        log("[limingdawn-clsp] Build configuration error: " + (it.message ?: it.javaClass.simpleName))
                    }.getOrNull()
                    if (injected != null) {
                        val encoded = gson.toJson(injected).toByteArray(Charsets.UTF_8)
                        sink.write("Content-Length: ${encoded.size}\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        sink.write(encoded)
                    }
                    val mapped = mapping?.let { pathMapping ->
                        runCatching { LspClientUris.rewrite(data, pathMapping) }.onFailure {
                            log("[limingdawn-clsp] URI mapping error: " + (it.message ?: it.javaClass.simpleName))
                        }.getOrNull()
                    }
                    if (mapped == null) {
                        sink.write(header.toByteArray())
                        sink.write(data)
                    } else {
                        val updatedHeader = header.toString("US-ASCII").replace(
                            Regex("(?im)^Content-Length:[^\\r\\n]*"), "Content-Length: ${mapped.size}")
                        sink.write(updatedHeader.toByteArray(Charsets.US_ASCII))
                        sink.write(mapped)
                    }
                    header.reset()
                    body = null
                    suffix = 0
                }
            }
        }
    }

    @Synchronized
    override fun flush() = sink.flush()

    @Synchronized
    override fun close() = sink.close()

    private fun commandForOpen(data: ByteArray): Any? {
        val message = JsonParser.parseString(data.toString(Charsets.UTF_8))
        if (!message.isJsonObject) return null
        val obj = message.asJsonObject
        if (obj.get("method")?.asString != "textDocument/didOpen") return null
        val doc = obj.getAsJsonObject("params")?.getAsJsonObject("textDocument") ?: return null
        val uri = URI(doc.get("uri")?.asString ?: return null)
        if (uri.scheme != "file") return null
        val file = File(uri).absoluteFile
        val parent = file.parentFile ?: return null
        val language = doc.get("languageId")?.asString.orEmpty()
        val isC = file.extension == "c" || (file.extension == "h" && language == "c")
        val projectFlags = BuildIncludes.flags(parent, projectRoot, isC)
        val flags = (mapping?.mapIncludeFlags(projectFlags) ?: projectFlags) +
            androidToolchain?.flags(isC).orEmpty()
        val serverFile = mapping?.toServer(file.path) ?: file.path
        val serverParent = mapping?.toServer(parent.path) ?: parent.path
        val compiler = androidToolchain?.compiler(isC) ?: if (isC) "clang" else "clang++"
        val command = listOf(compiler) + flags + listOf("-c", serverFile)
        if (sentCommands[file.path] == command) return null
        sentCommands[file.path] = command
        val includeCount = flags.count { it in setOf("-I", "-isystem", "-iquote") }
        if (serverFile != file.path) log("[limingdawn-clsp] Document URI: $uri -> ${LspClientUris.mapUri(uri.toString(), mapping!!)}; compile key=$serverFile")
        log("[limingdawn-clsp] Build configuration: ${includeCount} include paths for ${file.path}")
        var index = 0
        while (index < flags.size) {
            val flag = flags[index++]
            val detail = if (flag in setOf("-I", "-isystem", "-iquote")) flag + " " + flags[index++] else flag
            log("[limingdawn-clsp] $detail")
        }
        if (flags.isEmpty()) log("[limingdawn-clsp] No supported include declarations resolved; using compiler defaults")
        return mapOf(
            "jsonrpc" to "2.0",
            "method" to "workspace/didChangeConfiguration",
            "params" to mapOf("settings" to mapOf(
                "compilationDatabaseChanges" to mapOf(serverFile to mapOf(
                    "workingDirectory" to serverParent,
                    "compilationCommand" to command,
                ))
            ))
        )
    }
}
