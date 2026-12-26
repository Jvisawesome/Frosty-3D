// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.look

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import androidx.annotation.Keep
import kotlin.math.max
import org.xmlpull.v1.XmlPullParser

/*
 * The surfaces of the glass and the cream look. The themes name them through res/drawable/look_*.xml,
 * so every screen that asks its theme for a card or a backdrop gets the right one.
 */

/** Something drawn that a finger or a controller can press */
abstract class LookDrawable : Drawable() {
    protected var dp = 1f
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val box = RectF()
    protected var pressed = false
    protected var focused = false
    protected open val live = false

    override fun inflate(
        r: Resources,
        parser: XmlPullParser,
        attrs: AttributeSet,
        theme: Resources.Theme?
    ) {
        super.inflate(r, parser, attrs, theme)
        dp = r.displayMetrics.density
        load(r)
    }

    protected open fun load(r: Resources) = Unit

    override fun isStateful() = live

    override fun onStateChange(state: IntArray): Boolean {
        val press = android.R.attr.state_pressed in state
        val focus = android.R.attr.state_focused in state
        if (press == pressed && focus == focused) return false
        pressed = press
        focused = focus
        invalidateSelf()
        return true
    }

    protected fun round(canvas: Canvas, r: RectF, corner: Float) =
        canvas.drawRoundRect(r, corner, corner, paint)

