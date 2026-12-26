// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs
import org.citra.citra_emu.R
import org.citra.citra_emu.display.skin.FoldLid
import org.citra.citra_emu.utils.Log

/** The rendered pictures the menu is made of, and how to put them on a canvas */
class ShelfArt(private val activity: Activity) {
    val cream = ShelfPrefs(activity).cream
    val titleFont: Typeface = font(if (cream) R.font.cream_title else R.font.glass_title)
    val textFont: Typeface = font(if (cream) R.font.cream_text else R.font.glass_text)
    val ink = if (cream) Cream.INK else INK
    val softInk = if (cream) Cream.SOFT_INK else SOFT_INK

    val card = picture("card")?.let { if (cream) warm(it) else it }
    val orbBack by lazy { glass("orb_back") }
    val orbFront by lazy { glass("orb_front") }
    val tile by lazy { glass("tile") }
    val panel by lazy { glass("panel") }
    val knob by lazy { glass("knob") }
    private val orbs by lazy { glass("orbs") }
    private val pills by lazy { glass("pills") }

    /** Which of the five glass colours goes with the skin in use */
    private val accentRow = accentFor(activity)
    val accent = ACCENTS[accentRow]

    private val filter = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()

    private fun font(id: Int): Typeface = try {
        ResourcesCompat.getFont(activity, id) ?: Typeface.DEFAULT_BOLD
    } catch (_: Exception) {
        Typeface.DEFAULT_BOLD
    }

    /** The card was pictured under a blue sky; on paper that light is wrong */
    private fun warm(picture: Bitmap): Bitmap {
        val made = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply { setSaturation(.12f) }
        matrix.postConcat(ColorMatrix().apply { setScale(1f, .985f, .95f, 1f) })
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        Canvas(made).drawBitmap(picture, 0f, 0f, paint)
        return made
    }

    private fun glass(name: String) = if (cream) null else picture(name)

    fun picture(name: String): Bitmap? = load(activity, name)

    /** The scenery. Big, so only the one the current layout shows is kept. */
    fun world(name: String): Bitmap? {
        if (worldName != name) {
            world = load(activity, name)
            worldName = name
        }
        return world
    }

    private var world: Bitmap? = null
    private var worldName = ""

    /** Round play button */
    fun drawOrb(canvas: Canvas, w: Float, h: Float) = drawRow(canvas, orbs, w, h, false)

    /** Wide play button: the round ends keep their shape */
    fun drawPill(canvas: Canvas, w: Float, h: Float) = drawRow(canvas, pills, w, h, true)

    private fun drawRow(canvas: Canvas, atlas: Bitmap?, w: Float, h: Float, slice: Boolean) {
        atlas ?: return
        val rh = atlas.height / ACCENTS.size
        val top = accentRow * rh
        if (!slice) {
            src.set(0, top, atlas.width, top + rh)
            dst.set(0f, 0f, w, h)
            canvas.drawBitmap(atlas, src, dst, filter)
            return
        }
        val end = rh * 3 / 4
        val e = h * 3 / 4
        val xs = intArrayOf(0, end, atlas.width - end, atlas.width)
        val xd = floatArrayOf(0f, e, w - e, w)
        for (i in 0..2) {
            src.set(xs[i], top, xs[i + 1], top + rh)
            dst.set(xd[i], 0f, xd[i + 1], h)
            canvas.drawBitmap(atlas, src, dst, filter)
        }
    }

    /**
     * The chrome-rimmed pane at any size: corners keep their shape, edges stretch.
     * @param corner the corner's size on the canvas
     */
    fun drawPanel(canvas: Canvas, w: Float, h: Float, corner: Float) {
        val b = panel ?: return
        val c = 96
        val xs = intArrayOf(0, c, b.width - c, b.width)
        val ys = intArrayOf(0, c, b.height - c, b.height)
        val xd = floatArrayOf(0f, corner, w - corner, w)
        val yd = floatArrayOf(0f, corner, h - corner, h)
        for (j in 0..2) {
            for (i in 0..2) {
                src.set(xs[i], ys[j], xs[i + 1], ys[j + 1])
                dst.set(xd[i], yd[j], xd[i + 1], yd[j + 1])
                canvas.drawBitmap(b, src, dst, filter)
            }
        }
    }

