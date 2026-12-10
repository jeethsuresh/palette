// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.stickers

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import cool.gravitas.palette.ui.StudioStyle as S

class StickerCompositionView(
    context: Context,
    private val composition: StickerComposition,
    private val busy: Boolean,
    onAdd: () -> Unit,
    onAdjust: (Int, () -> Unit) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) : LinearLayout(context) {
    private val workspace = CompositionCanvas(context, composition, ::refreshLayers).apply { isEnabled = !busy }
    private val layers = LinearLayout(context)
    private val layerScroll = HorizontalScrollView(context).apply { addView(layers) }
    private val backward = S.button(context, "Lower") { composition.moveLayer(-1); refreshLayers() }
    private val forward = S.button(context, "Raise") { composition.moveLayer(1); refreshLayers() }
    private val adjust = S.button(context, "Adjust") { onAdjust(composition.selectedIndex, workspace::invalidate) }
    private val remove = S.button(context, "Remove") { composition.removeSelected(); refreshLayers() }
    private val save = S.button(context, "Save as new", true, "check", onSave)
    private val add = S.button(context, "Add sticker", icon = "add", action = onAdd)

    init {
        orientation = VERTICAL
        val content = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply {
            isFillViewport = true
            addView(content)
        }, LayoutParams(-1, 0, 1f))
        content.addView(S.label(context, "Sticker studio", 27f, bold = true))
        content.addView(S.label(context, "Drag a sticker to move it. Drag its corner to resize.", 13f, S.muted))
        content.addView(workspace, LayoutParams(-1, -2))
        content.addView(S.label(context, "Layers", 16f, bold = true))
        content.addView(layerScroll, LayoutParams(-1, -2))
        content.addView(LinearLayout(context).apply {
            addView(backward.apply { contentDescription = "Move layer backward" }, toolLayout(backward))
            addView(forward.apply { contentDescription = "Move layer forward" }, toolLayout(forward))
            addView(adjust.apply { contentDescription = "Rotate or outline selected layer" }, toolLayout(adjust))
            addView(remove.apply { contentDescription = "Remove selected layer" }, toolLayout(remove))
        })
        content.addView(S.button(context, "Discard draft", action = onDiscard).apply { isEnabled = !busy })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(add, buttonLayout())
            addView(save, buttonLayout())
        })
        refreshLayers()
    }

    private fun refreshLayers() {
        layers.removeAllViews()
        val selected = composition.selectedIndex
        val count = composition.layerCount
        var selectedButton: Button? = null
        for (index in count - 1 downTo 0) {
            val chip = S.button(context, composition.name(index)) {
                composition.select(index)
                refreshSelection()
            }.apply {
                isEnabled = !busy
                maxWidth = S.dp(context, 172)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                contentDescription = "${composition.name(index)}, layer ${index + 1} of $count"
            }
            layers.addView(chip, LayoutParams(-2, dp(48)).apply { marginEnd = dp(6) })
            if (index == selected) selectedButton = chip
        }
        if (count == 0) layers.addView(S.label(context, "No stickers added", 14f, S.muted))
        refreshSelection()
        selectedButton?.let { button ->
            layerScroll.post {
                if (button.parent == layers && (button.left < layerScroll.scrollX || button.right > layerScroll.scrollX + layerScroll.width)) {
                    layerScroll.smoothScrollTo(button.left, 0)
                }
            }
        }
    }

    private fun refreshSelection() {
        val selected = composition.selectedIndex
        val count = composition.layerCount
        for (position in 0 until count) {
            S.select(layers.getChildAt(position) as Button, count - 1 - position == selected)
        }
        backward.isEnabled = !busy && selected > 0
        forward.isEnabled = !busy && selected in 0 until count - 1
        adjust.isEnabled = !busy && selected >= 0
        remove.isEnabled = !busy && selected >= 0
        add.isEnabled = !busy && composition.canAdd
        save.isEnabled = !busy && count > 0
        workspace.invalidate()
    }

    private fun buttonLayout() = LayoutParams(0, dp(50), 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) }
    private fun toolLayout(button: Button): LayoutParams {
        button.setPadding(dp(4), dp(8), dp(4), dp(8))
        return buttonLayout()
    }
    private fun dp(value: Int) = S.dp(context, value)
}
