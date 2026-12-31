package com.lxq.yunmenhu

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.io.encoding.Base64

class Transfer(private val output: OutputStream, private val size: Int, private val name: String = "") {
    companion object {
        private val bad = Regex("""[\\/:*?"<>|\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]""")
        fun albumType(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
            "jpeg", "jpg" -> "image/jpeg"
            "png", "gif", "webp", "bmp", "avif", "heic", "heif" -> "image/" + name.substringAfterLast('.').lowercase()
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mpeg" -> "video/mpeg"
            "ogv" -> "video/ogg"
            "apng" -> "image/png"
            "3gp" -> "video/3gpp"
            else -> null
        }

        fun allowed(name: String, mime: String, size: Int): Boolean =
            size in 1..500 * 1024 * 1024 && mime == "application/octet-stream" &&
                name.length in 1..320 && name == name.trim() && !name.endsWith('.') &&
                !bad.containsMatchIn(name)
    }

    private val header = ByteArrayOutputStream()
    private var written = 0
    fun append(offset: Int, base64: String) {
        require(offset == written && base64.length <= 174764)
        val bytes = Base64.decode(base64)
        require(bytes.size in 1..128 * 1024 && bytes.size + written <= size)
        written += bytes.size
        if (header.size() < 4096) {
            val count = minOf(bytes.size, 4096 - header.size())
            header.write(bytes, 0, count)
            if (header.size() == 4096 || written == size) {
                val prefix = header.toString("UTF-8").removePrefix("\uFEFF").trimStart().lowercase()
                if (!name.endsWith(".html", true) && !name.endsWith(".htm", true)) require(!prefix.startsWith("<html") && !prefix.startsWith("<!doctype html"))
                if (!name.endsWith(".json", true) && !name.endsWith(".jsonl", true)) require(!prefix.startsWith("{") || !Regex(""""(code|error|status)"\s*:""").containsMatchIn(prefix))
                header.writeTo(output)
            }
            output.write(bytes, count, bytes.size - count)
        } else output.write(bytes)
    }

    fun finish() {
        require(written == size)
        output.flush()
        output.close()
    }

    fun abort() = output.close()
}
