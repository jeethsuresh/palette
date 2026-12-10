// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.*
import cool.gravitas.palette.ui.StudioStyle as S
import cool.gravitas.palette.ui.StudioIcon

enum class EditorTool { MASK, ERASE, RESTORE }

class StickerDraft(
    val id: String,
    val document: StickerDocument,
    var name: String = "",
    var tags: String = "",
    var collection: String = "My stickers",
    var tool: EditorTool = EditorTool.MASK,
    var brushSize: Int = 36,
    var subtractMask: Boolean = false,
)

/** The sticker studio stays independent of the app shell and typing engine. */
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
        val content = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0, 0, 0, dp(16)) }
        addView(ScrollView(context).apply { isFillViewport = false; clipToPadding = false; addView(content) }, LayoutParams(-1, 0, 1f))
        content.addView(S.eyebrow(context, "THE STICKER STUDIO"))
        val title = row()
        title.addView(S.label(context, "Make it stick.", 34f, bold = true), LayoutParams(0, -2, 1f))
        title.addView(S.label(context, "✦", 32f, S.purple))
        content.addView(title)
        val hint = S.label(context, "", 13f, S.muted)
        content.addView(hint, full(-2))
        val canvas = StickerCanvas(context, document).apply { isEnabled = !busy; brushSize = draft.brushSize.toFloat() }
        val stageHeight = (resources.displayMetrics.heightPixels / resources.displayMetrics.density - 420).toInt().coerceIn(190, 318)
        content.addView(canvas, full(stageHeight))
        val modes = row()
        val tools = mutableMapOf<EditorTool, Button>()
        val maskActions = row()
        lateinit var undo: Button
        lateinit var redo: Button
        lateinit var clearMask: Button
        lateinit var addMask: Button
        lateinit var subtractMask: Button
        fun refresh() {
            if (!document.hasInclusion) draft.subtractMask = false
            canvas.tool = when (draft.tool) {
                EditorTool.MASK -> if (draft.subtractMask) StrokeTool.MASK_REMOVE else StrokeTool.MASK_ADD
                EditorTool.ERASE -> StrokeTool.ERASE
                EditorTool.RESTORE -> StrokeTool.RESTORE
            }
            tools.forEach { (tool, button) -> S.select(button, draft.tool == tool) }
            maskActions.visibility = if (draft.tool == EditorTool.MASK) VISIBLE else GONE
            S.select(addMask, !draft.subtractMask); S.select(subtractMask, draft.subtractMask)
            clearMask.isEnabled = document.hasInclusion && !busy
            subtractMask.isEnabled = document.hasInclusion && !busy
            undo.isEnabled = document.canUndo && !busy; undo.alpha = if (undo.isEnabled) 1f else .35f
            redo.isEnabled = document.canRedo && !busy; redo.alpha = if (redo.isEnabled) 1f else .35f
            hint.text = when (draft.tool) {
                EditorTool.MASK -> "Pink must stay. Unmarked areas are decided by cutout."
                EditorTool.ERASE -> "Red must go. Erase unwanted parts, then run cutout again."
                EditorTool.RESTORE -> "Clear keep and erase marks. Cutout can decide these areas again."
            }
        }
        listOf(Triple(EditorTool.MASK, "Mask", "mask"), Triple(EditorTool.ERASE, "Erase", "erase"), Triple(EditorTool.RESTORE, "Unmark", "restore")).forEach { (tool, label, icon) ->
            val button = S.button(context, label) { draft.tool = tool; refresh(); canvas.refresh() }.apply {
                textSize = 12f; isEnabled = !busy
                setPadding(dp(4), dp(7), dp(4), dp(7))
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, StudioIcon(icon, S.ink, dp(20)), null, null)
                compoundDrawablePadding = dp(3)
                contentDescription = "$label tool"
            }
            tools[tool] = button; modes.addView(button, weighted(64))
        }
        content.addView(modes, full(72))
        addMask = action("Add", busy) { draft.subtractMask = false; refresh() }
        subtractMask = action("Subtract", busy) { draft.subtractMask = true; refresh() }
        clearMask = action("Clear keep", busy) { document.clearInclusion(); canvas.refresh(); refresh() }
        maskActions.addView(addMask, weighted()); maskActions.addView(subtractMask, weighted()); maskActions.addView(clearMask, weighted())
        content.addView(maskActions, full(52))
        val history = row()
        undo = action("Undo", busy, "undo") { document.undo(); canvas.refresh(); refresh() }
        redo = action("Redo", busy, "redo") { document.redo(); canvas.refresh(); refresh() }
        history.addView(undo, weighted()); history.addView(redo, weighted())
        history.addView(action("Reset", busy, run = onReset), weighted())
        content.addView(history, full(52))
        canvas.onEdited = { refresh() }
        refresh()
        val brushLabel = S.label(context, "Brush size   ${draft.brushSize}", 13f, S.muted, true)
        content.addView(brushLabel)
        content.addView(SeekBar(context).apply {
            max = 70; progress = draft.brushSize - 5; contentDescription = "Brush size"; isEnabled = !busy
            thumbTintList = android.content.res.ColorStateList.valueOf(S.purple)
            progressTintList = android.content.res.ColorStateList.valueOf(S.purple)
            setOnSeekBarChangeListener(slider { draft.brushSize = it + 5; canvas.brushSize = draft.brushSize.toFloat(); brushLabel.text = "Brush size   ${draft.brushSize}" })
        }, full(40))
        content.addView(S.button(context, if (busy) "Working on your sticker…" else if (document.automaticMask != null) "Cutout again" else "Auto cutout", true, "sparkle", onAutoCutout).apply { isEnabled = !busy; contentDescription = "Auto cutout" }, full(56))
        content.addView(S.label(context, "Mask / erase → cutout → refine → cutout again.", 12f, S.muted).apply { gravity = Gravity.CENTER }, full(-2))
        content.addView(S.label(context, "Finishing touches", 23f, bold = true).apply { setPadding(0, dp(20), 0, dp(12)) })
        val outlineLabel = S.label(context, "White outline   ${document.outline}", 13f, S.muted, true)
        content.addView(outlineLabel)
        content.addView(SeekBar(context).apply {
            max = 20; progress = document.outline; contentDescription = "White outline width"; isEnabled = !busy
            thumbTintList = android.content.res.ColorStateList.valueOf(S.purple)
            progressTintList = android.content.res.ColorStateList.valueOf(S.purple)
            setOnSeekBarChangeListener(slider { document.outline = it; outlineLabel.text = "White outline   $it" })
        }, full(40))
        fun input(label: String, value: String, change: (String) -> Unit) {
            content.addView(S.label(context, label, 12f, S.muted, true))
            content.addView(field(label, value, busy, change), full(54))
        }
        input("Sticker name", draft.name) { draft.name = it }
        input("Tags, separated by commas", draft.tags) { draft.tags = it }
        input("Collection", draft.collection) { draft.collection = it }
        content.addView(action("Preview sticker", busy, "sparkle") {
            try { onPreview(document.render()) }
            catch (error: IllegalArgumentException) { onMessage(error.message ?: "Add a keep mark or unmark an erased area") }
        }, full(52))
        content.addView(action("Discard draft", busy, "trash", onDiscard), full(52))
        addView(S.button(context, "Save sticker", true, "add", onSave).apply { isEnabled = !busy }, full(56))
    }

    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun action(title: String, busy: Boolean, icon: String? = null, run: () -> Unit) = S.button(context, title, icon = icon, action = run).apply { textSize = 12f; isEnabled = !busy; setPadding(dp(10), dp(6), dp(10), dp(6)) }
    private fun field(title: String, value: String, busy: Boolean, change: (String) -> Unit) = S.field(context, title, value).apply {
        isEnabled = !busy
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
    private fun full(height: Int) = LayoutParams(-1, if (height < 0) height else dp(height)).apply { setMargins(0, dp(4), 0, dp(4)) }
    private fun weighted(height: Int = 48) = LayoutParams(0, dp(height), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
    private fun dp(value: Int) = S.dp(context, value)
}
