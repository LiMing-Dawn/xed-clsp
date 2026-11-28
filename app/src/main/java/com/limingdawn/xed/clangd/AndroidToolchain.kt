package com.limingdawn.xed.clangd

import java.io.File
import java.util.Properties

/** Explicit platform configuration, independent of project include discovery. */
internal class AndroidToolchain(private val sandboxHome: File) {
    private val settings = File(sandboxHome, ".lsp/limingdawn-clangd/android-toolchain.properties")
    private val targets = Regex("""(?:aarch64-linux-android|armv7a-linux-androideabi|i686-linux-android|x86_64-linux-android)([1-9][0-9]{1,2})""")

    fun flags(source: File, projectRoot: File, isC: Boolean, log: (String) -> Unit): List<String> {
        // Only automatically apply to ndk-build projects. CMake can describe
        // non-Android projects and must select its platform explicitly in .clangd.
        val android = generateSequence(source.parentFile) { it.parentFile }
            .takeWhile { it.toPath().startsWith(projectRoot.absoluteFile.toPath()) }
            .any { File(it, "Android.mk").isFile || File(it, "jni/Android.mk").isFile }
        if (!android) return emptyList()
        if (!settings.isFile) {
            log("[limingdawn-clangd] Android NDK sysroot not configured; see README Android toolchain setup")
            return emptyList()
        }
        return runCatching {
            require(settings.length() <= 16384) { "configuration too large" }
            val props = Properties().apply { settings.reader(Charsets.UTF_8).use { load(it) } }
            val target = props.getProperty("target").orEmpty().trim()
            require(targets.matches(target)) { "target must contain an explicit Android ABI and API level" }
            val raw = props.getProperty("sysroot").orEmpty().trim()
            // Xed binds its sandbox home at /home and /root. Translate those
            // aliases to the backing directory for Android-side validation.
            val sysroot = when {
                raw.startsWith("/home/") -> File(sandboxHome, raw.removePrefix("/home/"))
                raw.startsWith("/root/") -> File(sandboxHome, raw.removePrefix("/root/"))
                raw.startsWith("/") -> File(raw)
                else -> error("sysroot must be an absolute path")
            }.canonicalFile
            val include = File(sysroot, "usr/include")
            require(File(include, "android/native_window_jni.h").isFile &&
                File(include, "vulkan/vulkan.h").isFile &&
                File(include, "stdint.h").isFile &&
                File(include, "c++/v1/string").isFile) { "NDK sysroot missing Android, Vulkan or libc++ headers: $raw" }
            val triple = when {
                target.startsWith("armv7a") -> "arm-linux-androideabi"
                else -> target.trimEnd { it.isDigit() }
            }
            require(File(include, triple).isDirectory) { "NDK architecture headers missing: $triple" }
            // The host's application-private directory and shared storage
            // are also mounted at their original absolute paths in Xed.
            val flags = listOf("--target=$target", "--sysroot=${sysroot.path}") +
                if (isC) emptyList() else listOf("-stdlib=libc++")
            log("[limingdawn-clangd] Android toolchain: $target sysroot=${sysroot.path}")
            flags
        }.getOrElse {
            log("[limingdawn-clangd] Android toolchain configuration error: ${it.message}")
            emptyList()
        }
    }
}
