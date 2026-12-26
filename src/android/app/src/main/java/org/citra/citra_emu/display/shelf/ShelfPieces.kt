// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import org.citra.citra_emu.display.look.CreamScreen

/** Fades between white tints so what is behind a pane still shows a little */
private fun frost(h: Float, strength: Float) = LinearGradient(
    0f,
    0f,
    0f,
    h,
    intArrayOf(
        ColorUtils.setAlphaComponent(0xFFFFFF, (250 * strength).toInt()),
        ColorUtils.setAlphaComponent(0xECFAFF, (222 * strength).toInt()),
        ColorUtils.setAlphaComponent(0xCDEEF9, (214 * strength).toInt()),
        ColorUtils.setAlphaComponent(0xF5FDFF, (244 * strength).toInt())
    ),
    floatArrayOf(0f, .48f, .50f, 1f),
    Shader.TileMode.CLAMP
)

/** The glass city, and the mirror deck below it when the menu is in two halves */
@SuppressLint("ViewConstructor")
class BackdropView(context: Context, private val art: ShelfArt) : View(context) {
    private var world = "world_main"

    /** Where the upper half ends and the deck begins; the view's height if there is no deck */
    private var split = 0
    private var gap = 0
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val hinge = Paint()
    private val dst = RectF()
    private var deck: Bitmap? = null

