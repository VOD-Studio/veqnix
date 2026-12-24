package com.lxq.yunmenhu

import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale

class Update private constructor(
    val code: Int, val name: String, val url: String, val size: Long, val changes: String,
    val minSdk: Int, val minWebView: Int, private val sha256: String
) {
    fun shouldOffer(installed: Int, manual: Boolean, lastCode: Int, lastAt: Long, now: Long): Boolean =
        code > installed && (manual || code != lastCode || now - lastAt >= 86_400_000L)

    fun copyVerified(input: InputStream, output: OutputStream, progress: (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var percent = 0
        while (true) {
            check(!Thread.currentThread().isInterrupted)
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= size)
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
            val current = (total * 100 / size).toInt()
            if (current != percent) progress(current)
            percent = current
        }
        require(total == size && digest.digest().toHexString().equals(sha256, ignoreCase = true))
    }

    companion object {
        fun parse(origin: String, json: String): Update? = runCatching {
            val obj = JSONObject(json)
            val code = obj.get("versionCode") as Int
            val name = obj.get("versionName") as String
            require(code > 0 && Regex("""\d+\.\d+\.\d+""").matches(name))
            val url = obj.get("apkUrl") as String
            require(url == "$origin/downloads/yunmenhu-android-v$name-$code.apk")
            val size = obj.get("size")
            require((size is Int || size is Long) && (size as Number).toLong() > 0)
            val minSdk = obj.get("minSdk") as Int
            val minWebView = obj.get("minWebView") as Int
            require(minSdk > 0 && minWebView > 0 && (obj.get("minAndroid") as String).isNotBlank())
            val sha256 = obj.get("sha256") as String
            require(Regex("[0-9a-fA-F]{64}").matches(sha256))
            val date = obj.get("publishedAt") as String
            require(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?(?:Z|[+-]\d\d:\d\d)""").matches(date))
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
                isLenient = false
            }.parse(date.replace(Regex("""\.\d+"""), ""))
            val entries = obj.getJSONArray("changelog")
            require(entries.length() in 1..50)
            val changes = (0 until entries.length()).joinToString("\n") {
                val item = entries.get(it) as String
                require(item.isNotBlank() && item.length <= 500)
                "• $item"
            }
            Update(code, name, url, (size as Number).toLong(), changes, minSdk, minWebView, sha256)
        }.getOrNull()
    }
}
