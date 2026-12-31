package com.lxq.yunmenhu

import android.Manifest.permission.*
import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only checked content URIs leave this private activity, and only on Send. */
class ChatAlbumActivity : ComponentActivity() {
    private data class Media(val uri: Uri, val video: Boolean, val duration: Long = 0, val folder: String = "", val bytes: Long = -1)
    private val chat by lazy { intent.getBooleanExtra("chat", true) }
    private val limit by lazy { intent.getIntExtra("limit", 9).coerceIn(1, 9) }
    private val types by lazy { intent.getStringArrayExtra("types")?.toSet().orEmpty() }
    private fun allows(kind: String) = types.isEmpty() || types.any { it.startsWith("$kind/") }
    private fun accepts(mime: String) = (mime.startsWith("image/") || mime.startsWith("video/")) &&
        (types.isEmpty() || mime in types || mime.substringBefore('/') + "/*" in types)
    private val selected = linkedMapOf<Uri, Media>()
    private val library = mutableListOf<Media>()
    private var visible = listOf<Media>()
    private var folder = "最近项目"
    private val io = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<Uri, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount
    }
    private val dark by lazy {
        intent.getBooleanExtra("dark", resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    }
    private val ink get() = if (dark) 0xe6ffffff.toInt() else 0xe6000000.toInt()
    private val surface by lazy { GlassPalette.surface(this, if (dark) 0xff1b1d21.toInt() else 0xfff1f3f7.toInt()) }
    private val accent by lazy { GlassPalette.accent(this) }
    private val onAccent get() = Color.WHITE
    private val scrim get() = if (dark) 0x85000000.toInt() else 0x47000000
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun label(value: String, size: Int = 15, action: (() -> Unit)? = null) = TextView(this).apply {
        text = value; textSize = size.toFloat(); gravity = Gravity.CENTER; setTextColor(ink)
        if (action != null) {
            isFocusable = true; setOnClickListener { action() }
            setBackgroundResource(android.R.drawable.list_selector_background)
        }
    }
    private lateinit var sheet: LinearLayout
    private lateinit var grid: AlbumGridView
    private lateinit var title: TextView
    private lateinit var notice: TextView
    private lateinit var send: TextView
    private lateinit var fileSize: TextView
    private lateinit var mode: LinearLayout
    private lateinit var byType: CheckBox
    private lateinit var merge: CheckBox
    private lateinit var preview: TextView
    private lateinit var add: ImageButton
    private lateinit var stage: FrameLayout
    private var playing: VideoView? = null
    private var focus: Media? = null
    private var expanded = false
    private var previewList = listOf<Media>()
    private var generation = 0
    private val permissions get() = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
        else -> arrayOf(READ_EXTERNAL_STORAGE)
    }.filter { permission ->
        (permission != READ_MEDIA_IMAGES || allows("image")) && (permission != READ_MEDIA_VIDEO || allows("video"))
    }.toTypedArray()
    private val grant = registerForActivityResult(RequestMultiplePermissions()) { refresh() }
    private val system = registerForActivityResult(PickMultipleVisualMedia(9)) { uris ->
        io.execute {
            val additions = uris.distinct().mapNotNull { uri ->
                if (uri.scheme != "content" || uri.authority?.substringAfterLast('@') == "$packageName.camera") return@mapNotNull null
                val type = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
                if (!accepts(type)) null
                else Media(uri, type.startsWith("video/"), bytes = fileSize(uri))
            }
            runOnUiThread {
                if (isDestroyed || isFinishing || additions.isEmpty()) return@runOnUiThread
                val known = library.associateBy { it.uri }
                val picked = additions.map { item ->
                    // 系统选择器可能用另一个 URI 返回本机相册里已有的文件。只复用已获授权的本地条目。
                    val parts = item.uri.pathSegments
                    val id = item.uri.lastPathSegment?.toLongOrNull()
                    val local = item.uri.authority == MediaStore.AUTHORITY && parts.size == 5 &&
                        parts[0] == "picker" && parts[2] == "com.android.providers.media.photopicker" && parts[3] == "media"
                    val collection = if (item.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val match = if (local && id != null) known[ContentUris.withAppendedId(collection, id)] else null
                    known[item.uri] ?: match?.takeIf { it.bytes == item.bytes } ?: item
                }.distinctBy { it.uri }
                library.addAll(0, picked.filterNot { it.uri in known })
                for (item in picked) if (!selected.containsKey(item.uri) && !toggle(item)) break
                chooseFolder("最近项目")
            }
        }
    }
    private fun fileSize(uri: Uri): Long {
        val size = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
        }.getOrNull()
        if (size != null && size > 0) return size
        return runCatching { contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1
    }
    private fun pickIcon(icon: Int, hint: String, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon); contentDescription = hint; setColorFilter(ink)
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { action() }
    }
    private fun option(caption: String) = CheckBox(this).apply {
        text = caption; textSize = 14f; setTextColor(ink); minHeight = dp(48)
        setButtonDrawable(null as android.graphics.drawable.Drawable?)
        compoundDrawablePadding = dp(6)
        val circle = shape(Color.TRANSPARENT, 12).apply {
            setSize(dp(19), dp(19)); setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 150))
        }
        val checked = android.graphics.drawable.LayerDrawable(arrayOf(shape(accent, 12), getDrawable(R.drawable.album_checked)!!.apply { setTint(onAccent) }))
        fun redraw() {
            val indicator = if (isChecked) checked else circle
            indicator.setBounds(0, 0, dp(19), dp(19))
            setCompoundDrawablesRelative(indicator, null, null, null)
        }
        redraw()
        setOnCheckedChangeListener { _, _ -> redraw(); if (::send.isInitialized) update() }
    }
    private fun pickMore() {
        runCatching { system.launch(PickVisualMediaRequest(when {
            !allows("video") -> PickVisualMedia.ImageOnly
            !allows("image") -> PickVisualMedia.VideoOnly
            else -> PickVisualMedia.ImageAndVideo
        })) }
            .onFailure { toast("无法打开系统相册，请在设置中允许照片和视频权限") }
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        if (dark) setTheme(R.style.ChatAlbumDark)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val root = FrameLayout(this).apply { setBackgroundColor(scrim) }
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = !dark
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom); insets
        }
        root.setOnClickListener { back() }
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; clipToOutline = true
            background = GlassPalette.wash(this@ChatAlbumActivity, surface).apply { cornerRadii = FloatArray(8) { if (it < 4) dp(28).toFloat() else 0f } }
        }
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM))
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(pickIcon(R.drawable.album_close, "关闭") { if (focus != null) closePreview() else finish() }, dp(48), -1)
        header.addView(Space(this), dp(48), -1)
        title = label("最近项目 ▾", 17) { if (focus == null) folders() }.apply { isSingleLine = true; paint.isFakeBoldText = true }
        header.addView(title, LinearLayout.LayoutParams(0, -1, 1f))
        add = pickIcon(R.drawable.album_add, "添加") { pickMore() }
        header.addView(add, dp(48), -1)
        header.addView(pickIcon(R.drawable.album_expand, "全屏") {
            expanded = !expanded; resize()
        }.apply { tag = "expand" }, dp(48), -1)
        sheet.addView(header, -1, dp(54))
        stage = FrameLayout(this)
        grid = AlbumGridView().apply {
            numColumns = 4; horizontalSpacing = dp(2); verticalSpacing = dp(2); isVerticalScrollBarEnabled = false
            adapter = Tiles()
        }
        stage.addView(grid)
        notice = label("正在读取相册…", 16).apply { setLineSpacing(0f, 1.5f) }
        stage.addView(notice)
        sheet.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        mode = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        merge = option("发送后合并展示").apply { isChecked = getPreferences(MODE_PRIVATE).getBoolean("stackMedia", false) }
        byType = option("按类型分组")
        mode.addView(merge)
        mode.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        mode.addView(byType)
        sheet.addView(mode, -1, -2)
        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(12), 0) }
        preview = label("预览", 16) { if (focus == null) show(selected.values.toList(), 0) else closePreview() }
        footer.addView(preview, dp(70), -1)
        fileSize = label("原文件", 13)
        footer.addView(fileSize, LinearLayout.LayoutParams(0, -1, 1f))
        send = label("发送", 15) { finishSelection() }.apply {
            setTextColor(onAccent); paint.isFakeBoldText = true
            background = RippleDrawable(ColorStateList.valueOf(0x33ffffff), shape(accent, 999), null)
        }
        footer.addView(send, dp(82), dp(48))
        sheet.addView(footer, -1, dp(62))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { back() }
        update(); resize()
        if (permissions.none { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) grant.launch(permissions)
        else refresh()
    }

    private fun resize() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        sheet.layoutParams = sheet.layoutParams.apply {
            height = if (expanded || landscape || focus != null) -1 else (resources.displayMetrics.heightPixels * .76).roundToInt()
        }
        val full = expanded || landscape || focus != null
        sheet.background = GlassPalette.wash(this@ChatAlbumActivity, surface).apply {
            if (!full) cornerRadii = FloatArray(8) { if (it < 4) dp(28).toFloat() else 0f }
        }
        (sheet.parent as View).setBackgroundColor(if (full) surface else scrim)
        WindowCompat.getInsetsController(window, sheet).isAppearanceLightStatusBars = full && !dark
        sheet.findViewWithTag<ImageButton>("expand").apply {
            visibility = if (landscape || focus != null) View.INVISIBLE else View.VISIBLE
            contentDescription = if (expanded) "收起" else "全屏"
            setImageResource(if (expanded) R.drawable.album_shrink else R.drawable.album_expand)
        }
        add.visibility = if (focus == null) View.VISIBLE else View.INVISIBLE
        grid.numColumns = (resources.configuration.screenWidthDp / 110).coerceIn(4, 9)
    }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); resize() }
    private fun back() {
        when {
            focus != null -> closePreview()
            expanded && resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE -> {
                expanded = false
                resize()
            }
            else -> finish()
        }
    }
    private fun refresh() {
        val stamp = ++generation
        val allowed = permissions.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!allowed) {
            notice.setText(R.string.album_denied)
            return
        }
        io.execute {
            val media = runCatching { query() }.getOrNull()
            runOnUiThread {
                if (isDestroyed || stamp != generation) return@runOnUiThread
                if (media == null) { notice.text = "暂时无法读取相册，请点「添加」"; return@runOnUiThread }
                val known = library.mapTo(hashSetOf()) { it.uri }
                library.addAll(media.filter { known.add(it.uri) })
                chooseFolder(folder)
            }
        }
    }
    private fun query(): List<Media> = buildList {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val rows = mutableListOf<Pair<Long, Media>>()
        for (uri in listOf(images, videos)) {
            val video = uri == videos
            if (!allows(if (video) "video" else "image")) continue
            val columns = if (video) arrayOf("_id", "date_added", "bucket_display_name", "_size", "duration")
                else arrayOf("_id", "date_added", "bucket_display_name", "_size")
            try {
                val restrict = types.isNotEmpty() && types.none { it.endsWith("/*") }
                val condition = if (restrict) "_size > 0 AND mime_type IN (" + types.joinToString { "?" } + ")" else "_size > 0"
                contentResolver.query(uri, columns, condition, if (restrict) types.toTypedArray() else null, "date_added DESC")?.use { cursor ->
                    while (cursor.moveToNext()) {
                        if (Thread.interrupted()) return@buildList
                        val entry = Media(ContentUris.withAppendedId(uri, cursor.getLong(0)), video,
                            if (video) cursor.getLong(4) else 0, cursor.getString(2).orEmpty(), cursor.getLong(3))
                        rows.add(cursor.getLong(1) to entry)
                    }
                }
            } catch (_: SecurityException) { /* 系统允许只授予一种媒体权限。 */ }
        }
        rows.sortByDescending { it.first }
        rows.mapTo(this) { it.second }
    }
    private fun folders() {
        val options = (listOfNotNull("最近项目", "全部视频".takeIf { allows("video") }, "全部图片".takeIf { allows("image") }) + library.map { it.folder }.filter { it.isNotBlank() }).distinct()
        val dialog = android.app.Dialog(this, if (dark) R.style.PortalDialogDark else R.style.PortalDialogLight)
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        options.forEach { name ->
            rows.addView(TextView(this).apply {
                text = name
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                isSelected = name == folder
                setPadding(dp(16), dp(12), dp(16), dp(12))
                minHeight = dp(48)
                setTextColor(if (isSelected) onAccent else ink)
                background = RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                    shape(if (isSelected) accent else Color.TRANSPARENT, 18), null)
                setOnClickListener { dialog.dismiss(); chooseFolder(name) }
            }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setTitle("选择文件夹")
        dialog.setContentView(ScrollView(this).apply { addView(rows) })
        dialog.window?.setBackgroundDrawable(GlassPalette.wash(this, GlassPalette.card(this, dark)).apply {
            cornerRadius = dp(24).toFloat()
        })
        dialog.show()
        dialog.window?.setLayout(minOf(dp(400), resources.displayMetrics.widthPixels - dp(32)),
            ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    private fun chooseFolder(name: String) {
        if (::grid.isInitialized) grid.stopDragSelect()
        folder = name
        visible = when (name) {
            "最近项目" -> library.toList()
            "全部视频" -> library.filter { it.video }
            "全部图片" -> library.filterNot { it.video }
            else -> library.filter { it.folder == name }
        }
        if (focus == null) title.text = getString(R.string.album_title, name)
        notice.setText(R.string.album_empty)
        notice.isVisible = visible.isEmpty() && focus == null
        grid.setSelection(0); update(reloadAdapter = true)
    }
    private fun update(reloadAdapter: Boolean = false) {
        val n = selected.size
        val photos = selected.values.count { !it.video }
        mode.isVisible = chat && n >= 2
        byType.isVisible = merge.isChecked && photos in 1 until n
        fileSize.text = if (n == 0) (if (limit == 1) "请选择一项" else "长按或横滑可多选") else {
            val total = if (selected.values.any { it.bytes <= 0 }) "大小未知"
                else android.text.format.Formatter.formatShortFileSize(this, selected.values.sumOf { it.bytes })
            "原文件($total)"
        }
        send.text = (if (chat) "发送" else "完成") + (if (n == 0) "" else " ($n)")
        send.isEnabled = n > 0; send.alpha = if (n > 0) 1f else .36f
        preview.text = if (focus != null) "返回" else if (n > 0) "预览($n)" else "预览"
        preview.isEnabled = n > 0 || focus != null; preview.alpha = if (preview.isEnabled) 1f else .4f
        if (reloadAdapter) (grid.adapter as Tiles).notifyDataSetChanged()
        else refreshVisibleSelection()
    }
    private fun refreshVisibleSelection() {
        for (i in 0 until grid.childCount) {
            val tile = grid.getChildAt(i) as? Tile ?: continue
            val item = visible.getOrNull(tile.boundPosition) ?: continue
            tile.bindSelection(item)
        }
    }
    private fun toggle(item: Media): Boolean {
        if (selected.remove(item.uri) == null) {
            if (limit == 1) selected.clear()
            if (selected.size >= limit) { toast("一次最多选择 $limit 项"); return false }
            selected[item.uri] = item
        }
        update(); return true
    }
    private fun finishSelection() {
        if (selected.isEmpty()) return
        val clips = ClipData.newRawUri("已选媒体", selected.keys.first())
        selected.keys.drop(1).forEach { clips.addItem(ClipData.Item(it)) }
        if (mode.isVisible) getPreferences(MODE_PRIVATE).edit { putBoolean("stackMedia", merge.isChecked) }
        setResult(RESULT_OK, Intent().apply {
            clipData = clips
            // 系统选择器的授权随当前 Activity 结束，交给接收 ClipData 的聊天页继续读取。
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("original", true)
            putExtra("merge", merge.isChecked)
            putExtra("byType", byType.isVisible && byType.isChecked)
        })
        finish()
    }
    private fun check(parent: FrameLayout, item: Media) {
        val order = label("", 16).apply {
            setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, Color.BLACK)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        parent.addView(order, FrameLayout.LayoutParams(dp(34), dp(38), Gravity.TOP or Gravity.START))
        val badge = ImageView(this).apply { setColorFilter(onAccent) }
        parent.addView(FrameLayout(this).apply {
            fun bind() {
                val n = selected.keys.indexOf(item.uri) + 1
                order.text = if (n > 0) "$n" else ""
                contentDescription = if (n > 0) "取消选择第 $n 项" else "选择${if (item.video) "视频" else "图片"}"
                badge.background = if (n > 0) shape(accent, 14) else shape(0x33000000, 14).apply { setStroke(dp(1), Color.WHITE) }
                badge.setImageResource(if (n > 0) R.drawable.album_checked else 0)
            }
            bind()
            addView(badge, FrameLayout.LayoutParams(dp(23), dp(23), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8); marginEnd = dp(8)
            })
            isFocusable = true; setOnClickListener { toggle(item); bind() }
        }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END))
    }
    private class Load(var future: Future<*>? = null)
    private fun load(image: ImageView, item: Media, full: Boolean) {
        val size = if (full) 1920 else 320
        image.setImageDrawable(null)
        (image.tag as? Load)?.future?.cancel(false)
        val request = Load()
        image.tag = request
        if (!full) cache.get(item.uri)?.let { image.setImageBitmap(it); return }
        request.future = io.submit {
            val bitmap = runCatching {
                if (Build.VERSION.SDK_INT >= 29 && !full) contentResolver.loadThumbnail(item.uri, Size(size, size), null)
                else if (item.video) {
                    val retriever = MediaMetadataRetriever()
                    try { retriever.setDataSource(this, item.uri); retriever.frameAtTime }
                    finally { retriever.release() }
                } else if (Build.VERSION.SDK_INT >= 28) {
                    android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(contentResolver, item.uri)) { decoder, info, _ ->
                        decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / size))
                    }
                } else {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    opts.inJustDecodeBounds = false
                    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > size * 2)
                        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
                    contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                }
            }.getOrNull()
            if (bitmap != null && !full) cache.put(item.uri, bitmap)
            runOnUiThread {
                if (!isDestroyed && image.tag === request) {
                    if (bitmap != null) image.setImageBitmap(bitmap) else image.setImageResource(android.R.drawable.ic_menu_report_image)
                }
            }
        }
    }
    /** 支持横滑或长按拖拽多选（双向可反悔区间 + 边缘自动滚动），不干扰正常竖向浏览与点按预览。 */
    private inner class AlbumGridView : GridView(this@ChatAlbumActivity) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val edgeZone = dp(60).toFloat()
        private val maxScrollStep = dp(18)
        private val minScrollStep = dp(3)
        private val gapNudge = dp(4)
        private var activePointerId = MotionEvent.INVALID_POINTER_ID
        private var downX = 0f
        private var downY = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var downPos = AdapterView.INVALID_POSITION
        private var gestureDecided = false
        private var dragSelecting = false
        private var anchorPos = AdapterView.INVALID_POSITION
        private var lastDragPos = AdapterView.INVALID_POSITION
        private var selectingMode = true
        private var limitNotified = false
        private var baseSelection = linkedMapOf<Uri, Media>()
        private var autoScrollSpeed = 0
        private var autoScrollScheduled = false

        private val longPressTask = Runnable {
            if (!gestureDecided && !dragSelecting && downPos in visible.indices && focus == null) {
                gestureDecided = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                beginDragSelect(downPos)
            }
        }

        private val autoScrollTask = object : Runnable {
            override fun run() {
                autoScrollScheduled = false
                if (!dragSelecting || autoScrollSpeed == 0) return
                scrollListBy(autoScrollSpeed)
                val pos = positionAt(lastX, lastY)
                if (pos != AdapterView.INVALID_POSITION) applyDragTo(pos)
                scheduleAutoScroll()
            }
        }

        private fun scheduleAutoScroll() {
            if (!dragSelecting || autoScrollSpeed == 0 || autoScrollScheduled) return
            autoScrollScheduled = true
            postOnAnimation(autoScrollTask)
        }

        private fun stopAutoScroll() {
            autoScrollSpeed = 0
            if (autoScrollScheduled) {
                removeCallbacks(autoScrollTask)
                autoScrollScheduled = false
            }
        }

        fun stopDragSelect() {
            removeCallbacks(longPressTask)
            stopAutoScroll()
            if (dragSelecting) {
                dragSelecting = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            activePointerId = MotionEvent.INVALID_POINTER_ID
            downPos = AdapterView.INVALID_POSITION
            anchorPos = AdapterView.INVALID_POSITION
            lastDragPos = AdapterView.INVALID_POSITION
            gestureDecided = false
        }

        private fun positionAt(x: Float, y: Float): Int {
            if (width <= 0 || height <= 0) return AdapterView.INVALID_POSITION
            val minX = paddingLeft
            val maxX = (width - paddingRight - 1).coerceAtLeast(minX)
            val minY = paddingTop
            val maxY = (height - paddingBottom - 1).coerceAtLeast(minY)
            val cx = x.roundToInt().coerceIn(minX, maxX)
            val cy = y.roundToInt().coerceIn(minY, maxY)
            var pos = pointToPosition(cx, cy)
            if (pos != AdapterView.INVALID_POSITION) return pos
            val probes = arrayOf(
                (cx + gapNudge).coerceIn(minX, maxX) to cy,
                (cx - gapNudge).coerceIn(minX, maxX) to cy,
                cx to (cy + gapNudge).coerceIn(minY, maxY),
                cx to (cy - gapNudge).coerceIn(minY, maxY)
            )
            for ((px, py) in probes) {
                pos = pointToPosition(px, py)
                if (pos != AdapterView.INVALID_POSITION) return pos
            }
            return AdapterView.INVALID_POSITION
        }

        private fun beginDragSelect(startPos: Int) {
            if (startPos !in visible.indices) return
            dragSelecting = true
            anchorPos = startPos
            lastDragPos = AdapterView.INVALID_POSITION
            limitNotified = false
            baseSelection = LinkedHashMap(selected)
            selectingMode = !baseSelection.containsKey(visible[startPos].uri)
            parent?.requestDisallowInterceptTouchEvent(true)
            applyDragTo(startPos)
        }

        private fun applyDragTo(targetPos: Int) {
            if (targetPos !in visible.indices || targetPos == lastDragPos || anchorPos !in visible.indices) return
            val prevPos = lastDragPos
            lastDragPos = targetPos
            selected.clear()
            selected.putAll(baseSelection)
            val range = if (targetPos >= anchorPos) anchorPos..targetPos else anchorPos downTo targetPos
            for (i in range) {
                val item = visible[i]
                if (selectingMode) {
                    if (!selected.containsKey(item.uri)) {
                        if (selected.size < limit) {
                            selected[item.uri] = item
                        } else if (!limitNotified) {
                            limitNotified = true
                            toast("一次最多选择 $limit 项")
                        }
                    }
                } else {
                    selected.remove(item.uri)
                }
            }
            update(reloadAdapter = false)
            if (prevPos != AdapterView.INVALID_POSITION) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }

        private fun updateEdgeAutoScroll(y: Float) {
            autoScrollSpeed = when {
                !dragSelecting || height <= 0 -> 0
                y < edgeZone -> {
                    val ratio = ((edgeZone - y) / edgeZone).coerceIn(0f, 1f)
                    -(ratio * maxScrollStep).roundToInt().coerceAtLeast(minScrollStep)
                }
                y > height - edgeZone -> {
                    val ratio = ((y - (height - edgeZone)) / edgeZone).coerceIn(0f, 1f)
                    (ratio * maxScrollStep).roundToInt().coerceAtLeast(minScrollStep)
                }
                else -> 0
            }
            if (autoScrollSpeed != 0) scheduleAutoScroll() else stopAutoScroll()
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (focus != null || visible.isEmpty()) return super.onInterceptTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopDragSelect()
                    activePointerId = ev.getPointerId(0)
                    downX = ev.x; downY = ev.y
                    lastX = ev.x; lastY = ev.y
                    downPos = positionAt(ev.x, ev.y)
                    if (downPos != AdapterView.INVALID_POSITION) {
                        postDelayed(longPressTask, 260L)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    removeCallbacks(longPressTask)
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx < 0) return super.onInterceptTouchEvent(ev)
                    val x = ev.getX(idx)
                    val y = ev.getY(idx)
                    lastX = x; lastY = y
                    if (dragSelecting) {
                        val pos = positionAt(x, y)
                        if (pos != AdapterView.INVALID_POSITION) applyDragTo(pos)
                        updateEdgeAutoScroll(y)
                        return true
                    }
                    if (!gestureDecided) {
                        val dx = abs(x - downX)
                        val dy = abs(y - downY)
                        if (dx > touchSlop || dy > touchSlop) {
                            removeCallbacks(longPressTask)
                            if (downPos != AdapterView.INVALID_POSITION && dx > touchSlop && dx > dy * 1.15f) {
                                gestureDecided = true
                                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                beginDragSelect(downPos)
                                val pos = positionAt(x, y)
                                if (pos != AdapterView.INVALID_POSITION) applyDragTo(pos)
                                updateEdgeAutoScroll(y)
                                return true
                            } else if (dy > touchSlop) {
                                gestureDecided = true
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDrag = dragSelecting
                    stopDragSelect()
                    if (wasDrag) return true
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (!dragSelecting) return super.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val idx = ev.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        lastX = ev.getX(idx)
                        lastY = ev.getY(idx)
                        val pos = positionAt(lastX, lastY)
                        if (pos != AdapterView.INVALID_POSITION) applyDragTo(pos)
                        updateEdgeAutoScroll(lastY)
                    }
                    return true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (ev.getPointerId(ev.actionIndex) == activePointerId) {
                        stopDragSelect()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopDragSelect()
                    return true
                }
            }
            return true
        }

        override fun onDetachedFromWindow() {
            stopDragSelect()
            super.onDetachedFromWindow()
        }
    }

    // GridView 会预先测量第一格，再利用其 LayoutParams 把它挂到可点击的视图树。
    // 复用子视图避免滑动多选与勾选时反复删建视图导致缩略图闪烁。
    private inner class Tile : FrameLayout(this@ChatAlbumActivity) {
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val videoLabel = label("", 12).apply {
            setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, Color.BLACK)
            isVisible = false
        }
        private val orderLabel = label("", 16).apply {
            setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, Color.BLACK)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val badge = ImageView(context).apply { setColorFilter(onAccent) }
        private val checkHit = FrameLayout(context).apply {
            addView(badge, LayoutParams(dp(23), dp(23), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8); marginEnd = dp(8)
            })
            isFocusable = true
            setOnClickListener { visible.getOrNull(boundPosition)?.let { toggle(it) } }
        }
        var boundPosition = -1
        private var boundUri: Uri? = null
        private var lastChecked: Boolean? = null

        init {
            layoutParams = AbsListView.LayoutParams(-1, -2)
            setBackgroundColor(GlassPalette.control(context, dark))
            addView(image, LayoutParams(-1, -1))
            addView(videoLabel, LayoutParams(dp(64), dp(28), Gravity.BOTTOM or Gravity.START))
            addView(orderLabel, LayoutParams(dp(34), dp(38), Gravity.TOP or Gravity.START))
            addView(checkHit, LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END))
            image.setOnClickListener {
                if (boundPosition in visible.indices) show(visible, boundPosition)
            }
        }

        fun bindMedia(position: Int, item: Media) {
            boundPosition = position
            if (boundUri != item.uri) {
                boundUri = item.uri
                load(image, item, false)
            }
            image.contentDescription = "预览${if (item.video) "视频" else "图片"} ${position + 1}"
            if (item.video) {
                val s = item.duration / 1000
                videoLabel.text = if (s == 0L) "▶ 视频" else "▶ %d:%02d".format(s / 60, s % 60)
                videoLabel.isVisible = true
            } else {
                videoLabel.isVisible = false
            }
            bindSelection(item)
        }

        fun bindSelection(item: Media) {
            val n = selected.keys.indexOf(item.uri) + 1
            val checked = n > 0
            orderLabel.text = if (checked) "$n" else ""
            checkHit.contentDescription = if (checked) "取消选择第 $n 项" else "选择${if (item.video) "视频" else "图片"}"
            if (lastChecked != checked) {
                lastChecked = checked
                image.foreground = if (checked) 0x66000000.toDrawable() else null
                badge.background = if (checked) shape(accent, 14) else shape(0x33000000, 14).apply { setStroke(dp(1), Color.WHITE) }
                badge.setImageResource(if (checked) R.drawable.album_checked else 0)
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY))
        }
    }

    private inner class Tiles : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tile = convertView as? Tile ?: Tile()
            tile.bindMedia(position, getItem(position))
            return tile
        }
    }
    private fun closePreview() {
        playing?.stopPlayback(); playing = null; focus = null; previewList = emptyList()
        while (stage.childCount > 2) stage.removeViewAt(2)
        grid.isVisible = true; add.isVisible = true; title.text = getString(R.string.album_title, folder)
        notice.isVisible = visible.isEmpty(); resize(); update()
    }
    private fun show(items: List<Media>, index: Int) {
        if (index !in items.indices) return
        if (::grid.isInitialized) grid.stopDragSelect()
        closePreview()
        val item = items[index]; focus = item; previewList = items
        grid.isVisible = false; notice.isVisible = false; add.isVisible = false
        title.text = getString(R.string.album_position, index + 1, items.size)
        val swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val distance = e2.x - e1.x
                if (kotlin.math.abs(distance) < dp(44) || kotlin.math.abs(distance) < kotlin.math.abs(e2.y - e1.y)) return false
                show(items, index + if (distance < 0) 1 else -1)
                return true
            }
        })
        val canvas = object : FrameLayout(this) {
            // 画布只响应滑动，读屏用户可以直接使用上一项、下一项按钮。
            @android.annotation.SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(event: MotionEvent) = swipe.onTouchEvent(event)
        }.apply { setBackgroundColor(Color.BLACK) }
        stage.addView(canvas)
        if (item.video) {
            playing = VideoView(this).apply {
                canvas.addView(this, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
                setMediaController(MediaController(this@ChatAlbumActivity))
                setOnErrorListener { _, _, _ -> toast("无法预览这个视频"); true }
                setVideoURI(item.uri); start()
            }
        } else {
            val photo = ImageView(this); canvas.addView(photo); load(photo, item, true)
        }
        check(canvas, item)
        for (step in listOf(-1, 1)) if (index + step in items.indices) {
            val arrow = label(if (step < 0) "‹" else "›", 30) { show(previewList, index + step) }.apply {
                setTextColor(Color.WHITE); background = shape(0x66000000, 24)
                contentDescription = if (step < 0) "上一项" else "下一项"
            }
            canvas.addView(arrow, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER_VERTICAL or if (step < 0) Gravity.START else Gravity.END))
        }
        resize(); update()
    }
    override fun onDestroy() {
        if (::grid.isInitialized) grid.stopDragSelect()
        playing?.stopPlayback(); io.shutdownNow(); cache.evictAll(); super.onDestroy()
    }
}