    protected fun fill(color: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    protected fun fill(r: RectF, colors: IntArray, stops: FloatArray?) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFF000000.toInt()
        paint.shader =
            LinearGradient(0f, r.top, 0f, r.bottom, colors, stops, Shader.TileMode.CLAMP)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A pane of frosted glass in a thin chrome rim */
abstract class GlassPane(private val side: Float, private val gap: Float) : LookDrawable() {
    override val live = true

    override fun draw(canvas: Canvas) {
        box.set(bounds)
        box.inset(side * dp, gap * dp)
        val corner = minOf(18 * dp, box.height() / 2)
        // a little shade below, the rim, and the pane in it
        fill(0x2606283F)
        box.offset(0f, 1.5f * dp)
        round(canvas, box, corner)
        box.offset(0f, -1.5f * dp)
        fill(box, RIM, null)
        round(canvas, box, corner)
        val rim = (if (focused) 3f else 1.6f) * dp
        if (focused) {
            fill(0xFF08719F.toInt())
            round(canvas, box, corner)
        }
        box.inset(rim, rim)
        fill(box, if (pressed) PRESSED else PANE, STOPS)
        round(canvas, box, corner - rim)
    }

    private companion object {
        val RIM = intArrayOf(0xFFFFFFFF.toInt(), 0xFF86B4C8.toInt(), 0xFFF2FBFF.toInt())
        val PANE = intArrayOf(
            0xFFFFFFFF.toInt(),
            0xFFF3FBFF.toInt(),
            0xFFE2F4FB.toInt(),
            0xFFF6FDFF.toInt()
        )
        val PRESSED = intArrayOf(
            0xFFCBEAF6.toInt(),
            0xFFD6F0FA.toInt(),
            0xFFC2E6F4.toInt(),
            0xFFDDF4FC.toInt()
        )
        val STOPS = floatArrayOf(0f, .49f, .51f, 1f)
    }
}

/** A thick white card that goes down when pressed */
abstract class CreamPane(private val side: Float, private val gap: Float) : LookDrawable() {
    override val live = true

    override fun draw(canvas: Canvas) {
        val edge = 4 * dp
        val corner = 18 * dp
        box.set(bounds)
        box.inset(side * dp, gap * dp)
        val bottom = box.bottom
        fill(if (focused) 0xFFC9302A.toInt() else 0xFFE9DCC8.toInt())
        box.top += edge
        round(canvas, box, minOf(corner, box.height() / 2))
        box.top -= edge
        box.bottom = bottom - edge
        if (pressed) box.offset(0f, edge * .7f)
        if (focused) {
            round(canvas, box, minOf(corner, box.height() / 2))
            box.inset(3 * dp, 3 * dp)
        }
        fill(if (pressed) 0xFFFFF9F0.toInt() else 0xFFFFFFFF.toInt())
        round(canvas, box, minOf(corner, box.height() / 2))
    }
}

/** The glass city far off, behind everything else */
@Keep
class GlassScreen : LookDrawable() {
    private var picture: Bitmap? = null
    private val part = Rect()

    override fun load(r: Resources) {
        picture = soft ?: try {
            r.assets.open("shelf/world_soft.webp").use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }.also { soft = it }
        paint.isFilterBitmap = true
    }

    override fun draw(canvas: Canvas) {
        val p = picture
        if (p == null) {
            fill(0xFFE6F6FC.toInt())
            canvas.drawRect(bounds, paint)
            return
        }
        // fills the screen, keeping its middle
        val scale = max(bounds.width() / p.width.toFloat(), bounds.height() / p.height.toFloat())
        val w = (bounds.width() / scale).toInt().coerceIn(1, p.width)
        val h = (bounds.height() / scale).toInt().coerceIn(1, p.height)
        part.set((p.width - w) / 2, (p.height - h) / 2, (p.width + w) / 2, (p.height + h) / 2)
        canvas.drawBitmap(p, part, bounds, paint)
    }

    private companion object {
        var soft: Bitmap? = null
    }
}

/** Warm paper with rows of small dots */
@Keep
class CreamScreen : LookDrawable() {
    override fun draw(canvas: Canvas) = paper(canvas, bounds, dp, paint)

    companion object {
        fun paper(canvas: Canvas, area: Rect, dp: Float, paint: Paint) {
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFF6E9.toInt()
            canvas.drawRect(area, paint)
            paint.color = 0xFFF0DFC6.toInt()
            val step = 22 * dp
            var y = area.top + step / 2
            while (y < area.bottom) {
                var x = area.left + step / 2
                while (x < area.right) {
                    canvas.drawCircle(x, y, 1.6f * dp, paint)
                    x += step
                }
                y += step
            }
        }
    }
}

@Keep
class GlassRow : GlassPane(12f, 4f)

@Keep
class GlassCard : GlassPane(0f, 1.5f)

@Keep
class CreamRow : CreamPane(12f, 4f)

@Keep
class CreamCard : CreamPane(0f, 0f)

/** The round place of an icon: a chrome ring with a bead of glass in it */
@Keep
class GlassBadge : LookDrawable() {
    override fun draw(canvas: Canvas) {
        box.set(bounds)
        box.inset(dp, dp)
        val r = box.height() / 2
        fill(
            box,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFF6F9FB5.toInt(), 0xFFE8F7FD.toInt()),
            null
        )
        round(canvas, box, r)
        box.inset(2.2f * dp, 2.2f * dp)
        fill(
            box,
            intArrayOf(
                0xFFE9F9FF.toInt(),
                0xFFA9E1F7.toInt(),
                0xFF7CCDEE.toInt(),
                0xFFC8F1FF.toInt()
            ),
            floatArrayOf(0f, .49f, .51f, 1f)
        )
        round(canvas, box, r)
    }
}

@Keep
class CreamBadge : LookDrawable() {
    override fun draw(canvas: Canvas) {
        box.set(bounds)
        box.inset(dp, dp)
        fill(0xFFFFE3DD.toInt())
        round(canvas, box, box.height() / 2)
    }
}

/** What the tabs stand on: brushed chrome, or a white shelf */
@Keep
class GlassBar : LookDrawable() {
    override fun draw(canvas: Canvas) {
        box.set(bounds)
        val wide = bounds.width() > bounds.height()
        paint.style = Paint.Style.FILL
        paint.color = 0xFF000000.toInt()
        paint.shader = LinearGradient(
            0f,
            0f,
            if (wide) 0f else box.right,
            if (wide) box.bottom else 0f,
            if (wide) FLAT else UPRIGHT,
            if (wide) floatArrayOf(0f, .48f, .52f, 1f) else null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(box, paint)
        fill(0xFF8DB9CC.toInt())
        if (wide) {
            canvas.drawRect(0f, 0f, box.right, 1.2f * dp, paint)
        } else {
            canvas.drawRect(box.right - 1.2f * dp, 0f, box.right, box.bottom, paint)
        }
    }

    private companion object {
        val FLAT = intArrayOf(
            0xFFFFFFFF.toInt(),
            0xFFE6F5FB.toInt(),
            0xFFD4EBF4.toInt(),
            0xFFF1FAFE.toInt()
        )
        val UPRIGHT = intArrayOf(0xFFF6FCFF.toInt(), 0xFFDDF0F8.toInt())
    }
}

@Keep
class CreamBar : LookDrawable() {
    override fun draw(canvas: Canvas) {
        fill(0xFFFFFFFF.toInt())
        canvas.drawRect(bounds, paint)
        fill(0xFFE9DCC8.toInt())
        val b = bounds
        if (b.width() > b.height()) {
            canvas.drawRect(0f, 0f, b.right.toFloat(), 2 * dp, paint)
        } else {
            canvas.drawRect(b.right - 2 * dp, 0f, b.right.toFloat(), b.bottom.toFloat(), paint)
        }
    }
}

/** What comes up from below with a game's details */
@Keep
class GlassSheet : LookDrawable() {
    override fun draw(canvas: Canvas) {
        box.set(bounds)
        val r = 28 * dp
        fill(0xFF7FB0C6.toInt())
        canvas.drawRoundRect(0f, 0f, box.right, box.bottom + r, r, r, paint)
        fill(box, intArrayOf(0xFFFFFFFF.toInt(), 0xFFEAF8FD.toInt()), null)
        canvas.drawRoundRect(0f, 1.8f * dp, box.right, box.bottom + r, r, r, paint)
    }
}

@Keep
class CreamSheet : LookDrawable() {
    override fun draw(canvas: Canvas) {
        box.set(bounds)
        val r = 28 * dp
        fill(0xFFFFFFFF.toInt())
        canvas.drawRoundRect(0f, 0f, box.right, box.bottom + r, r, r, paint)
    }
}
