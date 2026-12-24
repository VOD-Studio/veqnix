package com.lxq.yunmenhu

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

private typealias Reply = (Boolean, String?) -> Unit

class PortalFiles(private val activity: ComponentActivity) {
    private val resolver get() = activity.contentResolver
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val captureDir by lazy { File(activity.cacheDir, "capture") }
    private var callback: ValueCallback<Array<Uri>>? = null
    private var photo: File? = null
    private var capture: Uri? = null
    private var pickerBusy = false
    data class AlbumChoice(val original: Boolean, val merge: Boolean, val byType: Boolean)
    private var albumChoice: AlbumChoice? = null
    fun takeAlbumChoice(): AlbumChoice? = albumChoice.also { albumChoice = null }
    private val album = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickerBusy = false
        val data = result.data
        val clips = data?.clipData
        val selected = if (result.resultCode == Activity.RESULT_OK && clips != null && callback != null) {
            (0 until clips.itemCount).mapNotNull { clips.getItemAt(it).uri }.filter(::acceptable).distinct()
        } else emptyList()
        if (selected.size in 1..9 && data?.hasExtra("original") == true) {
            albumChoice = AlbumChoice(data.getBooleanExtra("original", false), data.getBooleanExtra("merge", false),
                data.getBooleanExtra("byType", false))
        }
        callback?.onReceiveValue(selected.takeIf { it.isNotEmpty() }?.toTypedArray())
        callback = null
    }

    // Read only picker results, never a caller-specified local URI or our own provider.
    private fun acceptable(uri: Uri): Boolean = uri.scheme == "content" &&
        !uri.authority.isNullOrBlank() && uri.authority?.substringAfterLast('@') != activity.packageName + ".camera"

    private val picker = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickerBusy = false
        val intent = result.data
        val items = intent?.clipData
        val cameraUri = capture
        val values = when {
            result.resultCode != Activity.RESULT_OK -> emptyList()
            items != null -> (0 until minOf(32, items.itemCount)).mapNotNull { items.getItemAt(it).uri }.filter(::acceptable)
            intent?.data != null -> listOfNotNull(intent.data?.takeIf(::acceptable))
            cameraUri != null && (photo?.length() ?: 0) > 0 -> listOf(cameraUri)
            else -> emptyList()
        }
        callback?.onReceiveValue(values.takeIf { it.isNotEmpty() }?.toTypedArray())
        callback = null
        cleanupPhoto(values.contains(cameraUri))
    }

    private fun cleanupPhoto(keep: Boolean) {
        capture?.let { activity.revokeUriPermission(it, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (!keep) photo?.delete()
        capture = null
        photo = null
    }

    fun select(request: ValueCallback<Array<Uri>>, options: FileChooserParams, chat: Boolean, dark: Boolean) {
        if (pickerBusy) {
            request.onReceiveValue(null)
            return
        }
        callback = request
        albumChoice = null
        val types = options.acceptTypes.flatMap { it.split(',') }.map { it.trim() }
            .filter { it.contains('/') }.distinct().toTypedArray()
        val documents = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = types.singleOrNull() ?: "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, options.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
        }
        val chooser = Intent.createChooser(documents, "选择文件")
        val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        try {
            if (chat && options.mode == FileChooserParams.MODE_OPEN_MULTIPLE &&
                types.toSet() == setOf("image/*", "video/*")) {
                pickerBusy = true
                album.launch(Intent(activity, ChatAlbumActivity::class.java).putExtra("dark", dark))
                return
            }
            val image = types.any { it.startsWith("image/") || it == "*/*" }
            val takePhoto = image && camera.resolveActivity(activity.packageManager) != null
            if (takePhoto) {
                captureDir.mkdirs()
                photo = File.createTempFile("photo", ".jpg", captureDir)
                capture = FileProvider.getUriForFile(activity, activity.packageName + ".camera", requireNotNull(photo))
                camera.putExtra(MediaStore.EXTRA_OUTPUT, capture)
                camera.clipData = ClipData.newRawUri("photo", capture)
                camera.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
            }
            pickerBusy = true
            picker.launch(if (takePhoto && options.isCaptureEnabled) camera else chooser)
        } catch (_: Exception) {
            pickerBusy = false
            callback = null
            cleanupPhoto(false)
            request.onReceiveValue(null)
        }
    }

    private class Save(val name: String, val size: Int, var reply: Reply?) {
        var uri: Uri? = null
        var sink: Transfer? = null
        var busy = false
    }
    private var active: Save? = null
    private var waiting = false
    private val expire = Runnable { cancel() }
    private val destination = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { result ->
        waiting = false
        val save = active
        if (save == null) {
            if (result != null && acceptable(result)) io.execute { remove(result) }
            return@registerForActivityResult
        }
        val answer = save.reply ?: return@registerForActivityResult
        save.reply = null
        if (result == null || !acceptable(result)) {
            cancel()
            answer(false, "已取消保存")
        } else {
            save.uri = result
            write(save, answer, false) {
                save.sink = Transfer(requireNotNull(resolver.openOutputStream(result, "w")), save.size, save.name)
            }
        }
    }

    fun save(type: String, data: JSONObject, reply: Reply) {
        val save = active
        when (type) {
            "saveBegin" -> {
                val name = data.optString("name")
                val size = data.opt("size") as? Int ?: 0
                if (save != null || waiting || !Transfer.allowed(name, data.optString("mime"), size)) {
                    return reply(false, "文件无效或正在保存")
                }
                active = Save(name, size, reply)
                waiting = true
                handler.postDelayed(expire, 120000)
                try {
                    destination.launch(name)
                } catch (_: RuntimeException) {
                    waiting = false
                    cancel()
                    reply(false, "无法打开系统文件选择器")
                }
            }
            "saveCancel" -> { cancel(); reply(true, null) }
            else -> {
                if (save == null || save.busy || save.sink == null) return reply(false, "文件保存会话无效")
                write(save, reply, type == "saveEnd") {
                    val sink = requireNotNull(save.sink)
                    if (type == "saveEnd") sink.finish()
                    else sink.append(data.opt("offset") as? Int ?: -1, data.getString("base64"))
                }
            }
        }
    }

    private fun write(save: Save, reply: Reply, complete: Boolean, operation: () -> Unit) {
        save.busy = true
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, 45000)
        io.execute {
            val success = runCatching(operation).isSuccess
            handler.post {
                if (active !== save) return@post
                save.busy = false
                if (!success) cancel()
                else if (complete) {
                    handler.removeCallbacks(expire)
                    active = null
                }
                reply(success, if (success) null else "文件校验或写入失败")
            }
        }
    }

    private fun remove(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }

    private fun cancel() {
        handler.removeCallbacks(expire)
        val save = active ?: return
        active = null
        save.reply = null
        io.execute {
            runCatching { save.sink?.abort() }
            save.uri?.let(::remove)
        }
    }

    fun clear() {
        albumChoice = null
        callback?.onReceiveValue(null)
        callback = null
        cancel()
        cleanupPhoto(false)
        io.execute { captureDir.listFiles()?.forEach { it.delete() } }
    }

    fun close() {
        clear()
        io.shutdown()
    }
}
