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
import android.net.Uri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.model.GameInfo
import org.citra.citra_emu.utils.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * The label for the game card. Real card pictures come first, from three places; then box fronts,
 * made to look like a label; and until or instead of those, a label drawn from the game's icon.
 *
 * An index in the app, built by tools/cardart/build_index.py, says where a game's pictures are, by
 * the product code in its header (CTR-P-AREP -> AREP) and by its title. If one place has no picture
 * or can't be reached, the next one is asked. Pictures are downloaded once and kept.
 */
object CardArt {
    /** Width over height of the card's label recess, which the picture fills */
    private const val LABEL_ASPECT = 26.9f / 29.5f

    /** What a picture shows, which decides how it is cut */
    enum class Kind { CARD, LABEL, BOX, DRAWN }

    /** One place to ask for a game's picture */
    private class Place(val kind: Kind, val url: String)

    /** One of a game's pictures to choose from. The address names it; the drawn one has none. */
    class Choice(val kind: Kind, val url: String, val label: Bitmap)

    /** The label from the phone or downloaded, or null. Runs off the main thread. */
    fun load(context: Context, game: Game): Bitmap? {
        val name = fileName(game) ?: return null
        val dir = cacheDir(context)
        val ready = File(dir, "$name.label")
        val box = File(dir, "$name.box")
        picture(File(dir, "$name.chosen"))?.let { return it }
        picture(ready)?.let { return it }
        val boxed = picture(box)
        if (rested(box) || rested(File(dir, "$name.none"))) return boxed

        var unsure = false
        for (place in places(context, game)) {
            // a box front is there already, and nothing better was found
            if (place.kind == Kind.BOX && boxed != null) break
            val label = when (val answer = fetch(place.url)) {
                is Answer.Picture -> cutLabel(answer.bytes, place.kind) ?: continue

                Answer.Nothing -> continue

                Answer.Unreachable -> {
                    unsure = true
                    continue
                }
            }
            if (place.kind == Kind.BOX) {
                keep(label, box)
                // a place with card pictures couldn't be reached: the box is not the last word
                if (unsure) box.setLastModified(1000)
            } else {
                keep(label, ready)
                box.delete()
            }
            Log.info("[CardArt] ${game.title}: ${place.kind} from ${place.url}")
            return label
        }
        // only remember a real miss, not a refusal or a lost connection
        if (!unsure) {
            if (boxed != null) {
                box.setLastModified(System.currentTimeMillis())
            } else {
                File(dir, "$name.none").writeText("")
            }
        }
        Log.info("[CardArt] ${game.title}: nothing better${if (unsure) ", will ask again" else ""}")
        return boxed
    }

    /** What is on the phone already; never asks anyone */
    fun stored(context: Context, game: Game): Bitmap? {
        val name = fileName(game) ?: return null
        val dir = cacheDir(context)
        return listOf("chosen", "label", "box").firstNotNullOfOrNull {
            picture(File(dir, "$name.$it"))
        }
    }

    private fun picture(file: File): Bitmap? =
        if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    private fun cutLabel(bytes: ByteArray, kind: Kind): Bitmap? {
        val picture = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        return shrunk(
            when (kind) {
                Kind.CARD -> fill(cut(picture, CARD_LABEL))
                Kind.LABEL, Kind.DRAWN -> fill(picture)
                Kind.BOX -> fromBox(picture)
            }
        )
    }

    // --- choosing ------------------------------------------------------------------------------

    /** Whether more than one picture is listed for the game */
    fun hasChoices(context: Context, game: Game) = listed(context, game).size > 1

    /**
     * Brings the game's pictures one after the other, leaving out those that look the same, and the
     * drawn label last. Runs off the main thread.
     * @param found is told of each; it returns false to stop
     */
    fun choices(context: Context, game: Game, found: (Choice) -> Boolean) {
        val seen = ArrayList<IntArray>()
        for (place in places(context, game)) {
            val answer = fetch(place.url) as? Answer.Picture ?: continue
            val label = cutLabel(answer.bytes, place.kind) ?: continue
            val print = print(label)
            if (seen.any { alike(it, print) }) continue
            seen += print
            if (!found(Choice(place.kind, place.url, label))) return
        }
        found(Choice(Kind.DRAWN, "", drawn(game)))
    }

