package com.lxq.yunmenhu

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import kotlin.io.encoding.Base64

class TransferTest {
    @Test fun albumAcceptsOnlyKnownPhotoAndMovieExtensions() {
        assertEquals("image/jpeg", Transfer.albumType("旅行.JPG"))
        assertEquals("video/mp4", Transfer.albumType("片段.mp4"))
        assertNull(Transfer.albumType("片段.mp4.apk"))
        assertNull(Transfer.albumType("html"))
    }

    @Test fun onlyCompleteBoundedAttachmentsCanBeSaved() {
        val mime = "application/octet-stream"
        assertFalse(Transfer.allowed("../a.pdf", mime, 4))
        assertFalse(Transfer.allowed("a.pdf", mime, 501 * 1024 * 1024))
        assertFalse(Transfer.allowed("a.pdf", "application/json", 4))
        assertTrue(Transfer.allowed("client.apk", mime, 500 * 1024 * 1024))
        assertTrue(Transfer.allowed("logs.tar.gz", mime, 30))
        val bytes = "云门户".toByteArray()
        val out = ByteArrayOutputStream()
        val transfer = Transfer(out, bytes.size)
        transfer.append(0, Base64.encode(bytes.copyOfRange(0, 3)))
        assertThrows(IllegalArgumentException::class.java) { transfer.finish() }
        assertThrows(IllegalArgumentException::class.java) { transfer.append(5, "YWJj") }
        transfer.append(3, Base64.encode(bytes.copyOfRange(3, bytes.size)))
        transfer.finish()
        assertArrayEquals(bytes, out.toByteArray())
        val error = Transfer(ByteArrayOutputStream(), 12)
        assertThrows(IllegalArgumentException::class.java) {
            error.append(0, Base64.encode("""{"code":401}""".toByteArray()))
            error.finish()
        }
    }
}
