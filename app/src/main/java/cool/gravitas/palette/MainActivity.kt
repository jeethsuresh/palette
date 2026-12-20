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
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import cool.gravitas.navigation.GravitasEdgeNavigation
import cool.gravitas.navigation.NavigationHistory
import cool.gravitas.palette.media.*
import cool.gravitas.palette.stickers.*
import cool.gravitas.palette.sounds.*
import cool.gravitas.palette.playback.ClipPlayer
import cool.gravitas.palette.ui.StudioStyle as S
import cool.gravitas.palette.ui.StudioArtView
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

internal data class Destination(val screen: String, val id: String = "")
internal class Session {
    val history = NavigationHistory(Destination("library"))
    val drafts = mutableMapOf<String, StickerDraft>()
    val soundDrafts = mutableMapOf<String, SoundDraft>()
    val soundDetails = mutableMapOf<String, SoundDetails>()
    val soundBrowse = SoundBrowseState()
    val compositions = mutableMapOf<String, CompositionDraft>()
    val draftCount get() = drafts.size + compositions.size + soundDrafts.size
    var items = emptyList<MediaItem>()
    var query = ""
    var page = 0
    var filter = LibraryFilter.ALL
    var busy = false
    var celebrateSave = false
    var notice: String? = null
    var changed: (() -> Unit)? = null
}