    /** The address of the picture that was picked for the game, or null if none was */
    fun chosen(context: Context, game: Game): String? {
        val name = fileName(game) ?: return null
        val file = File(cacheDir(context), "$name.pick")
        return if (file.exists()) file.readText() else null
    }

    /** Shows this picture from now on; null goes back to the best one. Off the main thread. */
    fun choose(context: Context, game: Game, choice: Choice?) {
        val name = fileName(game) ?: return
        val dir = cacheDir(context)
        val picture = File(dir, "$name.chosen")
        val pick = File(dir, "$name.pick")
        if (choice == null) {
            picture.delete()
            pick.delete()
            load(context, game)
        } else if (keep(choice.label, picture)) {
            pick.writeText(choice.url)
        }
        onFetched?.invoke(game)
    }

    /** A picture in twelve by twelve dots, to tell if two are the same */
    private fun print(label: Bitmap): IntArray {
        // by halves, so that every part of the picture counts
        var small = label
        while (small.width > 48) {
            small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        }
        small = Bitmap.createScaledBitmap(small, 12, 12, true)
        return IntArray(144).also { small.getPixels(it, 0, 12, 0, 0, 12, 12) }
    }

    private fun alike(a: IntArray, b: IntArray): Boolean {
        var off = 0
        for (i in a.indices) {
            off += abs(Color.red(a[i]) - Color.red(b[i]))
            off += abs(Color.green(a[i]) - Color.green(b[i]))
            off += abs(Color.blue(a[i]) - Color.blue(b[i]))
        }
        return off < a.size * 3 * 7
    }

    /** True if there is nothing to ask for now: the picture is there, or was looked for lately */
    fun isCached(context: Context, game: Game): Boolean {
        val name = fileName(game) ?: return true
        val dir = cacheDir(context)
        return File(dir, "$name.chosen").exists() || File(dir, "$name.label").exists() ||
            rested(File(dir, "$name.box")) || rested(File(dir, "$name.none"))
    }

    /** Something may have turned up after a while; until then it isn't asked for again */
    private fun rested(file: File) =
        file.exists() && System.currentTimeMillis() - file.lastModified() < TWO_WEEKS

    private const val TWO_WEEKS = 14L * 24 * 60 * 60 * 1000

    /** The product code and, as homebrew shares codes, the title */
    private fun fileName(game: Game): String? {
        val title = titleKey(game.title)
        val code = gameCode(game)
        if (code == null && title.isEmpty()) return null
        return "v2-${code ?: "none"}-${Integer.toHexString(title.hashCode())}"
    }

    // --- where to look -----------------------------------------------------------------------

    @Volatile private var index: JSONObject? = null

    private fun index(context: Context): JSONObject? {
        index?.let { return it }
        return try {
            val text = context.assets.open("insert/card_art.json")
                .bufferedReader().use { it.readText() }
            JSONObject(text).also { index = it }
        } catch (e: Exception) {
            Log.error("[CardArt] No index: ${e.message}")
            null
        }
    }

    /** What the index has for the game, in its shorthand */
    private fun listed(context: Context, game: Game): List<String> {
        val code = gameCode(game)
        val index = index(context)
        val listed = ArrayList<String>()
        fun take(from: JSONArray?) {
            for (i in 0 until (from?.length() ?: 0)) listed += from!!.getString(i)
        }
        val codes = index?.optJSONObject("codes")
        if (code != null) {
            take(codes?.optJSONArray(code))
            // the same game from another region
            if (listed.isEmpty()) {
                for (letter in "EPJKXYZ") take(codes?.optJSONArray(code.take(3) + letter))
            }
        }
        if (listed.isEmpty()) {
            take(index?.optJSONObject("titles")?.optJSONArray(titleKey(game.title)))
        }
        return listed.distinct()
    }

