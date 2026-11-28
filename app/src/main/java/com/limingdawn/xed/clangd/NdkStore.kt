package com.limingdawn.xed.clangd

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.TimeUnit

internal class NdkStore(val home: File, val cache: File) {
    private val selection = File(home, "selection.properties")
    val managed = File(home, "ndk")

    fun selected(): AndroidToolchain? = runCatching {
        val p = Properties().apply { selection.inputStream().use { load(it) } }
        AndroidToolchain(File(p.getProperty("root")), p.getProperty("target"), p.getProperty("linker") == "true")
    }.getOrNull()

    @Synchronized fun select(path: File, target: String): AndroidToolchain {
        require(path.isAbsolute) { "Use an absolute NDK path" }
        home.mkdirs()
        cache.mkdirs()
        val canonical = path.canonicalFile
        var last = ""
        for (linker in listOf(false, true)) {
            val ndk = AndroidToolchain(canonical, target, linker)
            val result = runCatching { probe(ndk) }
            if (result.isSuccess) {
                val tmp = File(home, "selection.properties.tmp")
                Properties().apply {
                    setProperty("root", canonical.path)
                    setProperty("target", target)
                    setProperty("linker", linker.toString())
                }.let { props -> tmp.outputStream().use { props.store(it, null) } }
                Files.move(tmp.toPath(), selection.toPath(), StandardCopyOption.REPLACE_EXISTING)
                return ndk
            }
            last = result.exceptionOrNull()?.message.orEmpty()
        }
        error("NDK clangd cannot run in Xed: $last. Use an Android ARM64 build in a readable executable location.")
    }

    private fun probe(ndk: AndroidToolchain) {
        val output = File.createTempFile("probe-", ".log", cache)
        try {
            val process = ProcessBuilder(*ndk.command(home, cache, listOf("--compile_args_from=lsp", "--version")))
                .redirectErrorStream(true).redirectOutput(output).start()
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("clangd version probe timed out")
            }
            val result = output.bufferedReader().use { it.readText().take(1500) }
            require(process.exitValue() == 0 && result.contains("clangd version", ignoreCase = true)) {
                result.ifBlank { "exit ${process.exitValue()}" }
            }
        } finally { output.delete() }
    }

    @Synchronized fun clear() { selection.delete() }

    fun resolvePath(path: String): File {
        // Xed's /home and /root refer to the sandbox backing home, not Android's root.
        val sandbox = home.parentFile!!.parentFile!!
        return when {
            path.startsWith("~/") -> File(sandbox, path.removePrefix("~/"))
            path.startsWith("/home/") -> File(sandbox, path.removePrefix("/home/"))
            path.startsWith("/root/") -> File(sandbox, path.removePrefix("/root/"))
            else -> File(path)
        }
    }
}
