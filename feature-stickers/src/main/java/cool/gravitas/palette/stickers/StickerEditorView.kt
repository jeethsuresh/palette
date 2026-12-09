// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Bitmap
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.*

class StickerDraft(
    val id: String,
    val document: StickerDocument,
    var name: String = "",
    var tags: String = "",
    var collection: String = "My stickers",
    var restoring: Boolean = false,
    var brushSize: Int = 30,
)

/** Sticker-specific controls live with the editor engine, outside the app shell and IME. */
class StickerEditorView(
    context: Context,
    draft: StickerDraft,
    busy: Boolean,
    onSave: () -> Unit,
    onAutoCutout: () -> Unit,
    onDiscard: () -> Unit,
    onReset: () -> Unit,
    onPreview: (Bitmap) -> Unit,
    onMessage: (String) -> Unit,
) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        val document = draft.document
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply { addView(content) }, LayoutParams(-1, 0, 1f))
        content.addView(label("Make it yours", 24f))
        content.addView(label("Cut out, tidy up, and give it a name.", 14f))
        val canvas = StickerCanvas(context, document).apply { isEnabled = !busy; restore = draft.restoring; brushSize = draft.brushSize.toFloat() }
        content.addView(canvas, full(280))
        val modes = row()
        lateinit var erase: Button
        lateinit var restore: Button
        erase = action(if (!draft.restoring) "• Erase" else "Erase", busy) {
            draft.restoring = false; canvas.restore = false; erase.text = "• Erase"; restore.text = "Restore"
        }
        restore = action(if (draft.restoring) "• Restore" else "Restore", busy) {
            draft.restoring = true; canvas.restore = true; restore.text = "• Restore"; erase.text = "Erase"
        }
        modes.addView(erase, weighted()); modes.addView(restore, weighted())
        modes.addView(action("Auto cutout", busy, onAutoCutout), weighted()); content.addView(modes)
        val history = row()
        lateinit var undo: Button
        lateinit var redo: Button
        fun refreshHistory() { undo.isEnabled = document.canUndo && !busy; redo.isEnabled = document.canRedo && !busy }
        undo = action("Undo", busy) { document.undo(); canvas.refresh(); refreshHistory() }
        redo = action("Redo", busy) { document.redo(); canvas.refresh(); refreshHistory() }
        refreshHistory()
        history.addView(undo, weighted()); history.addView(redo, weighted())
        history.addView(action("Reset", busy, onReset), weighted()); content.addView(history)
        canvas.onEdited = { refreshHistory() }
        content.addView(label("Brush size", 13f))
        content.addView(SeekBar(context).apply {
            max = 70; progress = draft.brushSize - 5; contentDescription = "Brush size"; isEnabled = !busy
            setOnSeekBarChangeListener(slider { draft.brushSize = it + 5; canvas.brushSize = draft.brushSize.toFloat() })
        }, full(44))
        content.addView(label("White outline", 13f))
        content.addView(SeekBar(context).apply {
            max = 20; progress = document.outline; contentDescription = "White outline width"; isEnabled = !busy
            setOnSeekBarChangeListener(slider { document.outline = it })
        }, full(44))
        content.addView(field("Sticker name", draft.name, busy) { draft.name = it }, full(52))
        content.addView(field("Tags, separated by commas", draft.tags, busy) { draft.tags = it }, full(52))
        content.addView(field("Collection", draft.collection, busy) { draft.collection = it }, full(52))
        content.addView(action("Preview sticker", busy) {
            try { onPreview(document.render()) }
            catch (error: IllegalArgumentException) { onMessage(error.message ?: "Restore part of the photo first") }
        }, full(52))
        content.addView(action("Discard draft", busy, onDiscard), full(48))
        addView(action("Save sticker", busy, onSave), full(56))
    }

    private fun label(value: String, size: Float) = TextView(context).apply { text = value; textSize = size; setPadding(0, dp(6), 0, dp(6)) }
    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun action(title: String, busy: Boolean, run: () -> Unit) = Button(context).apply { text = title; textSize = 12f; isAllCaps = false; isEnabled = !busy; setOnClickListener { if (!busy) run() } }
    private fun field(title: String, value: String, busy: Boolean, change: (String) -> Unit) = EditText(context).apply {
        hint = title; contentDescription = title; textSize = 15f; setSingleLine(); setText(value); isEnabled = !busy
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { change(s.toString()) }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    private fun slider(change: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(view: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) change(value) }
        override fun onStartTrackingTouch(view: SeekBar?) {}
        override fun onStopTrackingTouch(view: SeekBar?) {}
    }
    private fun full(height: Int) = LayoutParams(-1, dp(height)).apply { setMargins(0, dp(4), 0, dp(4)) }
    private fun weighted() = LayoutParams(0, dp(48), 1f)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
