package com.pulseshare.app

import com.pulseshare.app.core.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FormattersTest {

    @Test
    fun sanitizeFileName_blocksPathTraversal() {
        val cleaned = Formatters.sanitizeFileName("../../etc/passwd")
        assertEquals("passwd", cleaned)
        assertFalse(cleaned.contains("/"))
        assertFalse(cleaned.contains(".."))
    }

    @Test
    fun sanitizeFileName_stripsWindowsSeparatorsAndNullBytes() {
        val cleaned = Formatters.sanitizeFileName("C:\\temp\\bad\u0000name*.apk")
        assertEquals("badname_.apk", cleaned)
    }

    @Test
    fun formatBytes_handlesUnitsCorrectly() {
        assertEquals("512 B", Formatters.formatBytes(512))
        assertEquals("1 KB", Formatters.formatBytes(1024))
        assertEquals("2.5 MB", Formatters.formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun formatEta_formatsMinutesAndSeconds() {
        assertEquals("45s", Formatters.formatEta(45))
        assertEquals("2m 5s", Formatters.formatEta(125))
        assertEquals("--", Formatters.formatEta(0))
    }
}
