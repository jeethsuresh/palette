// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.sounds

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import cool.gravitas.palette.media.*
import cool.gravitas.palette.playback.ClipPlayer
import cool.gravitas.palette.ui.StudioStyle as S
import java.io.File

class SoundBrowseState(var query: String = "", var filter: LibraryFilter = LibraryFilter.ALL)
class SoundDetails(item: MediaItem) {
    var name = item.name; var tags = item.tags.joinToString(", "); var collection = item.collection
}

private fun Context.dp(n: Int) = S.dp(this, n)
private fun Context.full(n: Int) = LinearLayout.LayoutParams(-1, if (n < 0) n else dp(n)).apply { setMargins(0, dp(4), 0, dp(4)) }
private fun Context.row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
private fun Context.field(label: String, value: String, enabled: Boolean, change: (String) -> Unit) = S.field(this, label, value).apply {
    isEnabled = enabled
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { change(s.toString()) }
        override fun afterTextChanged(s: Editable?) {}
    })
}

class SoundLibraryView(context: Context, items: List<MediaItem>, state: SoundBrowseState,
    private val player: ClipPlayer, file: (MediaItem) -> File, onImport: () -> Unit, onOpen: (MediaItem) -> Unit,
) : ScrollView(context) {
    private val previews = mutableMapOf<String, Button>()
    private val itemsById = items.associate { it.id to it.name }
    init {
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }; addView(content)
        content.addView(S.eyebrow(context, "YOUR POCKET SOUNDBOARD"))
        content.addView(S.label(context, "Little clips.\nLoud personality.", 30f, bold = true))
        val count = items.count { it.featureId == PaletteFeatures.sounds.id }
        content.addView(S.label(context, "$count ${if (count == 1) "sound" else "sounds"} · a mood for every moment", 13f, S.muted))
        content.addView(S.button(context, "Import a sound", true, "add", onImport), context.full(56))
        content.addView(S.label(context, "Import up to 60 seconds. Keep a clip up to 30 seconds. MP3, M4A, OGG, WAV and FLAC use your device’s audio support.", 13f, S.muted))
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            grid.removeAllViews(); previews.clear()
            val entries = items.search(PaletteFeatures.sounds.id, state.query, state.filter)
            if (entries.isEmpty()) grid.addView(S.label(context, "Your next sound starts here.\nImport a clip or try another search.", 21f, bold = true).apply {
                background = S.shape(context, S.lilac, 24); setPadding(context.dp(20), context.dp(24), context.dp(20), context.dp(24))
            }, context.full(-2))
            entries.forEachIndexed { index, item ->
                val card = context.row().apply { background = S.ripple(context, S.tiles[index % S.tiles.size], 22); setPadding(context.dp(12), context.dp(8), context.dp(8), context.dp(8)) }
                val title = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; contentDescription = "Open sound ${item.name}"; isFocusable = true; setOnClickListener { onOpen(item) } }
                title.addView(S.label(context, (if (item.favorite) "★ " else "") + item.name, 18f, bold = true))
                title.addView(S.label(context, "${soundTime(item.durationMs)} · ${item.collection}", 12f, S.muted))
                card.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
                val play = S.button(context, "Play") { player.toggle(item.id, file(item)) }.apply { contentDescription = "Play sound ${item.name}" }
                previews[item.id] = play; card.addView(play, LinearLayout.LayoutParams(context.dp(76), context.dp(48)))
                grid.addView(card, context.full(-2))
            }
            refreshPlayback()
        }
        val filters = context.row()
        val choices = mutableMapOf<LibraryFilter, Button>()
        listOf("All" to LibraryFilter.ALL, "Favorites" to LibraryFilter.FAVORITES, "Recent" to LibraryFilter.RECENT).forEach { (text, filter) ->
            val button = S.button(context, text) { state.filter = filter; choices.forEach { (value, b) -> S.select(b, value == filter) }; refresh() }.apply { textSize = 12f }
            choices[filter] = button; S.select(button, filter == state.filter)
            filters.addView(button, LinearLayout.LayoutParams(0, context.dp(48), 1f))
        }
        content.addView(filters, context.full(52))
        content.addView(context.field("Search sounds, tags or collections", state.query, true) { state.query = it; refresh() }, context.full(52))
        content.addView(grid); refresh()
    }
    private fun refreshPlayback() { previews.forEach { (id, button) ->
        val active = player.activeKey == id
        button.text = if (active) "Stop" else "Play"
        button.isActivated = active && player.isPlaying
        button.contentDescription = "${if (active) "Stop" else "Play"} sound ${itemsById[id].orEmpty()}"
    } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); player.onChanged = ::refreshPlayback; refreshPlayback() }
    override fun onDetachedFromWindow() { player.onChanged = {}; super.onDetachedFromWindow() }
}

