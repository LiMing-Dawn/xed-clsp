package com.limingdawn.xed.clangd

import java.io.File

/** Locate a single generated database without executing or modifying project files. */
internal object CompilationDatabase {
    fun find(root: File): File? {
        if (!root.isDirectory) return null
        val ancestors = generateSequence(root) { it.parentFile }.toList()
        // Keep the user's configuration and normal clangd lookup authoritative.
        if (ancestors.any {
                File(it, ".clangd").isFile ||
                    File(it, "compile_commands.json").isFile ||
                    File(it, "compile_flags.txt").isFile ||
                    File(it, "build/compile_commands.json").isFile
            }) return null

        // Initialization can receive a file's containing directory, such as jni/.
        // Only ascend to a recognizable project root, never scan arbitrary storage.
        val project = ancestors.firstOrNull {
            File(it, "jni/Android.mk").isFile ||
                File(it, "settings.gradle").isFile ||
                File(it, "settings.gradle.kts").isFile ||
                File(it, "CMakeLists.txt").isFile ||
                File(it, ".git").exists()
        } ?: root
        val candidates = linkedSetOf<File>()
        for (relative in listOf(".cxx", "app/.cxx", "build", "app/build", "obj", "jni/obj")) {
            val directory = File(project, relative)
            if (!directory.isDirectory) continue
            val entries = directory.walkTopDown()
                .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
                .maxDepth(6).take(4097).toList()
            if (entries.size > 4096) return null
            entries.filter { it.name == "compile_commands.json" && it.isFile }.forEach {
                candidates += it.parentFile
                if (candidates.size > 1) return null
            }
        }
        return candidates.singleOrNull()
    }
}