    fun arrange(world: String, split: Int, gap: Int) {
        if (this.world == world && this.split == split && this.gap == gap) return
        this.world = world
        this.split = split
        this.gap = gap
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val two = split in 1 until height
        val stage = if (two) split.toFloat() else h
        if (art.cream) {
            paper(canvas, w, h, stage, two)
            return
        }
        val b = art.world(world)
        if (b == null) {
            canvas.drawColor(0xFF8EDCF0.toInt())
        } else {
            // In two halves the picture's lower third is left out, to keep the skyline in the middle
            val scale = max(w / b.width, stage / (b.height * if (two) .70f else 1f))
            val dw = b.width * scale
            dst.set((w - dw) / 2, 0f, (w + dw) / 2, b.height * scale)
            canvas.save()
            canvas.clipRect(0f, 0f, w, stage)
            canvas.drawBitmap(b, null, dst, paint)
            canvas.restore()
        }
        if (!two) return
        val top = split + gap.toFloat()
        val d = deck ?: art.picture("world_deck").also { deck = it }
        if (d != null) {
            val scale = max(w / d.width, (h - top) / d.height)
            val dw = d.width * scale
            dst.set((w - dw) / 2, top, (w + dw) / 2, top + d.height * scale)
            canvas.save()
            canvas.clipRect(0f, top, w, h)
            canvas.drawBitmap(d, null, dst, paint)
            canvas.restore()
        }
        // the chrome hinge
        hinge.shader = LinearGradient(
            0f,
            split.toFloat(),
            0f,
            top,
            intArrayOf(
                0xFFEEFAFF.toInt(),
                0xFF7FB0C6.toInt(),
                0xFF123A56.toInt(),
                0xFFB9DCEA.toInt(),
                0xFFF7FDFF.toInt(),
                0xFF6FA0B7.toInt()
            ),
            floatArrayOf(0f, .22f, .48f, .54f, .78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, split.toFloat(), w, top, hinge)
    }

    /** Dotted paper with a few stars, and a white table below */
    private fun paper(canvas: Canvas, w: Float, h: Float, stage: Float, two: Boolean) {
        val dp = resources.displayMetrics.density
        hinge.isAntiAlias = true
        CreamScreen.paper(canvas, Rect(0, 0, width, stage.toInt()), dp, hinge)
        fun star(x: Float, y: Float, r: Float, turn: Float, color: Int) {
            hinge.color = color
            Cream.star(canvas, x * w, y * stage, r * dp, turn, hinge)
        }
        // on the wide shelf there is no room for them
        if (world.isEmpty()) return
        star(.955f, .17f, 9f, 10f, Cream.YELLOW)
        star(.045f, .60f, 7f, -14f, Cream.BLUE)
        star(.72f, .235f, 6f, 20f, Cream.BLUE)
        star(.10f, .24f, 6f, 6f, Cream.YELLOW)
        if (!two) return
        val top = split + gap.toFloat()
        hinge.color = 0xFFFFFFFF.toInt()
        canvas.drawRect(0f, split.toFloat(), w, h, hinge)
        hinge.shader = LinearGradient(
            0f,
            split.toFloat(),
            0f,
            top + 4 * dp,
            0xFFD9C6AB.toInt(),
            0x00F5EADB,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, split.toFloat(), w, top + 4 * dp, hinge)
        hinge.shader = null
    }
}

/** A glass bubble with a game's cartridge floating in it; on paper, a coloured spot under it */
@SuppressLint("ViewConstructor")
class BubbleView(context: Context, private val art: ShelfArt, private val halo: Boolean) :
    View(context) {
    private var label: Bitmap? = null
    private var hasGame = false
    private var pop = 1f
    private var bob = 0f
    private var popping: ValueAnimator? = null
    private val sphere = Path()
    private var retired = false
    private val floating = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 5200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            bob = sin(it.animatedValue as Float * 2 * PI).toFloat()
            invalidate()
        }
    }

    fun show(hasGame: Boolean, label: Bitmap?, animated: Boolean) {
        this.hasGame = hasGame
        this.label = label
        if (animated) {
            popping?.cancel()
            popping = ValueAnimator.ofFloat(.55f, 1f).apply {
                duration = 380
                interpolator = OvershootInterpolator(2.2f)
                addUpdateListener {
                    pop = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }

    fun setLabel(label: Bitmap?) {
        this.label = label
        invalidate()
    }

    /** The live bubble has taken over */
    fun retire() {
        retired = true
        floating.cancel()
        // the spot of colour stays under the live card
        if (art.cream) invalidate() else alpha = 0f
    }

    /** The spot under the card; not where the card at the side has its own colour */
    var spot = true
        set(value) {
            field = value
            invalidate()
        }
    private val color = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun onPaper(canvas: Canvas) {
        val w = width.toFloat()
        val c = w / 2
        if (halo && spot) {
            color.color = Cream.pale(Cream.tint(label))
            canvas.drawCircle(c, c, w * .43f, color)
        }
        if (!hasGame) return
        if (retired) {
            Cream.shade(canvas, c, c + w * .335f, w * .29f, w * .045f, shade)
            return
        }
        val lift = if (halo) bob * w * .01f else 0f
        val turn = if (halo) -5f + bob * 1.6f else tilt
        Cream.card(
            canvas,
            art,
            label,
            c,
            c + lift,
            w * (if (halo) .64f else .80f) * pop,
            turn,
            shade
        )
    }

    /** How crooked a card without a spot lies there, in degrees */
    var tilt = 0f

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && halo && !retired) floating.start() else floating.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        if (art.cream) {
            onPaper(canvas)
            return
        }
        // The pictures are 400 units wide with a ball of radius 128 in the middle
        val unit = width / if (halo) 330f else 262f
        val size = 400 * unit
        val cx = width / 2f
        val cy = height / 2f
        canvas.save()
        canvas.translate(0f, bob * 3.5f * unit)
        if (!halo) {
            sphere.reset()
            sphere.addCircle(cx, cy, 130 * unit, Path.Direction.CW)
            canvas.clipPath(sphere)
        }
        art.draw(canvas, art.orbBack, cx - size / 2, cy - size / 2, size, size)
        if (hasGame) {
            val card = 172 * unit * pop
            canvas.save()
            canvas.rotate(bob * 1.6f, cx, cy)
            canvas.translate(0f, -bob * 1.5f * unit)
            art.drawCard(canvas, label, cx - card * .48f, cy - card / 2, card)
            canvas.restore()
        }
        art.draw(canvas, art.orbFront, cx - size / 2, cy - size / 2, size, size)
        canvas.restore()
    }
}

