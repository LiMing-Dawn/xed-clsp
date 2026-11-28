package com.limingdawn.xed.clangd

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildIncludesTest {
    @Test fun androidMkUsesDeclaredDirectoriesOnly() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val jni = File(root, "jni").apply { mkdirs() }
            val include = File(jni, "include").apply { mkdirs() }
            File(jni, "unrelated").mkdirs()
            File(jni, "Android.mk").writeText(
                "LOCAL_PATH := \$(call my-dir)\n" +
                    "LOCAL_C_INCLUDES := \$(LOCAL_PATH)/include \\\n" +
                    "  \$(UNKNOWN)/missing\n"
            )
            assertEquals(listOf("-I", include.canonicalPath), BuildIncludes.flags(jni))
        } finally { root.deleteRecursively() }
    }

    @Test fun cmakeUsesExplicitSubdirectoriesAndVariables() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val headers = File(root, "headers").apply { mkdirs() }
            val sub = File(root, "sub").apply { mkdirs() }
            val exported = File(sub, "public").apply { mkdirs() }
            File(root, "unused").mkdirs()
            File(root, "CMakeLists.txt").writeText(
                "set(INC \${CMAKE_CURRENT_SOURCE_DIR}/headers)\n" +
                    "target_include_directories(lib PRIVATE \${INC})\n" +
                    "add_subdirectory(sub)\n"
            )
            File(sub, "CMakeLists.txt").writeText("include_directories(SYSTEM public)\n")
            assertEquals(listOf("-I", headers.canonicalPath, "-isystem", exported.canonicalPath), BuildIncludes.flags(root))
        } finally { root.deleteRecursively() }
    }

    @Test fun noBuildFileMeansNoGuessedIncludes() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            File(root, "include").mkdirs()
            assertEquals(emptyList<String>(), BuildIncludes.flags(root))
        } finally { root.deleteRecursively() }
    }

    @Test fun existingDatabaseDoesNotOverrideDeclaredIncludes() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val declared = File(root, "declared").apply { mkdirs() }
            File(root, "unrelated").mkdirs()
            File(root, "CMakeLists.txt").writeText("include_directories(declared)\n")
            File(root, "compile_commands.json").writeText(
                """[{"directory":".","file":"a.cpp","arguments":["clang++","-Iunrelated","a.cpp"]}]"""
            )
            assertEquals(listOf("-I", declared.canonicalPath), BuildIncludes.flags(root))
        } finally { root.deleteRecursively() }
    }
}