class SoundEditorView(context: Context, private val draft: SoundDraft, busy: Boolean,
    private val player: ClipPlayer, onSave: () -> Unit, onDiscard: () -> Unit,
) : LinearLayout(context) {
    private val preview: Button
    init {
        orientation = VERTICAL
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply { addView(content) }, LayoutParams(-1, 0, 1f))
        content.addView(S.eyebrow(context, "THE SOUND STUDIO"))
        content.addView(S.label(context, "Make some noise.", 32f, bold = true))
        content.addView(S.label(context, "Keep your favorite moment. The original stays available while you trim.", 14f, S.muted))
        val wave = SoundWaveView(context, draft)
        content.addView(wave, context.full(130))
        val range = S.label(context, "", 14f, bold = true)
        content.addView(range)
        lateinit var start: SeekBar; lateinit var end: SeekBar; lateinit var save: Button
        fun update() {
            range.text = "${soundTime(draft.startMs.toLong())} → ${soundTime(draft.endMs.toLong())} · ${soundTime((draft.endMs - draft.startMs).toLong())}"
            save.isEnabled = !busy && draft.validRange
            preview.isEnabled = !busy && draft.validRange
            wave.invalidate()
        }
        fun slider(label: String, value: Int, changed: (Int) -> Unit): SeekBar {
            content.addView(S.label(context, label, 13f, S.muted))
            return SeekBar(context).apply {
                max = draft.sound.durationMs.toInt(); progress = value; isEnabled = !busy; contentDescription = label
                progressTintList = android.content.res.ColorStateList.valueOf(S.purple)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(view: SeekBar, value: Int, user: Boolean) { if (user) { player.stop(); changed(value); update() } }
                    override fun onStartTrackingTouch(view: SeekBar) {}
                    override fun onStopTrackingTouch(view: SeekBar) {}
                })
                content.addView(this, context.full(40))
            }
        }
        start = slider("Clip start", draft.startMs) { draft.startMs = minOf(it, draft.endMs - 50).coerceAtLeast(0); start.progress = draft.startMs }
        end = slider("Clip end", draft.endMs) { draft.endMs = maxOf(it, draft.startMs + 50).coerceAtMost(draft.sound.durationMs.toInt()); end.progress = draft.endMs }
        content.addView(S.label(context, "Choose 0.05–30 seconds. Resetting the range never changes the original.", 12f, S.muted))
        preview = S.button(context, "Play selection", icon = "play") { if (draft.validRange) player.toggle(draft.id, draft.source, draft.startMs, draft.endMs) }.apply { isEnabled = !busy }
        content.addView(preview, context.full(52))
        content.addView(S.button(context, "Reset range") { player.stop(); draft.startMs = 0; draft.endMs = minOf(30_000, draft.sound.durationMs.toInt()); start.progress = 0; end.progress = draft.endMs; update() }.apply { isEnabled = !busy }, context.full(48))
        content.addView(context.field("Sound name", draft.name, !busy) { draft.name = it }, context.full(54))
        content.addView(context.field("Tags, separated by commas", draft.tags, !busy) { draft.tags = it }, context.full(54))
        content.addView(context.field("Collection", draft.collection, !busy) { draft.collection = it }, context.full(54))
        content.addView(S.button(context, "Discard sound draft", icon = "trash", action = onDiscard).apply { isEnabled = !busy }, context.full(48))
        save = S.button(context, "Save sound", true, "add", onSave)
        addView(save, context.full(56)); update()
    }
    private fun refreshPlayback() { preview.text = if (player.activeKey == draft.id) "Stop preview" else "Play selection"; preview.isActivated = player.activeKey == draft.id && player.isPlaying }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); player.onChanged = ::refreshPlayback; refreshPlayback() }
    override fun onDetachedFromWindow() { player.onChanged = {}; super.onDetachedFromWindow() }
}

