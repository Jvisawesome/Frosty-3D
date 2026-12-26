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
    private const val BASE = "https://art.gametdb.com/3ds"

    /** Width over height of the card's label recess, which the picture fills */
    private const val LABEL_ASPECT = 26.9f / 29.5f

    /** The real card's label, from the phone or downloaded, or null. Runs off the main thread. */
    fun load(context: Context, game: Game): Bitmap? {
        val dir = cacheDir(context)
        // 1. the LaunchBox Games Database's picture of the card, found by the game's title
        val key = titleKey(game.title)
        val launchbox = File(dir, "lb-$key.img")
        if (key.isNotEmpty() && !launchbox.exists()) {
            launchboxFile(context, key, gameCode(game))?.let { file ->
                fetch("https://images.launchbox-app.com/$file")?.let { launchbox.writeBytes(it) }
            }
        }
        if (launchbox.exists()) {
            BitmapFactory.decodeFile(launchbox.path)?.let { return fill(label(it)) }
        }

        // 2. GameTDB, by the product code: its picture of the card, or the box front
        val code = gameCode(game)
        if (code == null) {
            lastProblem = "no card picture for '${game.title}' and no product code"
            return null
        }
        val card = File(dir, "$code.png")
        val cover = File(dir, "$code-cover.jpg")
        val none = File(dir, "$code.none")
        if (!card.exists() && !cover.exists()) {
            // looked for recently and not there: don't ask GameTDB again for a week
            if (none.exists() && System.currentTimeMillis() - none.lastModified() < WEEK) {
                lastProblem = "no card picture for '${game.title}' ($code)"
                return null
            }
            if (System.currentTimeMillis() < pausedUntil) {
                lastProblem = "GameTDB asked to slow down; trying again later"
                return null
            }
            val cardBytes = download(code, "cart", listOf("png", "jpg"))
            if (cardBytes != null) {
                card.writeBytes(cardBytes)
            } else {
                val coverBytes = download(code, "coverHQ", listOf("jpg", "png"))
                    ?: download(code, "cover", listOf("jpg", "png"))
                if (coverBytes == null) {
                    lastProblem = "no card picture for '${game.title}' ($code, $lastStatus)"
                    // only remember a real miss, not a refusal or a lost connection
                    if (lastStatus == "HTTP 404") none.writeText("")
                    return null
                }
                cover.writeBytes(coverBytes)
            }
        }
        return when {
            card.exists() -> BitmapFactory.decodeFile(card.path)?.let { fill(label(it)) }
            else -> BitmapFactory.decodeFile(cover.path)?.let { fill(it) }
        }
    }

    /** True if a picture for the game is already on the phone */
    fun isCached(context: Context, game: Game): Boolean {
        val dir = cacheDir(context)
        if (File(dir, "lb-${titleKey(game.title)}.img").exists()) return true
        val code = gameCode(game) ?: return false
        return File(dir, "$code.png").exists() || File(dir, "$code-cover.jpg").exists() ||
            File(dir, "$code.none").exists()
    }

    // --- the LaunchBox index: titles of 3DS games and the file names of their card pictures, by
    // region; built from the LaunchBox Games Database by tools/cardart/build_index.py

    @Volatile private var index: org.json.JSONObject? = null

    private fun index(context: Context): org.json.JSONObject? {
        index?.let { return it }
        return try {
            val text = context.assets.open("insert/launchbox_3ds_carts.json")
                .bufferedReader().use { it.readText() }
            org.json.JSONObject(text).also { index = it }
        } catch (e: Exception) {
            Log.error("[CardArt] No LaunchBox index: ${e.message}")
            null
        }
    }

    /** The picture's file name for the title, in the game's region if there is one */
    private fun launchboxFile(context: Context, key: String, code: String?): String? {
        val entry = index(context)?.optJSONObject(key) ?: return null
        val wanted = when (code?.lastOrNull()) {
            'E' -> listOf("North America", "United States", "Canada", "World")
            'P', 'D', 'F', 'S', 'I' -> listOf("Europe", "United Kingdom", "Australia", "World")
            'J' -> listOf("Japan", "World")
            'K' -> listOf("Korea", "World")
            else -> listOf("World", "North America", "Europe", "Japan")
        }
        for (region in wanted) entry.optString(region).takeIf { it.isNotEmpty() }?.let { return it }
        val any = entry.keys()
        return if (any.hasNext()) entry.optString(any.next()) else null
    }

    /** As the index: lower case, no accents or punctuation, '&' as 'and', no leading 'the' */
    private fun titleKey(title: String): String {
        var s = java.text.Normalizer.normalize(
            title.lineSequence().firstOrNull() ?: "",
            java.text.Normalizer.Form.NFKD
        )
        s = s.replace(Regex("\\p{M}+"), "").lowercase().replace("&", " and ")
        s = s.replace(Regex("[^a-z0-9]+"), " ").trim()
        if (s.startsWith("the ")) s = s.substring(4)
        return s.replace(" ", "")
    }

    /** A label drawn from the game's icon and title, shown until (or instead of) the real one */
    fun fallback(game: Game): Bitmap = drawn(game)

    @Volatile private var prefetching = false

    /** Told, off the main thread, when [prefetch] has brought a game's picture */
    @Volatile var onFetched: ((Game) -> Unit)? = null

    /** Fetches the card pictures of the whole library in the background, once per game. */
    fun prefetch(context: Context, games: List<Game>) {
        if (prefetching) return
        prefetching = true
        Thread {
            try {
                for (game in games) {
                    if (game.isSystemTitle || isCached(context, game)) continue
                    if (System.currentTimeMillis() < pausedUntil) break
                    if (load(context, game) != null) onFetched?.invoke(game)
                    // gently, so GameTDB doesn't turn the phone away
                    Thread.sleep(1500)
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
        else -> listOf("EN", "US", "JA", "DE", "FR")
    }

    private const val WEEK = 7L * 24 * 60 * 60 * 1000

    /** After GameTDB refuses (too many requests), no more asking until this time */
    @Volatile private var pausedUntil = 0L

    /** Why the last [load] found no picture, for showing while this is being worked on */
    @Volatile var lastProblem = ""
        private set

    @Volatile private var lastStatus = ""

    private fun download(code: String, kind: String, exts: List<String>): ByteArray? {
        for (region in regions(code)) {
            for (ext in exts) {
                if (System.currentTimeMillis() < pausedUntil) return null
                val bytes = fetch("$BASE/$kind/$region/$code.$ext")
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
            if (status == 403 || status == 429 || status == 503) {
                pausedUntil = System.currentTimeMillis() + 10 * 60 * 1000
            }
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

    /** The middle of a picture, cut to the label recess's shape so it fills it edge to edge */
    private fun fill(picture: Bitmap): Bitmap {
        val w = picture.width
        val h = picture.height
        return if (w.toFloat() / h > LABEL_ASPECT) {
            val cw = (h * LABEL_ASPECT).toInt().coerceIn(1, w)
            Bitmap.createBitmap(picture, (w - cw) / 2, 0, cw, h)
        } else {
            val ch = (w / LABEL_ASPECT).toInt().coerceIn(1, h)
            Bitmap.createBitmap(picture, 0, (h - ch) / 2, w, ch)
        }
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
