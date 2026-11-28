package com.limingdawn.xed.clsp

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectPathMappingTest {
    @Test fun mapsOnlyWholePathComponentsAndIncludeOperands() {
        val map = ProjectPathMapping("/storage/emulated/0", "/sdcard")
        assertEquals("--path-mappings=/storage/emulated/0=/sdcard", map.argument)
        assertEquals("/sdcard", map.toServer("/storage/emulated/0"))
        assertEquals("/sdcard/project/a.cpp", map.toServer("/storage/emulated/0/project/a.cpp"))
        assertEquals("/storage/emulated/01/project", map.toServer("/storage/emulated/01/project"))
        assertEquals(listOf("-I", "/sdcard/inc", "-DROOT=/storage/emulated/0", "-isystem", "/other/inc"),
            map.mapIncludeFlags(listOf("-I", "/storage/emulated/0/inc", "-DROOT=/storage/emulated/0", "-isystem", "/other/inc")))
    }
}