class SoundDetailView(context: Context, private val item: MediaItem, details: SoundDetails, busy: Boolean,
    private val player: ClipPlayer, file: File, onSave: () -> Unit, onFavorite: () -> Unit,
    onTrim: () -> Unit, onShare: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit,
) : ScrollView(context) {
    private val preview: Button
    init {
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }; addView(content)
        content.addView(S.eyebrow(context, "FRESH FROM YOUR SOUND STUDIO"))
        content.addView(S.label(context, item.name, 32f, bold = true))
        content.addView(S.label(context, "${soundTime(item.durationMs)} · ${item.collection}", 14f, S.muted))
        content.addView(SoundBadge(context), context.full(92))
        preview = S.button(context, "Play sound", true, "play") { player.toggle(item.id, file) }.apply { isEnabled = !busy; contentDescription = "Play sound ${item.name}" }
        content.addView(preview, context.full(56))
        content.addView(S.button(context, if (item.favorite) "Remove favorite" else "Add favorite", icon = "heart", action = onFavorite), context.full(52))
        content.addView(S.label(context, "Make it yours", 23f, bold = true))
        content.addView(context.field("Sound name", details.name, !busy) { details.name = it }, context.full(54))
        content.addView(context.field("Tags, separated by commas", details.tags, !busy) { details.tags = it }, context.full(54))
        content.addView(context.field("Collection", details.collection, !busy) { details.collection = it }, context.full(54))
        content.addView(S.button(context, "Save sound details", icon = "check", action = onSave).apply { isEnabled = !busy }, context.full(52))
        content.addView(S.button(context, "Trim a copy", action = onTrim).apply { isEnabled = !busy }, context.full(48))
        content.addView(S.button(context, "Share sound", icon = "share", action = onShare).apply { isEnabled = !busy }, context.full(52))
        content.addView(S.button(context, "Export WAV", icon = "download", action = onExport).apply { isEnabled = !busy }, context.full(52))
        content.addView(S.button(context, "Delete sound", icon = "trash", action = onDelete).apply { isEnabled = !busy }, context.full(52))
        content.addView(S.label(context, "Play here or in your keyboard. Insert attaches the audio only in fields that accept WAV sounds; Share works from the main app.", 13f, S.muted))
    }
    private fun refreshPlayback() { preview.text = if (player.activeKey == item.id) "Stop sound" else "Play sound"; preview.isActivated = player.activeKey == item.id && player.isPlaying; preview.contentDescription = "${if (player.activeKey == item.id) "Stop" else "Play"} sound ${item.name}" }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); player.onChanged = ::refreshPlayback; refreshPlayback() }
    override fun onDetachedFromWindow() { player.onChanged = {}; super.onDetachedFromWindow() }
}

private class SoundWaveView(context: Context, private val draft: SoundDraft) : View(context) {
    private val bars = draft.sound.waveform()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); canvas.drawColor(S.lilac)
        val step = width.toFloat() / (bars.size + 2); paint.strokeWidth = maxOf(2f, step * .5f)
        bars.forEachIndexed { i, value ->
            val time = i.toLong() * draft.sound.durationMs / bars.size
            paint.color = if (time in draft.startMs.toLong()..draft.endMs.toLong()) S.purple else S.muted
            val x = (i + 1.5f) * step; val half = (height * .37f * value).coerceAtLeast(3f)
            canvas.drawLine(x, height / 2f - half, x, height / 2f + half, paint)
        }
    }
}
private class SoundBadge(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(S.lilac); paint.color = S.purple; paint.strokeWidth = context.dp(6).toFloat()
        for (i in 0..20) { val h = (10 + (i * 17 % 37)) * resources.displayMetrics.density; val x = width / 2f + (i - 10) * context.dp(11); canvas.drawLine(x, height / 2f - h / 2, x, height / 2f + h / 2, paint) }
    }
}
