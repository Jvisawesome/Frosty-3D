// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import org.citra.citra_emu.R
import org.citra.citra_emu.display.shelf.Cream

/** One of the looks to choose from: a small picture of it with its name */
@SuppressLint("ViewConstructor")
class LookThumb(context: Context, private val kind: Kind, private val chosen: Boolean) :
    View(context) {
    enum class Kind(val label: Int) {
        GLASS(R.string.look_glass),
        CREAM(R.string.look_cream),
        CLASSIC(R.string.look_classic)
    }

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shape = Path()
    private val world = if (kind == Kind.GLASS) {
        try {
            val small = BitmapFactory.Options().apply { inSampleSize = 4 }
            context.assets.open("shelf/world_main.webp")
                .use { BitmapFactory.decodeStream(it, null, small) }
        } catch (_: Exception) {
            null
        }
    } else {
        null
    }
    private val face = when (kind) {
        Kind.GLASS -> ResourcesCompat.getFont(context, R.font.glass_title)
        Kind.CREAM -> ResourcesCompat.getFont(context, R.font.cream_title)
        Kind.CLASSIC -> Typeface.DEFAULT_BOLD
    }

    init {
        isClickable = true
        isFocusable = true
        isSelected = chosen
        contentDescription = context.getString(kind.label)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w * .78f + 26 * dp).toInt())
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        alpha = if (isPressed) .7f else 1f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height - 26 * dp
        val m = 4 * dp
        val r = 16 * dp
        shape.reset()
        shape.addRoundRect(m, m, w - m, h - m, r, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(shape)
        when (kind) {
            Kind.GLASS -> glass(canvas, w, h)
            Kind.CREAM -> cream(canvas, w, h)
            Kind.CLASSIC -> classic(canvas, w, h)
        }
        canvas.restore()
        val primary = MaterialColors.getColor(this, MaterialR.attr.colorPrimary)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (chosen || isFocused) 3.5f else 1.2f) * dp
        paint.color = if (chosen || isFocused) {
            primary
        } else {
            MaterialColors.getColor(this, MaterialR.attr.colorOutline)
        }
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.FILL
        paint.color = MaterialColors.getColor(this, MaterialR.attr.colorOnSurface)
        paint.typeface = face
        paint.textSize = (if (kind == Kind.GLASS) 11.5f else 14f) * dp
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(resources.getString(kind.label), w / 2, height - 7 * dp, paint)
    }

    private fun block(canvas: Canvas, l: Float, t: Float, s: Float, k: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(l, t, l + s, t + s, s * k, s * k, paint)
    }

    private fun glass(canvas: Canvas, w: Float, h: Float) {
        world?.let {
            val high = it.width * h / w
            canvas.drawBitmap(
                it,
                Rect(0, 0, it.width, high.toInt().coerceAtMost(it.height)),
                Rect(0, 0, w.toInt(), h.toInt()),
                paint
            )
        }
        paint.color = 0x7DEFFBFF
        canvas.drawCircle(w * .30f, h * .36f, h * .22f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * dp
        paint.color = 0xFF2C9ED6.toInt()
        canvas.drawCircle(w * .30f, h * .36f, h * .22f, paint)
        paint.style = Paint.Style.FILL
        block(canvas, w * .30f - h * .10f, h * .26f, h * .20f, .15f, 0xFFF4F8FA.toInt())
        block(canvas, w * .30f - h * .075f, h * .29f, h * .14f, .1f, 0xFF4FA545.toInt())
        paint.color = 0xEBF4FCFF.toInt()
        canvas.drawRoundRect(w * .52f, h * .24f, w * .92f, h * .48f, 6 * dp, 6 * dp, paint)
        for (i in 0..3) {
            val s = w * .19f
            val l = w * .09f + i * w * .215f
            block(canvas, l, h * .68f, s, .22f, 0xFF7FB0C6.toInt())
            block(canvas, l + dp, h * .68f + dp, s - 2 * dp, .22f, 0xFFF1FAFE.toInt())
        }
    }

    private fun cream(canvas: Canvas, w: Float, h: Float) {
        CreamScreen.paper(canvas, Rect(0, 0, w.toInt(), h.toInt()), dp * .5f, paint)
        val tints = intArrayOf(
            0xFF6BBF59.toInt(),
            0xFFE8503A.toInt(),
            0xFFF08CB3.toInt(),
            0xFF3A86D6.toInt()
        )
        paint.color = Cream.deep(tints[0])
        canvas.drawRoundRect(w * .09f, h * .13f, w * .60f, h * .33f, 6 * dp, 6 * dp, paint)
        for (i in 0..3) {
            val s = w * .23f
            val l = w * .09f + i % 2 * w * .275f
            val t = h * .41f + i / 2 * h * .32f
            block(canvas, l, t + 2 * dp, s, .2f, Cream.EDGE)
            block(canvas, l, t, s, .2f, 0xFFFFFFFF.toInt())
            block(canvas, l + s * .15f, t + s * .15f, s * .7f, .12f, tints[i])
        }
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(w * .66f, h * .13f, w * .92f, h * .9f, 7 * dp, 7 * dp, paint)
        paint.color = Cream.mix(tints[0], 0xFFFFFFFF.toInt(), .3f)
        canvas.drawRoundRect(w * .66f, h * .13f, w * .92f, h * .45f, 7 * dp, 7 * dp, paint)
        paint.color = Cream.RED
        canvas.drawRoundRect(w * .69f, h * .74f, w * .89f, h * .85f, 9 * dp, 9 * dp, paint)
    }

    private fun classic(canvas: Canvas, w: Float, h: Float) {
        paint.color = 0xFF1B1B1F.toInt()
        canvas.drawRect(0f, 0f, w, h, paint)
        for (i in 0..3) {
            val t = h * .14f + i * h * .20f
            paint.color = 0xFF34343B.toInt()
            canvas.drawRoundRect(w * .09f, t, w * .91f, t + h * .16f, 4 * dp, 4 * dp, paint)
            block(canvas, w * .12f, t + h * .03f, h * .10f, .2f, 0xFF8AB4F8.toInt())
            paint.color = 0xFF8E8E98.toInt()
            canvas.drawRect(w * .28f, t + h * .065f, w * .70f, t + h * .095f, paint)
        }
    }
}
