// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.citra.citra_emu.R

/** The colours of the cream look, and the shapes that come back all over it */
object Cream {
    const val INK = 0xFF3A2E28.toInt()
    const val SOFT_INK = 0xFF6F5F54.toInt()
    const val EDGE = 0xFFE9DCC8.toInt()
    const val RED = 0xFFF04E45.toInt()
    const val RED_EDGE = 0xFFC03A33.toInt()
    const val YELLOW = 0xFFFCC93A.toInt()
    const val YELLOW_EDGE = 0xFFDBA520.toInt()
    const val BLUE = 0xFFA9D8EC.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val NO_LABEL = 0xFFF2A03D.toInt()

    private val tints = WeakHashMap<Bitmap, Int>()

    /** The colour a game's label is mostly made of, friendly enough to paint a card with */
    fun tint(label: Bitmap?): Int {
        label ?: return NO_LABEL
        return tints.getOrPut(label) {
            val small = Bitmap.createScaledBitmap(label, 12, 12, true)
            var x = 0f
            var y = 0f
            val hsv = FloatArray(3)
            for (i in 0 until 144) {
                Color.colorToHSV(small.getPixel(i % 12, i / 12), hsv)
                val weight = hsv[1] * hsv[2]
                x += cos(hsv[0] / 180 * PI.toFloat()) * weight
                y += sin(hsv[0] / 180 * PI.toFloat()) * weight
            }
            if (x * x + y * y < 9f) return@getOrPut NO_LABEL
            hsv[0] = ((Math.toDegrees(kotlin.math.atan2(y, x).toDouble()) + 360) % 360).toFloat()
            hsv[1] = .58f
            hsv[2] = .76f
            Color.HSVToColor(hsv)
        }
    }

    fun mix(a: Int, b: Int, k: Float) = androidx.core.graphics.ColorUtils.blendARGB(a, b, k)
    fun pale(tint: Int) = mix(tint, WHITE, .74f)
    fun deep(tint: Int) = mix(tint, 0xFF1E2A14.toInt(), .42f)

    private val star = Path()

    fun star(canvas: Canvas, x: Float, y: Float, r: Float, turn: Float, paint: Paint) {
        star.reset()
        for (i in 0 until 10) {
            val a = (turn + i * 36f - 90f) / 180 * PI
            val q = if (i % 2 == 0) r else r * .52f
            val px = x + (cos(a) * q).toFloat()
            val py = y + (sin(a) * q).toFloat()
            if (i == 0) star.moveTo(px, py) else star.lineTo(px, py)
        }
        star.close()
        val style = paint.style
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = r * .28f
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(star, paint)
        paint.style = style
    }

    /** A cartridge lying on the paper, a little crooked */
    fun card(
        canvas: Canvas,
        art: ShelfArt,
        label: Bitmap?,
        cx: Float,
        cy: Float,
        size: Float,
        turn: Float,
        shade: Paint
    ) {
        shade(canvas, cx, cy + size * .47f, size * .50f, size * .09f, shade)
        canvas.save()
        canvas.rotate(turn, cx, cy)
        // the picture's own middle is a little right of the card's
        art.drawCard(canvas, label, cx - size * .48f, cy - size / 2, size)
        canvas.restore()
    }

    fun shade(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, paint: Paint) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rx, ry)
        paint.shader = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(0x483A2412, 0x203A2412, 0x003A2412),
            floatArrayOf(0f, .55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restore()
    }
}