/** A button made of glass and chrome that gives a little when pressed */
@SuppressLint("ViewConstructor")
class GlassButton(
    context: Context,
    private val art: ShelfArt,
    private val shape: Shape,
    private val icon: Drawable? = null,
    /** Yellow where the others are white, on paper */
    private val bright: Boolean = false
) : View(context) {
    enum class Shape { KNOB, ORB, PILL }

    var text = ""
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = art.titleFont
        textAlign = Paint.Align.LEFT
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
    }
    private val arrow = Path()

    init {
        isClickable = true
        isFocusable = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val to = if (isPressed && !art.cream) .93f else 1f
        if (scaleX != to) animate().scaleX(to).scaleY(to).setDuration(110).start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (art.cream) {
            onPaper(canvas, w, h)
            return
        }
        when (shape) {
            Shape.KNOB -> {
                art.draw(canvas, art.knob, 0f, 0f, w, h)
                icon?.let {
                    val s = (w * .38f).toInt()
                    val l = (width - s) / 2
                    val t = (height - s) / 2
                    it.setBounds(l, t, l + s, t + s)
                    it.draw(canvas)
                }
            }

            Shape.ORB -> {
                art.drawOrb(canvas, w, h)
                paint.setShadowLayer(h * .02f, 0f, h * .008f, 0xC0001430.toInt())
                triangle(canvas, w * .53f, h * .47f, h * .24f)
                paint.textSize = fitted(h * .135f, w * .62f)
                canvas.drawText(text, (w - paint.measureText(text)) / 2, h * .72f, paint)
            }

            Shape.PILL -> {
                art.drawPill(canvas, w, h)
                paint.setShadowLayer(h * .04f, 0f, h * .015f, 0xC0001430.toInt())
                paint.textSize = fitted(h * .30f, w * .62f)
                val a = h * .28f
                val total = a + h * .10f + paint.measureText(text)
                val l = (w - total) / 2
                triangle(canvas, l + a / 2, h * .5f, a)
                canvas.drawText(text, l + a + h * .10f, h * .5f + paint.textSize * .36f, paint)
            }
        }
        if (isFocused && !isInTouchMode) {
            ring.strokeWidth = h * .03f
            val e = h * .05f
            canvas.drawRoundRect(e, e, w - e, h - e, h / 2, h / 2, ring)
        }
    }

    private val flat = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Thick and round, and it goes down when pressed */
    private fun onPaper(canvas: Canvas, w: Float, h: Float) {
        val knob = shape == Shape.KNOB
        val m = if (knob) w * .06f else 2 * resources.displayMetrics.density
        val edge = h * if (knob) .06f else .08f
        val r = (h - 2 * m - edge) / 2
        val down = if (isPressed) edge * .75f else 0f
        flat.color = when {
            !knob -> Cream.RED_EDGE
            bright -> Cream.YELLOW_EDGE
            else -> Cream.EDGE
        }
        canvas.drawRoundRect(m, m + edge, w - m, h - m, r, r, flat)
        flat.color = when {
            !knob -> Cream.RED
            bright -> Cream.YELLOW
            else -> 0xFFFFFFFF.toInt()
        }
        canvas.drawRoundRect(m, m + down, w - m, h - m - edge + down, r, r, flat)
        val cy = m + r + down
        if (isFocused && !isInTouchMode) {
            ring.color = Cream.INK
            ring.strokeWidth = h * .04f
            canvas.drawRoundRect(m, m + down, w - m, h - m - edge + down, r, r, ring)
        }
        if (knob) {
            val s = w * .36f
            icon?.setTint(Cream.INK)
            icon?.setBounds(
                (w / 2 - s / 2).toInt(),
                (cy - s / 2).toInt(),
                (w / 2 + s / 2).toInt(),
                (cy + s / 2).toInt()
            )
            icon?.draw(canvas)
            return
        }
        paint.clearShadowLayer()
        paint.textSize = fitted(h * .34f, w * .62f)
        val a = h * .24f
        val total = a + h * .12f + paint.measureText(text)
        val l = (w - total) / 2
        triangle(canvas, l + a / 2, cy, a)
        canvas.drawText(text, l + a + h * .12f, cy + paint.textSize * .35f, paint)
    }

    private fun fitted(size: Float, room: Float): Float {
        paint.textSize = size
        val need = paint.measureText(text)
        return if (need > room) size * room / need else size
    }

    private fun triangle(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val r = size / 2
        arrow.reset()
        arrow.moveTo(cx - r * .62f, cy - r * .85f)
        arrow.lineTo(cx + r * .85f, cy)
        arrow.lineTo(cx - r * .62f, cy + r * .85f)
        arrow.close()
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = size * .14f
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL
    }
}

