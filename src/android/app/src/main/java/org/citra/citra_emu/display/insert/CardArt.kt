// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.model.GameInfo
import org.citra.citra_emu.utils.Log

/**
 * The label for the game card: the real card picture from GameTDB, found by the product code in the
 * game's header (CTR-P-AREP -> AREP), downloaded once and kept. Without one, a label is drawn from
 * the game's own icon and title.
 */
object CardArt {
    private const val BASE = "https://art.gametdb.com/3ds/cart"

    /** The real card's label, from the phone or downloaded, or null. Runs off the main thread. */
    fun load(context: Context, game: Game): Bitmap? {
        val code = gameCode(game)
        if (code == null) {
            lastProblem = "no product code in the game file"
            return null
        }
        val cached = File(cacheDir(context), "$code.png")
        if (!cached.exists()) {
            val bytes = download(code)
            if (bytes == null) {
                lastProblem = "GameTDB has no card for $code ($lastStatus)"
                return null
            }
            cached.writeBytes(bytes)
        }
        return BitmapFactory.decodeFile(cached.path)?.let { label(it) }
    }

    /** True if the real card's picture is already on the phone */
    fun isCached(context: Context, game: Game): Boolean {
        val code = gameCode(game) ?: return false
        return File(cacheDir(context), "$code.png").exists()
    }

    /** A label drawn from the game's icon and title, shown until (or instead of) the real one */
    fun fallback(game: Game): Bitmap = drawn(game)

    @Volatile private var prefetching = false

    /** Fetches the card pictures of the whole library in the background, once per game. */
    fun prefetch(context: Context, games: List<Game>) {
        if (prefetching) return
        prefetching = true
        Thread {
            try {
                for (game in games) {
                    if (game.isSystemTitle || isCached(context, game)) continue
                    load(context, game)
                }
            } finally {
                prefetching = false
            }
        }.apply {
            name = "CardArtPrefetch"
            priority = Thread.MIN_PRIORITY
        }.start()
    }

    private fun cacheDir(context: Context) = File(context.filesDir, "card_art").apply { mkdirs() }

    /** The four-letter game code from the product code, such as AREP */
    private fun gameCode(game: Game): String? = try {
        val info = GameInfo(game.path)
        val product = info.getProductCode().trim()
        val code = product.substringAfterLast('-')
        Log.info("[CardArt] ${game.title}: product code '$product'")
        code.takeIf { it.length == 4 && it.all { c -> c.isLetterOrDigit() } }
    } catch (e: Exception) {
        Log.error("[CardArt] No product code: ${e.message}")
        null
    }

    /** GameTDB keeps pictures by region; the code's last letter says which region the game is. */
    private fun regions(code: String) = when (code.last()) {
        'E' -> listOf("US", "EN")
        'P' -> listOf("EN", "US", "DE", "FR", "ES", "IT")
        'D' -> listOf("DE", "EN")
        'F' -> listOf("FR", "EN")
        'S' -> listOf("ES", "EN")
        'I' -> listOf("IT", "EN")
        'J' -> listOf("JA")
        'K' -> listOf("KO")
        'W' -> listOf("ZH", "ZHTW")
        'C' -> listOf("ZHCN", "ZH")
        else -> listOf("EN", "US", "JA")
    }

    /** Why the last [load] found no picture, for showing while this is being worked on */
    @Volatile var lastProblem = ""
        private set

    @Volatile private var lastStatus = ""

    private fun download(code: String): ByteArray? {
        for (region in regions(code)) {
            for (ext in listOf("png", "jpg")) {
                val bytes = fetch("$BASE/$region/$code.$ext")
                if (bytes != null) return bytes
            }
        }
        return null
    }

    private fun fetch(url: String): ByteArray? = try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 8000
        connection.instanceFollowRedirects = true
        // GameTDB turns away requests without a browser-like user agent
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Frosty3D")
        connection.setRequestProperty("Accept", "image/png,image/jpeg,image/*")
        try {
            val status = connection.responseCode
            Log.info("[CardArt] $url -> $status")
            lastStatus = "HTTP $status"
            if (status == 200) {
                connection.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    } catch (e: Exception) {
        Log.error("[CardArt] $url failed: ${e.message}")
        lastStatus = e.javaClass.simpleName + ": " + (e.message ?: "")
        null
    }

    /** The label part of a card picture: the picture shows the whole card, label in the middle. */
    private fun label(card: Bitmap): Bitmap {
        val w = card.width
        val h = card.height
        val crop =
            Rect((w * .085f).toInt(), (h * .07f).toInt(), (w * .915f).toInt(), (h * .93f).toInt())
        return Bitmap.createBitmap(card, crop.left, crop.top, crop.width(), crop.height())
    }

    /** The game's 48x48 icon, which comes as RGB565 pixels packed two to an int */
    private fun iconBitmap(pixels: IntArray): Bitmap? = try {
        Bitmap.createBitmap(48, 48, Bitmap.Config.RGB_565).apply {
            copyPixelsFromBuffer(java.nio.IntBuffer.wrap(pixels))
        }
    } catch (e: Exception) {
        null
    }

    /** A label drawn from the game's icon and title, in the style of a 3DS card label. */
    private fun drawn(game: Game): Bitmap {
        val w = 512
        val h = 560
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val icon = game.icon?.let { iconBitmap(it) }
        // background: the icon's colours, blurred into a wash
        if (icon != null) {
            val wash = Bitmap.createScaledBitmap(
                Bitmap.createScaledBitmap(icon, 6, 6, true),
                w,
                h,
                true
            )
            c.drawBitmap(wash, 0f, 0f, null)
            c.drawColor(Color.argb(70, 0, 0, 0))
        } else {
            val p = Paint()
            p.shader =
                LinearGradient(
                    0f,
                    0f,
                    0f,
                    h.toFloat(),
                    0xFF4A7FB8.toInt(),
                    0xFF203550.toInt(),
                    Shader.TileMode.CLAMP
                )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        // the white band along the top of the label
        c.drawRect(0f, 0f, w.toFloat(), h * .12f, Paint().apply { color = 0xFFF7F7F5.toInt() })
        icon?.let {
            val s = w * .5f
            val dst = RectF((w - s) / 2, h * .2f, (w + s) / 2, h * .2f + s)
            c.drawBitmap(it, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 2f, Color.argb(140, 0, 0, 0))
        }
        val title = game.title.lineSequence().firstOrNull()?.take(28) ?: ""
        c.drawText(title, w / 2f, h * .86f, text)
        return out
    }
}
