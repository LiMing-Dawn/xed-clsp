package com.limingdawn.xed.clsp

import com.google.gson.JsonParser
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.File
import java.net.URL
import java.util.zip.GZIPInputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths

internal data class NdkAsset(val version: String, val tag: String, val size: Long, val sha256: String) {
    val name get() = "android-ndk-$version-aarch64-linux-android.tar.xz"
    val url get() = "https://github.com/HomuHomu833/android-ndk-custom/releases/download/$tag/$name"
}

internal object NdkDownload {
    private val releaseTag = Regex("r[0-9]+")
    private val assetName = Regex("android-ndk-(r[0-9]+[a-z]?)-aarch64-linux-android\\.tar\\.xz")
    private val digest = Regex("[a-fA-F0-9]{64}")

    @Volatile private var releaseCache: Pair<Long, List<NdkAsset>>? = null

    fun releases(): List<NdkAsset> {
        releaseCache?.let { if (System.nanoTime() - it.first < 600_000_000_000L) return it.second }
        val candidates = mutableListOf<NdkAsset>()
        // Fetch all release pages; upstream groups multiple revisions and host
        // platforms under a single release tag. Keep the individual requests small.
        for (page in 1..20) {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Cancelled")
            val connection = URL("https://api.github.com/repos/HomuHomu833/android-ndk-custom/releases?per_page=5&page=$page").openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "xed-clsp")
            connection.setRequestProperty("Accept-Encoding", "gzip")
            var count = 0
            try {
                val input = connection.inputStream
                val decoded = if (connection.contentEncoding.equals("gzip", true)) GZIPInputStream(input) else input
                com.google.gson.stream.JsonReader(decoded.bufferedReader()).use { reader ->
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Cancelled")
                        val release = com.google.gson.JsonArray().apply { add(JsonParser.parseReader(reader)) }
                        candidates += candidatesFrom(release)
                        count++
                    }
                    reader.endArray()
                }
            } finally { connection.disconnect() }
            if (count < 5) return recommended(candidates).also { releaseCache = System.nanoTime() to it }
        }
        error("NDK release list exceeds the supported page limit")
    }

    internal fun candidatesFrom(json: com.google.gson.JsonArray): List<NdkAsset> = json.flatMap { release ->
        val r = release.asJsonObject
        val tag = r.get("tag_name").asString
        if (!releaseTag.matches(tag) || r.get("draft").asBoolean || r.get("prerelease").asBoolean) emptyList()
        else r.getAsJsonArray("assets").mapNotNull { asset ->
            val a = asset.asJsonObject
            val version = assetName.matchEntire(a.get("name").asString)?.groupValues?.get(1) ?: return@mapNotNull null
            // Reject unrelated versions accidentally attached to this release.
            if (version.trimEnd { it in 'a'..'z' } != tag) return@mapNotNull null
            val sha = a.get("digest")?.takeUnless { it.isJsonNull }?.asString?.removePrefix("sha256:") ?: return@mapNotNull null
            val size = a.get("size").asLong
            if (!digest.matches(sha) || size !in 1..(1024L*1024*1024)) return@mapNotNull null
            NdkAsset(version, tag, size, sha)
        }
    }

    internal fun recommended(candidates: List<NdkAsset>): List<NdkAsset> =
        candidates.groupBy { it.tag }.values.mapNotNull { versions ->
            versions.maxByOrNull { asset ->
                asset.version.last().let { if (it in 'a'..'z') it.code else 0 }
            }
        }.sortedByDescending { it.tag.removePrefix("r").toIntOrNull() ?: 0 }

    fun install(asset: NdkAsset, store: NdkStore, target: String, progress: (NdkProgress) -> Unit): AndroidToolchain = synchronized(store.installLock) {
        store.checkAvailable()
        require(releaseTag.matches(asset.tag) && assetName.matches(asset.name) && digest.matches(asset.sha256))
        val managed = store.managed.apply { mkdirs() }
        require(!Files.isSymbolicLink(managed.toPath()) && managed.canonicalFile.parentFile == store.home.canonicalFile) { "Invalid managed NDK directory" }
        val destination = File(managed, "android-ndk-${asset.version}")
        if (destination.isDirectory) {
            store.recordInstall("Validating existing ${asset.version}")
            try {
                return store.select(destination, target).also {
                    store.recordInstall("NDK ${asset.version} ready: ${it.root.path}")
                    runCatching { store.deleteTree(store.partialDirectory(asset.sha256)) }
                }
            } catch (e: Exception) {
                store.recordInstall("Existing NDK validation failed: ${e.javaClass.simpleName}: ${e.message}")
                throw e
            }
        }
        val partial = store.partialDirectory(asset.sha256)
        val archive = File(partial, "verified.tar.xz")
        require(managed.usableSpace > (if (archive.isFile) 0L else 2 * asset.size) + 1024L*1024*1024) {
            "Not enough storage for the NDK archive and extracted files"
        }
        var stage = "Preparing ${asset.version}"
        fun step(resource: Int, value: String, vararg args: Any) {
            stage = value
            store.recordInstall(value)
            progress(NdkProgress(resource, value, args.toList()))
        }
        val staging = Files.createTempDirectory(managed.toPath(), ".install-").toFile()
        val unpack = File(staging, "unpack").apply { mkdirs() }
        try {
            step(R.string.ndk_progress_download, "Downloading ${asset.version}", asset.version)
            RangeDownload.fetch(asset.url, asset.size, asset.sha256, partial, archive, progress)
            step(R.string.ndk_progress_extract, "Download verified; extracting ${asset.version}", asset.version)
            extract(archive, unpack, progress)
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Cancelled")
            step(R.string.ndk_progress_check, "Checking extracted NDK files")
            val ndk = unpack.listFiles().orEmpty().singleOrNull { it.isDirectory && it.name == destination.name }
                ?: error("Unexpected NDK archive layout; expected ${destination.name}, found ${unpack.listFiles().orEmpty().take(10).joinToString { it.name }}")
            AndroidToolchain(ndk, target, false)
            store.markOnline(ndk, destination.name)
            require(!destination.exists() && ndk.renameTo(destination)) { "Could not move extracted NDK into place" }
            step(R.string.ndk_checking, "Validating native clangd")
            val selected = store.select(destination, target)
            step(R.string.ndk_progress_ready, "NDK ${asset.version} ready: ${selected.root.path}", asset.version)
            runCatching { store.deleteTree(partial) }
            return selected
        } catch (e: Exception) {
            val detail = "$stage failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            store.recordInstall(detail)
            throw java.io.IOException(detail, e)
        } catch (e: LinkageError) {
            val detail = "$stage failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            store.recordInstall(detail)
            throw java.io.IOException(detail, e)
        } catch (e: OutOfMemoryError) {
            store.recordInstall("$stage failed: OutOfMemoryError")
            throw e
        } finally {
            runCatching { store.deleteTree(staging) }.onFailure {
                store.recordInstall("$stage: staging cleanup failed: ${it.message}")
            }
        }
    }

    /** Reserve heap headroom for the host; allow upstream's 256 MiB dictionary. */
    internal fun decoderLimitKiB(max: Long, allocated: Long, free: Long): Int {
        val reserve = 48L * 1024 * 1024
        val available = (max - (allocated - free) - reserve).coerceAtLeast(0)
        return minOf(320L * 1024, available / 1024).toInt()
    }

    internal fun extract(archive: File, destination: File, progress: (NdkProgress) -> Unit = {}) {
        val root = destination.canonicalFile.toPath()
        val hardlinks = mutableListOf<Pair<java.nio.file.Path, java.nio.file.Path>>()
        fun safe(name: String): java.nio.file.Path {
            require(name.isNotBlank() && !name.startsWith("/") && !name.contains('\\') && !name.split('/').contains("..")) { "Unsafe archive entry" }
            val path = root.resolve(name).normalize()
            require(path.startsWith(root) && path != root) { "Archive path escapes destination" }
            return path
        }
        fun parents(path: java.nio.file.Path) {
            var p = path.parent
            while (p != null && p != root) {
                require(!Files.isSymbolicLink(p)) { "Archive entry traverses symbolic link" }
                p = p.parent
            }
            Files.createDirectories(path.parent)
        }
        var bytes = 0L
        var written = 0L
        var count = 0
        val copyBuffer = ByteArray(256 * 1024)
        var lastReport = 0L
        val runtime = Runtime.getRuntime()
        val limit = decoderLimitKiB(runtime.maxMemory(), runtime.totalMemory(), runtime.freeMemory())
        progress(NdkProgress(R.string.ndk_progress_decoder, "Preparing XZ decoder: heap budget ${limit / 1024} MiB", listOf(limit / 1024)))
        require(limit >= 1024) { "Not enough Java heap to extract NDK; close other Xed projects and retry" }
        try {
        archive.inputStream().buffered(256 * 1024).use { raw ->
            TarArchiveInputStream(XZInputStream(raw, limit)).use { tar ->
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Cancelled")
                    val entry = tar.nextTarEntry ?: break
                    require(++count <= 120000) { "Too many archive entries" }
                    val name = entry.name.removePrefix("./").trimEnd('/')
                    if (name.isEmpty() || name == ".") continue
                    val path = safe(name)
                    parents(path)
                    require(!Files.isSymbolicLink(path)) { "Duplicate symbolic link entry" }
                    when {
                        entry.isDirectory -> Files.createDirectories(path)
                        entry.isSymbolicLink -> {
                            val link = Paths.get(entry.linkName)
                            require(!link.isAbsolute && path.parent.resolve(link).normalize().startsWith(root)) { "Unsafe symbolic link" }
                            Files.createSymbolicLink(path, link)
                        }
                        entry.isLink -> hardlinks.add(path to safe(entry.linkName.removePrefix("./")))
                        entry.isFile -> {
                            bytes += entry.size
                            require(entry.size >= 0 && bytes <= 4L*1024*1024*1024) { "Archive too large" }
                            require(!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) { "Duplicate archive file" }
                            Files.newOutputStream(path).use { out ->
                                while (true) {
                                    if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Cancelled")
                                    val n = tar.read(copyBuffer)
                                    if (n < 0) break
                                    out.write(copyBuffer, 0, n)
                                    written += n
                                    val now = System.nanoTime()
                                    if (now - lastReport >= 500_000_000L) {
                                        lastReport = now
                                        progress(NdkProgress(R.string.ndk_progress_extract_count, "Extracting: ${written / 1048576} MiB • $count entries", listOf(written / 1048576, count)))
                                    }
                                }
                            }
                            if ((entry.mode and 73) != 0) require(path.toFile().setExecutable(true, true)) { "Cannot set executable permission" }
                        }
                        else -> error("Unsupported archive entry type")
                    }
                }
            }
        }
        } catch (e: org.tukaani.xz.MemoryLimitException) {
            throw java.io.IOException("XZ dictionary exceeds available Java heap ($limit KiB decoder budget): ${e.message}. Verified archive retained; close other Xed projects and retry, or use an already extracted NDK.", e)
        }
        for ((path, target) in hardlinks) {
            parents(path)
            require(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && target.toRealPath().startsWith(root)) { "Invalid hardlink" }
            Files.createLink(path, target)
        }
    }
}
