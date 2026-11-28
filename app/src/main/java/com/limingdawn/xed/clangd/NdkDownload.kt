package com.limingdawn.xed.clangd

import com.google.gson.JsonParser
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.security.MessageDigest

internal data class NdkAsset(val version: String, val tag: String, val size: Long, val sha256: String) {
    val name get() = "android-ndk-$version-aarch64-linux-android.tar.xz"
    val url get() = "https://github.com/HomuHomu833/android-ndk-custom/releases/download/$tag/$name"
}

internal object NdkDownload {
    private val releaseTag = Regex("r[0-9]+")
    private val assetName = Regex("android-ndk-(r[0-9]+[a-z]?)-aarch64-linux-android\\.tar\\.xz")
    private val digest = Regex("[a-fA-F0-9]{64}")

    fun releases(): List<NdkAsset> {
        val candidates = mutableListOf<NdkAsset>()
        // Fetch all release pages; upstream groups multiple revisions and host
        // platforms under a single release tag. Keep the individual requests small.
        for (page in 1..20) {
            val connection = URL("https://api.github.com/repos/HomuHomu833/android-ndk-custom/releases?per_page=5&page=$page").openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "xed-clangd")
            val json = connection.getInputStream().bufferedReader().use { JsonParser.parseReader(it).asJsonArray }
            candidates += candidatesFrom(json)
            if (json.size() < 5) return recommended(candidates)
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

    fun install(asset: NdkAsset, store: NdkStore, target: String, progress: (String) -> Unit): AndroidToolchain = synchronized(store) {
        store.checkAvailable()
        require(releaseTag.matches(asset.tag) && assetName.matches(asset.name) && digest.matches(asset.sha256))
        val managed = store.managed.apply { mkdirs() }
        require(!Files.isSymbolicLink(managed.toPath()) && managed.canonicalFile.parentFile == store.home.canonicalFile) { "Invalid managed NDK directory" }
        val destination = File(managed, "android-ndk-${asset.version}")
        if (destination.isDirectory) return store.select(destination, target)
        require(managed.usableSpace > asset.size + 1024L*1024*1024) { "Not enough storage; allow at least 1 GB plus the download size" }
        val staging = Files.createTempDirectory(managed.toPath(), ".install-").toFile()
        val archive = File(staging, "ndk.tar.xz")
        val unpack = File(staging, "unpack").apply { mkdirs() }
        try {
            val connection = URL(asset.url).openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "xed-clangd")
            val hash = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastPercent = -1
            connection.getInputStream().use { input ->
                archive.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= asset.size) { "Download exceeds published size" }
                        hash.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        val percent = (total * 100 / asset.size).toInt()
                        if (percent != lastPercent) { lastPercent = percent; progress("Downloading ${asset.version}: $percent%") }
                    }
                }
            }
            require(total == asset.size && hash.digest().joinToString("") { "%02x".format(it) }.equals(asset.sha256, true)) {
                "NDK SHA-256/size verification failed"
            }
            progress("Verified. Extracting NDK…")
            extract(archive, unpack)
            val ndk = unpack.listFiles().orEmpty().singleOrNull { it.isDirectory && it.name == destination.name }
                ?: error("Unexpected NDK archive layout")
            AndroidToolchain(ndk, target, false)
            store.markOnline(ndk, destination.name)
            require(!destination.exists() && ndk.renameTo(destination)) { "Could not move extracted NDK into place" }
            try {
                progress("Validating native clangd…")
                return store.select(destination, target)
            } catch (e: Exception) {
                // Keep a verified download available for manual inspection/reselection.
                throw e
            }
        } finally { store.deleteTree(staging) }
    }

    internal fun extract(archive: File, destination: File) {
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
        var count = 0
        archive.inputStream().buffered().use { raw ->
            TarArchiveInputStream(XZInputStream(raw)).use { tar ->
                while (true) {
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
                            Files.newOutputStream(path).use { tar.copyTo(it) }
                            if ((entry.mode and 73) != 0) require(path.toFile().setExecutable(true, true)) { "Cannot set executable permission" }
                        }
                        else -> error("Unsupported archive entry type")
                    }
                }
            }
        }
        for ((path, target) in hardlinks) {
            parents(path)
            require(Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && target.toRealPath().startsWith(root)) { "Invalid hardlink" }
            Files.createLink(path, target)
        }
    }
}
