package com.limingdawn.xed.clangd

import java.io.File
import com.rk.exec.isTerminalInstalled
import com.rk.exec.ubuntuProcess
import kotlinx.coroutines.runBlocking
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
        AndroidToolchain(File(p.getProperty("root")), p.getProperty("target"), p.getProperty("linker") == "true", p.getProperty("sandbox") == "true")
    }.getOrNull()

    @Synchronized fun select(path: File, target: String): AndroidToolchain {
        checkAvailable()
        require(path.isAbsolute) { "Use an absolute NDK path" }
        home.mkdirs()
        cache.mkdirs()
        val canonical = path.canonicalFile
        val native = AndroidToolchain(canonical, target, false)
        val elf = AndroidToolchain.elfType(native.clangd)
        val candidates = mutableListOf(native)
        // Android's linker accepts ET_DYN, not static ET_EXEC.
        if (elf == AndroidToolchain.ET_DYN) candidates.add(AndroidToolchain(canonical, target, true))
        val sandboxAvailable = runCatching { isTerminalInstalled() }.getOrDefault(false)
        if (sandboxAvailable) candidates.add(AndroidToolchain(canonical, target, false, true))
        val errors = mutableListOf<String>()
        for (ndk in candidates) {
            recordInstall("Validating clangd: ELF type $elf, ${ndk.launchMode}")
            val result = runCatching { probe(ndk) }
            if (Thread.currentThread().isInterrupted || result.exceptionOrNull() is InterruptedException) {
                throw java.io.InterruptedIOException("NDK validation cancelled")
            }
            if (result.isSuccess) {
                val tmp = File(home, "selection.properties.tmp")
                Properties().apply {
                    setProperty("root", canonical.path)
                    setProperty("target", target)
                    setProperty("linker", ndk.viaLinker.toString())
                    setProperty("sandbox", ndk.viaSandbox.toString())
                }.let { props -> tmp.outputStream().use { props.store(it, null) } }
                Files.move(tmp.toPath(), selection.toPath(), StandardCopyOption.REPLACE_EXISTING)
                recordInstall("clangd validated via ${ndk.launchMode}")
                return ndk
            }
            val failure = "${ndk.launchMode}: ${result.exceptionOrNull()?.message.orEmpty()}"
            errors.add(failure)
            recordInstall(failure)
        }
        val advice = if (!sandboxAvailable && elf == AndroidToolchain.ET_EXEC)
            "\nThis is a static ET_EXEC build. Android may prohibit direct execution from app data. A compatible native build or Xed's already configured terminal sandbox is required. No additional packages were installed."
        else "\nUse a compatible Android ARM64 build."
        error("NDK clangd cannot run in Xed (ELF type $elf):\n${errors.joinToString("\n")}$advice")
    }

    private fun probe(ndk: AndroidToolchain) {
        val args = ndk.command(home, cache, listOf("--compile_args_from=lsp", "--version"))
        val process = if (ndk.viaSandbox) {
            // Reuse the host's public sandbox API, never install another runtime.
            runBlocking { ubuntuProcess(command = args.toList()) }
        } else ProcessBuilder(*args).start()
        val stdout = java.io.ByteArrayOutputStream(2048)
        val stderr = java.io.ByteArrayOutputStream(2048)
        fun drain(input: java.io.InputStream, output: java.io.ByteArrayOutputStream) = Thread {
            runCatching {
                input.use {
                    val buffer = ByteArray(4096)
                    while (true) {
                        val n = it.read(buffer)
                        if (n < 0) break
                        synchronized(output) {
                            val keep = minOf(n, 4096 - output.size())
                            if (keep > 0) output.write(buffer, 0, keep)
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            process.outputStream.close()
            val out = drain(process.inputStream, stdout)
            val err = drain(process.errorStream, stderr)
            if (!process.waitFor(15, TimeUnit.SECONDS)) error("clangd version probe timed out")
            out.join(1500)
            err.join(1500)
            val output = synchronized(stdout) { stdout.toString("UTF-8") } +
                "\n" + synchronized(stderr) { stderr.toString("UTF-8") }
            require(process.exitValue() == 0 && output.contains("clangd version", ignoreCase = true)) {
                output.trim().ifBlank { "exit ${process.exitValue()}" }.take(3000)
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
            runCatching { process.outputStream.close() }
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