    /** Every place that may have the game's picture, best first */
    private fun places(context: Context, game: Game): List<Place> {
        val code = gameCode(game)
        val found = listed(context, game).mapNotNull(::place)
        val cards = found.filter { it.kind != Kind.BOX }.toMutableList()
        val boxes = found.filter { it.kind == Kind.BOX }.toMutableList()
        if (code != null) {
            // GameTDB goes by code alone: this game's card, and those of its sisters
            val kin = listOf(code) + "EPJ".map { code.take(3) + it }
            for (c in kin.distinct()) {
                val region = regions(c).first()
                cards += Place(Kind.CARD, "$GAMETDB/cart/$region/$c.png")
            }
            for (region in regions(code).take(3)) {
                boxes += Place(Kind.BOX, "$GAMETDB/coverHQ/$region/$code.jpg")
            }
        }
        return cards + boxes
    }

    /** From the index's shorthand; the letters are explained in tools/cardart/build_index.py */
    private fun place(entry: String): Place? {
        val file = Uri.encode(entry.drop(1))
        return when (entry.firstOrNull()) {
            'L' -> Place(Kind.CARD, "https://images.launchbox-app.com/$file")

            'A' -> Place(
                Kind.LABEL,
                "https://archive.org/download/emuvr-ugc/" +
                    "Nintendo%203DS%20Labels.rar/Nintendo%203DS%2F$file"
            )

            'B' -> Place(
                Kind.BOX,
                "https://raw.githubusercontent.com/libretro-thumbnails/" +
                    "Nintendo_-_Nintendo_3DS/master/Named_Boxarts/$file.png"
            )

            'F' -> Place(Kind.BOX, "https://images.launchbox-app.com/$file")

            else -> null
        }
    }

    private const val GAMETDB = "https://art.gametdb.com/3ds"

    /** What titles are compared by; as key() and norm() in tools/cardart/build_index.py */
    private fun titleKey(title: String): String {
        val line = title.lineSequence().firstOrNull() ?: ""
        val folded = Normalizer.normalize(line, Normalizer.Form.NFKC)
        // other scripts keep their letters: without them nearly nothing is left of the title
        if (folded.any { it.isLetter() && it.code > 0x2FF }) {
            return folded.lowercase().filter { it.isLetterOrDigit() }
        }
        var s = Normalizer.normalize(line, Normalizer.Form.NFKD)
        s = s.replace(Regex("\\p{M}+"), "").lowercase().replace("&", " and ")
        s = s.replace(Regex("[^a-z0-9]+"), " ").trim()
        if (s.startsWith("the ")) s = s.substring(4)
        s = s.replace(" ", "")
        // too short to tell games apart
        return if (s.length > 2) s else ""
    }

    /** A label drawn from the game's icon and title, shown until (or instead of) the real one */
    fun fallback(game: Game): Bitmap = drawn(game)

    @Volatile private var prefetching = false

    /** Told, off the main thread, when [prefetch] has brought a game's picture */
    @Volatile var onFetched: ((Game) -> Unit)? = null

