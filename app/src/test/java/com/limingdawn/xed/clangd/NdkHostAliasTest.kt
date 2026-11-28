package com.limingdawn.xed.clangd

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NdkHostAliasTest {
    private fun toolchain(dir: File): File = dir.apply {
        listOf("bin/clangd", "bin/clang", "bin/clang++").forEach { name ->
            File(this, name).apply { parentFile!!.mkdirs(); writeText("") }
        }
        File(this, "sysroot/usr/include").mkdirs()
    }

    @Test fun upstreamFallbackSymlinkIsNotASecondToolchain() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val prebuilt = File(root, "toolchains/llvm/prebuilt")
            val native = toolchain(File(prebuilt, "linux-arm64"))
            Files.createSymbolicLink(File(prebuilt, "linux-x86_64").toPath(), java.nio.file.Paths.get("linux-arm64"))
            assertEquals(native.canonicalFile, AndroidToolchain.locate(root))
            assertEquals(native.canonicalFile, AndroidToolchain.locate(File(prebuilt, "linux-x86_64")))
        } finally { NdkStore(root, root).deleteTree(root) }
    }

    @Test fun distinctHostDirectoriesPreferNativeArm64() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val prebuilt = File(root, "toolchains/llvm/prebuilt")
            val native = toolchain(File(prebuilt, "linux-arm64"))
            toolchain(File(prebuilt, "linux-x86_64"))
            assertEquals(native.canonicalFile, AndroidToolchain.locate(root))
        } finally { NdkStore(root, root).deleteTree(root) }
    }

    @Test fun missingClangdIsReportedExplicitly() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val native = toolchain(File(root, "toolchains/llvm/prebuilt/linux-arm64"))
            File(native, "bin/clangd").delete()
            val error = runCatching { AndroidToolchain.locate(root) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("linux-arm64: missing bin/clangd"))
        } finally { NdkStore(root, root).deleteTree(root) }
    }
}
