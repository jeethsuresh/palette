// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import cool.gravitas.palette.ui.StudioStyle as S

class StickerLayerAdjustments(
    context: Context,
    private val composition: StickerComposition,
    private val index: Int,
    private val onChange: () -> Unit,
) : LinearLayout(context) {
    private val rotationLabel = S.label(context, "", 14f, bold = true)
    private val outlineLabel = S.label(context, "", 14f, bold = true)
    private val rotation = slider(360, "Layer rotation")
    private val outline = slider(MAX_STICKER_OUTLINE, "Outline width")
    private val preview = object : View(context) {
        private val bounds = RectF()

        override fun onDraw(canvas: Canvas) {
            val placement = composition.placement(index)
            composition.bounds(index, bounds)
            val scale = minOf(width, height) * .65f / placement.size
            canvas.translate(width / 2f, height / 2f)
            canvas.scale(scale, scale)
            canvas.translate(-bounds.centerX(), -bounds.centerY())
            composition.drawLayer(canvas, index)
        }
    }.apply { background = S.shape(context, S.lilac, 18) }

    init {
        orientation = VERTICAL
        setPadding(dp(20), dp(4), dp(20), dp(8))
        addView(preview, LayoutParams(-1, dp(100)))
        addView(rotationLabel)
        addView(rotation, LayoutParams(-1, dp(40)))
        addView(LinearLayout(context).apply {
            addView(action("−90°", "Rotate left 90 degrees") { turn(-90) }, buttonLayout())
            addView(action("+90°", "Rotate right 90 degrees") { turn(90) }, buttonLayout())
        })
        addView(outlineLabel)
        addView(outline, LayoutParams(-1, dp(40)))
        addView(LinearLayout(context).apply {
            addView(action("Original", "Restore original outline") { setOutline(StickerComposition.ORIGINAL_OUTLINE) }, buttonLayout())
            addView(action("No outline", "Remove the layer outline") { setOutline(0) }, buttonLayout())
        })
        if (!composition.hasEditableBase(index)) {
            addView(S.label(context, "On older stickers, outline removal can also remove white detail at the edge.", 13f, S.muted))
        }
        rotation.setOnSeekBarChangeListener(listener { setRotation(it - 180) })
        outline.setOnSeekBarChangeListener(listener { setOutline(it) })
        refresh()
    }

    private fun turn(step: Int) {
        val angle = composition.placement(index).rotation + step
        setRotation(Math.floorMod(angle + 180, 360) - 180)
    }

    private fun setRotation(value: Int) = change(value, composition.placement(index).outline)
    private fun setOutline(value: Int) = change(composition.placement(index).rotation, value)

    private fun change(angle: Int, width: Int) {
        composition.setAppearance(index, angle, width)
        refresh()
        onChange()
    }

    private fun refresh() {
        val placement = composition.placement(index)
        rotationLabel.text = "Rotation · ${placement.rotation}°"
        rotation.progress = placement.rotation + 180
        val widthLabel = when (placement.outline) {
            StickerComposition.ORIGINAL_OUTLINE -> "Original"
            0 -> "None"
            else -> placement.outline.toString()
        }
        outlineLabel.text = "Outline · $widthLabel"
        outline.progress = maxOf(0, placement.outline)
        preview.invalidate()
    }

    private fun slider(maximum: Int, label: String) = SeekBar(context).apply {
        max = maximum
        contentDescription = label
    }

    private fun listener(change: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(control: SeekBar) = Unit
        override fun onStopTrackingTouch(control: SeekBar) = Unit
        override fun onProgressChanged(control: SeekBar, progress: Int, fromUser: Boolean) {
            if (fromUser) change(progress)
        }
    }

    private fun action(title: String, description: String, click: () -> Unit) =
        S.button(context, title, action = click).apply { contentDescription = description }

    private fun buttonLayout() = LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
    private fun dp(value: Int) = S.dp(context, value)
}
