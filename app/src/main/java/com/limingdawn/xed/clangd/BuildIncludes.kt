package com.limingdawn.xed.clangd

import java.io.File

/** Conservative static include-path reader, not a Make or CMake interpreter. */
internal object BuildIncludes {
    private const val LIMIT = 128
    private val makeVar = Regex("""\$\(([A-Za-z_][A-Za-z_0-9]*)\)|\$\{([A-Za-z_][A-Za-z_0-9]*)\}""")
    private val cmakeVar = Regex("""\$\{([A-Za-z_][A-Za-z_0-9]*)\}""")
    private val words = Regex("""(?:[^\s"]|"[^"]*")+""")
    private val assignment = Regex("""^([A-Za-z_][A-Za-z_0-9]*)\s*(\+=|:=|\?=|=)\s*(.*)$""")
    private val cmakeCommand = Regex("""(?is)\b([a-z_][a-z_0-9]*)\s*\(((?:[^()"#]++|"[^"]*"|\#[^\n]*|\([^()]*\))*)\)""")

    fun flags(start: File, projectRoot: File? = null): List<String> {
        fun hasConfig(dir: File): Boolean = File(dir, "Android.mk").isFile ||
            File(dir, "jni/Android.mk").isFile || File(dir, "CMakeLists.txt").isFile
        val explicitRoot = projectRoot?.takeIf { candidate ->
            hasConfig(candidate) && runCatching {
                start.canonicalFile.toPath().startsWith(candidate.canonicalFile.toPath())
            }.getOrDefault(false)
        }
        val found = explicitRoot ?: generateSequence(start) { it.parentFile }.firstOrNull {
            File(it, "Android.mk").isFile || File(it, "jni/Android.mk").isFile ||
                File(it, "CMakeLists.txt").isFile
        } ?: return emptyList()
        val root = if (found.name == "jni" && File(found, "Android.mk").isFile &&
            !File(found, "CMakeLists.txt").isFile) found.parentFile ?: found else found
        val reader = Reader(root)
        val make = File(root, "Android.mk").takeIf { it.isFile } ?: File(root, "jni/Android.mk")
        val cmake = File(root, "CMakeLists.txt")
        // Do not combine two independent build systems if the project has both.
        if (make.isFile && cmake.isFile) return emptyList()
        if (make.isFile) reader.make(make)
        if (cmake.isFile) reader.cmake(cmake, emptyMap())
        return reader.paths.flatMap { (path, flag) -> listOf(flag, path) }
    }

    private fun split(value: String) = words.findAll(value).map { it.value.replace("\"", "") }.toList()

    private fun expand(value: String, vars: Map<String, String>, pattern: Regex): String {
        var result = value
        repeat(8) {
            val next = pattern.replace(result) { match ->
                val key = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
                key?.let { vars[it] } ?: match.value
            }
            if (next == result || next.length > 65536) return result
            result = next
        }
        return result
    }

    private class Reader(private val root: File) {
        val paths = linkedMapOf<String, String>()
        private val visited = mutableSetOf<String>()

        private fun read(file: File): String? = runCatching {
            val canonical = file.canonicalFile
            if (!canonical.toPath().startsWith(root.canonicalFile.toPath()) ||
                !canonical.isFile || canonical.length() > 512 * 1024 ||
                visited.size >= LIMIT || !visited.add(canonical.path)) return null
            canonical.readText()
        }.getOrNull()

        private fun add(value: String, dir: File, flag: String = "-I") {
            if (value.isBlank() || value.any { it == '$' || it == '*' || it == '?' || it == '\u0000' || it == '\n' }) return
            val raw = File(value)
            val path = runCatching { (if (raw.isAbsolute) raw else File(dir, value)).canonicalFile }.getOrNull() ?: return
            if (path.isDirectory && paths.size < 512) paths.putIfAbsent(path.path, flag)
        }

        private fun includeFlags(value: String, dir: File) {
            val args = split(value)
            var i = 0
            while (i < args.size) {
                val token = args[i++]
                val flag = listOf("-isystem", "-iquote", "-I").firstOrNull { token.startsWith(it) } ?: continue
                val path = token.removePrefix(flag).ifEmpty { args.getOrNull(i++) ?: "" }
                add(path, dir, flag)
            }
        }

