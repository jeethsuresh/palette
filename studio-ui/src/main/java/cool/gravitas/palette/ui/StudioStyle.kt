// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.ui

import android.content.Context
import android.content.res.ColorStateList
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*

/** Presentation only: shared by the studio and selector, with no media/model dependency. */
object StudioStyle {
    val ink = Color.rgb(39, 31, 56)
    val muted = Color.rgb(112, 102, 129)
    val paper = Color.rgb(250, 247, 253)
    val lilac = Color.rgb(231, 220, 255)
    val purple = Color.rgb(109, 69, 189)
    val pink = Color.rgb(255, 119, 168)
    val peach = Color.rgb(255, 221, 200)
    val lime = Color.rgb(223, 243, 161)
    val line = Color.rgb(232, 225, 239)
    val tiles = intArrayOf(lilac, peach, lime, Color.rgb(220, 237, 255))
    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
    fun shape(context: Context, color: Int, radius: Int = 22, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(context, radius).toFloat()
        stroke?.let { setStroke(dp(context, 1), it) }
    }
    fun ripple(context: Context, color: Int, radius: Int = 22, stroke: Int? = null) = RippleDrawable(
        ColorStateList.valueOf(0x226D45BD), shape(context, color, radius, stroke), shape(context, Color.WHITE, radius),
    )
    fun label(context: Context, value: String, size: Float = 15f, color: Int = ink, bold: Boolean = false) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(dp(context, 3).toFloat(), 1f)
        setPadding(0, dp(context, 5), 0, dp(context, 5))
    }
    fun eyebrow(context: Context, value: String) = label(context, value, 11f, muted, true).apply { letterSpacing = .16f }
    fun button(context: Context, title: String, primary: Boolean = false, icon: String? = null, action: () -> Unit) = StudioButton(context).apply {
        text = title; textSize = 14f; isAllCaps = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (primary) Color.WHITE else ink)
        background = ripple(context, if (primary) ink else Color.WHITE, 18, if (primary) null else line)
        minWidth = 0; minimumWidth = 0; minHeight = dp(context, 48); minimumHeight = dp(context, 48)
        setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
        stateListAnimator = null
        elevation = if (primary) dp(context, 3).toFloat() else 0f
        icon?.let { setCompoundDrawablesRelativeWithIntrinsicBounds(StudioIcon(it, if (primary) Color.WHITE else ink, dp(context, 20)), null, null, null); compoundDrawablePadding = dp(context, 8) }
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); action() }
    }
    fun select(button: Button, selected: Boolean) {
        button.isSelected = selected
        button.background = ripple(button.context, if (selected) ink else Color.WHITE, 16, if (selected) null else line)
        button.setTextColor(if (selected) Color.WHITE else muted)
        button.compoundDrawablesRelative.filterNotNull().forEach { it.setTint(if (selected) Color.WHITE else muted) }
    }
    fun field(context: Context, hintText: String, value: String) = EditText(context).apply {
        hint = hintText; contentDescription = hintText; textSize = 15f; setTextColor(ink); setHintTextColor(muted)
        setSingleLine(); setText(value); background = shape(context, Color.WHITE, 18, line)
        setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
        backgroundTintList = null
    }
    /** Called only after an actual save, never while restoring a destination. */
    fun celebrate(view: View) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        view.post {
            if (!view.isAttachedToWindow) return@post
            val confetti = ConfettiDrawable(view.width, view.height, view.resources.displayMetrics.density)
            confetti.setBounds(0, 0, view.width, view.height); view.overlay.add(confetti)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 650
                addUpdateListener { confetti.progress = it.animatedValue as Float; confetti.invalidateSelf() }
                addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(animation: Animator) { view.overlay.remove(confetti) } })
                start()
            }
        }
    }
}

class StudioButton(context: Context) : Button(context) {
    override fun setEnabled(enabled: Boolean) { super.setEnabled(enabled); alpha = if (enabled) 1f else .4f }
    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        if (isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
            animate().scaleX(if (pressed) .97f else 1f).scaleY(if (pressed) .97f else 1f)
                .setInterpolator(OvershootInterpolator(if (pressed) 0f else 1.5f)).setDuration(if (pressed) 80 else 200).start()
        }
    }
}