    fun draw(canvas: Canvas, bitmap: Bitmap?, l: Float, t: Float, w: Float, h: Float) {
        bitmap ?: return
        dst.set(l, t, l + w, t + h)
        canvas.drawBitmap(bitmap, null, dst, filter)
    }

    private val cardMatrix = Matrix()
    private val labelPath = Path()
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The real cartridge, its tab at the upper right, with the game's label in its recess, in a square of the given size */
    fun drawCard(canvas: Canvas, label: Bitmap?, l: Float, t: Float, size: Float) {
        draw(canvas, card, l, t, size, size)
        label ?: return
        val k = size / CARD_UNITS
        val w = label.width.toFloat()
        val h = label.height.toFloat()
        val from = floatArrayOf(0f, h, w, h, w, 0f, 0f, 0f)
        val to = FloatArray(8) { LABEL_CORNERS[it] * k + if (it % 2 == 0) l else t }
        cardMatrix.setPolyToPoly(from, 0, to, 0, 4)
        // rounded corners, and the cut one at the lower left
        val r = w * .06f
        val cut = w * .10f
        labelPath.reset()
        labelPath.moveTo(r, 0f)
        labelPath.lineTo(w - r, 0f)
        labelPath.quadTo(w, 0f, w, r)
        labelPath.lineTo(w, h - r)
        labelPath.quadTo(w, h, w - r, h)
        labelPath.lineTo(cut, h)
        labelPath.lineTo(0f, h - cut)
        labelPath.lineTo(0f, r)
        labelPath.quadTo(0f, 0f, r, 0f)
        labelPath.close()
        canvas.save()
        canvas.concat(cardMatrix)
        labelPaint.shader = BitmapShader(label, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        canvas.drawPath(labelPath, labelPaint)
        glossPaint.shader = LinearGradient(
            0f,
            0f,
            w * .7f,
            h,
            intArrayOf(0x3CFFFFFF, 0x10FFFFFF, 0x00FFFFFF, 0x1A00141E),
            floatArrayOf(0f, .38f, .40f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(labelPath, glossPaint)
        canvas.restore()
    }

    companion object {
        private const val INK = 0xFF06283F.toInt()
        private const val SOFT_INK = 0xFF174B69.toInt()

        private val ACCENTS = intArrayOf(
            0xFF12A0DC.toInt(),
            0xFF2FAE4A.toInt(),
            0xFFF0563F.toInt(),
            0xFF8A6BE0.toInt(),
            0xFFF08A1E.toInt()
        )
        private val ACCENT_HUES = floatArrayOf(198f, 131f, 8f, 256f, 31f)

        /** Where the label recess is in card.webp: bottom left, bottom right, top right, top left */
        private const val CARD_UNITS = 370f
        private val LABEL_CORNERS =
            floatArrayOf(54f, 324f, 294.2f, 311.1f, 290.4f, 45.9f, 50.1f, 58.7f)

        private fun load(context: Context, name: String): Bitmap? = try {
            context.assets.open("shelf/$name.webp").use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            Log.error("[Shelf] No picture $name: ${e.message}")
            null
        }

        /** The glass colour nearest to the console's plastic; blue for black, white and grey */
        private fun accentFor(activity: Activity): Int = try {
            val options = BitmapFactory.Options().apply { inSampleSize = 16 }
            val lid = activity.assets.open("skins/${FoldLid.lastSkinId(activity)}/lid.webp")
                .use { BitmapFactory.decodeStream(it, null, options) }
            if (lid == null) {
                0
            } else {
                val small = Bitmap.createScaledBitmap(lid, 8, 8, true)
                val hsv = FloatArray(3)
                Color.colorToHSV(small.getPixel(2, 4), hsv)
                if (hsv[1] < .22f || hsv[2] < .2f) {
                    0
                } else {
                    ACCENT_HUES.indices.minBy {
                        val d = abs(ACCENT_HUES[it] - hsv[0])
                        minOf(d, 360 - d)
                    }
                }
            }
        } catch (_: Exception) {
            0
        }
    }
}
