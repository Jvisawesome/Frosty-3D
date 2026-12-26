// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.content.res.ResourcesCompat
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.activities.EmulationActivity
import org.citra.citra_emu.display.insert.CardArt
import org.citra.citra_emu.display.shelf.ShelfPrefs
import org.citra.citra_emu.display.skin.FoldLid
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.Log

/**
 * Lies over the game on a TV and draws the skin round its screens. It also tells the renderer
 * where those screens are.
 *
 * @param owner The game's activity
 * @param isTv  False for the hidden display which stands in while there is no TV
 */
@SuppressLint("ViewConstructor")
class TvSkinView(context: Context, private val owner: Context, private val isTv: Boolean) :
    View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var style = TvSkin.Style.OFF
    private var plan: TvSkin.Plan? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    private var picture: Bitmap? = null
    private var pictureName = ""
    private var card: Bitmap? = null
    private var label: Bitmap? = null
    private var labelGame: String? = null
    private var name: StaticLayout? = null

    init {
        refresh()
    }

    /** The size of the game's window, before the game draws into it */
    fun onSurfaceSize(width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        placeScreens()
    }

    /** Reads the choices again. Cheap if nothing has changed. */
    fun refresh() {
        style = if (isTv) TvSkin.style(owner) else TvSkin.Style.OFF
        val stacked = TvSkin.stacked(owner)
        val before = plan
        plan = TvSkin.plan(style, stacked)
        visibility = if (plan == null) GONE else VISIBLE
        if (plan !== before) {
            name = null
            if (surfaceWidth > 0) {
                placeScreens()
                NativeLibrary.updateFramebuffer(NativeLibrary.isPortraitMode())
            }
        }
        if (plan != null) {
            loadPicture(stacked)
            loadCard()
        }
        invalidate()
    }

    private fun loadPicture(stacked: Boolean) {
        val skinId = (owner as? EmulationActivity)?.let { FoldLid.lastSkinId(it) }.orEmpty()
        val wanted = TvSkin.file(style, stacked, skinId)
        if (wanted == pictureName) return
        pictureName = wanted
        // Holes in the wrong places would be worse than none for a moment
        picture = null
        val wantedStyle = style
        executor.execute {
            val loaded = TvSkin.loadPicture(owner, wantedStyle, stacked, skinId)
            post {
                if (pictureName == wanted) {
                    picture = loaded
                    invalidate()
                }
            }
        }
    }

    private fun loadCard() {
        val game = EmulationActivity.processGame ?: return
        if (plan?.card == null || labelGame == game.path) return
        labelGame = game.path
        label = null
        name = null
        executor.execute {
            val body = card ?: TvSkin.loadCard(owner)
            val art = try {
                CardArt.stored(owner, game) ?: CardArt.load(owner, game)
            } catch (e: Exception) {
                Log.error("[TvSkinView] No card picture: ${e.message}")
                null
            } ?: CardArt.fallback(game)
            post {
                if (labelGame == game.path) {
                    card = body
                    label = art
                    invalidate()
                }
            }
        }
    }

    private fun scale(width: Int, height: Int) =
        min(width / TvSkin.WIDTH.toFloat(), height / TvSkin.HEIGHT.toFloat())

    private fun placeScreens() {
        val plan = plan
        if (plan == null || surfaceWidth <= 0 || surfaceHeight <= 0) {
            NativeLibrary.setSecondaryScreenBoxes(null)
            return
        }
        val scale = scale(surfaceWidth, surfaceHeight)
        val x = (surfaceWidth - TvSkin.WIDTH * scale) / 2
        val y = (surfaceHeight - TvSkin.HEIGHT * scale) / 2
        val boxes = listOf(plan.top, plan.bottom).flatMap {
            listOf(
                (x + it.left * scale).roundToInt(),
                (y + it.top * scale).roundToInt(),
                (x + it.right * scale).roundToInt(),
                (y + it.bottom * scale).roundToInt()
            )
        }
        NativeLibrary.setSecondaryScreenBoxes(boxes.toIntArray())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val plan = plan ?: return
        val picture = picture
        if (picture == null) {
            canvas.drawColor(TvSkin.margin(style))
            return
        }
        val scale = scale(width, height)
        val x = (width - TvSkin.WIDTH * scale) / 2
        val y = (height - TvSkin.HEIGHT * scale) / 2
        paint.color = TvSkin.margin(style)
        if (x >= 1) {
            canvas.drawRect(0f, 0f, x + 1, height.toFloat(), paint)
            canvas.drawRect(width - x - 1, 0f, width.toFloat(), height.toFloat(), paint)
        }
        if (y >= 1) {
            canvas.drawRect(0f, 0f, width.toFloat(), y + 1, paint)
            canvas.drawRect(0f, height - y - 1, width.toFloat(), height.toFloat(), paint)
        }
        paint.color = Color.WHITE
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.drawBitmap(picture, null, whole, paint)
        plan.card?.let { drawCard(canvas, it) }
        plan.name?.let { drawName(canvas, it) }
        canvas.restore()
    }

    private fun drawCard(canvas: Canvas, slot: Rect) {
        val card = card ?: return
        val label = label ?: return
        // The card's picture has a hole where the label is
        val k = slot.width() / CARD_SIZE
        paint.color = Color.BLACK
        val hole = RectF(
            slot.left + 100 * k,
            slot.top + 68 * k,
            slot.left + 490 * k,
            slot.top + 494 * k
        )
        canvas.drawBitmap(label, null, hole, paint)
        canvas.drawBitmap(card, null, slot, paint)
    }

    private fun drawName(canvas: Canvas, place: TvSkin.Name) {
        val game = EmulationActivity.processGame ?: return
        val layout = name ?: lettering(game, place).also { name = it }
        canvas.save()
        canvas.translate(
            if (place.centered) place.x - layout.width / 2f else place.x.toFloat(),
            place.y - layout.height / 2f
        )
        layout.draw(canvas)
        canvas.restore()
    }

    /** As large as fits, and cut off only if even small letters don't */
    private fun lettering(game: Game, place: TvSkin.Name): StaticLayout {
        val title = ShelfPrefs.title(game)
        val pen = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(owner, place.font)
            color = place.color
            textSize = place.size
        }
        fun attempt(lines: Int) = StaticLayout.Builder
            .obtain(title, 0, title.length, pen, place.width)
            .setAlignment(
                if (place.centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
            )
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        while (pen.textSize > place.size * SMALLEST) {
            val longestWord = title.split(' ').maxOf { pen.measureText(it) }
            if (longestWord <= place.width && attempt(Int.MAX_VALUE).lineCount <= place.lines) break
            pen.textSize -= 1f
        }
        return attempt(place.lines)
    }

    companion object {
        private const val CARD_SIZE = 560f
        private const val SMALLEST = .55f
        private val whole = Rect(0, 0, TvSkin.WIDTH, TvSkin.HEIGHT)
        private val executor = Executors.newSingleThreadExecutor()
    }
}
