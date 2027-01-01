package com.limingdawn.xed.clsp

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Bounded, resumable HTTP transfers; the published SHA-256 is authoritative. */
internal object RangeDownload {
    private const val WORKERS = 3
    private const val BUFFER = 256 * 1024
    private class NoRanges : IOException("Server does not support byte ranges")

    private fun checkCancelled() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Download cancelled")
    }

    private fun connect(url: String, range: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "xed-clsp")
            setRequestProperty("Accept-Encoding", "identity")
            if (range != null) setRequestProperty("Range", range)
        }

    internal fun validRange(value: String?, start: Long, end: Long, total: Long): Boolean =
        value == "bytes $start-$end/$total"

    fun fetch(url: String, size: Long, sha256: String, directory: File, archive: File, progress: (NdkProgress) -> Unit) {
        require(size > 0 && sha256.matches(Regex("[0-9a-fA-F]{64}")))
        directory.mkdirs()
        if (archive.isFile) {
            progress(NdkProgress(R.string.ndk_progress_cached, "Checking previously downloaded archive…"))
            if (verify(archive, size, sha256)) {
                progress(NdkProgress(R.string.ndk_progress_reused, "Verified archive reused; no download needed"))
                return
            }
            require(archive.delete()) { "Cannot remove invalid cached archive" }
        }
        val count = if (size >= 8L * 1024 * 1024) WORKERS else 1
        val parts = (0 until count).map { index ->
            val start = size * index / count
            val end = size * (index + 1) / count - 1
            Triple(start, end, File(directory, "part-$count-$index"))
        }
        var completed = AtomicLong(0)
        for ((start, end, file) in parts) {
            if (file.length() > end - start + 1) file.delete()
            completed.addAndGet(file.length())
        }
        val began = System.nanoTime()
        val initial = completed.get()
        var last = 0L
        val progressLock = Any()
        fun report(delta: Long, force: Boolean = false) {
            val done = completed.addAndGet(delta)
            synchronized(progressLock) {
                val now = System.nanoTime()
                if (force || now - last >= 500_000_000L) {
                    last = now
                    val seconds = ((now - began) / 1e9).coerceAtLeast(0.1)
                    val speed = ((completed.get() - initial).coerceAtLeast(0) / seconds / 1048576)
                    progress(NdkProgress(R.string.ndk_progress_bytes, "Downloading: ${(done * 100 / size).coerceIn(0, 100)}% • ${done / 1048576}/${size / 1048576} MiB • ${"%.1f".format(java.util.Locale.US, speed)} MiB/s", listOf((done * 100 / size).coerceIn(0, 100), done / 1048576, size / 1048576, speed)))
                }
            }
        }
        val executor = Executors.newFixedThreadPool(count)
        var useParts = true
        try {
            val futures = parts.map { (start, end, file) ->
                executor.submit {
                    transfer(url, size, start, end, file, true) { report(it) }
                }
            }
            try {
                futures.forEach { it.get() }
            } catch (e: ExecutionException) {
                if (e.cause is NoRanges) useParts = false
                else throw IOException(e.cause?.message ?: "Download failed", e.cause)
            } finally {
                futures.forEach { it.cancel(true) }
            }
        } finally {
            executor.shutdownNow()
            // Never assemble or fall back while range workers could still write.
            var interrupted = Thread.interrupted()
            try {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
                while (!executor.isTerminated) {
                    val left = deadline - System.nanoTime()
                    if (left <= 0) throw IOException("Download workers did not stop; retry later")
                    try { executor.awaitTermination(left, TimeUnit.NANOSECONDS) }
                    catch (_: InterruptedException) { interrupted = true }
                }
            } finally { if (interrupted) Thread.currentThread().interrupt() }
        }
        checkCancelled()
        val files = if (useParts) parts.map { it.third } else {
            val single = File(directory, "single")
            if (single.length() > size) single.delete()
            completed = AtomicLong(single.length())
            transfer(url, size, 0, size - 1, single, false) { report(it) }
            listOf(single)
        }
        report(0, true)
        progress(NdkProgress(R.string.ndk_progress_verify, "Verifying SHA-256…"))
        val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        val assembling = File(archive.parentFile, "verified.tar.xz.part")
        try {
            assembling.outputStream().buffered(BUFFER).use { output ->
                val buffer = ByteArray(BUFFER)
                for (file in files) file.inputStream().buffered(BUFFER).use { input ->
                    while (true) {
                        checkCancelled()
                        val n = input.read(buffer)
                        if (n < 0) break
                        bytes += n
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (bytes != size || !digest.digest().joinToString("") { "%02x".format(it) }.equals(sha256, true)) {
                files.forEach { it.delete() }
                throw IOException("NDK SHA-256/size verification failed; corrupted partial data removed")
            }
            java.nio.file.Files.move(assembling.toPath(), archive.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            directory.listFiles().orEmpty().filter { it.isFile && it != archive && (it.name.startsWith("part-") || it.name == "single") }.forEach { it.delete() }
        } finally {
            assembling.delete()
        }
    }

    internal fun verify(file: File, size: Long, sha256: String): Boolean {
        if (file.length() != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(BUFFER).use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                checkCancelled()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(sha256, true)
    }

    private fun transfer(url: String, total: Long, start: Long, end: Long, file: File, requireRanges: Boolean, report: (Long) -> Unit) {
        var last: IOException? = null
        val length = end - start + 1
        repeat(4) { attempt ->
            checkCancelled()
            if (file.length() == length) return
            val offset = file.length()
            val ranged = requireRanges || offset > 0
            val connection = connect(url, if (ranged) "bytes=${start + offset}-$end" else null)
            try {
                val status = connection.responseCode
                if (ranged && status == 200) {
                    if (requireRanges) throw NoRanges()
                    // A non-range server can still be used from byte zero.
                    file.outputStream().close()
                    report(-offset)
                } else if (ranged && (status != 206 || !validRange(connection.getHeaderField("Content-Range"), start + offset, end, total))) {
                    if (status == 416 && requireRanges) throw NoRanges()
                    throw IOException("Unexpected range response: HTTP $status")
                } else if (!ranged && status != 200) throw IOException("HTTP $status")
                val append = ranged && status == 206
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(file, append).buffered(BUFFER).use { output ->
                        var remaining = length - if (append) offset else 0
                        val buffer = ByteArray(BUFFER)
                        while (remaining > 0) {
                            checkCancelled()
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (n < 0) throw IOException("Download interrupted")
                            output.write(buffer, 0, n)
                            remaining -= n
                            report(n.toLong())
                        }
                        // The exact byte count and final SHA-256 validate the payload.
                    }
                }
                return
            } catch (e: NoRanges) {
                throw e
            } catch (e: IOException) {
                last = e
                checkCancelled()
                if (attempt < 3) Thread.sleep(500L * (attempt + 1))
            } finally { connection.disconnect() }
        }
        throw last ?: IOException("Download failed")
    }
}
