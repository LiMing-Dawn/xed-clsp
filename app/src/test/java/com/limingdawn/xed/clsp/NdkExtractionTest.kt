package com.limingdawn.xed.clsp

import java.io.File
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

class NdkExtractionTest {
    @Test fun supportsUpstreamDictionaryWhenHeapAllows() {
        val mib = 1024L * 1024
        assertEquals(320 * 1024, NdkDownload.decoderLimitKiB(768*mib, 256*mib, 128*mib))
        assertEquals(80 * 1024, NdkDownload.decoderLimitKiB(256*mib, 160*mib, 32*mib))
    }

    @Test fun verifiedArchiveIsReusedWithoutNetworkAndExtracts() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val archive = File(root, "verified.tar.xz")
            val payload = "header contents".toByteArray()
            archive.outputStream().use { raw ->
                XZOutputStream(raw, LZMA2Options(1)).use { xz ->
                    TarArchiveOutputStream(xz).use { tar ->
                        val entry = TarArchiveEntry("android-ndk-r30/test.h")
                        entry.size = payload.size.toLong()
                        tar.putArchiveEntry(entry)
                        tar.write(payload)
                        tar.closeArchiveEntry()
                    }
                }
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
                .joinToString("") { "%02x".format(it) }
            val logs = mutableListOf<String>()
            RangeDownload.fetch("invalid://must-not-connect", archive.length(), digest, root, archive) { logs.add(it.diagnostic) }
            assertTrue(logs.any { it.contains("archive reused") })
            val out = File(root, "out").apply { mkdirs() }
            NdkDownload.extract(archive, out)
            assertEquals("header contents", File(out, "android-ndk-r30/test.h").readText())
            assertTrue(archive.isFile)
        } finally { root.deleteRecursively() }
    }
}
