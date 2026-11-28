package com.limingdawn.xed.clsp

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
    @Test fun sandboxDocumentUriAndCompileCommandUseSameServerPath() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val inc = File(root, "inc").apply { mkdirs() }
            File(root, "CMakeLists.txt").writeText("include_directories(inc)\\n")
            val file = File(root, "中文 file.cpp")
            val mapping = ProjectPathMapping(root.absolutePath, "/sdcard/clsp-test")
            val uri = file.toURI().toASCIIString()
            val json = """{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"textDocument":{"uri":"$uri","languageId":"cpp","version":1,"text":"$uri"}}}"""
            val out = ByteArrayOutputStream()
            val stream = CompileCommandStream(out, root, mapping = mapping) {}
            frame(json).forEach { stream.write(it.toInt()) }
            val bytes = out.toByteArray()
            fun readFrame(offset: Int): Pair<com.google.gson.JsonObject, Int> {
                var end = offset
                while (!(bytes[end] == 13.toByte() && bytes[end+1] == 10.toByte() &&
                    bytes[end+2] == 13.toByte() && bytes[end+3] == 10.toByte())) end++
                val size = bytes.copyOfRange(offset, end).toString(Charsets.US_ASCII).substringAfter(':').trim().toInt()
                val next = end + 4 + size
                return JsonParser.parseString(bytes.copyOfRange(end + 4, next).toString(Charsets.UTF_8)).asJsonObject to next
            }
            val (config, next) = readFrame(0)
            val (open, end) = readFrame(next)
            assertEquals(bytes.size, end)
            val serverFile = "/sdcard/clsp-test/中文 file.cpp"
            val compile = config.getAsJsonObject("params").getAsJsonObject("settings")
                .getAsJsonObject("compilationDatabaseChanges").getAsJsonObject(serverFile)
            assertEquals("/sdcard/clsp-test", compile.get("workingDirectory").asString)
            assertEquals(listOf("clang++", "-I", "/sdcard/clsp-test/inc", "-c", serverFile),
                compile.getAsJsonArray("compilationCommand").map { it.asString })
            val doc = open.getAsJsonObject("params").getAsJsonObject("textDocument")
            assertEquals(serverFile, java.net.URI(doc.get("uri").asString).path)
            assertTrue(doc.get("uri").asString.startsWith("file:///sdcard/"))
            assertEquals(uri, doc.get("text").asString)
        } finally { root.deleteRecursively() }
    }

    @Test fun mapsSingleAndTripleSlashUrisButPreservesEdits() {
        val mapping = ProjectPathMapping("/storage/emulated/0", "/sdcard")
        val input = """{"method":"textDocument/didChange","params":{"textDocument":{"uri":"file:/storage/emulated/0/a.cpp"},"contentChanges":[{"text":"file:///storage/emulated/0/a.cpp"}]}}"""
        val out = LspClientUris.rewrite(input.toByteArray(), mapping)!!
        val params = JsonParser.parseString(out.toString(Charsets.UTF_8)).asJsonObject.getAsJsonObject("params")
        assertEquals("file:///sdcard/a.cpp", params.getAsJsonObject("textDocument").get("uri").asString)
        assertEquals("file:///storage/emulated/0/a.cpp", params.getAsJsonArray("contentChanges")[0].asJsonObject.get("text").asString)
        assertEquals("file:///sdcard/a.cpp", LspClientUris.mapUri("file:///storage/emulated/0/a.cpp", mapping))
        assertEquals("file:/storage/emulated/01/a.cpp", LspClientUris.mapUri("file:/storage/emulated/01/a.cpp", mapping))
    }
}
