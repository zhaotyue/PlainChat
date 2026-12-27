package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainChatUnitTest {

    @Test
    fun `isPrivateLanIpv4 validates RFC1918 ranges accurately`() {
        assertTrue(LanAddressProvider.isPrivateLanIpv4("192.168.1.42"))
        assertTrue(LanAddressProvider.isPrivateLanIpv4("10.0.0.1"))
        assertTrue(LanAddressProvider.isPrivateLanIpv4("172.16.5.9"))
        assertTrue(LanAddressProvider.isPrivateLanIpv4("172.31.255.254"))

        assertFalse(LanAddressProvider.isPrivateLanIpv4("172.32.0.1"))
        assertFalse(LanAddressProvider.isPrivateLanIpv4("8.8.8.8"))
        assertFalse(LanAddressProvider.isPrivateLanIpv4("192.168.1.999"))
        assertFalse(LanAddressProvider.isPrivateLanIpv4("not-an-ip"))
    }

    @Test
    fun `FileTypeHelper sanitizes filenames and formats sizes`() {
        assertEquals("report.pdf", FileTypeHelper.sanitizeDisplayName("../dir/report.pdf"))
        assertEquals("notes.txt", FileTypeHelper.sanitizeDisplayName("C:\\tmp\\notes.txt"))
        assertEquals("未命名文件", FileTypeHelper.sanitizeDisplayName("   "))
        assertEquals("file_name.txt", FileTypeHelper.sanitizeHeaderFilename("file\r\nname.txt"))
        assertEquals("512 B", FileTypeHelper.formatFileSize(512L))
        assertEquals("1.5 KB", FileTypeHelper.formatFileSize(1536L))
    }

    @Test
    fun `FileTypeHelper classifies common file types`() {
        val img = FileShortcut("1", "photo.WEBP", "file:///a", 10L, "application/octet-stream", 0L)
        val apk = FileShortcut("2", "app.apk", "file:///b", 20L, "application/octet-stream", 0L)
        val pdf = FileShortcut("3", "doc.pdf", "file:///c", 30L, "application/pdf", 0L)
        val docx = FileShortcut("4", "spec.docx", "file:///d", 40L, "application/octet-stream", 0L)
        assertTrue(FileTypeHelper.isImage(img))
        assertTrue(FileTypeHelper.isApk(apk))
        assertTrue(FileTypeHelper.isPdf(pdf))
        assertTrue(FileTypeHelper.isOffice(docx))
    }
}
