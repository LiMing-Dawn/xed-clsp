package com.limingdawn.xed.clangd

import java.io.File

/** Find a single generated database without executing or modifying project files. */
internal object CompilationDatabase {
    fun find(root: File): File? {
        if (!root.isDirectory) return null
        // Respect user configuration and clangd's ordinary ancestor/build lookup.
        if (generateSequence(root) { it.parentFile }.any {
                File(it, ".clangd").isFile ||
                    File(it, "compile_commands.json").isFile ||
                    File(it, "compile_flags.txt").isFile ||
                    File(it, "build/compile_commands.json").isFile
            }) return null

        val candidates = linkedSetOf<File>()
        // AGP/CMake may generate a separate database per ABI and build variant.
        // Only choose automatically when unambiguous.
        for (relative in listOf(".cxx", "app/.cxx", "build", "app/build", "obj")) {
            val directory = File(root, relative)
            if (!directory.isDirectory) continue
            val entries = directory.walkTopDown()
                .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
                .maxDepth(5).take(2049).toList()
            if (entries.size > 2048) return null
            entries.filter { it.name == "compile_commands.json" && it.isFile }.forEach {
                candidates += it.parentFile
                if (candidates.size > 1) return null
            }
        }
        return candidates.singleOrNull()
    }
}
