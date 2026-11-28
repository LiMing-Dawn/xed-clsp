package com.limingdawn.xed.clangd

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidToolchainTest {
    @Test fun explicitSysrootIsUsedOnlyForAndroidMk() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val home = File(root, "home").apply { mkdirs() }
            val project = File(root, "project").apply { mkdirs() }
            val jni = File(project, "jni").apply { mkdirs() }
            val source = File(jni, "sample.cpp")
            val sysroot = File(home, "ndk/sysroot")
            for (name in listOf("android/native_window_jni.h", "vulkan/vulkan.h", "stdint.h", "c++/v1/string")) {
                File(sysroot, "usr/include/$name").apply { parentFile!!.mkdirs(); writeText("") }
            }
            File(sysroot, "usr/include/aarch64-linux-android").mkdirs()
            File(home, ".lsp/limingdawn-clangd/android-toolchain.properties").apply {
                parentFile!!.mkdirs()
                writeText("target=aarch64-linux-android24\nsysroot=/home/ndk/sysroot\n")
            }
            val logs = mutableListOf<String>()
            val toolchain = AndroidToolchain(home)
            assertTrue(toolchain.flags(source, project, false) { logs.add(it) }.isEmpty())
            File(jni, "Android.mk").writeText("")
            assertEquals(listOf("--target=aarch64-linux-android24", "--sysroot=${sysroot.canonicalPath}", "-stdlib=libc++"),
                toolchain.flags(source, project, false) { logs.add(it) })
            assertEquals(2, toolchain.flags(source, project, true) {}.size)
            File(sysroot, "usr/include/vulkan/vulkan.h").delete()
            assertTrue(toolchain.flags(source, project, false) { logs.add(it) }.isEmpty())
            assertTrue(logs.any { it.contains("configuration error") })
        } finally { root.deleteRecursively() }
    }
}
