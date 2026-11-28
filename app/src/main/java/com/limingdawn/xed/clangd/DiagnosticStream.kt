package com.limingdawn.xed.clangd

import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream

/** Observe diagnostics without modifying, delaying for extra reads, or consuming RPC frames. */
internal class DiagnosticStream(
    source: InputStream,
    private val log: (String) -> Unit,
) : FilterInputStream(source) {
    private val header = ByteArrayOutputStream()
    private var remaining = -1
    private var payload: ByteArrayOutputStream? = null
    private var suffix = 0
    private var disabled = false

    override fun read(): Int {
        val byte = super.read()
        if (byte >= 0) observe(byteArrayOf(byte.toByte()), 0, 1)
        return byte
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val count = super.read(b, off, len)
        if (count > 0) observe(b, off, count)
        return count
    }

    override fun skip(n: Long): Long {
        // Preserve stream semantics, but observation cannot resume after skipped bytes.
        val skipped = super.skip(n)
        if (skipped > 0) disabled = true
        return skipped
    }

    override fun markSupported(): Boolean = false
    override fun mark(readlimit: Int) {}
    override fun reset() { throw java.io.IOException("mark/reset not supported") }

    private fun observe(b: ByteArray, off: Int, len: Int) {
        if (disabled) return
        // An observer failure must never interfere with the host's language server.
        runCatching {
            var pos = off
            val end = off + len
            while (pos < end) {
                if (remaining < 0) {
                    val value = b[pos++].toInt() and 255
                    header.write(value)
                    suffix = (suffix shl 8) or value
                    if (header.size() > 16384) {
                        disabled = true
                        return
                    }
                    if (suffix == 0x0d0a0d0a) {
                        remaining = header.toString("US-ASCII").split("\r\n")
                            .singleOrNull { it.substringBefore(':').equals("Content-Length", true) }
                            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: -1
                        if (remaining < 0) {
                            disabled = true
                            return
                        }
                        // Avoid buffering very large completion or other responses.
                        payload = if (remaining in 1..(2 * 1024 * 1024))
                            ByteArrayOutputStream(minOf(remaining, 8192)) else null
                        if (remaining == 0) finish()
                    }
                } else {
                    val count = minOf(remaining, end - pos)
                    payload?.write(b, pos, count)
                    remaining -= count
                    pos += count
                    if (remaining == 0) finish()
                }
            }
        }.onFailure {
            disabled = true
            payload = null
        }
    }

    private fun finish() {
        val data = payload?.toByteArray()
        header.reset()
        payload = null
        remaining = -1
        suffix = 0
        if (data == null) return
        runCatching {
            val msg = JsonParser.parseString(data.toString(Charsets.UTF_8))
            if (!msg.isJsonObject) return
            val obj = msg.asJsonObject
            if (obj.get("method")?.asString != "textDocument/publishDiagnostics") return
            val params = obj.getAsJsonObject("params") ?: return
            val uri = params.get("uri")?.asString.orEmpty()
            val diagnostics = params.getAsJsonArray("diagnostics") ?: return
            val errors = diagnostics.mapNotNull { item ->
                val d = item.asJsonObject
                if (d.get("severity")?.asInt != 1) null else d
            }
            log("[limingdawn-clangd] Diagnostics: ${errors.size} errors for $uri")
            errors.take(25).forEach { d ->
                val line = d.getAsJsonObject("range")?.getAsJsonObject("start")
                    ?.get("line")?.asInt?.plus(1) ?: 0
                val message = d.get("message")?.asString.orEmpty().replace('\n', ' ').take(1000)
                log("[limingdawn-clangd] Diagnostic line $line: $message")
            }
            if (errors.size > 25) log("[limingdawn-clangd] Additional errors omitted from runtime summary")
        }
    }
}
