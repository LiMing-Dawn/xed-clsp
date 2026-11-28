package com.limingdawn.xed.clangd

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeDownloadTest {
    @Test fun validatesExactContentRange() {
        assertTrue(RangeDownload.validRange("bytes 10-19/100", 10, 19, 100))
        assertFalse(RangeDownload.validRange("bytes 0-19/100", 10, 19, 100))
        assertFalse(RangeDownload.validRange("bytes 10-19/200", 10, 19, 100))
        assertFalse(RangeDownload.validRange(null, 10, 19, 100))
    }
}
