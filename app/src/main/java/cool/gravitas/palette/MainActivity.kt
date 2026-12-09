// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import cool.gravitas.navigation.GravitasEdgeNavigation
import cool.gravitas.navigation.NavigationHistory
import cool.gravitas.palette.media.*
import cool.gravitas.palette.stickers.*
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

internal data class Destination(val screen: String, val id: String = "")
internal class Session {
    val history = NavigationHistory(Destination("library"))
    val drafts = mutableMapOf<String, StickerDraft>()
    var items = emptyList<MediaItem>()
    var query = ""
    var page = 0
    var filter = LibraryFilter.ALL
    var busy = false
    var notice: String? = null
    var changed: (() -> Unit)? = null
}

class MainActivity : Activity() {
    private lateinit var session: Session
    private lateinit var repository: MediaRepository
    private lateinit var root: LinearLayout
    private var modal: AlertDialog? = null
    private var exportId: String? = null
    private var libraryGrid: LinearLayout? = null
    private var libraryCount: TextView? = null
    private val libraryObserver = MediaRepository.Observer { reloadLibrary() }
    private val ink = Color.rgb(36, 48, 38)
    private val green = Color.rgb(73, 109, 84)
    private val cream = Color.rgb(247, 245, 239)
    private val notifyUi: () -> Unit = { if (!isDestroyed) render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        repository = MediaRepository(this)
        session = (lastNonConfigurationInstance as? Session) ?: Session()
        session.changed = notifyUi
        exportId = state?.getString("export")
        if (lastNonConfigurationInstance == null && state != null) restoreDraft(state)
        GravitasEdgeNavigation.install(this, { goBack() }, { goForward() })
        window.decorView.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        render()
        reloadLibrary()
        if (state == null && intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION") val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null && uri.scheme == "content") importPhoto(uri)
        }
    }

    override fun onResume() { super.onResume(); if (::session.isInitialized) { session.changed = notifyUi; MediaRepository.addObserver(libraryObserver); reloadLibrary() } }
    override fun onPause() { MediaRepository.removeObserver(libraryObserver); super.onPause() }
    override fun onDestroy() { if (session.changed === notifyUi) session.changed = null; super.onDestroy() }
    @Deprecated("Activity retained state")
    override fun onRetainNonConfigurationInstance(): Any = session

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("export", exportId)
        val destination = session.history.current
        out.putString("screen", destination.screen); out.putString("id", destination.id)
        if (destination.screen == "editor") session.drafts[destination.id]?.let { draft ->
            val folder = File(cacheDir, "draft-${draft.id}").apply { mkdirs() }
            File(folder, "source.png").outputStream().use { draft.document.source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(folder, "mask").writeBytes(draft.document.mask)
            out.putString("draft", draft.id); out.putString("name", draft.name)
            out.putString("tags", draft.tags); out.putString("collection", draft.collection); out.putInt("outline", draft.document.outline)
        }
    }

    private fun restoreDraft(state: Bundle) {
        try {
            val id = state.getString("draft")
            if (id != null && UUID.fromString(id).toString() == id) {
                val folder = File(cacheDir, "draft-$id")
                val bitmap = requireNotNull(BitmapFactory.decodeFile(File(folder, "source.png").path))
                val document = StickerDocument(bitmap).apply { restoreMask(File(folder, "mask").readBytes()); outline = state.getInt("outline", 10) }
                session.drafts[id] = StickerDraft(id, document, state.getString("name").orEmpty(), state.getString("tags").orEmpty(), state.getString("collection") ?: "My stickers")
                session.history.visit(Destination("editor", id))
            } else if (state.getString("screen") == "detail") {
                val selected = state.getString("id").orEmpty()
                if (repository.find(selected) != null) session.history.visit(Destination("detail", selected))
            } else if (state.getString("screen") == "setup") session.history.visit(Destination("setup"))
        } catch (_: Exception) { session.notice = "The draft could not be restored. Your saved stickers are safe." }
    }

    private fun reloadLibrary() {
        worker.execute {
            try {
                val items = repository.list()
                main.post {
                    session.items = items
                    if (!isDestroyed && session.history.current.screen == "library") {
                        libraryCount?.text = "${items.size} stickers · On this device"
                        fillGrid()
                    }
                }
            } catch (_: Exception) { main.post { session.notice = "Could not read the library. Your files have been kept. Reopen Palette to retry."; session.changed?.invoke() } }
        }
    }

