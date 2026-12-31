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
            fun transfer(method: String, data: JSONObject) {
                val done = CountDownLatch(1)
                var success = false
                scenario.onActivity { activity ->
                    val field = MainActivity::class.java.getDeclaredField("files").apply { isAccessible = true }
                    (field.get(activity) as PortalFiles).save(method, data) { ok, _ ->
                        success = ok
                        done.countDown()
                    }
                }
                assertTrue(done.await(15, TimeUnit.SECONDS))
                assertTrue(method, success)
            }

            val samples = mapOf(
                "png" to "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
                "webm" to "GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHLTbuMU6uEElTDZ1OsggEc7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmpSrXsYMPQkBNgIxMYXZmNjEuMS4xMDBXQYxMYXZmNjEuMS4xMDAWVK5rzK4BAAAAAAAAQ9eBAXPFiGmQb07QJt6enIEAIrWcg3VuZIiBAIaFVl9WUDmDgQEj44OEBfXhAOCUsIEguoEgmoECVbCIVbeBAlW4gQISVMNn2nNzn2PAgGfImUWjh0VOQ09ERVJEh4xMYXZmNjEuMS4xMDBzc7VjwItjxYhpkG9O0CbenmfIpEWjh0VOQ09ERVJEh5dMYXZjNjEuMy4xMDAgbGlidnB4LXZwOR9DtnVAveeBAKNAjYEAAICCSYNCAAHwAfYAOCQcGEoAAPB8sXEeMfrLth0Z3prwAAB+lxcML/D1P6gBrbzKlv/ns5m1w7wLM7EwlSomUCRuVHOxh8dpuEII1TPlqijuzqP5bToNSBJHPQCRdkTpdT2JH1nPcuikJL5z+S1rCwj9kw3dnMty5Z4/5QQhXurdfSQgnu9LBUHAAKOTgQBkAIYAQJKcAFAAAAMgAABDQKOTgQDIAIYAQJKcAE7gAAMgAABDQA=="
            )
            samples.forEach { (extension, encoded) ->
                val bytes = Base64.decode(encoded)
                val name = "chat-" + java.util.UUID.randomUUID() + "." + extension
                val collection = if (extension == "png") MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                transfer("saveBegin", JSONObject().put("name", name).put("size", bytes.size)
                    .put("mime", "application/octet-stream").put("album", true))
                transfer("saveChunk", JSONObject().put("offset", 0).put("base64", encoded))
                transfer("saveEnd", JSONObject())
                resolver.query(collection, arrayOf("_id", "is_pending"), "_display_name=?", arrayOf(name), null)!!.use {
                    assertTrue(it.moveToFirst())
                    val uri = ContentUris.withAppendedId(collection, it.getLong(0))
                    try {
                        assertEquals(0, it.getInt(1))
                        assertArrayEquals(bytes, resolver.openInputStream(uri)!!.use { stream -> stream.readBytes() })
                    } finally {
                        resolver.delete(uri, null, null)
                    }
                }
            }
        }
    }
}
