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

    @Test fun makeIncludesDeferredVariablesAndExplicitSubmodules() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val jni = File(root, "jni").apply { mkdirs() }
            val a = File(jni, "a").apply { mkdirs() }
            val b = File(jni, "module/b").apply { mkdirs() }
            File(jni, "Android.mk").writeText(
                "LOCAL_C_INCLUDES = \$(HEADERS)\n" +
                "HEADERS := \$(LOCAL_PATH)/a\n" +
                "LOCAL_CPPFLAGS := -DENABLE_NESTED=1 -std=c++20\n" +
                "include \$(BUILD_SHARED_LIBRARY)\n" +
                "include \$(call all-subdir-makefiles)\n"
            )
            File(jni, "module/Android.mk").writeText("LOCAL_EXPORT_C_INCLUDES := \$(LOCAL_PATH)/b\n")
            assertEquals(listOf("-I", a.canonicalPath, "-I", b.canonicalPath, "-DENABLE_NESTED=1", "-std=c++20"), BuildIncludes.flags(jni))
            File(a, "first.h").writeText("#if ENABLE_NESTED\n#include <second.h>\n#endif\n")
            File(b, "second.h").writeText("#include \"third.h\"\n")
            File(b, "third.h").writeText("inline int nested_symbol() { return 42; }\n")
            val cpp = File(jni, "test.cpp").apply { writeText("#include <first.h>\nint main() { return nested_symbol(); }\n") }
            // CI Linux runner has a real compiler: verify the full include chain.
            val compiler = System.getenv("CXX") ?: "c++"
            val process = ProcessBuilder(listOf(compiler) + BuildIncludes.flags(jni) + listOf("-fsyntax-only", cpp.absolutePath))
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            org.junit.Assert.assertEquals(output, 0, process.waitFor())
        } finally { root.deleteRecursively() }
    }

    @Test fun cmakeBuildInterfaceAndDefinitions() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val headers = File(root, "headers").apply { mkdirs() }
            File(root, "CMakeLists.txt").writeText(
                "target_include_directories(lib PUBLIC \$<BUILD_INTERFACE:\${CMAKE_CURRENT_SOURCE_DIR}/headers>)\n" +
                "target_compile_definitions(lib PUBLIC NESTED=1)\n" +
                "set(CMAKE_CXX_STANDARD 20)\n"
            )
            assertEquals(listOf("-I", headers.canonicalPath, "-DNESTED=1", "-std=c++20"), BuildIncludes.flags(root))
        } finally { root.deleteRecursively() }
    }
}
