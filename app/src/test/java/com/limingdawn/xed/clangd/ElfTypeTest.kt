package com.limingdawn.xed.clangd

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfTypeTest {
    @Test fun distinguishesStaticExecAndPieWithoutChangingFile() {
        val file = File.createTempFile("clangd-elf", ".bin")
        try {
            val h = ByteArray(64)
            h[0] = 0x7f
            h[1] = 69
            h[2] = 76
            h[3] = 70
            h[4] = 2
            h[5] = 1
            h[18] = 183.toByte()
            h[16] = 2
            file.writeBytes(h)
            assertEquals(AndroidToolchain.ET_EXEC, AndroidToolchain.elfType(file))
            assertTrue(file.readBytes().contentEquals(h))
            h[16] = 3
            file.writeBytes(h)
            assertEquals(AndroidToolchain.ET_DYN, AndroidToolchain.elfType(file))
            h[18] = 62
            file.writeBytes(h)
            assertTrue(runCatching { AndroidToolchain.elfType(file) }.isFailure)
        } finally { file.delete() }
    }
}
