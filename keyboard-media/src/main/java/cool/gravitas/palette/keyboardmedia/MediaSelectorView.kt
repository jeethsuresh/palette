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
import cool.gravitas.palette.playback.ClipPlayer
import cool.gravitas.palette.ui.StudioStyle as S
import java.util.concurrent.Executors

/** Browses finished assets. Editors and future network providers never run inside the IME. */
class MediaSelectorView(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private var ime: InputMethodService? = null
    private var changed = Runnable { }
    private var generation = 0
    private var query = ""
    private var filter = LibraryFilter.ALL
    private var feature = PaletteFeatures.stickers
    private val featureButtons = mutableMapOf<String, Button>()
    private val playButtons = mutableMapOf<String, Pair<String, Button>>()
    private val player = ClipPlayer(context).apply {
        onError = { message(it) }
        onChanged = { refreshPlayback() }
        onStarted = { id -> worker.execute { runCatching { MediaRepository(context).markUsed(id) } } }
    }
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val queryRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE }
    private var keyboardHeight = 0
    var available = false
        private set
    var editingQuery = false
        private set
    private val prompt = TextView(context)
    private val results = GridLayout(context).apply { columnCount = 4 }
    private val status = TextView(context)
    private val filterButtons = mutableMapOf<LibraryFilter, Button>()
    var searching = false
        private set

    init {
        orientation = VERTICAL
        setBackgroundColor(S.paper)
        setPadding(dp(8), dp(6), dp(8), dp(4))
        visibility = GONE
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        PaletteFeatures.installed.forEach { value ->
            val tab = button(value.title) {
                player.stop(); feature = value; query = ""; filter = LibraryFilter.ALL; refresh()
            }.apply { textSize = 11f; setPadding(dp(3), dp(4), dp(3), dp(4)) }
            featureButtons[value.id] = tab; row.addView(tab, LayoutParams(0, dp(44), 1f))
        }
        row.addView(button("Search") { startSearch() }, LayoutParams(dp(68), dp(44)))
        row.addView(button("Manage") {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                it.putExtra("palette_feature", feature.id)
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                try { context.startActivity(it) } catch (_: Exception) { message("Open Palette from your app list") }
            }
        }, LayoutParams(dp(68), dp(44)).apply { marginStart = dp(4) })
        body.addView(row)
        prompt.setTextColor(S.ink); prompt.textSize = 14f
        prompt.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        prompt.setPadding(dp(8), 0, dp(8), 0)
        prompt.setSingleLine(); prompt.ellipsize = android.text.TextUtils.TruncateAt.START
        prompt.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        queryRow.addView(prompt, LayoutParams(0, dp(44), 1f))
        queryRow.addView(button("Done") { finishSearch() }, LayoutParams(dp(76), dp(44)))
        addView(queryRow, LayoutParams(-1, dp(44)))
        val filters = LinearLayout(context)
        listOf("All" to LibraryFilter.ALL, "Favorites" to LibraryFilter.FAVORITES, "Recent" to LibraryFilter.RECENT).forEach { (title, value) ->
            val filterButton = button(title) { filter = value; refresh() }
            filterButtons[value] = filterButton
            filters.addView(filterButton, LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        }
        body.addView(filters, LayoutParams(-1, dp(52)))
        status.textSize = 12f; status.setTextColor(S.muted)
        status.setPadding(dp(12), dp(2), dp(12), dp(2))
        body.addView(status)
        body.addView(ScrollView(context).apply { addView(results, LayoutParams(-1, -2)) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(body, LayoutParams(-1, 0, 1f))
    }

    fun attach(service: InputMethodService, onSearchChanged: Runnable) { ime = service; changed = onSearchChanged; refreshForEditor() }

    fun refreshForEditor() {
        close(); feature = PaletteFeatures.stickers
        val info = ime?.currentInputEditorInfo
        val type = info?.inputType ?: InputType.TYPE_NULL
        val variation = type and InputType.TYPE_MASK_VARIATION
        val password = when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            InputType.TYPE_CLASS_TEXT -> variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            else -> false
        }
        available = !password && type != InputType.TYPE_NULL && unlocked()
        changed.run()
    }

    private fun unlocked() = context.getSystemService(UserManager::class.java).isUserUnlocked && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun toggle() { if (searching) close() else open() }

    private fun open() {
        if (!available || !unlocked()) return
        searching = true; editingQuery = false; query = ""; filter = LibraryFilter.ALL
        visibility = VISIBLE
        updateMode(); changed.run(); refresh()
    }

    fun setKeyboardHeight(height: Int) {
        if (height > 0 && height != keyboardHeight) { keyboardHeight = height; updateMode() }
    }

    private fun startSearch() {
        if (!searching) return
        player.stop(); editingQuery = true
        updateMode(); changed.run(); refresh()
    }

    fun finishSearch() {
        if (!searching || !editingQuery) return
        editingQuery = false
        updateMode(); changed.run(); refresh()
    }

    private fun updateMode() {
        queryRow.visibility = if (editingQuery) VISIBLE else GONE
        body.visibility = if (editingQuery) GONE else VISIBLE
        layoutParams?.let {
            val height = if (editingQuery) dp(54) else keyboardHeight.takeIf { h -> h > 0 } ?: dp(240)
            if (it.height != height) { it.height = height; layoutParams = it }
        }
    }

    fun close() {
        generation++; player.stop(); playButtons.clear()
        val wasOpen = searching
        searching = false; editingQuery = false; query = ""
        visibility = GONE; results.removeAllViews(); prompt.text = ""; status.text = ""
        if (wasOpen) changed.run()
    }

    fun append(text: String) {
        if (!searching) return
        if (!editingQuery) startSearch()
        query = (query + text).take(80); refresh()
    }
    fun backspace() { if (query.isNotEmpty()) query = query.substring(0, query.offsetByCodePoints(query.length, -1)); refresh() }

    private fun refresh() {
        if (!searching || !unlocked()) { close(); return }
        val ticket = ++generation
        filterButtons.forEach { (value, button) -> S.select(button, value == filter) }
        featureButtons.forEach { (id, button) -> S.select(button, id == feature.id) }
        // Remove resolved grid spans before switching between the sticker and sound layouts.
        results.removeAllViews(); playButtons.clear()
        results.columnCount = if (feature.id == "sounds") 1 else 4
        prompt.text = if (query.isEmpty()) "Search ${feature.title.lowercase()} · type below" else "Search ${feature.title.lowercase()}: $query"
        if (editingQuery) return
        val requestedQuery = query; val requestedFilter = filter; val requestedFeature = feature
        worker.execute {
            try {
                val repository = MediaRepository(context)
                val entries = repository.list().search(requestedFeature.id, requestedQuery, requestedFilter).take(80)
                val images = entries.map { item -> item to if (requestedFeature.id == "stickers") BitmapFactory.decodeFile(repository.file(item).path, BitmapFactory.Options().apply { inSampleSize = 4 }) else null }
                post {
                    if (!searching || ticket != generation || !unlocked()) { images.forEach { it.second?.recycle() }; return@post }
                    results.removeAllViews(); playButtons.clear()
                    status.text = when {
                        requestedFeature.id == "sounds" && !supportsMime("audio/wav") -> "This field can’t attach sounds. Play here, or share from Palette."
                        requestedFeature.id == "stickers" && !supportsMime("image/png") -> "This field cannot insert stickers. Share one from Palette instead."
                        entries.isEmpty() -> "No ${requestedFeature.title.lowercase()} here yet. Create or import one in Palette."
                        requestedFeature.id == "sounds" -> "Play previews here · Insert attaches · hold to favorite"
                        else -> if (requestedQuery.isEmpty()) "Tap to insert · hold to favorite" else "“$requestedQuery” · tap to insert"
                    }
                    images.forEachIndexed { index, (item, bitmap) ->
                        if (requestedFeature.id == "sounds") {
                            results.addView(soundCard(item, repository, index), GridLayout.LayoutParams().apply { width = -1; height = dp(78); setMargins(dp(2), dp(3), dp(2), dp(3)) })
                            return@forEachIndexed
                        }
                        results.addView(ImageButton(context).apply {
                            setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_CENTER
                            setPadding(dp(8), dp(5), dp(8), dp(5))
                            background = S.ripple(context, S.tiles[index % S.tiles.size], 18)
                            contentDescription = "${item.name}${if (item.favorite) ", favorite" else ""}"
                            setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); insert(item) }
                            setOnLongClickListener {
                                worker.execute {
                                    try { repository.toggleFavorite(item.id); post { if (searching && ticket == generation) refresh() } }
                                    catch (_: Exception) { post { message("Could not update favorite") } }
                                }; true
                            }
                        }, cell())
                    }
                    if (requestedFeature.id == "stickers") repeat((4 - images.size % 4) % 4) { results.addView(Space(context), cell()) }
                }
            } catch (_: Exception) { post { if (ticket == generation) status.text = "Library unavailable. Close and reopen stickers to retry." } }
        }
    }

    private fun soundCard(item: MediaItem, repository: MediaRepository, index: Int): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = S.ripple(context, S.tiles[index % S.tiles.size], 18)
            setPadding(dp(8), dp(4), dp(6), dp(4)); contentDescription = "Sound ${item.name}"
            setOnLongClickListener { worker.execute { runCatching { repository.toggleFavorite(item.id) }; post { if (searching) refresh() } }; true }
        }
        row.addView(S.label(context, (if (item.favorite) "★ " else "") + item.name, 13f, bold = true).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LayoutParams(0, -2, 1f))
        val play = button("Play") {
            if (searching && unlocked()) player.toggle(item.id, repository.file(item)) else close()
        }.apply { contentDescription = "Play sound ${item.name}" }
        playButtons[item.id] = item.name to play
        row.addView(play, LayoutParams(dp(64), dp(44)))
        row.addView(button("Insert") { insert(item) }.apply {
            contentDescription = "Insert sound ${item.name}"; isEnabled = supportsMime(item.mimeType)
        }, LayoutParams(dp(64), dp(44)).apply { marginStart = dp(4) })
        refreshPlayback(); return row
    }
    private fun refreshPlayback() {
        playButtons.forEach { (id, pair) ->
            val active = player.activeKey == id; pair.second.isActivated = active && player.isPlaying; pair.second.text = if (active) "Stop" else "Play"
            pair.second.contentDescription = "${if (active) "Stop" else "Play"} sound ${pair.first}"
        }
    }
    override fun onDetachedFromWindow() { player.stop(); super.onDetachedFromWindow() }

    private fun supportsMime(mime: String) = ime?.currentInputEditorInfo?.let {
        MediaDeliveryPolicy.accepts(mime, EditorInfoCompat.getContentMimeTypes(it).toList())
    } ?: false

    private fun insert(item: MediaItem) {
        val service = ime ?: return
        val info = service.currentInputEditorInfo ?: return
        val connection = service.currentInputConnection ?: return
        if (!searching || !unlocked()) { close(); return }
        if (!supportsMime(item.mimeType)) { message("This field cannot attach this ${if (item.featureId == "sounds") "sound" else "sticker"}. Share it from Palette."); return }
        player.stop()
        try {
            val repository = MediaRepository(context)
            val current = repository.find(item.id) ?: error("Removed sticker")
            val content = InputContentInfoCompat(repository.uri(current), ClipDescription(current.name, arrayOf(current.mimeType)), null)
            connection.finishComposingText()
            val accepted = InputConnectionCompat.commitContent(connection, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
            if (accepted) {
                worker.execute { try { repository.markUsed(current.id) } catch (_: Exception) { /* Insertion already succeeded. */ } }
                message(if (item.featureId == "sounds") "Sound attached" else "Sticker inserted")
            } else message("This app declined the attachment. Share it from Palette instead.")
        } catch (_: Exception) { message("Could not attach this item. Open Palette to check it.") }
    }

    private fun message(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    private fun cell() = GridLayout.LayoutParams().apply { width = 0; height = dp(74); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(3), dp(3), dp(3), dp(3)) }
    private fun button(title: String, action: () -> Unit) = S.button(context, title, action = action).apply { textSize = 12f; setPadding(dp(8), dp(6), dp(8), dp(6)) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object { private val worker = Executors.newSingleThreadExecutor() }
}
