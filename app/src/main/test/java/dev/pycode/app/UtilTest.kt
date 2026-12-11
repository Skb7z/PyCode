package dev.pycode.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UtilTest {
    @Test fun formatsBytes() {
        assertEquals("512 B", fmtBytes(512))
        assertEquals("1.0 KB", fmtBytes(1024))
        assertEquals("2.0 MB", fmtBytes(2L * 1024 * 1024))
    }
}
