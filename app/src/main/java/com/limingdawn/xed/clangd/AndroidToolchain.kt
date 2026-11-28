package com.limingdawn.xed.clangd

import java.io.File

/** One immutable NDK selection per LSP connection. */
internal class AndroidToolchain(val root: File, val target: String, val viaLinker: Boolean) {
    val prebuilt: File = locate(root)
    val sysroot = File(prebuilt, "sysroot")
    val clangd = File(prebuilt, "bin/clangd")
    val triple = if (target.startsWith("armv7a")) "arm-linux-androideabi" else target.trimEnd { it.isDigit() }

    init {
        require(target.matches(TARGET)) { "Enter an Android target with API level, e.g. aarch64-linux-android24" }
        val include = File(sysroot, "usr/include")
        for (name in listOf("android/native_window_jni.h", "vulkan/vulkan.h", "stdint.h", "c++/v1/string"))
            require(File(include, name).isFile) { "Missing NDK header: $name" }
        require(File(include, triple).isDirectory) { "Missing target headers: $triple" }
    }

    fun compiler(isC: Boolean): String = File(prebuilt, if (isC) "bin/clang" else "bin/clang++").absolutePath

    fun flags(isC: Boolean): List<String> =
        listOf("--target=$target", "--sysroot=${sysroot.absolutePath}") +
            if (isC) emptyList() else listOf("-stdlib=libc++")

    fun command(home: File, cache: File, args: List<String>): Array<String> {
        val env = listOf("/system/bin/env", "HOME=${home.absolutePath}", "TMPDIR=${cache.absolutePath}",
            "XDG_CACHE_HOME=${cache.absolutePath}", "CLANGD_FLAGS=")
        val prefix = if (viaLinker) listOf("/system/bin/linker64") else emptyList()
        return (env + prefix + clangd.absolutePath + args).toTypedArray()
    }

    companion object {
        val TARGET = Regex("""(?:aarch64-linux-android|armv7a-linux-androideabi|i686-linux-android|x86_64-linux-android)[1-9][0-9]{1,2}""")

        fun locate(root: File): File {
            val prebuilt = File(root, "toolchains/llvm/prebuilt")
            // HomuHomu833 creates linux-x86_64 -> linux-arm64 as a
            // compatibility alias. Count canonical directories, not names.
            val candidates = (listOf(root) + prebuilt.listFiles().orEmpty()
                .filter { it.isDirectory }.sortedBy { it.name })
                .map { it.canonicalFile }.distinctBy { it.path }
            val required = listOf("bin/clangd", "bin/clang", "bin/clang++")
            fun missing(dir: File): List<String> =
                required.filterNot { File(dir, it).isFile } +
                    (if (File(dir, "sysroot/usr/include").isDirectory) emptyList() else listOf("sysroot/usr/include"))
            val valid = candidates.filter { missing(it).isEmpty() }
            if (valid.size == 1) return valid.single()
            if (valid.size > 1) {
                // Prefer the native ARM64 host if a custom NDK also ships
                // a truly distinct x86/Linux host directory.
                val native = File(prebuilt, "linux-arm64").canonicalFile
                if (native in valid) return native
                error("Multiple distinct toolchains: ${valid.joinToString { it.path }}. Choose a specific prebuilt directory.")
            }
            val report = candidates.take(8).joinToString("\n") { dir ->
                "${dir.path}: missing ${missing(dir).joinToString()}"
            }
            error("No usable NDK toolchain found. Choose the NDK root or prebuilt directory.\n$report")
        }
    }
}
