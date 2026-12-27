// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.io.IOException
import org.citra.citra_emu.R
import org.citra.citra_emu.display.skin.Skin
import org.citra.citra_emu.utils.Log

/**
 * What a TV shows around the game: a picture with see-through screens. Everything is measured in
 * the pixels of that picture, which is [WIDTH] x [HEIGHT].
 */
object TvSkin {
    const val WIDTH = 1920
    const val HEIGHT = 1080
    private const val DIRECTORY = "tv"
    private const val PREF_STYLE = "tvSkinStyle"
    private const val PREF_STACKED = "tvSkinStacked"

    enum class Style(val label: Int) {
        CONSOLE(R.string.tv_skin_console),
        GLASS(R.string.tv_skin_glass),
        CREAM(R.string.tv_skin_cream),
        OFF(R.string.tv_skin_off)
    }

    /**
     * The game's name
     *
     * @param x      The middle of the text, or its left edge if it isn't centered
     * @param width  How wide it may get
     */
    class Name(
        val x: Int,
        val y: Int,
        val width: Int,
        val lines: Int,
        val size: Float,
        val centered: Boolean,
        val font: Int,
        val color: Int
    )

    /** @param card The slot for the game's card, if there is one. The name comes with it. */
    class Plan(val top: Rect, val bottom: Rect, val card: Rect? = null, val name: Name? = null)

    private fun box(x: Int, y: Int, width: Int, height: Int) = Rect(x, y, x + width, y + height)

    private val consoleWide = Plan(
        box(64, 148, 1200, 720),
        box(1386, 432, 480, 360),
        box(1520, 109, 212, 212),
        Name(1626, 918, 430, 2, 32f, true, R.font.glass_text_bold, 0xFFDEE2E8.toInt())
    )
    private val consoleStacked = Plan(box(560, 28, 800, 480), box(640, 570, 640, 480))
    private val glassWide = Plan(
        box(76, 150, 1200, 720),
        box(1366, 150, 480, 360),
        box(1371, 625, 210, 210),
        Name(1604, 730, 236, 4, 30f, false, R.font.glass_title_face, 0xFFE2F2FF.toInt())
    )
    private val glassStacked = Plan(box(560, 36, 800, 480), box(640, 571, 640, 480))
    private val creamWide = Plan(
        box(64, 154, 1200, 720),
        box(1354, 154, 496, 372),
        box(1361, 641, 226, 226),
        Name(1608, 754, 244, 4, 46f, false, R.font.cream_title_face, 0xFFFFFFFF.toInt())
    )
    private val creamStacked = Plan(box(560, 36, 800, 480), box(640, 564, 640, 480))

    private fun preferences(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun style(context: Context): Style = preferences(context).getString(PREF_STYLE, null)
        .let { name -> Style.entries.firstOrNull { it.name == name } } ?: Style.CONSOLE

    fun setStyle(context: Context, style: Style) =
        preferences(context).edit { putString(PREF_STYLE, style.name) }

    fun stacked(context: Context) = preferences(context).getBoolean(PREF_STACKED, false)

    fun setStacked(context: Context, stacked: Boolean) =
        preferences(context).edit { putBoolean(PREF_STACKED, stacked) }

    fun plan(style: Style, stacked: Boolean): Plan? = when (style) {
        Style.CONSOLE -> if (stacked) consoleStacked else consoleWide
        Style.GLASS -> if (stacked) glassStacked else glassWide
        Style.CREAM -> if (stacked) creamStacked else creamWide
        Style.OFF -> null
    }

    /** What a TV of another shape shows beside the picture */
    fun margin(style: Style) = when (style) {
        Style.GLASS -> 0xFF1D2A55.toInt()
        Style.CREAM -> 0xFFFFF6E9.toInt()
        else -> 0xFF121316.toInt()
    }

    /** The console has the colours of the phone's skin */
    fun file(style: Style, stacked: Boolean, skinId: String): String {
        val name = if (style == Style.CONSOLE) skinId else style.name.lowercase()
        return "$name.${if (stacked) "stacked" else "wide"}.webp"
    }

    /** @param shrink Reads only every so many pixels, for a small picture */
    fun load(context: Context, file: String, shrink: Int = 1): Bitmap? = try {
        context.assets.open("$DIRECTORY/$file").use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply { inSampleSize = shrink }
            )
        }
    } catch (e: IOException) {
        Log.error("[TvSkin] Can't read $file: ${e.message}")
        null
    }

    fun loadCard(context: Context) = load(context, "card.webp")

    fun loadPicture(
        context: Context,
        style: Style,
        stacked: Boolean,
        skinId: String,
        shrink: Int = 1
    ): Bitmap? = load(context, file(style, stacked, skinId), shrink)
        ?: load(context, file(style, stacked, Skin.LAVENDER_SLATE), shrink)
}