/** The frosted pane with a chrome rim, as a background */
class PanelDrawable(private val art: ShelfArt, private val dp: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        fill.shader = frost(bounds.height().toFloat(), .97f)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val e = 10 * dp
        canvas.drawRoundRect(e, e, w - e, h - e, 24 * dp, 24 * dp, fill)
        art.drawPanel(canvas, w, h, minOf(42 * dp, h / 2))
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** A brushed-chrome bar with round ends, as a background */
class BarDrawable(private val dp: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = RectF(bounds)
        fun layer(inset: Float, color: Int) {
            paint.shader = null
            paint.color = color
            val r = RectF(b).apply { inset(inset, inset) }
            canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
        }
        layer(0f, 0xFF5D8EA6.toInt())
        layer(1 * dp, 0xFFE9F7FC.toInt())
        layer(3 * dp, 0xFF2E6480.toInt())
        val r = RectF(b).apply { inset(4 * dp, 4 * dp) }
        paint.shader = LinearGradient(
            0f,
            r.top,
            0f,
            r.bottom,
            intArrayOf(
                0xFFFDFFFF.toInt(),
                0xFFD3EBF4.toInt(),
                0xFFA6CBDA.toInt(),
                0xFFE2F4FA.toInt()
            ),
            floatArrayOf(0f, .46f, .50f, .96f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** One place on the shelf: a glass block with a cartridge in it, or empty */
@SuppressLint("ViewConstructor")
class TileView(context: Context, private val art: ShelfArt) : View(context) {
    private var title: String? = null
    private var label: Bitmap? = null
    private var chosen = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = art.ink
        typeface = art.textFont
        textAlign = Paint.Align.CENTER
    }
    private var lines = emptyList<String>()
    private var note = ""
    private var crooked = 0f
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

    /** A card with its name under it, and a coloured tag */
    private fun onPaper(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val w = width.toFloat()
        val size = w * .80f
        val cy = w * .46f
        fill.shader = null
        if (title == null) {
            val e = w * .13f
            glow.color = Cream.EDGE
            glow.strokeWidth = 2 * dp
            glow.pathEffect = android.graphics.DashPathEffect(floatArrayOf(7 * dp, 6 * dp), 0f)
            canvas.drawRoundRect(e, e, w - e, w - e, w * .12f, w * .12f, glow)
            glow.pathEffect = null
            return
        }
        val turn = if (chosen) -4f else crooked
        if (chosen) {
            val e = w * .055f
            canvas.save()
            canvas.rotate(turn, w / 2, cy)
            fill.color = 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(e, cy - w / 2 + e, w - e, cy + w / 2 - e, w * .15f, w * .15f, fill)
            glow.color = Cream.RED
            glow.strokeWidth = 3.5f * dp
            canvas.drawRoundRect(e, cy - w / 2 + e, w - e, cy + w / 2 - e, w * .15f, w * .15f, glow)
            canvas.restore()
        }
        Cream.card(canvas, art, label, w / 2, cy, size, turn, shade)
        text.color = art.ink
        text.isFakeBoldText = false
        text.textSize = (w * .095f).coerceIn(12 * dp, 16 * dp)
        val name = shortened(title ?: "", w * .94f)
        canvas.drawText(name, w / 2, w * 1.06f, text)
        if (note.isEmpty()) return
        val tint = Cream.tint(label)
        text.textSize = (w * .078f).coerceIn(11 * dp, 13 * dp)
        val tag = shortened(note, w * .8f)
        val half = text.measureText(tag) / 2 + 9 * dp
        val top = w * 1.10f
        val tall = text.textSize * 1.7f
        fill.color = Cream.pale(tint)
        canvas.drawRoundRect(w / 2 - half, top, w / 2 + half, top + tall, tall, tall, fill)
        text.color = Cream.mix(tint, 0xFF1E1A10.toInt(), .62f)
        canvas.drawText(tag, w / 2, top + tall / 2 + text.textSize * .36f, text)
    }

    init {
        isFocusable = true
        defaultFocusHighlightEnabled = false
    }

    /** @param note a word about it for the paper look, which writes it under the name */
    fun bind(title: String?, label: Bitmap?, chosen: Boolean, note: String = "") {
        val changed = this.title != title
        this.note = note
        crooked = ((title.hashCode() and 0xFF) % 5 - 2) * .8f
        this.title = title
        this.label = label
        contentDescription = title
        isFocusable = title != null
        isClickable = title != null
        isLongClickable = title != null
        importantForAccessibility =
            if (title == null) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
        choose(chosen, !changed)
        fit()
        invalidate()
    }

    fun setLabel(label: Bitmap?) {
        this.label = label
        invalidate()
    }

    fun choose(chosen: Boolean, animated: Boolean) {
        this.chosen = chosen
        isSelected = chosen
        val to = if (chosen) 1.05f else 1f
        animate().cancel()
        if (animated && scaleX != to) {
            animate().scaleX(to).scaleY(to).setDuration(260)
                .setInterpolator(OvershootInterpolator(2.5f)).start()
        } else {
            scaleX = to
            scaleY = to
        }
        translationZ = if (chosen) 1f else 0f
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, if (art.cream) (w * PAPER_TALL).toInt() else w)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        fill.shader = frost(h.toFloat(), .93f)
        text.textSize = (w * .082f).coerceAtLeast(11f * resources.displayMetrics.density)
        fit()
    }

    /** The name on one line, or on two; what does not fit then ends in an ellipsis */
    private fun fit() {
        val name = title ?: ""
        val room = width * .78f
        if (name.isEmpty() || room <= 0 || text.measureText(name) <= room) {
            lines = listOf(name)
            return
        }
        var first = ""
        for (word in name.split(' ')) {
            val longer = if (first.isEmpty()) word else "$first $word"
            if (text.measureText(longer) > room) break
            first = longer
        }
        if (first.isEmpty()) first = name.take(text.breakText(name, true, room, null))
        lines = listOf(first, shortened(name.substring(first.length).trim(), room))
    }

    private fun shortened(line: String, room: Float): String {
        if (text.measureText(line) <= room) return line
        val fits = text.breakText(line, true, room - text.measureText("…"), null)
        return line.take(fits).trimEnd() + "…"
    }

    override fun onDraw(canvas: Canvas) {
        if (art.cream) {
            onPaper(canvas)
            return
        }
        val w = width.toFloat()
        val e = w * .075f
        val r = w * .135f
        if (chosen) {
            // light spilling out from behind the block
            for (i in 4 downTo 0) {
                val o = i * w * .010f
                glow.color = ColorUtils.setAlphaComponent(
                    if (i == 0) {
                        ColorUtils.blendARGB(art.accent, 0xFFFFFFFF.toInt(), .2f)
                    } else {
                        0xFFFFFF
                    },
                    if (i == 0) 255 else 130 - i * 26
                )
                glow.strokeWidth = w * if (i == 0) .045f else .02f
                val q = w * .028f - o * .35f
                canvas.drawRoundRect(q, q, w - q, w - q, r * 1.25f, r * 1.25f, glow)
            }
        }
        fill.alpha = if (title == null) 95 else 255
        canvas.drawRoundRect(e, e, w - e, w - e, r, r, fill)
        art.draw(canvas, art.tile, 0f, 0f, w, w)
        if (title == null) return
        val card = w * .56f
        art.drawCard(canvas, label, (w - card) / 2 + w * .01f, w * .115f, card)
        val step = text.textSize * 1.08f
        val base = w * .803f + text.textSize * .36f - step * (lines.size - 1) / 2
        lines.forEachIndexed { i, line -> canvas.drawText(line, w / 2, base + i * step, text) }
    }

    companion object {
        /** A place on the paper shelf is this much taller than wide, for the name */
        const val PAPER_TALL = 1.30f
    }
}

/** Which game of how many */
@SuppressLint("ViewConstructor")
class DotsView(context: Context, private val art: ShelfArt) : View(context) {
    private var count = 0
    private var at = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun show(count: Int, at: Int) {
        this.count = count
        this.at = at
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val dp = resources.displayMetrics.density
        // a window of nine, since a library can be large
        val n = minOf(count, 9)
        val first = (at - 4).coerceIn(0, count - n)
        val wide = 22 * dp
        val d = 8 * dp
        val gap = 6 * dp
        var x = (width - (wide + (n - 1) * (d + gap))) / 2
        val cy = height / 2f
        for (i in first until first + n) {
            val w = if (i == at) wide else d
            if (art.cream) {
                paint.color = if (i == at) Cream.RED else 0xFFE0CFB4.toInt()
                canvas.drawRoundRect(x, cy - d / 2, x + w, cy + d / 2, d, d, paint)
                x += w + gap
                continue
            }
            paint.color = 0xD0FFFFFF.toInt()
            canvas.drawRoundRect(x - dp, cy - d / 2 - dp, x + w + dp, cy + d / 2 + dp, d, d, paint)
            paint.color = if (i == at) {
                ColorUtils.blendARGB(art.accent, 0xFF000000.toInt(), .3f)
            } else {
                0x8806283F.toInt()
            }
            canvas.drawRoundRect(x, cy - d / 2, x + w, cy + d / 2, d, d, paint)
            x += w + gap
        }
    }
}
