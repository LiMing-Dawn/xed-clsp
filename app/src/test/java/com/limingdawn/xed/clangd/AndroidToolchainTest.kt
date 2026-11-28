package com.limingdawn.xed.clangd

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidToolchainTest {
    @Test fun findsCustomNdkAndUsesMatchingCompilerAndSysroot() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val prebuilt = File(root, "toolchains/llvm/prebuilt/linux-arm64")
            for (name in listOf("bin/clangd", "bin/clang", "bin/clang++", "sysroot/usr/include/android/native_window_jni.h",
                "sysroot/usr/include/vulkan/vulkan.h", "sysroot/usr/include/stdint.h", "sysroot/usr/include/c++/v1/string")) {
                File(prebuilt, name).apply { parentFile!!.mkdirs(); writeText("") }
            }
            File(prebuilt, "sysroot/usr/include/aarch64-linux-android").mkdirs()
            val ndk = AndroidToolchain(root, "aarch64-linux-android24", false)
            assertEquals(File(prebuilt, "bin/clang++").canonicalPath, ndk.compiler(false))
            assertTrue(ndk.flags(false).contains("-stdlib=libc++"))
            assertTrue(ndk.flags(false).contains("--sysroot=${File(prebuilt, "sysroot").canonicalPath}"))
            assertEquals(2, ndk.flags(true).size)
            assertTrue(ndk.command(root, root, listOf("--version")).contains(ndk.clangd.path))
        } finally { root.deleteRecursively() }
    }
}
