package com.me61206

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DecimalFormat
import kotlin.math.max

private const val WHITE = Color.WHITE
private const val BLACK = Color.BLACK
private const val MUTED = WHITE

class MainActivity : Activity() {
    private data class MediaItem(
        val uri: Uri, val mime: String, val bytes: Long, val date: Long,
        val tags: Set<String>, val trashed: Boolean
    )

    private val items = mutableListOf<MediaItem>()
    private val selected = linkedSetOf<Uri>()
    private val filters = linkedSetOf<String>()
    private var sortBySize = true
    private var useAnd = false
    private var columns = 10
    private var selectionMode = false
    private lateinit var root: LinearLayout
    private lateinit var grid: GridLayout
    private lateinit var countLabel: TextView
    private lateinit var actionBar: LinearLayout
    private val categories = listOf("全部", "视频", "图片", "录屏", "截屏", "下载", "删除")

    private var scaleGestureChanged = false
    private lateinit var scaleDetector: ScaleGestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BLACK
        window.navigationBarColor = BLACK
        window.decorView.systemUiVisibility = 0
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BLACK)
            setPadding(5, 2, 5, 0)
        }
        setContentView(root)
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!scaleGestureChanged && (detector.scaleFactor > 1.12f || detector.scaleFactor < 0.89f)) {
                    columns = if (detector.scaleFactor > 1f) 5 else 10
                    scaleGestureChanged = true
                    render()
                }
                return true
            }
        })
        requestMediaAccess()
    }

    private fun requestMediaAccess() {
        val permissions = if (Build.VERSION.SDK_INT >= 33) {
            if (Build.VERSION.SDK_INT >= 34) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val missing = permissions.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100) else loadMedia()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) loadMedia()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 101) loadMedia()
    }

    private fun loadMedia() {
        items.clear()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.IS_TRASHED
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        )
        val queryArgs = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_ADDED} DESC")
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        try {
            contentResolver.query(collection, projection, queryArgs, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val pathCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val trashCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_TRASHED)
                while (cursor.moveToNext()) {
                    val mime = cursor.getString(mimeCol) ?: ""
                    val path = (cursor.getString(pathCol) ?: "").lowercase()
                    val name = (cursor.getString(nameCol) ?: "").lowercase()
                    val tags = mutableSetOf(if (mime.startsWith("video/")) "视频" else "图片")
                    if (path.contains("screenrecord") || path.contains("screen record") || path.contains("录屏")) tags.add("录屏")
                    if (path.contains("screenshot") || path.contains("截屏") || name.contains("screenshot")) tags.add("截屏")
                    if (path.contains("download")) tags.add("下载")
                    val id = cursor.getLong(idCol)
                    items += MediaItem(
                        ContentUris.withAppendedId(collection, id), mime,
                        cursor.getLong(sizeCol), cursor.getLong(dateCol), tags,
                        cursor.getInt(trashCol) == 1
                    )
                }
            }
        } catch (_: Exception) { }
        render()
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()
    private fun label(text: String, size: Float, color: Int = WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }

    private fun render() {
        root.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("MEDIA", 19f, WHITE, true), LinearLayout.LayoutParams(0, dp(34f), 1f))
        val logic = label(if (useAnd) "AND" else "OR", 12f, WHITE, true)
        logic.setOnClickListener { useAnd = !useAnd; render() }
        header.addView(logic, LinearLayout.LayoutParams(0, dp(34f), 1f))
        val sort = label(if (sortBySize) "SIZE" else "DATE", 12f, WHITE, true)
        sort.setOnClickListener { sortBySize = !sortBySize; render() }
        header.addView(sort, LinearLayout.LayoutParams(0, dp(34f), 1f))
        root.addView(header)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        categories.forEach { category ->
            val active = if (filters.isEmpty()) category == "全部" else filters.contains(category)
            val tv = label(category.chunked(1).joinToString("\n"), 11f,
                if (active) BLACK else WHITE, true).apply {
                setPadding(0, dp(3f), 0, dp(3f))
                if (active) setBackgroundColor(WHITE)
                setOnClickListener {
                    if (category == "全部") this@MainActivity.filters.clear()
                    else {
                        this@MainActivity.filters.remove("全部")
                        if (!this@MainActivity.filters.add(category)) this@MainActivity.filters.remove(category)
                    }
                    render()
                }
            }
            tabs.addView(tv, LinearLayout.LayoutParams(0, dp(43f), 1f))
        }
        root.addView(tabs)

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countLabel = label("", 9f, MUTED)
        toolbar.addView(countLabel, LinearLayout.LayoutParams(0, dp(23f), 1f))
        val density = label("${columns}COL", 9f, MUTED)
        density.setOnClickListener { columns = if (columns == 5) 10 else 5; render() }
        toolbar.addView(density, LinearLayout.LayoutParams(dp(48f), dp(23f)))
        val select = label(if (selectionMode) "DONE" else "SELECT", 9f, WHITE)
        select.setOnClickListener { selectionMode = !selectionMode; if (!selectionMode) selected.clear(); render() }
        toolbar.addView(select, LinearLayout.LayoutParams(dp(52f), dp(23f)))
        root.addView(toolbar)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        grid = GridLayout(this).apply {
            columnCount = columns
            setBackgroundColor(BLACK)
            useDefaultMargins = false
        }
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val visible = filteredItems()
        countLabel.text = "${visible.size} ITEMS"
        visible.forEach { item -> addTile(item) }
        actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (selectionMode || selected.isNotEmpty()) {
            actionBar.addView(label("${selected.size} SELECTED", 10f, WHITE),
                LinearLayout.LayoutParams(0, dp(34f), 1f))
            if (filters.contains("删除")) {
                actionBar.addView(actionText("恢复") { requestTrash(false) })
                actionBar.addView(actionText("彻底删除") { requestPermanentDelete() })
            } else {
                actionBar.addView(actionText("分享") { shareSelected() })
                actionBar.addView(actionText("删除") { requestTrash(true) })
            }
            root.addView(actionBar)
        }
    }

    private fun filteredItems(): List<MediaItem> {
        val active = filters.filter { it != "全部" && it != "删除" }.toSet()
        return items.filter { item ->
            if (filters.contains("删除")) item.trashed
            else if (item.trashed) false
            else if (active.isEmpty()) true
            else if (useAnd) active.all { it in item.tags }
            else active.any { it in item.tags }
        }.sortedWith(if (sortBySize) compareByDescending { it.bytes } else compareByDescending { it.date })
    }

    private fun addTile(item: MediaItem) {
        val cell = FrameLayout(this).apply { setBackgroundColor(BLACK) }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF151515.toInt())
            contentDescription = item.mime
            try {
                setImageBitmap(contentResolver.loadThumbnail(item.uri, android.util.Size(240, 426), null))
            } catch (_: Exception) { }
        }
        cell.addView(image, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val size = label(formatSize(item.bytes), 8f, WHITE, true).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            setShadowLayer(2f, 0f, 0f, BLACK)
        }
        cell.addView(size)
        if (selected.contains(item.uri)) {
            cell.setForeground(android.graphics.drawable.ColorDrawable(0x66555555))
        }
        val availableWidth = resources.displayMetrics.widthPixels - dp(10f)
        val tileWidth = availableWidth / columns
        val params = GridLayout.LayoutParams().apply {
            width = tileWidth
            height = (tileWidth * 16f / 9f).toInt()
            setMargins(0, 0, dp(1f), dp(1f))
        }
        grid.addView(cell, params)
        var downTime = 0L
        cell.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> downTime = System.currentTimeMillis()
                MotionEvent.ACTION_UP -> {
                    if (System.currentTimeMillis() - downTime > 450) {
                        selectionMode = true
                        toggleSelected(item.uri)
                        render()
                    } else if (selectionMode) {
                        toggleSelected(item.uri); render()
                    } else openItem(item)
                    view.performClick()
                }
            }
            true
        }
        cell.setOnLongClickListener {
            selectionMode = true
            toggleSelected(item.uri)
            render()
            true
        }
    }

    private fun actionText(text: String, action: () -> Unit): TextView =
        label(text, 11f, WHITE, true).apply {
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener { action() }
        }

    private fun toggleSelected(uri: Uri) {
        if (!selected.add(uri)) selected.remove(uri)
    }

    private fun openItem(item: MediaItem) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(item.uri, item.mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) { }
    }

    private fun shareSelected() {
        val uris = ArrayList(selected)
        if (uris.isEmpty()) return
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "分享媒体"))
    }

    private fun requestTrash(trash: Boolean) {
        val uris = selected.toList()
        if (uris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            val request = MediaStore.createTrashRequest(contentResolver, uris, trash)
            startIntentSenderForResult(request.intentSender, 101, null, 0, 0, 0)
        }
        selected.clear()
    }

    private fun requestPermanentDelete() {
        val uris = selected.toList()
        if (uris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            val request = MediaStore.createDeleteRequest(contentResolver, uris)
            startIntentSenderForResult(request.intentSender, 101, null, 0, 0, 0)
        }
        selected.clear()
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val index = (kotlin.math.ln(bytes.toDouble()) / kotlin.math.ln(1024.0)).toInt().coerceIn(0, 3)
        return "${DecimalFormat("0.#").format(bytes / Math.pow(1024.0, index.toDouble()))} ${units[index]}"
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::root.isInitialized && ev.pointerCount == 2 && ev.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            columns = if (columns == 5) 10 else 5
            render()
        }
        return super.dispatchTouchEvent(ev)
    }
}
