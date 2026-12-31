package com.lxq.yunmenhu

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.media.MediaScannerConnection
import java.security.DigestOutputStream
import java.security.MessageDigest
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

    private var remaining = 9
    fun albumLimit(count: Int) { remaining = count.coerceIn(1, 9) }

    fun select(request: ValueCallback<Array<Uri>>, options: FileChooserParams, chat: Boolean, dark: Boolean) {
        if (pickerBusy) {
            request.onReceiveValue(null)
            return
        }
        callback = request
        albumChoice = null
        val types = options.acceptTypes.flatMap { it.split(',') }.map { it.trim() }
            .filter { it.contains('/') }.distinct().toTypedArray()
        val requested = remaining
        remaining = 9
        val documents = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = types.singleOrNull() ?: "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, options.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
        }
        val chooser = Intent.createChooser(documents, "选择文件")
        val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        try {
            if (!options.isCaptureEnabled && types.isNotEmpty() &&
                types.all { it.startsWith("image/") || it.startsWith("video/") } &&
                options.acceptTypes.none { it.contains('.') }) {
                val send = chat && options.mode == FileChooserParams.MODE_OPEN_MULTIPLE &&
                    types.toSet() == setOf("image/*", "video/*")
                pickerBusy = true
                album.launch(Intent(activity, ChatAlbumActivity::class.java).putExtra("dark", dark)
                    .putExtra("types", types).putExtra("chat", send)
                    .putExtra("limit", if (options.mode == FileChooserParams.MODE_OPEN_MULTIPLE) requested else 1))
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
        var clipboardFile: File? = null
        var album = false
        var legacy: File? = null
        var digest: MessageDigest? = null
        var duplicate = false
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

    // Only the app chooses the folder. Android 7–9 needs permission to write to public storage.
    private val writePermission = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
    private var pendingGrant: (() -> Unit)? = null
    private val grant = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingGrant?.invoke()
        pendingGrant = null
    }

    private fun startChat(save: Save, audio: Boolean, reply: Reply) {
        val media = if (audio) null else Transfer.albumType(save.name)
        val video = media?.startsWith("video/") == true
        val folder = when {
            video -> "Movies/Yunmenhu"
            media != null -> "Pictures/Yunmenhu"
            audio -> "Download/Yunmenhu/音频"
            else -> "Download/Yunmenhu/文件"
        }
        active = save
        write(save, reply, false) {
            val stream = if (Build.VERSION.SDK_INT >= 29) {
                val collection = when {
                    video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    media != null -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, save.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, media ?: android.webkit.MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(save.name.substringAfterLast('.').lowercase()) ?: "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = requireNotNull(resolver.insert(collection, values))
                save.album = true
                save.uri = uri
                requireNotNull(resolver.openOutputStream(uri))
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStorageDirectory(), folder)
                require(dir.canonicalFile == dir.absoluteFile && (dir.isDirectory || dir.mkdirs()))
                var file = File(dir, save.name)
                var n = 0
                while (!file.createNewFile()) {
                    require(++n <= 999)
                    val ext = file.extension
                    file = File(dir, save.name.substringBeforeLast('.') + " ($n)" + if (ext.isEmpty()) "" else ".$ext")
                }
                save.legacy = file
                file.outputStream()
            }
            val digest = MessageDigest.getInstance("SHA-256")
            save.digest = digest
            digest.update(folder.toByteArray())
            digest.update(save.name.toByteArray())
            save.sink = Transfer(DigestOutputStream(stream, digest), save.size, save.name)
        }
    }

    // Do not publish a second copy if an identical original is still present.
    private fun finishChat(save: Save, digest: MessageDigest) {
        val key = android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
        val records = activity.getSharedPreferences("saved-chat", Activity.MODE_PRIVATE)
        val previous = records.getString(key, null)
        val exists = previous != null && runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.openFileDescriptor(Uri.parse(previous), "r")?.use { it.statSize == save.size.toLong() } == true
            } else File(previous).length() == save.size.toLong()
        }.getOrDefault(false)
        if (exists) {
            save.uri?.let { require(resolver.delete(it, null, null) == 1) }
            save.legacy?.let { require(it.delete()) }
            save.duplicate = true
            return
        }
        save.legacy?.let { MediaScannerConnection.scanFile(activity, arrayOf(it.path), null, null) }
        if (save.album && Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            require(resolver.update(requireNotNull(save.uri), values, null, null) == 1)
        }
        records.edit().putString(key, save.legacy?.path ?: save.uri.toString()).apply()
    }

    fun save(type: String, data: JSONObject, reply: Reply) {
        val save = active
        when (type) {
            "clipBegin" -> {
                val ext = data.optString("ext")
                val size = data.optInt("size")
                if (active != null || waiting || ext !in setOf("png", "jpg", "gif", "webp", "avif", "bmp") ||
                    size !in 1..32 * 1024 * 1024) return reply(false, "请稍后重试或保存原图")
                val transfer = Save("image.$ext", size, null)
                active = transfer
                write(transfer, reply, false) {
                    val folder = File(activity.cacheDir, "clipboard")
                    folder.mkdirs()
                    folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3600000 }?.forEach { it.delete() }
                    val file = File.createTempFile("image-", ".$ext", folder)
                    transfer.clipboardFile = file
                    transfer.sink = Transfer(file.outputStream(), size, transfer.name)
                }
            }
            "chatSave", "saveBegin" -> {
                val name = data.optString("name")
                val size = data.opt("size") as? Int ?: 0
                if (save != null || waiting || !Transfer.allowed(name, data.optString("mime"), size)) {
                    return reply(false, "文件无效或正在保存")
                }
                if (type == "chatSave" || data.optBoolean("album")) {
                    val audio = data.optBoolean("audio") || name.substringAfterLast('.').lowercase() in
                        setOf("mp3", "m4a", "wav", "aac", "amr", "opus", "flac", "oga")
                    val transfer = Save(name, size, null)
                    if (Build.VERSION.SDK_INT < 29 && activity.checkSelfPermission(writePermission) != PackageManager.PERMISSION_GRANTED) {
                        waiting = true
                        pendingGrant = {
                            waiting = false
                            if (activity.checkSelfPermission(writePermission) == PackageManager.PERMISSION_GRANTED) startChat(transfer, audio, reply)
                            else reply(false, "未授权存储权限，无法保存到手机")
                        }
                        grant.launch(writePermission)
                    } else startChat(transfer, audio, reply)
                    return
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
                    if (type == "saveEnd") {
                        sink.finish()
                        save.digest?.let { finishChat(save, it) }
                        save.clipboardFile?.let { file ->
                            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                            val expected = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension)
                            require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType == expected)
                        }
                    }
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
            var success = runCatching(operation).isSuccess
            handler.post {
                if (active !== save) return@post
                save.busy = false
                if (success && complete) save.clipboardFile?.let { file ->
                    success = runCatching {
                        val uri = FileProvider.getUriForFile(activity, activity.packageName + ".camera", file)
                        activity.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newUri(resolver, "图片原件", uri))
                        Handler(Looper.getMainLooper()).postDelayed({ file.delete() }, 3600000)
                    }.isSuccess
                }
                if (!success) cancel()
                else if (complete) {
                    handler.removeCallbacks(expire)
                    active = null
                }
                reply(success, if (!success) "文件校验或写入失败" else if (save.duplicate) "已保存过该附件" else null)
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
            save.legacy?.delete()
            save.clipboardFile?.delete()
            save.uri?.let { uri ->
                if (save.album) runCatching { resolver.delete(uri, null, null) } else remove(uri)
            }
        }
    }

    fun clear() {
        if (pendingGrant != null) { pendingGrant = null; waiting = false }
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