    /** Fetches the pictures of the whole library in the background, once per game. */
    fun prefetch(context: Context, games: List<Game>) {
        if (prefetching) return
        prefetching = true
        Thread {
            try {
                for (game in games) {
                    if (game.isSystemTitle || isCached(context, game)) continue
                    if (load(context, game) != null) onFetched?.invoke(game)
                    // gently, so that nobody turns the phone away
                    Thread.sleep(1000)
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

    /** Read from the game's file, so only once */
    private val gameCodes = ConcurrentHashMap<String, String>()

    /** The four-letter game code from the product code, such as AREP */
    private fun gameCode(game: Game): String? = gameCodes.getOrPut(game.path) {
        try {
            val product = GameInfo(game.path).getProductCode().trim()
            Log.info("[CardArt] ${game.title}: product code '$product'")
            product.substringAfterLast('-')
        } catch (e: Exception) {
            Log.error("[CardArt] No product code: ${e.message}")
            ""
        }
    }.takeIf { it.length == 4 && it.all { c -> c.isLetterOrDigit() } }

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

    // --- asking --------------------------------------------------------------------------------

    private sealed interface Answer {
        class Picture(val bytes: ByteArray) : Answer

        /** The place answered that it has no such picture */
        data object Nothing : Answer

        /** No connection, or turned away: it may have one */
        data object Unreachable : Answer
    }

    /** Places that turned the phone away, and until when they are left alone; the others go on */
    private val paused = ConcurrentHashMap<String, Long>()

    private fun fetch(url: String): Answer {
        val host = Uri.parse(url).host ?: return Answer.Nothing
        if (System.currentTimeMillis() < (paused[host] ?: 0L)) return Answer.Unreachable
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 6000
            connection.readTimeout = 15000
            connection.instanceFollowRedirects = true
            // GameTDB turns away requests without a browser-like user agent
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Frosty3D")
            connection.setRequestProperty("Accept", "image/png,image/jpeg,image/*")
            try {
                val status = connection.responseCode
                Log.info("[CardArt] $url -> $status")
                when (status) {
                    200 -> Answer.Picture(connection.inputStream.use { it.readBytes() })

                    404, 410 -> Answer.Nothing

                    else -> {
                        paused[host] = System.currentTimeMillis() + 10 * 60 * 1000
                        Answer.Unreachable
                    }
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Log.error("[CardArt] $url failed: ${e.message}")
            // not again and again for every game while the place is down
            paused[host] = System.currentTimeMillis() + 60 * 1000
            Answer.Unreachable
        }
    }

    private fun keep(label: Bitmap, file: File) = try {
        // written aside first, so a half-written picture is never taken for a whole one
        val part = File(file.path + ".part")
        part.outputStream().use { label.compress(Bitmap.CompressFormat.PNG, 100, it) }
        part.renameTo(file)
    } catch (e: Exception) {
        Log.error("[CardArt] Can't keep ${file.name}: ${e.message}")
        false
    }

    // --- cutting -------------------------------------------------------------------------------

    /**
     * Where the label is in a picture of a whole card, in parts of its size. Not in the middle: the
     * card's tab sticks out on the right.
     */
    private val CARD_LABEL = RectF(.100f, .090f, .846f, .910f)

    private fun cut(picture: Bitmap, part: RectF): Bitmap {
        val l = (picture.width * part.left).toInt()
        val t = (picture.height * part.top).toInt()
        val w = (picture.width * part.width()).toInt().coerceAtLeast(1)
        val h = (picture.height * part.height()).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(picture, l, t, w, h)
    }

    /** The middle of a picture, cut to the label recess's shape so it fills it edge to edge */
    private fun fill(picture: Bitmap, aspect: Float = LABEL_ASPECT): Bitmap {
        val w = picture.width
        val h = picture.height
        return if (w.toFloat() / h > aspect) {
            val cw = (h * aspect).toInt().coerceIn(1, w)
            Bitmap.createBitmap(picture, (w - cw) / 2, 0, cw, h)
        } else {
            val ch = (w / aspect).toInt().coerceIn(1, h)
            Bitmap.createBitmap(picture, 0, (h - ch) / 2, w, ch)
        }
    }

    /** No larger than it is ever shown */
    private fun shrunk(label: Bitmap): Bitmap = if (label.width <= LABEL_WIDTH) {
        label
    } else {
        Bitmap.createScaledBitmap(
            label,
            LABEL_WIDTH,
            label.height * LABEL_WIDTH / label.width,
            true
        )
    }

    private const val LABEL_WIDTH = 720

    /** A label like the real ones, a white band over the picture, from the front of the box */
    private fun fromBox(box: Bitmap): Bitmap {
        val w = 640
        val h = (w / LABEL_ASPECT).toInt()
        val band = (h * BAND).toInt()
        // boxes of the 3DS have a white strip down the right side
        val strip = if (box.width > box.height * .95f) STRIP else 0f
        val whole = cut(box, RectF(.008f, .008f, 1f - strip, .992f))
        val room = w / (h - band).toFloat()
        // a little off is stretched, to keep a title along the edge whole; more is cut
        val off = whole.width / whole.height.toFloat() / room
        val front = if (off in .88f..1.12f) whole else fill(whole, room)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFFF7F7F5.toInt())
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        c.drawBitmap(front, null, Rect(0, band, w, h), smooth)
        c.drawRect(
            0f,
            band - 2f,
            w.toFloat(),
            band.toFloat(),
            Paint().apply { color = 0xFFBDBDBA.toInt() }
        )
        return out
    }

    private const val BAND = .15f
    private const val STRIP = .115f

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