/** A thick pill in any colour, for tabs and as a background */
class CreamPill(private val face: Int, private val edge: Int, private val dp: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = RectF(bounds)
        val e = 3 * dp
        paint.color = edge
        val r = (b.height() - e) / 2
        canvas.drawRoundRect(b.left, b.top + e, b.right, b.bottom, r, r, paint)
        paint.color = face
        canvas.drawRoundRect(b.left, b.top, b.right, b.bottom - e, r, r, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The tall white card at the side: the chosen game's colour above, room for its story below */
@SuppressLint("ViewConstructor")
class BoardView(context: Context) : View(context) {
    var tint = Cream.YELLOW
        set(value) {
            field = value
            invalidate()
        }

    /** How far down the colour goes */
    var head = 0f
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height - 5 * dp
        val r = 26 * dp
        paint.shader = null
        paint.color = Cream.EDGE
        canvas.drawRoundRect(0f, 5 * dp, w, height.toFloat(), r, r, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        shape.reset()
        shape.addRoundRect(
            0f,
            0f,
            w,
            head,
            floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f),
            Path.Direction.CW
        )
        paint.shader = LinearGradient(
            0f,
            0f,
            w * .4f,
            head,
            Cream.mix(tint, 0xFFFFFFFF.toInt(), .48f),
            Cream.mix(tint, 0xFFFFFFFF.toInt(), .12f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(shape, paint)
        paint.shader = null
        canvas.save()
        canvas.clipPath(shape)
        paint.color = 0x3DFFFFFF
        canvas.drawCircle(w / 2, head / 2, minOf(w, head) * .52f, paint)
        paint.color = 0xE6FFFFFF.toInt()
        Cream.star(canvas, w * .11f, head * .16f, 8 * dp, -8f, paint)
        paint.color = 0x99FFFFFF.toInt()
        Cream.star(canvas, w * .88f, head * .82f, 6 * dp, 12f, paint)
        canvas.restore()
    }
}

/** The band across the top: the game that was played last, one tap away */
@SuppressLint("ViewConstructor")
class HeroView(context: Context, private val art: ShelfArt) : View(context) {
    private var title = ""
    private var detail = ""
    private var label: Bitmap? = null
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val arrow = Path()

    init {
        isClickable = true
        isFocusable = true
    }

    fun show(title: String, detail: String, label: Bitmap?) {
        this.title = title
        this.detail = detail
        this.label = label
        contentDescription = "${context.getString(R.string.shelf_resume)}, $title"
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val e = 5 * dp
        val h = height - e
        val r = 24 * dp
        val tint = Cream.deep(Cream.tint(label))
        paint.color = Cream.mix(tint, 0xFF000000.toInt(), .35f)
        canvas.drawRoundRect(0f, e, w, height.toFloat(), r, r, paint)
        if (isPressed) canvas.translate(0f, e * .7f)
        paint.color = tint
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        shape.reset()
        shape.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(shape)
        paint.color = 0x24FFFFFF
        canvas.drawCircle(w - h * .35f, h * .25f, h * .95f, paint)
        canvas.restore()

        val size = h * .74f
        Cream.card(canvas, art, label, h * .52f, h * .5f, size, -6f, shade)

        val button = h * .40f
        text.typeface = art.titleFont
        text.textSize = button * .36f
        val go = context.getString(R.string.shelf_resume)
        val bw = text.measureText(go) + button * 1.5f
        val bl = w - bw - 18 * dp
        val bt = (h - button) / 2
        paint.color = Cream.mix(tint, 0xFF000000.toInt(), .3f)
        canvas.drawRoundRect(bl, bt + 4 * dp, bl + bw, bt + button + 4 * dp, button, button, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(bl, bt, bl + bw, bt + button, button, button, paint)
        text.color = tint
        canvas.drawText(go, bl + button * .88f, bt + button / 2 + text.textSize * .35f, text)
        val a = button * .15f
        arrow.reset()
        arrow.moveTo(bl + button * .46f, bt + button / 2 - a)
        arrow.lineTo(bl + button * .46f + a * 1.7f, bt + button / 2)
        arrow.lineTo(bl + button * .46f, bt + button / 2 + a)
        arrow.close()
        paint.color = tint
        canvas.drawPath(arrow, paint)

        val left = h * 1.02f
        val room = bl - left - 12 * dp
        fun line(
            string: String,
            y: Float,
            size: Float,
            color: Int,
            face: android.graphics.Typeface
        ) {
            text.typeface = face
            text.textSize = size
            text.color = color
            val cut = TextUtils.ellipsize(string, text, room, TextUtils.TruncateAt.END)
            canvas.drawText(cut.toString(), left, y, text)
        }
        line(
            context.getString(R.string.shelf_mood_today),
            h * .31f,
            h * .125f,
            0xE6FFFFFF.toInt(),
            art.textFont
        )
        line(title, h * .56f, h * .20f, 0xFFFFFFFF.toInt(), art.titleFont)
        line(detail, h * .77f, h * .125f, 0xE6FFFFFF.toInt(), art.textFont)
    }
}
