package com.limingdawn.xed.clsp

import com.rk.exec.ubuntuProcess
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Map only component-boundary prefixes; never rewrite macros or unrelated paths. */
internal data class ProjectPathMapping(val client: String, val server: String) {
    val argument: String get() = "--path-mappings=$client=$server"
    fun toServer(path: String): String = when {
        path == client -> server
        path.startsWith("$client/") -> server + path.substring(client.length)
        else -> path
    }

    fun mapIncludeFlags(flags: List<String>): List<String> =
        flags.mapIndexed { i, flag ->
            if (i > 0 && flags[i - 1] in setOf("-I", "-isystem", "-iquote")) toServer(flag) else flag
        }
}

/** Existing host sandbox only. Do not change mounts, permissions or copy project files. */
internal object SandboxProjectPaths {
    fun resolve(root: File, log: (String) -> Unit): ProjectPathMapping? {
        val path = root.absolutePath
        if (visible(path)) {
            log("[limingdawn-clsp] Sandbox project directory readable: $path")
            return null
        }
        val base = Regex("^/storage/emulated/[0-9]+(?=/|$)").find(path)?.value
        if (base != null) {
            for (alias in listOf("/sdcard", "/storage/self/primary")) {
                val same = runCatching { Files.isSameFile(File(base).toPath(), File(alias).toPath()) }
                    .getOrDefault(false)
                if (!same) continue
                val mapping = ProjectPathMapping(base, alias)
                if (visible(mapping.toServer(path))) {
                    log("[limingdawn-clsp] Sandbox path mapping: $base -> $alias")
                    return mapping
                }
            }
        }
        log("[limingdawn-clsp] WARNING: sandbox cannot read project directory $path; no verified equivalent alias. Check Xed storage access or use a project in Terminal home. Header diagnostics may be incomplete.")
        return null
    }

    private fun visible(path: String): Boolean = runCatching {
        val process = runBlocking {
            ubuntuProcess(command = listOf("/bin/sh", "-c",
                "test -d \"\$1\" && test -r \"\$1\" && test -x \"\$1\"", "clsp-path-probe", path))
        }
        try {
            process.outputStream.close()
            process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0
        } finally {
            if (process.isAlive) process.destroy()
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }.getOrDefault(false)
}
