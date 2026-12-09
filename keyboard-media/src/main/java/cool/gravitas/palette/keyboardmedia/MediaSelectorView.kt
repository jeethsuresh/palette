// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.keyboardmedia

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.UserManager
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import cool.gravitas.palette.media.*
import java.util.concurrent.Executors

/** Browses finished assets. Editors and future network providers never run inside the IME. */
class MediaSelectorView(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private var ime: InputMethodService? = null
    private var changed = Runnable { }
    private var generation = 0
    private var query = ""
    private var filter = LibraryFilter.ALL
    private val body = LinearLayout(context).apply { orientation = VERTICAL; visibility = GONE }
    private val prompt = TextView(context)
    private val results = GridLayout(context).apply { columnCount = 4 }
    private val status = TextView(context)
    private val toggle = Button(context)
    var searching = false
        private set

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(241, 242, 233))
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        toggle.text = "Stickers"
        toggle.contentDescription = "Open Palette stickers"
        toggle.setOnClickListener { if (searching) close() else open() }
        row.addView(toggle, LayoutParams(0, dp(48), 1f))
        row.addView(button("Manage") {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                try { context.startActivity(it) } catch (_: Exception) { message("Open Palette from your app list") }
            }
        }, LayoutParams(dp(100), dp(48)))
        addView(row)
        prompt.setTextColor(Color.rgb(33, 53, 39)); prompt.textSize = 14f
        prompt.setPadding(dp(12), dp(4), dp(12), dp(4))
        prompt.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        body.addView(prompt)
        val filters = LinearLayout(context)
        listOf("All" to LibraryFilter.ALL, "Favorites" to LibraryFilter.FAVORITES, "Recent" to LibraryFilter.RECENT).forEach { (title, value) ->
            filters.addView(button(title) { filter = value; refresh() }, LayoutParams(0, dp(44), 1f))
        }
        body.addView(filters)
        status.textSize = 13f; status.setTextColor(Color.rgb(33, 53, 39))
        status.setPadding(dp(12), dp(2), dp(12), dp(2))
        body.addView(status)
        body.addView(ScrollView(context).apply { addView(results) }, LayoutParams(LayoutParams.MATCH_PARENT, dp(136)))
        addView(body)
    }

    fun attach(service: InputMethodService, onSearchChanged: Runnable) { ime = service; changed = onSearchChanged; refreshForEditor() }

    fun refreshForEditor() {
        close()
        val info = ime?.currentInputEditorInfo
        val type = info?.inputType ?: InputType.TYPE_NULL
        val variation = type and InputType.TYPE_MASK_VARIATION
        val password = when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            InputType.TYPE_CLASS_TEXT -> variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            else -> false
        }
        visibility = if (password || type == InputType.TYPE_NULL || !unlocked()) GONE else VISIBLE
    }

    private fun unlocked() = context.getSystemService(UserManager::class.java).isUserUnlocked && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun open() {
        if (!unlocked()) return
        searching = true; query = ""; filter = LibraryFilter.ALL
        toggle.text = "ABC · Close stickers"; toggle.contentDescription = "Close stickers and return to typing"
        body.visibility = VISIBLE
        changed.run(); refresh()
    }

    fun close() {
        generation++
        val wasOpen = searching
        searching = false; query = ""
        toggle.text = "Stickers"; toggle.contentDescription = "Open Palette stickers"
        body.visibility = GONE; results.removeAllViews(); prompt.text = ""; status.text = ""
        if (wasOpen) changed.run()
    }

    fun append(text: String) { query = (query + text).take(80); refresh() }
    fun backspace() { if (query.isNotEmpty()) query = query.substring(0, query.offsetByCodePoints(query.length, -1)); refresh() }

    private fun refresh() {
        if (!searching || !unlocked()) { close(); return }
        val ticket = ++generation
        prompt.text = if (query.isEmpty()) "Search stickers · type below" else "Search stickers: $query"
        val requestedQuery = query; val requestedFilter = filter
        worker.execute {
            try {
                val repository = MediaRepository(context)
                val entries = repository.list().search(PaletteFeatures.stickers.id, requestedQuery, requestedFilter).take(80)
                val images = entries.map { item -> item to BitmapFactory.decodeFile(repository.file(item).path, BitmapFactory.Options().apply { inSampleSize = 4 }) }
                post {
                    if (!searching || ticket != generation || !unlocked()) { images.forEach { it.second?.recycle() }; return@post }
                    results.removeAllViews()
                    status.text = when {
                        !supportsImages() -> "This field cannot insert stickers. Share one from Palette instead."
                        entries.isEmpty() -> "No stickers here yet. Create or import one in Palette."
                        else -> "Tap to insert · hold to favorite"
                    }
                    images.forEach { (item, bitmap) ->
                        results.addView(ImageButton(context).apply {
                            setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_CENTER
                            setPadding(dp(8), dp(5), dp(8), dp(5))
                            setBackgroundColor(Color.TRANSPARENT)
                            contentDescription = "${item.name}${if (item.favorite) ", favorite" else ""}"
                            setOnClickListener { insert(item) }
                            setOnLongClickListener {
                                worker.execute {
                                    try { repository.toggleFavorite(item.id); post { if (searching && ticket == generation) refresh() } }
                                    catch (_: Exception) { post { message("Could not update favorite") } }
                                }; true
                            }
                        }, GridLayout.LayoutParams().apply { width = dp(78); height = dp(66) })
                    }
                }
            } catch (_: Exception) { post { if (ticket == generation) status.text = "Library unavailable. Close and reopen stickers to retry." } }
        }
    }

    private fun supportsImages() = ime?.currentInputEditorInfo?.let {
        MediaDeliveryPolicy.accepts("image/png", EditorInfoCompat.getContentMimeTypes(it).toList())
    } ?: false

    private fun insert(item: MediaItem) {
        val service = ime ?: return
        val info = service.currentInputEditorInfo ?: return
        val connection = service.currentInputConnection ?: return
        if (!searching || !unlocked()) { close(); return }
        if (!supportsImages()) { message("This field cannot insert stickers. Share it from Palette."); return }
        try {
            val repository = MediaRepository(context)
            val current = repository.find(item.id) ?: error("Removed sticker")
            val content = InputContentInfoCompat(repository.uri(current), ClipDescription(current.name, arrayOf(current.mimeType)), null)
            connection.finishComposingText()
            val accepted = InputConnectionCompat.commitContent(connection, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
            if (accepted) {
                worker.execute { try { repository.markUsed(current.id) } catch (_: Exception) { /* Insertion already succeeded. */ } }
                message("Sticker inserted")
            } else message("This app declined the sticker. Share it from Palette instead.")
        } catch (_: Exception) { message("Could not insert this sticker. Open Palette to check it.") }
    }

    private fun message(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    private fun button(title: String, action: () -> Unit) = Button(context).apply { text = title; textSize = 12f; isAllCaps = false; setOnClickListener { action() } }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