class MainActivity : Activity() {
    private lateinit var session: Session
    private lateinit var soundPlayer: ClipPlayer
    private lateinit var repository: MediaRepository
    private lateinit var root: LinearLayout
    private var modal: AlertDialog? = null
    private var exportId: String? = null
    private var libraryGrid: LinearLayout? = null
    private var libraryCount: TextView? = null
    private val libraryObserver = MediaRepository.Observer { reloadLibrary() }
    private val notifyUi: () -> Unit = { if (!isDestroyed) render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        repository = MediaRepository(this)
        soundPlayer = ClipPlayer(this).apply {
            onError = { message(it) }
            onStarted = { id ->
                hideKeyboard()
                if (session.items.any { it.id == id }) worker.execute { runCatching { repository.markUsed(id) } }
            }
        }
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
        if (state == null) handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleIncoming(intent) }
    private fun handleIncoming(request: Intent) {
        if (session.busy) return
        if (request.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION") val uri = request.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null && uri.scheme == "content") {
                if (request.type?.startsWith("audio/") == true) importSound(uri) else importPhoto(uri)
            }
        } else if (request.getStringExtra("palette_feature") == "sounds") navigate(Destination("sounds"))
    }

    override fun onResume() { super.onResume(); if (::session.isInitialized) { session.changed = notifyUi; MediaRepository.addObserver(libraryObserver); reloadLibrary() } }
    override fun onPause() { soundPlayer.stop(); MediaRepository.removeObserver(libraryObserver); super.onPause() }
    override fun onDestroy() { if (session.changed === notifyUi) session.changed = null; super.onDestroy() }
    @Deprecated("Activity retained state")
    override fun onRetainNonConfigurationInstance(): Any = session

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("export", exportId)
        val destination = session.history.current
        out.putString("screen", destination.screen); out.putString("id", destination.id)
        if (destination.screen == "composition") {
            session.compositions[destination.id]?.let { out.putBundle("composition", it.saveState()) }
        }
        if (destination.screen == "editor") session.drafts[destination.id]?.let { draft ->
            val folder = File(cacheDir, "draft-${draft.id}").apply { mkdirs() }
            StickerDraftFiles.save(folder, draft.document)
            out.putString("draft", draft.id); out.putString("name", draft.name)
            out.putString("tags", draft.tags); out.putString("collection", draft.collection); out.putInt("outline", draft.document.outline)
            out.putString("tool", draft.tool.name); out.putInt("brush", draft.brushSize); out.putBoolean("subtractMask", draft.subtractMask)
        }
        if (destination.screen == "sound-editor") session.soundDrafts[destination.id]?.let { draft ->
            out.putString("soundDraft", draft.id); out.putString("soundName", draft.name); out.putString("soundTags", draft.tags)
            out.putString("soundCollection", draft.collection); out.putInt("soundStart", draft.startMs); out.putInt("soundEnd", draft.endMs)
        }
        if (destination.screen == "sound-detail") session.soundDetails[destination.id]?.let {
            out.putString("soundEditName", it.name); out.putString("soundEditTags", it.tags); out.putString("soundEditCollection", it.collection)
        }
    }

    private fun restoreDraft(state: Bundle) {
        try {
            val soundId = state.getString("soundDraft")
            if (soundId != null && UUID.fromString(soundId).toString() == soundId) {
                val source = File(cacheDir, "sound-draft-$soundId/source.wav")
                val sound = PcmSound.fromWav(source.readBytes())
                val draft = SoundDraft(soundId, sound, source, state.getString("soundName").orEmpty(), state.getString("soundTags").orEmpty(), state.getString("soundCollection") ?: "My sounds", state.getInt("soundStart"), state.getInt("soundEnd"))
                require(draft.startMs >= 0 && draft.endMs <= sound.durationMs && draft.endMs - draft.startMs >= 50)
                session.soundDrafts[soundId] = draft
                session.history.visit(Destination("sounds")); session.history.visit(Destination("sound-editor", soundId))
                return
            }
            if (state.getString("screen") in listOf("sounds", "sound-detail")) {
                session.history.visit(Destination("sounds"))
                val item = repository.find(state.getString("id").orEmpty())
                if (state.getString("screen") == "sound-detail" && item?.featureId == PaletteFeatures.sounds.id) {
                    session.soundDetails[item.id] = SoundDetails(item).apply {
                        name = state.getString("soundEditName") ?: name; tags = state.getString("soundEditTags") ?: tags; collection = state.getString("soundEditCollection") ?: collection
                    }
                    session.history.visit(Destination("sound-detail", item.id))
                }
                return
            }
            val id = state.getString("draft")
            val composition = state.getBundle("composition")
            if (composition != null && state.getString("screen") == "composition") {
                val draftId = requireNotNull(state.getString("id"))
                val (draft, missingLayers) = CompositionDraft.restore(draftId, composition, repository)
                session.compositions[draftId] = draft
                restoreDetail(draft.sourceId)
                session.history.visit(Destination("composition", draftId))
                if (missingLayers) session.notice = "Some layers could not be restored because their stickers are unavailable."
            } else if (id != null && UUID.fromString(id).toString() == id) {
                val folder = File(cacheDir, "draft-$id")
                val document = StickerDraftFiles.load(folder).apply { outline = state.getInt("outline", 10) }
                session.drafts[id] = StickerDraft(id, document, state.getString("name").orEmpty(), state.getString("tags").orEmpty(), state.getString("collection") ?: "My stickers",
                    tool = runCatching { EditorTool.valueOf(state.getString("tool") ?: "MASK") }.getOrDefault(EditorTool.MASK),
                    brushSize = state.getInt("brush", 36).coerceIn(5, 75), subtractMask = state.getBoolean("subtractMask"))
                session.history.visit(Destination("editor", id))
            } else if (state.getString("screen") == "detail") {
                restoreDetail(state.getString("id").orEmpty())
            } else if (state.getString("screen") == "setup") session.history.visit(Destination("setup"))
        } catch (_: Exception) { session.notice = "The draft could not be restored. Your saved media is safe." }
    }

    private fun restoreDetail(id: String) {
        val item = repository.find(id) ?: return
        if (session.items.none { it.id == id }) session.items = session.items + item
        session.history.visit(Destination("detail", id))
    }

    private fun reloadLibrary() {
        worker.execute {
            try {
                val items = repository.list()
                main.post {
                    session.items = items
                    if (!isDestroyed && session.history.current.screen == "library") {
                        libraryCount?.text = collectionCount()
                        fillGrid()
                    } else if (!isDestroyed && session.history.current.screen in listOf("sounds", "sound-detail", "detail")) render()
                }
            } catch (_: Exception) { main.post { session.notice = "Could not read the library. Your files have been kept. Reopen Palette to retry."; session.changed?.invoke() } }
        }
    }

    private fun navigate(destination: Destination) { if (session.busy) return; soundPlayer.stop(); hideKeyboard(); session.history.visit(destination); render() }
    private fun valid(destination: Destination) = when (destination.screen) {
        "sound-editor" -> session.soundDrafts.containsKey(destination.id)
        "sound-detail" -> session.items.any { it.id == destination.id && it.featureId == PaletteFeatures.sounds.id }
        "editor" -> session.drafts.containsKey(destination.id)
        "composition" -> session.compositions.containsKey(destination.id)
        "detail" -> session.items.any { it.id == destination.id }
        else -> true
    }
    private fun goBack() {
        if (modal?.isShowing == true) { modal?.dismiss(); return }
        if (session.busy) return
        if (session.history.current.screen in setOf("editor", "composition", "sound-editor")) {
            soundPlayer.stop()
            confirm("Leave the editor?", "Your draft is kept. Forward returns to it.", "Keep draft & go back") { stepBack() }
        } else stepBack()
    }
    private fun stepBack() {
        soundPlayer.stop()
        var next = session.history.back()
        while (next != null && !valid(next)) next = session.history.back()
        if (next == null) finish() else render()
    }
    private fun goForward() {
        if (modal?.isShowing == true || session.busy) return
        var next = session.history.forward()
        while (next != null && !valid(next)) next = session.history.forward()
        if (next != null) { soundPlayer.stop(); render() }
    }
    @Deprecated("Legacy Android Back")
    override fun onBackPressed() { goBack() }

    private fun render() {
        if (isDestroyed) return
        libraryGrid = null
        libraryCount = null
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(S.paper); setPadding(dp(20), dp(10), dp(20), dp(12)) }
        setContentView(root)
        val header = row()
        if (session.history.canBack) header.addView(button("Back", icon = "back") { goBack() }, LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(12) })
        header.addView(S.label(this, "palette", if (session.history.current.screen == "library") 34f else 25f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        if (session.history.canForward) header.addView(button("Forward", icon = "forward") { goForward() })
        else header.addView(S.label(this, "✦", 26f, S.purple).apply { contentDescription = "Palette media studio" })
        root.addView(header, full(60))
        session.notice?.let {
            val notice = row().apply { background = S.shape(this@MainActivity, S.lilac, 16); setPadding(dp(12), dp(8), dp(12), dp(8)) }
            if (session.busy) notice.addView(ProgressBar(this).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(S.purple) }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(10) })
            notice.addView(S.label(this, it, 13f, S.ink).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(notice, full(-2))
        }
        if (session.history.current.screen in listOf("library", "sounds")) {
            val tabs = row()
            PaletteFeatures.installed.forEach { feature ->
                val screen = if (feature.id == "stickers") "library" else feature.id
                tabs.addView(button(feature.title) { navigate(Destination(screen)) }.apply {
                    contentDescription = "Open ${feature.id}"; S.select(this, session.history.current.screen == screen)
                }, LinearLayout.LayoutParams(0, dp(44), 1f))
            }
            root.addView(tabs, full(48))
        }
        when (session.history.current.screen) {
            "sounds" -> soundsLibrary()
            "sound-editor" -> session.soundDrafts[session.history.current.id]?.let { soundEditor(it) } ?: soundsLibrary()
            "sound-detail" -> session.items.find { it.id == session.history.current.id && it.featureId == PaletteFeatures.sounds.id }?.let { soundDetail(it) } ?: soundsLibrary()
            "library" -> library()
            "editor" -> session.drafts[session.history.current.id]?.let { editor(it) } ?: library()
            "composition" -> session.compositions[session.history.current.id]?.let { composition(it) } ?: library()
            "detail" -> session.items.find { it.id == session.history.current.id }?.let { detail(it) } ?: library()
            "setup" -> setup()
        }
        if (session.celebrateSave) { session.celebrateSave = false; S.celebrate(root) }
    }

    private fun library() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(S.eyebrow(this, "YOUR PERSONAL STICKER CLUB"))
        val hero = row()
        hero.addView(S.label(this, "Little things.\nBig energy.", 30f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val compact = resources.configuration.screenWidthDp < 360
        hero.addView(StudioArtView(this), LinearLayout.LayoutParams(dp(if (compact) 96 else 120), dp(if (compact) 88 else 104)))
        content.addView(hero)
        libraryCount = S.label(this, collectionCount(), 13f, S.muted).also { content.addView(it) }
        content.addView(button("Create a sticker", true, "add") { choosePhoto() }, full(56))
        session.drafts.values.forEach { draft ->
            content.addView(button("Continue draft · ${draft.name.ifBlank { "Untitled" }}") { navigate(Destination("editor", draft.id)) }, full(44))
        }
        session.compositions.values.forEach { draft ->
            content.addView(button("Continue composition · ${draft.name.ifBlank { "Untitled" }}") { navigate(Destination("composition", draft.id)) }, full(48))
        }
        val filters = row()
        listOf("All" to LibraryFilter.ALL, "Favorites" to LibraryFilter.FAVORITES, "Recent" to LibraryFilter.RECENT).forEach { (title, value) ->
            filters.addView(button(title) { session.filter = value; session.page = 0; render() }.apply { S.select(this, session.filter == value); textSize = 12f }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), dp(6), dp(2), dp(6)) })
        }
        content.addView(filters, full(60))
        val search = field("Search names, tags or collections", session.query) { session.query = it; session.page = 0; fillGrid() }
        search.contentDescription = "Search stickers"
        content.addView(search, full(52))
        libraryGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(libraryGrid, LinearLayout.LayoutParams(-1, -2))
        fillGrid()
        root.addView(button("Take your media everywhere", icon = "keyboard") { navigate(Destination("setup")) }.apply { contentDescription = "Palette Keyboard · set up & try" }, full(52))
    }

    private fun collectionCount() = session.items.count { it.featureId == PaletteFeatures.stickers.id }.let { "$it ${if (it == 1) "sticker" else "stickers"} · made by you, kept here" }

    private fun fillGrid() {
        val grid = libraryGrid ?: return
        grid.removeAllViews()
        val entries = session.items.search(PaletteFeatures.stickers.id, session.query, session.filter)
        if (entries.isEmpty()) {
            val empty = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = S.shape(this@MainActivity, S.lilac, 26); setPadding(dp(24), dp(28), dp(24), dp(28)) }
            empty.addView(S.label(this, if (session.items.none { it.featureId == PaletteFeatures.stickers.id }) "A photo. A little magic.\nA very you sticker." else "Nothing here. Yet.", 23f, bold = true).apply { gravity = Gravity.CENTER })
            empty.addView(S.label(this, if (session.items.none { it.featureId == PaletteFeatures.stickers.id }) "Start with a photo above. Your creations will land here and in your keyboard." else "Try another search or filter.", 14f, S.muted).apply { gravity = Gravity.CENTER })
            grid.addView(empty, full(-2))
            return
        }
        session.page = session.page.coerceIn(0, (entries.size - 1) / 90)
        entries.drop(session.page * 90).take(90).chunked(3).forEachIndexed { rowIndex, items ->
            val line = row()
            items.forEachIndexed { column, item ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(6), dp(8), dp(6), dp(8))
                    background = S.ripple(this@MainActivity, S.tiles[(rowIndex * 3 + column) % S.tiles.size], 22); isFocusable = true; elevation = dp(1).toFloat()
                    contentDescription = "${item.name}, ${item.collection}${if (item.favorite) ", favorite" else ""}"
                    setOnClickListener { navigate(Destination("detail", item.id)) }
                }
                tile.addView(ImageView(this).apply { setImageBitmap(BitmapFactory.decodeFile(repository.file(item).path, BitmapFactory.Options().apply { inSampleSize = 4 })); scaleType = ImageView.ScaleType.FIT_CENTER; rotation = if (column % 2 == 0) -5f else 5f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, full(102))
                tile.addView(S.label(this, (if (item.favorite) "★ " else "") + item.name, 13f, bold = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER })
                line.addView(tile, LinearLayout.LayoutParams(0, dp(174), 1f).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
            }
            repeat(3 - items.size) { line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(line)
        }
        if (entries.size > 90) {
            val pages = row()
            pages.addView(button("Previous") { session.page--; fillGrid(); grid.post { (grid.parent?.parent as? ScrollView)?.scrollTo(0, grid.top) } }.apply { isEnabled = session.page > 0 }, LinearLayout.LayoutParams(0, dp(48), 1f))
            pages.addView(text("${session.page + 1} / ${(entries.size + 89) / 90}", 14f))
            pages.addView(button("Next") { session.page++; fillGrid(); grid.post { (grid.parent?.parent as? ScrollView)?.scrollTo(0, grid.top) } }.apply { isEnabled = (session.page + 1) * 90 < entries.size }, LinearLayout.LayoutParams(0, dp(48), 1f))
            grid.addView(pages)
        }
    }

    private fun choosePhoto() {
        if (session.busy) return
        if (session.draftCount >= 3) { message("Finish or discard an open draft before creating another"); return }
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, PICK_PHOTO) }
        catch (_: Exception) { message("No photo picker is available on this device") }
    }

    private fun importPhoto(uri: Uri) {
        if (session.busy) return
        if (session.draftCount >= 3) { message("Finish or discard an open draft before importing another"); return }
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
            onSave = {
                saveSticker(draft.name, draft.tags, draft.collection, draft.document::png, draft.document::outlineFreePng) {
                    session.drafts.remove(draft.id)
                    File(cacheDir, "draft-${draft.id}").deleteRecursively()
                }
            },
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
                val image = ImageView(this).apply { setImageBitmap(bitmap); background = S.shape(this@MainActivity, S.lilac, 26); adjustViewBounds = true; setPadding(dp(20), dp(20), dp(20), dp(20)) }
                modal = AlertDialog.Builder(this).setTitle("Sticker preview").setView(image).setPositiveButton("Keep editing", null).show().also { ModalEdgeNavigation.install(it) }
            },
            onMessage = { message(it) },
        ), LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun autoCutout(draft: StickerDraft) {
        if (session.busy) return
        if (!draft.document.canCutout) { message("Everything is erased. Unmark an area before running cutout again."); return }
        session.busy = true; session.notice = "Finding the subject…"
        hideKeyboard(); render()
        try {
            val processor = StickerSegmentation.create(applicationContext)
            StickerSegmentation.run(draft.document, processor, {
                main.post { session.busy = false; session.notice = "Cutout updated. Refine and run again."; session.changed?.invoke() }
            }, { error ->
                main.post {
                    session.busy = false
                    session.notice = if (error is IllegalArgumentException) error.message else processor.unavailableMessage
                    session.changed?.invoke()
                }
            })
        } catch (_: Exception) { session.busy = false; session.notice = "Automatic cutout is unavailable. You can still make a sticker with Mask, Erase and Unmark."; render() }
    }

    private fun saveSticker(
        name: String, tags: String, collection: String, png: () -> ByteArray, outlineFreePng: () -> ByteArray,
        finishDraft: () -> Unit,
    ) {
        if (session.busy) return
        if (name.isBlank()) { message("Give your sticker a name first"); return }
        hideKeyboard(); session.busy = true; session.notice = "Saving sticker…"; render()
        worker.execute {
            try {
                val item = repository.save(
                    PaletteFeatures.stickers, "image/png", png(), name, tags.split(','), collection,
                    stickerBase = outlineFreePng(),
                )
                main.post {
                    session.busy = false; session.items = session.items + item; session.notice = null; session.celebrateSave = true
                    finishDraft()
                    session.history.reset(Destination("library")); session.history.visit(Destination("detail", item.id)); session.changed?.invoke()
                }
            } catch (error: Exception) { main.post { session.busy = false; session.notice = error.message ?: "Could not save. Your draft is kept; try again."; session.changed?.invoke() } }
        }
    }

    private fun openComposition(item: MediaItem) {
        if (session.draftCount >= 3) {
            message("Finish or discard an open draft before starting another")
            return
        }
        val draft = CompositionDraft(UUID.randomUUID().toString(), item.id, "${item.name} remix", collection = item.collection)
        if (!addLayer(draft, item)) return
        session.compositions[draft.id] = draft
        navigate(Destination("composition", draft.id))
    }

    private fun addLayer(draft: CompositionDraft, item: MediaItem): Boolean = try {
        draft.document.add(item.id, item.name, repository.file(item), outlineBase = repository.stickerBaseFile(item))
        true
    } catch (error: IllegalArgumentException) {
        message(error.message ?: "Could not open this sticker")
        false
    }

    private fun composition(draft: CompositionDraft) {
        root.addView(StickerCompositionView(
            this, draft.document, session.busy,
            onAdd = { pickLayer(draft) },
            onAdjust = { index, refresh ->
                val controls = StickerLayerAdjustments(this, draft.document, index, refresh)
                showEditorDialog(AlertDialog.Builder(this).setTitle("Adjust layer")
                    .setView(ScrollView(this).apply { addView(controls) }).setPositiveButton("Done", null))
            },
            onSave = { nameComposition(draft) },
            onDiscard = {
                confirm("Discard this draft?", "Your saved stickers are kept.", "Discard") {
                    session.compositions.remove(draft.id)
                    session.history.reset(Destination("library"))
                    session.items.find { it.id == draft.sourceId }?.let { session.history.visit(Destination("detail", it.id)) }
                    render()
                }
            },
        ), LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun pickLayer(draft: CompositionDraft) {
        val content = dialogFields()
        val thumbnails = LruCache<String, Bitmap>(64)
        val stickerAdapter = object : ArrayAdapter<MediaItem>(this, android.R.layout.simple_list_item_1) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = requireNotNull(getItem(position))
                val entry = convertView as? LinearLayout ?: row().apply {
                    minimumHeight = dp(60)
                    addView(ImageView(this@MainActivity).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        background = S.shape(this@MainActivity, S.lilac, 10)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
                    addView(S.label(this@MainActivity, "", 15f).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
                val thumbnail = thumbnails.get(item.id) ?: BitmapFactory.decodeFile(
                    repository.file(item).path, BitmapFactory.Options().apply { inSampleSize = 4 },
                )?.also { thumbnails.put(item.id, it) }
                (entry.getChildAt(0) as ImageView).setImageBitmap(thumbnail)
                (entry.getChildAt(1) as TextView).text = item.name
                return entry
            }
        }
        fun filter(query: String) {
            stickerAdapter.setNotifyOnChange(false)
            stickerAdapter.clear()
            stickerAdapter.addAll(session.items.search(PaletteFeatures.stickers.id, query))
            stickerAdapter.notifyDataSetChanged()
        }
        content.addView(field("Search stickers", "", ::filter), full(52))
        val empty = S.label(this, "No matching stickers", 14f, S.muted).apply { gravity = Gravity.CENTER }
        val list = ListView(this).apply {
            adapter = stickerAdapter
            emptyView = empty
            setOnItemClickListener { _, _, position, _ ->
                val item = requireNotNull(stickerAdapter.getItem(position))
                if (addLayer(draft, item)) {
                    modal?.dismiss()
                    render()
                }
            }
        }
        content.addView(FrameLayout(this).apply { addView(list); addView(empty) },
            LinearLayout.LayoutParams(-1, dp(minOf(320, resources.configuration.screenHeightDp / 2))))
        filter("")
        showEditorDialog(AlertDialog.Builder(this).setTitle("Add a sticker").setView(content).setNegativeButton("Cancel", null))
    }

    private fun nameComposition(draft: CompositionDraft) {
        val content = dialogFields()
        val name = field("Sticker name", draft.name) { draft.name = it }
        content.addView(name, full(52))
        content.addView(field("Tags (optional, comma-separated)", draft.tags) { draft.tags = it }, full(52))
        content.addView(field("Collection", draft.collection) { draft.collection = it }, full(52))
        val dialog = showEditorDialog(AlertDialog.Builder(this).setTitle("Save as new sticker")
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton("Cancel", null).setPositiveButton("Save sticker", null))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (draft.name.isBlank()) {
                name.error = "Enter a sticker name"
                name.requestFocus()
            } else {
                dialog.dismiss()
                saveSticker(draft.name, draft.tags, draft.collection, draft.document::png, draft.document::outlineFreePng) {
                    session.compositions.remove(draft.id)
                }
            }
        }
    }

    private fun dialogFields() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isFocusableInTouchMode = true
        setPadding(dp(20), dp(8), dp(20), dp(8))
        requestFocus()
    }

    private fun showEditorDialog(builder: AlertDialog.Builder): AlertDialog = builder.show().also {
        modal = it
        it.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        ModalEdgeNavigation.install(it)
    }

    private fun detail(item: MediaItem) {
        val scroll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(scroll) }, LinearLayout.LayoutParams(-1, 0, 1f))
        scroll.addView(S.eyebrow(this, "FRESH FROM YOUR STUDIO"))
        scroll.addView(S.label(this, item.name, 32f, bold = true))
        scroll.addView(S.label(this, item.collection + if (item.tags.isEmpty()) "" else " · " + item.tags.joinToString(", "), 14f, S.muted))
        scroll.addView(button("Open in Studio", true, "add") { openComposition(item) }, full(56))
        scroll.addView(ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(repository.file(item).path)); scaleType = ImageView.ScaleType.FIT_CENTER
            background = S.shape(this@MainActivity, S.lilac, 28); setPadding(dp(24), dp(24), dp(24), dp(24)); contentDescription = item.name
        }, full(304))
        scroll.addView(button(if (item.favorite) "Remove favorite" else "Add favorite", icon = "heart") { mutate { repository.toggleFavorite(item.id) } }, full(52))
        scroll.addView(button("Share sticker", true, "share") { share(item) }, full(56))
        scroll.addView(button("Export PNG", icon = "download") { exportItem(item) }, full(52))
        scroll.addView(button("Delete sticker", icon = "trash") {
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
            startActivity(Intent.createChooser(share, if (item.featureId == "sounds") "Share sound" else "Share sticker"))
        } catch (_: Exception) { message("Could not share this item") }
    }

    private fun exportItem(item: MediaItem) {
        soundPlayer.stop(); exportId = item.id
        try { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = item.mimeType; addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_TITLE, "${item.name.replace(Regex("[^a-zA-Z0-9 _-]"), "_")}.${item.extension}")
        }, EXPORT_PNG) } catch (_: Exception) { exportId = null; message("No file saver is available") }
    }

    private fun soundsLibrary() {
        session.soundDrafts.values.forEach { draft -> root.addView(button("Continue sound · ${draft.name}") { navigate(Destination("sound-editor", draft.id)) }, full(44)) }
        root.addView(SoundLibraryView(this, session.items, session.soundBrowse, soundPlayer, { repository.file(it) }, { chooseSound() }, { navigate(Destination("sound-detail", it.id)) }), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button("Take your media everywhere", icon = "keyboard") { navigate(Destination("setup")) }.apply { contentDescription = "Palette Keyboard · set up & try" }, full(52))
    }
    private fun chooseSound() {
        if (session.busy) return
        if (session.draftCount >= 3) { message("Finish or discard an open draft before importing another"); return }
        soundPlayer.stop()
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "audio/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, PICK_SOUND) }
        catch (_: Exception) { message("No audio picker is available") }
    }
    private fun importSound(uri: Uri) {
        if (session.busy) return
        if (session.draftCount >= 3) { message("Finish or discard an open draft before importing another"); return }
        soundPlayer.stop(); hideKeyboard()
        if (session.history.current.screen != "sounds") session.history.visit(Destination("sounds"))
        session.busy = true; session.notice = "Opening sound…"; render()
        val id = UUID.randomUUID().toString(); val folder = File(cacheDir, "sound-draft-$id")
        worker.execute {
            try {
                val (sound, name) = SoundImport.read(applicationContext, uri, folder)
                val draft = SoundDraft(id, sound, File(folder, "source.wav"), name)
                main.post { session.busy = false; session.notice = null; session.soundDrafts[id] = draft; session.history.visit(Destination("sound-editor", id)); session.changed?.invoke() }
            } catch (error: Exception) {
                folder.deleteRecursively()
                main.post { session.busy = false; session.notice = error.message?.takeIf { it.startsWith("Choose ") } ?: "Could not read this sound. Try MP3, M4A, OGG, WAV or FLAC under 32 MB and 60 seconds."; session.changed?.invoke() }
            }
        }
    }
    private fun soundEditor(draft: SoundDraft) {
        root.addView(SoundEditorView(this, draft, session.busy, soundPlayer, { saveSound(draft) }, {
            confirm("Discard this sound draft?", "Your saved sounds are kept.", "Discard") {
                soundPlayer.stop(); session.soundDrafts.remove(draft.id); File(cacheDir, "sound-draft-${draft.id}").deleteRecursively()
                session.history.reset(Destination("sounds")); render()
            }
        }), LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private fun saveSound(draft: SoundDraft) {
        if (session.busy) return
        if (draft.name.isBlank()) { message("Give your sound a name first"); return }
        if (!draft.validRange) { message("Choose a clip up to 30 seconds"); return }
        soundPlayer.stop(); hideKeyboard(); session.busy = true; session.notice = "Saving sound…"; render()
        worker.execute {
            try {
                val clip = draft.sound.trim(draft.startMs, draft.endMs)
                val item = repository.save(PaletteFeatures.sounds, "audio/wav", clip.wav(), draft.name, draft.tags.split(','), draft.collection, clip.durationMs)
                val items = repository.list()
                main.post {
                    session.busy = false; session.notice = null; session.items = items; session.soundDrafts.remove(draft.id)
                    File(cacheDir, "sound-draft-${draft.id}").deleteRecursively()
                    session.history.reset(Destination("sounds")); session.history.visit(Destination("sound-detail", item.id)); session.celebrateSave = true; session.changed?.invoke()
                }
            } catch (error: Exception) { main.post { session.busy = false; session.notice = error.message?.takeIf { it.startsWith("Choose ") } ?: "Could not save. Your sound draft is kept; try again."; session.changed?.invoke() } }
        }
    }
    private fun soundDetail(item: MediaItem) {
        val details = session.soundDetails.getOrPut(item.id) { SoundDetails(item) }
        root.addView(SoundDetailView(this, item, details, session.busy, soundPlayer, repository.file(item),
            onSave = {
                if (details.name.isBlank()) message("Give your sound a name first")
                else {
                    val name = details.name; val tags = details.tags.split(','); val collection = details.collection
                    soundPlayer.stop(); hideKeyboard(); session.busy = true; render()
                    worker.execute {
                        try {
                            repository.updateDetails(item.id, name, tags, collection); val items = repository.list()
                            main.post { session.busy = false; session.items = items; session.soundDetails.remove(item.id); session.notice = "Sound details saved"; session.changed?.invoke() }
                        } catch (_: Exception) { main.post { session.busy = false; session.notice = "Could not save the details. Try again."; session.changed?.invoke() } }
                    }
                }
            },
            onFavorite = { mutate { repository.toggleFavorite(item.id) } },
            onTrim = { copySound(item) }, onShare = { soundPlayer.stop(); share(item) }, onExport = { exportItem(item) },
            onDelete = { confirm("Delete ${item.name}?", "This removes the sound from Palette and its keyboard.", "Delete") {
                soundPlayer.stop(); session.soundDetails.remove(item.id); mutate { repository.delete(item.id) }; session.history.reset(Destination("sounds")); render()
            } },
        ), LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private fun copySound(item: MediaItem) {
        if (session.busy) return
        if (session.draftCount >= 3) { message("Finish or discard an open draft first"); return }
        soundPlayer.stop(); session.busy = true; session.notice = "Opening a copy…"; render()
        val id = UUID.randomUUID().toString(); val folder = File(cacheDir, "sound-draft-$id")
        worker.execute {
            try {
                val sound = PcmSound.fromWav(repository.file(item).readBytes()); check(folder.mkdirs())
                val source = File(folder, "source.wav"); source.writeBytes(sound.wav())
                val draft = SoundDraft(id, sound, source, "${item.name} copy", item.tags.joinToString(", "), item.collection)
                main.post { session.busy = false; session.notice = null; session.soundDrafts[id] = draft; session.history.visit(Destination("sound-editor", id)); session.changed?.invoke() }
            } catch (_: Exception) { folder.deleteRecursively(); main.post { session.busy = false; session.notice = "Could not open this sound"; session.changed?.invoke() } }
        }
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
        content.addView(S.eyebrow(this, "GOOD STUFF. WITH YOU EVERYWHERE."))
        content.addView(S.label(this, "Your keyboard,\nwith personality.", 32f, bold = true))
        content.addView(text("Palette Keyboard is an independent copy of Glyph Keyboard, with stickers and sounds a tap away in the toolbar. Enable it below, then choose it as your input method.", 16f))
        content.addView(button("1 · Enable Palette Keyboard", true) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }, full(56))
        content.addView(button("2 · Choose keyboard") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }, full(56))
        content.addView(button("Keyboard preferences") { startActivity(Intent().setClassName(packageName, "helium314.keyboard.settings.SettingsActivity")) }, full(56))
        val received = ImageView(this).apply { contentDescription = "Received test sticker"; scaleType = ImageView.ScaleType.FIT_CENTER }
        val audioStatus = text("", 14f).apply { contentDescription = "Received test sound" }
        content.addView(StickerTestField(this, { received.setImageBitmap(it); message("Sticker received · nothing was sent") }, { audioStatus.text = "Sound attached · ${soundTime(it)} · nothing was sent or played" }).apply {
            hint = "Try typing or inserting a sticker here"; contentDescription = "Try Palette Keyboard"; textSize = 15f; setSingleLine()
            setTextColor(S.ink); setHintTextColor(S.muted); background = S.shape(this@MainActivity, Color.WHITE, 18, S.line); setPadding(dp(16), dp(12), dp(16), dp(12))
        }, full(64))
        content.addView(received, full(120))
        content.addView(audioStatus, full(-2))
        content.addView(text("Tap the sticker icon at the left of the keyboard toolbar to replace the keys with your collection. Choose Stickers or Sounds. Search opens local search typing; Done returns to results. Tap the keyboard icon to return to normal typing.\n\nThis test field accepts PNG stickers and WAV sounds and never sends or plays anything. Other apps decide whether their fields accept attachments.\n\nPhoto editing stays in Palette. Saved PNGs are local. Automatic cutout and your saved library work offline. Photos stay on your device.", 14f))
        content.addView(S.eyebrow(this, "VERSION"))
        content.addView(text(helium314.keyboard.settings.screens.appReleaseDetails(this), 16f))
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_SOUND && resultCode == RESULT_OK) data?.data?.let { importSound(it) }
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK) data?.data?.let { importPhoto(it) }
        if (requestCode == EXPORT_PNG) {
            val id = exportId; exportId = null
            val uri = data?.data
            if (resultCode == RESULT_OK && id != null && uri != null) worker.execute {
                try {
                    val item = requireNotNull(repository.find(id))
                    contentResolver.openOutputStream(uri).use { output -> requireNotNull(output); repository.file(item).inputStream().use { it.copyTo(output) } }
                    main.post { if (!isDestroyed) message("Media exported") }
                } catch (_: Exception) { main.post { if (!isDestroyed) message("Could not export the item") } }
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
    private fun text(value: String, size: Float) = S.label(this, value, size, if (size >= 20) S.ink else S.muted, size >= 20)
    private fun button(title: String, primary: Boolean = false, icon: String? = null, action: () -> Unit) = S.button(this, title, primary, icon) {
        if (!session.busy) { session.notice = null; action() }
    }.apply {
        isEnabled = !session.busy
    }
    private fun field(hintText: String, value: String, change: (String) -> Unit) = S.field(this, hintText, value).apply {
        isEnabled = !session.busy
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { change(s.toString()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    private fun full(height: Int) = LinearLayout.LayoutParams(-1, if (height < 0) height else dp(height)).apply { setMargins(0, dp(4), 0, dp(4)) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun message(value: String) { Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
    companion object {
        private const val PICK_SOUND = 12
        private const val PICK_PHOTO = 10
        private const val EXPORT_PNG = 11
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
    }
}