private class ConfettiDrawable(private val width: Int, private val height: Int, private val density: Float) : Drawable() {
    var progress = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        for (i in 0 until 18) {
            val t = progress
            val direction = (i % 9 - 4) / 4f
            val x = width * .5f + direction * width * .55f * t
            val y = height * .35f - (100 + i % 3 * 35) * density * t + 230 * density * t * t
            paint.color = StudioStyle.tiles[i % StudioStyle.tiles.size]
            paint.alpha = (255 * (1 - t)).toInt()
            canvas.save(); canvas.rotate(i * 35f + 180 * t, x, y)
            canvas.drawRoundRect(x - 3 * density, y - 6 * density, x + 3 * density, y + 6 * density, 2 * density, 2 * density, paint)
            canvas.restore()
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Small code-native icon set keeps labels crisp at every density. */
class StudioIcon(private val name: String, private var color: Int, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setTint(tintColor: Int) { color = tintColor; invalidateSelf() }
    override fun draw(canvas: Canvas) {
        canvas.save(); canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        paint.color = color
        fun path(vararg points: Float) { val p = Path(); p.moveTo(points[0], points[1]); for (i in 2 until points.size step 2) p.lineTo(points[i], points[i + 1]); canvas.drawPath(p, paint) }
        when (name) {
            "add" -> { path(5f,12f,19f,12f); path(12f,5f,12f,19f) }
            "back", "undo" -> { path(10f,5f,3f,12f,10f,19f); path(3f,12f,20f,12f) }
            "forward", "redo" -> { path(14f,5f,21f,12f,14f,19f); path(4f,12f,21f,12f) }
            "search" -> { canvas.drawCircle(10f,10f,6f,paint); path(15f,15f,21f,21f) }
            "mask" -> { path(5f,15f,15f,5f,20f,10f,10f,20f,4f,21f,5f,15f); path(12f,8f,17f,13f) }
            "erase" -> { path(3f,14f,13f,4f,21f,12f,11f,22f,7f,22f,3f,18f,3f,14f); path(8f,9f,16f,17f) }
            "restore" -> { canvas.drawArc(RectF(4f,4f,20f,20f), -80f, 290f, false, paint); path(3f,4f,3f,10f,9f,10f); path(9f,12f,15f,12f); path(12f,9f,12f,15f) }
            "heart" -> { val p=Path(); p.moveTo(12f,21f); p.cubicTo(-5f,10f,4f,-2f,12f,6f); p.cubicTo(20f,-2f,29f,10f,12f,21f); canvas.drawPath(p,paint) }
            "play" -> { path(8f,4f,20f,12f,8f,20f,8f,4f) }
            "check" -> { path(5f,12f,10f,17f,20f,6f) }
            "keyboard" -> { canvas.drawRoundRect(2f,5f,22f,19f,3f,3f,paint); for (y in 9..13 step 4) for (x in 6..18 step 4) canvas.drawPoint(x.toFloat(),y.toFloat(),paint); path(8f,16f,16f,16f) }
            "share" -> { path(12f,15f,12f,3f); path(7f,8f,12f,3f,17f,8f); path(5f,12f,5f,21f,19f,21f,19f,12f) }
            "download" -> { path(12f,3f,12f,16f); path(7f,11f,12f,16f,17f,11f); path(4f,19f,4f,22f,20f,22f,20f,19f) }
            "trash" -> { path(4f,6f,20f,6f); path(8f,6f,8f,3f,16f,3f,16f,6f); path(6f,6f,7f,22f,17f,22f,18f,6f); path(10f,10f,10f,17f); path(14f,10f,14f,17f) }
            else -> { path(12f,2f,14.5f,9.5f,22f,12f,14.5f,14.5f,12f,22f,9.5f,14.5f,2f,12f,9.5f,9.5f,12f,2f) }
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class StudioArtView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val smile = RectF(-22f, -6f, 20f, 24f)
    private val sparkle = StudioIcon("sparkle", StudioStyle.purple, 24)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save(); canvas.translate(width / 2f, height / 2f); val scale = minOf(width / 260f, height / 180f); canvas.scale(scale, scale)
        fun card(x: Float, y: Float, angle: Float, color: Int, face: Boolean) {
            canvas.save(); canvas.translate(x,y); canvas.rotate(angle)
            paint.color = 0x10000000; canvas.drawRoundRect(-56f,-53f,60f,65f,22f,22f,paint)
            paint.color = Color.WHITE; canvas.drawRoundRect(-60f,-60f,56f,56f,22f,22f,paint)
            paint.color=color; canvas.drawRoundRect(-54f,-54f,50f,50f,18f,18f,paint)
            if (face) {
                paint.color=StudioStyle.ink; canvas.drawOval(-27f,-15f,-20f,-3f,paint); canvas.drawOval(15f,-15f,22f,-3f,paint)
                paint.style=Paint.Style.STROKE; paint.strokeWidth=4f; paint.strokeCap=Paint.Cap.ROUND
                canvas.drawArc(smile,10f,160f,false,paint); paint.style=Paint.Style.FILL
                paint.color=StudioStyle.pink; canvas.drawOval(-38f,1f,-24f,9f,paint); canvas.drawOval(21f,1f,35f,9f,paint)
            } else {
                paint.color=StudioStyle.purple
                for (n in 0..7) { canvas.save(); canvas.rotate(n * 45f); canvas.drawOval(-12f,-39f,12f,-3f,paint); canvas.restore() }
                paint.color=StudioStyle.lime; canvas.drawCircle(0f,0f,18f,paint)
            }
            canvas.restore()
        }
        card(-43f,-3f,-14f,StudioStyle.lilac,false); card(45f,7f,12f,StudioStyle.lime,true)
        sparkle.setBounds(-113,-69,-89,-45); sparkle.draw(canvas); sparkle.setBounds(91,43,112,64); sparkle.draw(canvas)
        canvas.restore()
    }
}
