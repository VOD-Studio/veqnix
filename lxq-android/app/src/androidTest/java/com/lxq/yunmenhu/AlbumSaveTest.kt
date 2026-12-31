package com.lxq.yunmenhu

import android.content.ContentUris
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64

@SdkSuppress(minSdkVersion = 29)
class AlbumSaveTest {
    @Test fun savesImagesAndVideosWithoutStoragePermissions() {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun transfer(method: String, data: JSONObject): String? {
                val done = CountDownLatch(1)
                var success = false
                var notice: String? = null
                scenario.onActivity { activity ->
                    val field = MainActivity::class.java.getDeclaredField("files").apply { isAccessible = true }
                    (field.get(activity) as PortalFiles).save(method, data) { ok, message ->
                        notice = message
                        success = ok
                        done.countDown()
                    }
                }
                assertTrue(done.await(15, TimeUnit.SECONDS))
                assertTrue(method, success)
                return notice
            }

            val samples = mapOf(
                "txt" to "aGVsbG8=",
                "mp3" to "SUQzAwAAAAAA",
                "png" to "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
                "webm" to "GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHLTbuMU6uEElTDZ1OsggEc7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmpSrXsYMPQkBNgIxMYXZmNjEuMS4xMDBXQYxMYXZmNjEuMS4xMDAWVK5rzK4BAAAAAAAAQ9eBAXPFiGmQb07QJt6enIEAIrWcg3VuZIiBAIaFVl9WUDmDgQEj44OEBfXhAOCUsIEguoEgmoECVbCIVbeBAlW4gQISVMNn2nNzn2PAgGfImUWjh0VOQ09ERVJEh4xMYXZmNjEuMS4xMDBzc7VjwItjxYhpkG9O0CbenmfIpEWjh0VOQ09ERVJEh5dMYXZjNjEuMy4xMDAgbGlidnB4LXZwOR9DtnVAveeBAKNAjYEAAICCSYNCAAHwAfYAOCQcGEoAAPB8sXEeMfrLth0Z3prwAAB+lxcML/D1P6gBrbzKlv/ns5m1w7wLM7EwlSomUCRuVHOxh8dpuEII1TPlqijuzqP5bToNSBJHPQCRdkTpdT2JH1nPcuikJL5z+S1rCwj9kw3dnMty5Z4/5QQhXurdfSQgnu9LBUHAAKOTgQBkAIYAQJKcAFAAAAMgAABDQKOTgQDIAIYAQJKcAE7gAAMgAABDQA=="
            )
            samples.forEach { (extension, encoded) ->
                val bytes = Base64.decode(encoded)
                val name = "chat-" + java.util.UUID.randomUUID() + "." + extension
                val collection = if (extension == "png") MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else if (extension == "webm") MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
                repeat(2) {
                    transfer("chatSave", JSONObject().put("name", name).put("size", bytes.size)
                        .put("mime", "application/octet-stream"))
                    transfer("saveChunk", JSONObject().put("offset", 0).put("base64", encoded))
                    assertEquals(if (it == 0) null else "已保存过该附件", transfer("saveEnd", JSONObject()))
                }
                resolver.query(collection, arrayOf("_id", "is_pending", "relative_path"), "_display_name=?", arrayOf(name), null)!!.use {
                    assertTrue(it.moveToFirst())
                    val uri = ContentUris.withAppendedId(collection, it.getLong(0))
                    try {
                        assertEquals(0, it.getInt(1))
                        val path = when (extension) {
                            "png" -> "Pictures/Yunmenhu/"
                            "webm" -> "Movies/Yunmenhu/"
                            "mp3" -> "Download/Yunmenhu/音频/"
                            else -> "Download/Yunmenhu/文件/"
                        }
                        assertEquals(path, it.getString(2))
                        assertArrayEquals(bytes, resolver.openInputStream(uri)!!.use { stream -> stream.readBytes() })
                    } finally {
                        resolver.delete(uri, null, null)
                    }
                }
            }
        }
    }
}