        fun make(file: File) {
            val text = read(file) ?: return
            val dir = file.parentFile ?: return
            val vars = mutableMapOf("LOCAL_PATH" to dir.absolutePath)
            var conditional = 0
            for (raw in text.replace(Regex("""\\\r?\n"""), " ").lineSequence()) {
                val line = raw.substringBefore('#').trim()
                if (Regex("""^(ifeq|ifneq|ifdef|ifndef)\b""").containsMatchIn(line)) { conditional++; continue }
                if (line == "endif") { conditional = (conditional - 1).coerceAtLeast(0); continue }
                if (conditional > 0) continue
                if (line.startsWith("include ") || line.startsWith("-include ")) {
                    val rhs = line.substringAfter(' ').trim()
                    if (rhs == "\$(CLEAR_VARS)") {
                        vars.keys.filter { it.startsWith("LOCAL_") && it != "LOCAL_PATH" }.toList().forEach { vars.remove(it) }
                    } else {
                        for (name in split(expand(rhs, vars, makeVar))) {
                            if (name.contains('$')) continue
                            val child = File(name).let { if (it.isAbsolute) it else File(root, name) }
                            if (child.name == "Android.mk") make(child)
                        }
                    }
                    continue
                }
                val m = assignment.matchEntire(line) ?: continue
                val (key, op, rawValue) = m.destructured
                val value = expand(rawValue.replace("\$(call my-dir)", dir.absolutePath), vars, makeVar)
                if (op == "?=" && key in vars) continue
                vars[key] = if (op == "+=") listOfNotNull(vars[key], value).joinToString(" ") else value
                // ndk-build interprets explicit relative include paths from the project root.
                when (key) {
                    "LOCAL_C_INCLUDES", "LOCAL_EXPORT_C_INCLUDES" ->
                        split(value).forEach { add(it, root) }
                    "LOCAL_CFLAGS", "LOCAL_CPPFLAGS", "LOCAL_EXPORT_CFLAGS", "LOCAL_EXPORT_CPPFLAGS" ->
                        includeFlags(value, root)
                }
            }
        }

        fun cmake(file: File, inherited: Map<String, String>) {
            val text = read(file) ?: return
            val dir = file.parentFile ?: return
            val vars = inherited.toMutableMap().apply {
                put("CMAKE_CURRENT_SOURCE_DIR", dir.absolutePath)
                put("CMAKE_CURRENT_LIST_DIR", dir.absolutePath)
                put("CMAKE_SOURCE_DIR", root.absolutePath)
                putIfAbsent("PROJECT_SOURCE_DIR", root.absolutePath)
            }
            var conditional = 0
            for (match in cmakeCommand.findAll(text.replace(Regex("""(?m)^\s*#[^\n]*"""), ""))) {
                val name = match.groupValues[1].lowercase()
                if (name in setOf("if", "foreach", "while", "function", "macro")) { conditional++; continue }
                if (name in setOf("endif", "endforeach", "endwhile", "endfunction", "endmacro")) { conditional = (conditional - 1).coerceAtLeast(0); continue }
                if (conditional > 0) continue
                val args = split(match.groupValues[2].replace(Regex("""(?m)#[^\n]*"""), ""))
                if (args.isEmpty()) continue
                fun values(input: List<String>) = input.flatMap { expand(it, vars, cmakeVar).split(';') }
                when (name) {
                    "project" -> vars["PROJECT_SOURCE_DIR"] = dir.absolutePath
                    "set" -> if (args.drop(1).none { it == "CACHE" || it == "PARENT_SCOPE" }) {
                        vars[args[0]] = values(args.drop(1)).joinToString(";")
                    }
                    "list" -> if (args.size >= 3 && args[0] == "APPEND") {
                        vars[args[1]] = listOfNotNull(vars[args[1]], values(args.drop(2)).joinToString(";")).joinToString(";")
                    }
                    "include_directories", "target_include_directories" -> {
                        val includes = if (name == "target_include_directories") args.drop(1) else args
                        val flag = if ("SYSTEM" in includes) "-isystem" else "-I"
                        values(includes.filterNot { it in setOf("SYSTEM", "BEFORE", "AFTER", "PUBLIC", "PRIVATE", "INTERFACE") })
                            .forEach { add(it, dir, flag) }
                    }
                    "add_subdirectory" -> {
                        val path = values(args.take(1)).singleOrNull() ?: continue
                        if (path.contains('$')) continue
                        val child = File(path).let { if (it.isAbsolute) it else File(dir, path) }
                        cmake(File(child, "CMakeLists.txt"), vars)
                    }
                }
            }
        }
    }
}
