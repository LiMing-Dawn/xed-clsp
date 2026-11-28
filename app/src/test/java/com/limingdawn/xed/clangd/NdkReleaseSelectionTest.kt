package com.limingdawn.xed.clangd

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class NdkReleaseSelectionTest {
    private fun release(tag: String, names: List<String>, preview: Boolean = false): JsonObject =
        JsonObject().apply {
            addProperty("tag_name", tag)
            addProperty("draft", false)
            addProperty("prerelease", preview)
            add("assets", JsonArray().apply {
                names.forEach { name ->
                    add(JsonObject().apply {
                        addProperty("name", name)
                        addProperty("digest", "sha256:" + "a".repeat(64))
                        addProperty("size", 1000)
                    })
                }
            })
        }

    @Test fun onlyLatestStableNativeArm64RevisionPerMajorIsListed() {
        val json = JsonArray().apply {
            add(release("r9", listOf("android-ndk-r9-aarch64-linux-android.tar.xz")))
            add(release("r28", listOf(
                "android-ndk-r28-aarch64-linux-android.tar.xz",
                "android-ndk-r28c-aarch64-linux-android.tar.xz",
                "android-ndk-r28b-aarch64-linux-android.tar.xz",
                "android-ndk-r28d-aarch64-linux-gnu.tar.xz",
                "android-ndk-r28d-aarch64-linux-musl.tar.xz",
                "android-ndk-r28d-x86_64-linux-android.tar.xz",
                "android-ndk-r28-beta2-aarch64-linux-android.tar.xz",
                "android-ndk-r30-aarch64-linux-android.tar.xz"
            )))
            add(release("r30", listOf("android-ndk-r30-aarch64-linux-android.tar.xz"), preview = true))
            add(release("r29", listOf("android-ndk-r29-aarch64-linux-android.tar.xz")))
        }
        val selected = NdkDownload.recommended(NdkDownload.candidatesFrom(json))
        assertEquals(listOf("r29", "r28c", "r9"), selected.map { it.version })
        assertEquals("https://github.com/HomuHomu833/android-ndk-custom/releases/download/r28/android-ndk-r28c-aarch64-linux-android.tar.xz", selected[1].url)
    }
}