    private fun navigate(destination: Destination) { if (session.busy) return; hideKeyboard(); session.history.visit(destination); render() }
    private fun valid(destination: Destination) = when (destination.screen) {
        "editor" -> session.drafts.containsKey(destination.id)
        "detail" -> session.items.any { it.id == destination.id }
        else -> true
    }
    private fun goBack() {
        if (modal?.isShowing == true) { modal?.dismiss(); return }
        if (session.busy) return
        if (session.history.current.screen == "editor") {
            confirm("Leave the editor?", "Your draft is kept. Forward returns to it.", "Keep draft & go back") { stepBack() }
        } else stepBack()
    }
    private fun stepBack() {
        var next = session.history.back()
        while (next != null && !valid(next)) next = session.history.back()
        if (next == null) finish() else render()
    }
    private fun goForward() {
        if (modal?.isShowing == true || session.busy) return
        var next = session.history.forward()
        while (next != null && !valid(next)) next = session.history.forward()
        if (next != null) render()
    }
    @Deprecated("Legacy Android Back")
    override fun onBackPressed() { goBack() }

    private fun render() {
        if (isDestroyed) return
        libraryGrid = null
        libraryCount = null
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cream); setPadding(dp(20), dp(12), dp(20), dp(12)) }
        setContentView(root)
        val header = row()
        if (session.history.canBack) header.addView(button("‹ Back") { goBack() })
        header.addView(text("Palette", 30f).apply { typeface = Typeface.create("serif", Typeface.NORMAL) }, LinearLayout.LayoutParams(0, dp(52), 1f))
        if (session.history.canForward) header.addView(button("Forward ›") { goForward() })
        root.addView(header)
        if (session.busy) root.addView(ProgressBar(this), LinearLayout.LayoutParams(dp(32), dp(32)))
        session.notice?.let { root.addView(text(it, 14f).apply { setPadding(0, dp(8), 0, dp(8)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }) }
        when (session.history.current.screen) {
            "library" -> library()
            "editor" -> session.drafts[session.history.current.id]?.let { editor(it) } ?: library()
            "detail" -> session.items.find { it.id == session.history.current.id }?.let { detail(it) } ?: library()
            "setup" -> setup()
        }
    }

    private fun library() {
        root.addView(text("Your little collection.", 23f))
        libraryCount = text("${session.items.size} stickers · On this device", 13f).also { root.addView(it) }
        root.addView(button("+ Create a sticker", true) { choosePhoto() }, full(56))
        session.drafts.values.forEach { draft ->
            root.addView(button("Continue draft · ${draft.name.ifBlank { "Untitled" }}") { navigate(Destination("editor", draft.id)) }, full(44))
        }
        val filters = row()
        listOf("All" to LibraryFilter.ALL, "Favorites" to LibraryFilter.FAVORITES, "Recent" to LibraryFilter.RECENT).forEach { (title, value) ->
            filters.addView(button(if (session.filter == value) "• $title" else title) { session.filter = value; session.page = 0; render() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        root.addView(filters)
        val search = field("Search names, tags or collections", session.query) { session.query = it; session.page = 0; fillGrid() }
        search.contentDescription = "Search stickers"
        root.addView(search, full(52))
        libraryGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(libraryGrid) }, LinearLayout.LayoutParams(-1, 0, 1f))
        fillGrid()
        root.addView(button("Palette Keyboard · set up & try") { navigate(Destination("setup")) }, full(52))
    }

    private fun fillGrid() {
        val grid = libraryGrid ?: return
        grid.removeAllViews()
        val entries = session.items.search(PaletteFeatures.stickers.id, session.query, session.filter)
        if (entries.isEmpty()) {
            grid.addView(text(if (session.items.isEmpty()) "Turn a photo into something worth sending.\n\nCreate a sticker, cut out the subject, then find it here and in your keyboard." else "No matching stickers.", 17f).apply { setPadding(0, dp(40), 0, dp(40)) })
            return
        }
        session.page = session.page.coerceIn(0, (entries.size - 1) / 90)
        entries.drop(session.page * 90).take(90).chunked(3).forEach { items ->
            val line = row()
            items.forEach { item ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(4), dp(8), dp(4), dp(8))
                    background = rounded(Color.rgb(235, 237, 225)); isFocusable = true
                    contentDescription = "${item.name}, ${item.collection}${if (item.favorite) ", favorite" else ""}"
                    setOnClickListener { navigate(Destination("detail", item.id)) }
                }
                tile.addView(ImageView(this).apply { setImageBitmap(BitmapFactory.decodeFile(repository.file(item).path, BitmapFactory.Options().apply { inSampleSize = 4 })); scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, full(100))
                tile.addView(text((if (item.favorite) "★ " else "") + item.name, 13f).apply { maxLines = 2; gravity = Gravity.CENTER })
                line.addView(tile, LinearLayout.LayoutParams(0, dp(152), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
            }
            repeat(3 - items.size) { line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(line)
        }
        if (entries.size > 90) {
            val pages = row()
            pages.addView(button("Previous") { session.page--; fillGrid(); (grid.parent as? ScrollView)?.scrollTo(0, 0) }.apply { isEnabled = session.page > 0 }, LinearLayout.LayoutParams(0, dp(48), 1f))
            pages.addView(text("${session.page + 1} / ${(entries.size + 89) / 90}", 14f))
            pages.addView(button("Next") { session.page++; fillGrid(); (grid.parent as? ScrollView)?.scrollTo(0, 0) }.apply { isEnabled = (session.page + 1) * 90 < entries.size }, LinearLayout.LayoutParams(0, dp(48), 1f))
            grid.addView(pages)
        }
    }

    private fun choosePhoto() {
        if (session.busy) return
        if (session.drafts.size >= 3) { message("Finish or discard an open draft before creating another"); return }
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, PICK_PHOTO) }
        catch (_: Exception) { message("No photo picker is available on this device") }
    }

    private fun importPhoto(uri: Uri) {
        if (session.busy) return
        if (session.drafts.size >= 3) { message("Finish or discard an open draft before importing another"); return }
        session.busy = true; session.notice = "Opening photo…"; render()
        worker.execute {
            try {
                val document = StickerDocument(StickerImport.decode(applicationContext, uri))
                val draft = StickerDraft(UUID.randomUUID().toString(), document)
                main.post { session.busy = false; session.notice = null; session.drafts[draft.id] = draft; session.history.visit(Destination("editor", draft.id)); session.changed?.invoke() }
            } catch (_: Exception) { main.post { session.busy = false; session.notice = "Could not open that photo. Choose a supported image under 32 MB."; session.changed?.invoke() } }
        }
    }

    private fun editor(draft: StickerDraft) {
        root.addView(StickerEditorView(this, draft, session.busy,
            onSave = { save(draft) },
            onAutoCutout = { autoCutout(draft) },
            onDiscard = {
                confirm("Discard this draft?", "Your saved stickers are kept.", "Discard") {
                    session.drafts.remove(draft.id); File(cacheDir, "draft-${draft.id}").deleteRecursively()
                    session.history.reset(Destination("library")); render()
                }
            },
            onReset = {
                confirm("Reset this cutout?", "Restore the whole photo. You can undo this.", "Reset") { draft.document.reset(); render() }
            },
            onPreview = { bitmap ->
                hideKeyboard()
                val image = ImageView(this).apply { setImageBitmap(bitmap); setBackgroundColor(Color.rgb(211, 216, 203)); adjustViewBounds = true }
                modal = AlertDialog.Builder(this).setTitle("Sticker preview").setView(image).setPositiveButton("Keep editing", null).show().also { ModalEdgeNavigation.install(it) }
            },
            onMessage = { message(it) },
        ), LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun autoCutout(draft: StickerDraft) {
        if (session.busy) return
        session.busy = true; session.notice = "Finding the subject…"
        hideKeyboard(); render()
        try {
            val processor = StickerSegmentation.create()
            processor.process(draft.document.source, { confidence ->
                draft.document.applySegmentation(confidence)
                processor.close(); session.busy = false; session.notice = null; session.changed?.invoke()
            }, {
                processor.close(); session.busy = false
                session.notice = processor.unavailableMessage
                session.changed?.invoke()
            })
        } catch (_: Exception) { session.busy = false; session.notice = "Automatic cutout is unavailable. Use Erase and Restore to make your cutout."; render() }
    }

    private fun save(draft: StickerDraft) {
        if (session.busy) return
        if (draft.name.isBlank()) { message("Give your sticker a name first"); return }
        hideKeyboard(); session.busy = true; session.notice = "Saving sticker…"; render()
        worker.execute {
            try {
                val item = repository.save(PaletteFeatures.stickers, "image/png", draft.document.png(), draft.name, draft.tags.split(','), draft.collection)
                val items = repository.list()
                main.post {
                    session.busy = false; session.items = items; session.notice = null; session.drafts.remove(draft.id)
                    File(cacheDir, "draft-${draft.id}").deleteRecursively()
                    session.history.reset(Destination("library")); session.history.visit(Destination("detail", item.id)); session.changed?.invoke()
                }
            } catch (error: Exception) { main.post { session.busy = false; session.notice = error.message ?: "Could not save. Your draft is kept; try again."; session.changed?.invoke() } }
        }
    }

    private fun detail(item: MediaItem) {
        val scroll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(scroll) }, LinearLayout.LayoutParams(-1, 0, 1f))
        scroll.addView(text(item.name, 26f))
        scroll.addView(text(item.collection + if (item.tags.isEmpty()) "" else " · " + item.tags.joinToString(", "), 14f))
        scroll.addView(ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(repository.file(item).path)); scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.rgb(222, 228, 213)); contentDescription = item.name
        }, full(300))
        scroll.addView(button(if (item.favorite) "★ Remove favorite" else "☆ Add favorite") { mutate { repository.toggleFavorite(item.id) } }, full(52))
        scroll.addView(button("Share sticker", true) { share(item) }, full(52))
        scroll.addView(button("Export PNG") {
            exportId = item.id
            try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply { type = "image/png"; addCategory(Intent.CATEGORY_OPENABLE); putExtra(Intent.EXTRA_TITLE, "${item.name.replace(Regex("[^a-zA-Z0-9 _-]"), "_")}.png") }, EXPORT_PNG) }
            catch (_: Exception) { exportId = null; message("No file saver is available") }
        }, full(52))
        scroll.addView(button("Delete sticker") {
            confirm("Delete ${item.name}?", "This removes the sticker from Palette and its keyboard.", "Delete") {
                mutate { repository.delete(item.id) }
                session.history.reset(Destination("library")); render()
            }
        }, full(52))
        scroll.addView(text("Insert from Palette Keyboard in apps that accept images. Use Share for other apps.", 14f))
    }

    private fun share(item: MediaItem) {
        try {
            val uri = repository.uri(item)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType; putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(item.name, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(share, "Share sticker"))
        } catch (_: Exception) { message("Could not share this sticker") }
    }

    private fun mutate(action: () -> Unit) {
        worker.execute {
            try { action(); val items = repository.list(); main.post { session.items = items; session.changed?.invoke() } }
            catch (_: Exception) { main.post { session.notice = "Could not update the library. Please try again."; session.changed?.invoke() } }
        }
    }

    private fun setup() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(text("Your collection, wherever you type.", 24f))
        content.addView(text("Palette Keyboard is an independent copy of Glyph Keyboard, with your sticker selector above the keys. Enable it below, then choose it as your input method.", 16f))
        content.addView(button("1 · Enable Palette Keyboard", true) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }, full(56))
        content.addView(button("2 · Choose keyboard") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }, full(56))
        content.addView(button("Keyboard preferences") { startActivity(Intent().setClassName(packageName, "helium314.keyboard.settings.SettingsActivity")) }, full(56))
        val received = ImageView(this).apply { contentDescription = "Received test sticker"; scaleType = ImageView.ScaleType.FIT_CENTER }
        content.addView(StickerTestField(this) { received.setImageBitmap(it); message("Sticker received · nothing was sent") }.apply {
            hint = "Try typing or inserting a sticker here"; contentDescription = "Try Palette Keyboard"; textSize = 15f; setSingleLine()
        }, full(64))
        content.addView(received, full(120))
        content.addView(text("Tap Stickers above the keys. While the selector is open, typing searches your library. Close it with ABC to type in the app again.\n\nThis test field accepts PNG stickers and never sends anything. Other apps decide whether their own fields accept images.\n\nPhoto editing stays in Palette. Saved PNGs are local. Automatic cutout uses Google Play services; manual cutout and the saved library work offline.", 14f))
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK) data?.data?.let { importPhoto(it) }
        if (requestCode == EXPORT_PNG) {
            val id = exportId; exportId = null
            val uri = data?.data
            if (resultCode == RESULT_OK && id != null && uri != null) worker.execute {
                try {
                    val item = requireNotNull(repository.find(id))
                    contentResolver.openOutputStream(uri).use { output -> requireNotNull(output); repository.file(item).inputStream().use { it.copyTo(output) } }
                    main.post { if (!isDestroyed) message("Sticker exported") }
                } catch (_: Exception) { main.post { if (!isDestroyed) message("Could not export the sticker") } }
            }
        }
    }

    private fun hideKeyboard() { currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0); it.clearFocus() } }
    private fun confirm(title: String, body: String, positive: String, action: () -> Unit) {
        if (session.busy) return
        hideKeyboard()
        modal = AlertDialog.Builder(this).setTitle(title).setMessage(body).setNegativeButton("Cancel", null).setPositiveButton(positive) { _, _ -> action() }.show().also { ModalEdgeNavigation.install(it) }
    }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun text(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; setTextColor(ink); setPadding(0, dp(6), 0, dp(6)) }
    private fun button(title: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = title; textSize = 13f; isAllCaps = false; setTextColor(if (primary) Color.WHITE else green)
        if (primary) background = rounded(green)
        isEnabled = !session.busy
        setOnClickListener { if (!session.busy) { session.notice = null; action() } }
    }
    private fun field(hintText: String, value: String, change: (String) -> Unit) = EditText(this).apply {
        hint = hintText; contentDescription = hintText; textSize = 15f; setTextColor(ink); setSingleLine(); setText(value)
        isEnabled = !session.busy
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { change(s.toString()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat() }
    private fun full(height: Int) = LinearLayout.LayoutParams(-1, dp(height)).apply { setMargins(0, dp(4), 0, dp(4)) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun message(value: String) { Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
    companion object {
        private const val PICK_PHOTO = 10
        private const val EXPORT_PNG = 11
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
    }
}
