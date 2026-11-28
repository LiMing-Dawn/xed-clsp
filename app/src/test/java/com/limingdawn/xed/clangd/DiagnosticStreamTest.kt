package com.limingdawn.xed.clangd

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticStreamTest {
    private fun frame(body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return ("Content-Length: " + bytes.size + "\r\n\r\n").toByteArray(Charsets.US_ASCII) + bytes
    }

    @Test fun observesErrorsWithoutChangingWireData() {
        val payload = frame("""{"jsonrpc":"2.0","id":1,"result":null}""") +
            frame("""{"jsonrpc":"2.0","method":"textDocument/publishDiagnostics","params":{"uri":"file:///a.cpp","diagnostics":[{"severity":1,"range":{"start":{"line":2,"character":0}},"message":"'测试.h' file not found"},{"severity":2,"message":"warning only"}]}}""")
        val logs = mutableListOf<String>()
        val stream = DiagnosticStream(ByteArrayInputStream(payload)) { logs.add(it) }
        val output = ByteArrayOutputStream()
        val buf = ByteArray(7)
        output.write(stream.read())
        while (true) {
            val n = stream.read(buf, 0, buf.size)
            if (n < 0) break
            output.write(buf, 0, n)
        }
        assertArrayEquals(payload, output.toByteArray())
        assertTrue(logs.any { it.contains("1 errors") })
        assertTrue(logs.any { it.contains("line 3: '测试.h' file not found") })
        assertTrue(logs.none { it.contains("warning only") })
    }
}
