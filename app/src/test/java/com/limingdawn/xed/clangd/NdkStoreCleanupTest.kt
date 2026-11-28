package com.limingdawn.xed.clangd

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NdkStoreCleanupTest {
    @Test fun removesOnlyMarkedDownloadsWithoutFollowingSymlinks() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        val store = NdkStore(File(root, "state"), File(root, "cache"))
        try {
            val external = File(root, "user-ndk").apply { mkdirs() }
            val important = File(external, "important").apply { writeText("keep") }
            val legacy = File(store.managed, "android-ndk-r29").apply { mkdirs() }
            val managed = File(store.managed, "android-ndk-r30").apply { mkdirs() }
            val second = File(store.managed, "android-ndk-r28c").apply { mkdirs() }
            store.markOnline(managed, managed.name)
            store.markOnline(second, second.name)
            Files.createSymbolicLink(File(managed, "external-link").toPath(), external.toPath())
            Files.createSymbolicLink(File(store.managed, "android-ndk-r31").toPath(), external.toPath())
            File(store.home, "selection.properties").writeText("root=${external.path}\n")
            assertEquals(2, store.clean())
            assertFalse(managed.exists())
            assertFalse(second.exists())
            assertTrue(legacy.exists())
            assertTrue(important.isFile)
            assertTrue(Files.isSymbolicLink(File(store.managed, "android-ndk-r31").toPath()))
            assertFalse(File(store.home, "selection.properties").exists())
            assertEquals(0, store.clean())
        } finally { store.deleteTree(root) }
    }

    @Test fun uninstallPreventsFurtherSelectionAndDoesNotRemoveExternalFiles() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        val store = NdkStore(File(root, "state"), File(root, "cache"))
        try {
            val external = File(root, "custom").apply { mkdirs() }
            store.clean(uninstallExtension = true)
            assertTrue(runCatching { store.checkAvailable() }.isFailure)
            assertTrue(external.isDirectory)
        } finally { store.deleteTree(root) }
    }
}
