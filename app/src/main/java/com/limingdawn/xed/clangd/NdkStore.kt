package com.limingdawn.xed.clangd

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.FileVisitResult
import java.nio.file.SimpleFileVisitor
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.TimeUnit

internal class NdkStore(val home: File, val cache: File, private val log: (String) -> Unit = {}) {
    private val selection = File(home, "selection.properties")
    private val installStatus = File(home, "install-status.txt")

    internal fun recordInstall(message: String) {
        val detail = "[NDK installer] $message".take(4000)
        runCatching {
            home.mkdirs()
            val tmp = File(home, "install-status.tmp")
            tmp.writeText(detail)
            Files.move(tmp.toPath(), installStatus.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        runCatching { log(detail) }
    }

    internal fun lastInstallStatus(): String = runCatching {
        installStatus.reader().use { reader ->
            val buffer = CharArray(4000)
            val count = reader.read(buffer)
            if (count <= 0) "" else String(buffer, 0, count)
        }
    }.getOrDefault("").ifBlank { "No recorded NDK installation yet." }

    val managed = File(home, "ndk")
    internal val installLock = Any()
    private val partials = File(home, "download-parts-v1")

    internal fun partialDirectory(hash: String): File {
        require(hash.matches(Regex("[0-9a-fA-F]{64}")))
        partials.mkdirs()
        require(!Files.isSymbolicLink(partials.toPath()) && partials.canonicalFile.parentFile == home.canonicalFile)
        return File(partials, hash.lowercase()).apply {
            mkdirs()
            require(!Files.isSymbolicLink(toPath()) && canonicalFile.parentFile == partials.canonicalFile)
            require(listFiles().orEmpty().none { Files.isSymbolicLink(it.toPath()) || !it.isFile })
        }
    }
    private val connections = linkedMapOf<Any, () -> Unit>()
    @Volatile private var retired = false

    private val versionDirectory = Regex("android-ndk-r[0-9]+[a-z]?")
    private val marker = ".limingdawn-clangd-online-install"
    private fun markerText(name: String) = "xed-clangd-managed-v1:$name\n"

    internal fun checkAvailable() { check(!retired) { "Extension has been uninstalled" } }

    // Only called for freshly verified downloads before publishing their directory.
    internal fun markOnline(staged: File, name: String) {
        require(versionDirectory.matches(name) && staged.name == name)
        val path = File(staged, marker).toPath()
        Files.write(path, markerText(name).toByteArray(Charsets.UTF_8), java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)
    }

    private fun ownedDirectory(file: File): Boolean = runCatching {
        val path = file.toPath()
        val root = managed.toPath()
        val ownership = File(file, marker).toPath()
        versionDirectory.matches(file.name) && file.parentFile == managed &&
            Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) &&
            managed.canonicalFile.parentFile == home.canonicalFile &&
            Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) &&
            file.canonicalFile.parentFile == managed.canonicalFile &&
            Files.isRegularFile(ownership, LinkOption.NOFOLLOW_LINKS) &&
            Files.size(ownership) <= 128 && File(file, marker).readText() == markerText(file.name)
    }.getOrDefault(false)

    @Synchronized fun ownedInstallations(): List<File> =
        managed.listFiles().orEmpty().filter { ownedDirectory(it) }.sortedBy { it.name }

    @Synchronized fun registerConnection(key: Any, close: () -> Unit) {
        checkAvailable()
        check(selected() != null) { "NDK has been disconnected" }
        connections[key] = close
    }

    @Synchronized fun unregisterConnection(key: Any) { connections.remove(key) }

    // Do not follow symlinks in an NDK (or in its archive staging directory).
    internal fun deleteTree(file: File) {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(file.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    fun clean(uninstallExtension: Boolean = false): Int = synchronized(installLock) { synchronized(this) {
        if (uninstallExtension) retired = true
        connections.values.toList().forEach { it() }
        connections.clear()
        Files.deleteIfExists(selection.toPath())
        val installations = ownedInstallations()
        installations.forEach { if (ownedDirectory(it)) deleteTree(it) }
        // Keep unmanaged directories and external toolchains untouched.
        if (!Files.isSymbolicLink(partials.toPath()) && partials.canonicalFile.parentFile == home.canonicalFile) deleteTree(partials)
        installations.size
    } }

    fun selected(): AndroidToolchain? = runCatching {
        val p = Properties().apply { selection.inputStream().use { load(it) } }
        AndroidToolchain(File(p.getProperty("root")), p.getProperty("target"), p.getProperty("linker") == "true")
    }.getOrNull()

    @Synchronized fun select(path: File, target: String): AndroidToolchain {
        checkAvailable()
        require(path.isAbsolute) { "Use an absolute NDK path" }
        home.mkdirs()
        cache.mkdirs()
        val canonical = path.canonicalFile
        var last = ""
        for (linker in listOf(false, true)) {
            val ndk = AndroidToolchain(canonical, target, linker)
            val result = runCatching { probe(ndk) }
            if (Thread.currentThread().isInterrupted || result.exceptionOrNull() is InterruptedException) {
                throw java.io.InterruptedIOException("NDK validation cancelled")
            }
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
        var running: Process? = null
        try {
            val process = ProcessBuilder(*ndk.command(home, cache, listOf("--compile_args_from=lsp", "--version")))
                .redirectErrorStream(true).redirectOutput(output).start()
            running = process
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("clangd version probe timed out")
            }
            val result = output.bufferedReader().use { reader ->
                val buffer = CharArray(1500)
                val n = reader.read(buffer)
                if (n < 0) "" else String(buffer, 0, n)
            }
            require(process.exitValue() == 0 && result.contains("clangd version", ignoreCase = true)) {
                result.ifBlank { "exit ${process.exitValue()}" }
            }
        } finally {
            running?.let { if (it.isAlive) it.destroyForcibly() }
            output.delete()
        }
    }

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
