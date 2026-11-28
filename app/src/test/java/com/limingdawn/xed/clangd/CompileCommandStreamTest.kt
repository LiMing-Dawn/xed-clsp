package com.limingdawn.xed.clangd

import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompileCommandStreamTest {
    private fun frame(body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return ("Content-Length: " + bytes.size + "\r\n\r\n").toByteArray(Charsets.US_ASCII) + bytes
    }

    @Test fun configIsSentBeforeOpenEvenWithFragmentedWrites() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val jni = File(root, "jni").apply { mkdirs() }
            val inc = File(jni, "headers").apply { mkdirs() }
            File(jni, "Android.mk").writeText("LOCAL_C_INCLUDES := jni/headers\n")
            val file = File(jni, "native-lib.cpp")
            val json = """{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"textDocument":{"uri":"${file.toURI()}","languageId":"cpp","version":1,"text":"// 中文"}}}"""
            val out = ByteArrayOutputStream()
            val logs = mutableListOf<String>()
            val stream = CompileCommandStream(out, root) { logs.add(it) }
            val original = frame(json)
            original.forEach { stream.write(it.toInt()) }
            stream.flush()
            val result = out.toByteArray()
            val raw = result.toString(Charsets.UTF_8)
            val split = raw.indexOf("\r\n\r\n")
            val size = raw.substring(0, split).substringAfter(':').trim().toInt()
            val config = JsonParser.parseString(result.copyOfRange(split + 4, split + 4 + size).toString(Charsets.UTF_8)).asJsonObject
            assertEquals("workspace/didChangeConfiguration", config.get("method").asString)
            val cmd = config.getAsJsonObject("params").getAsJsonObject("settings")
                .getAsJsonObject("compilationDatabaseChanges").getAsJsonObject(file.absolutePath)
                .getAsJsonArray("compilationCommand").map { it.asString }
            assertEquals(listOf("clang++", "-I", inc.canonicalPath, "-c", file.absolutePath), cmd)
            assertTrue(original.contentEquals(result.copyOfRange(split + 4 + size, result.size)))
            assertTrue(logs.any { it.contains("1 include paths") })
        } finally { root.deleteRecursively() }
    }

    @Test fun otherMessagesAreUnchanged() {
        val out = ByteArrayOutputStream()
        val stream = CompileCommandStream(out, File(".")) {}
        val original = frame("""{"jsonrpc":"2.0","id":3,"method":"shutdown"}""") +
            frame("""{"jsonrpc":"2.0","method":"exit"}""")
        stream.write(original)
        assertTrue(original.contentEquals(out.toByteArray()))
    }

    @Test fun unchangedReopenedDocumentDoesNotResendCommand() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val file = File(root, "test.cpp")
            val open = frame("""{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"textDocument":{"uri":"${file.toURI()}","languageId":"cpp","version":1,"text":""}}}""")
            val close = frame("""{"jsonrpc":"2.0","method":"textDocument/didClose","params":{"textDocument":{"uri":"${file.toURI()}"}}}""")
            val out = ByteArrayOutputStream()
            val logs = mutableListOf<String>()
            val stream = CompileCommandStream(out, root) { logs.add(it) }
            stream.write(open)
            val firstSize = out.size()
            assertTrue(firstSize > open.size)
            stream.write(close)
            stream.write(open)
            assertTrue((close + open).contentEquals(out.toByteArray().copyOfRange(firstSize, out.size())))
            assertEquals(1, logs.count { it.contains("Build configuration:") })
            File(root, "inc").mkdirs()
            File(root, "CMakeLists.txt").writeText("include_directories(inc)\n")
            val previous = out.size()
            stream.write(close)
            stream.write(open)
            assertTrue(out.size() - previous > close.size + open.size)
            assertEquals(2, logs.count { it.contains("Build configuration:") })
        } finally { root.deleteRecursively() }
    }
}
