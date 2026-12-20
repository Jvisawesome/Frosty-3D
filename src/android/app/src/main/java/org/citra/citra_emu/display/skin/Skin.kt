// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import java.io.IOException
import kotlin.math.roundToInt
import org.citra.citra_emu.display.editor.ScreenBox
import org.citra.citra_emu.utils.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * A picture of a console together with the places of everything on it. All positions are already
 * converted to pixels of the emulation surface.
 */
class Skin private constructor(
    private val id: String,
    val surfaceWidth: Int,
    val surfaceHeight: Int,
    json: JSONObject
) {
    /**
     * @param touch   The area which reacts to fingers
     * @param picture Where the picture of the pressed control belongs
     */
    class Control(val name: String, val touch: Rect, val picture: Rect)

    /**
     * @param range  How far a finger has to move for the full deflection
     * @param travel How far the cap moves at full deflection
     */
    class Stick(
        val touch: Rect,
        val cap: Rect,
        val range: Float,
        val travel: Float,
        val socketX: Float,
        val socketY: Float,
        val socketRadius: Float
    )

    private val scaleX = surfaceWidth / json.getInt("width").toFloat()
    private val scaleY = surfaceHeight / json.getInt("height").toFloat()
    private val backgroundFile = json.getString("background")

    val topScreen = box(json.getJSONArray("top"))
    val bottomScreen = box(json.getJSONArray("bottom"))
    val display = rect(json.getJSONArray("display"))
    val buttons: List<Control> = json.getJSONArray("buttons").let { list ->
        (0 until list.length()).map { control(list.getJSONObject(it)) }
    }
    val dpad = control(json.getJSONObject("dpad"))
    val stick: Stick = json.getJSONObject("stick").let {
        val socket = it.getJSONArray("socket")
        Stick(
            rect(it.getJSONArray("touch")),
            rect(it.getJSONArray("cap")),
            it.getInt("range") * scaleX,
            it.getInt("travel") * scaleX,
            socket.getInt(0) * scaleX,
            socket.getInt(1) * scaleY,
            socket.getInt(2) * scaleX
        )
    }

    /** The scale of the display's lettering */
    val scale get() = scaleX

    private fun x(value: Int) = (value * scaleX).roundToInt()

    private fun y(value: Int) = (value * scaleY).roundToInt()

    private fun rect(v: JSONArray) = Rect(
        x(v.getInt(0)),
        y(v.getInt(1)),
        x(v.getInt(0) + v.getInt(2)),
        y(v.getInt(1) + v.getInt(3))
    )

    private fun box(v: JSONArray) = rect(v).let {
        ScreenBox(it.left, it.top, it.right - it.left, it.bottom - it.top)
    }

    private fun control(v: JSONObject) = Control(
        v.optString("id"),
        rect(v.getJSONArray("touch")),
        rect(v.getJSONArray("pressed"))
    )

    fun loadBackground(context: Context) = load(context, backgroundFile)

    fun loadPressed(context: Context, control: Control) =
        load(context, "pressed_${control.name}.webp")

    /** @param direction One or two of the letters u, d, l, r. The vertical one comes first. */
    fun loadDpad(context: Context, direction: String) = load(context, "dpad_$direction.webp")

    fun loadStick(context: Context) = load(context, "stick.webp")

    private fun load(context: Context, file: String): Bitmap? = try {
        context.assets.open("$DIRECTORY/$id/$file").use { BitmapFactory.decodeStream(it) }
    } catch (e: IOException) {
        Log.error("[Skin] Can't read $file: ${e.message}")
        null
    }

    /** A skin as listed in the picker */
    class Entry(val id: String, val name: String, val family: String)

    companion object {
        const val DIRECTORY = "skins"
        const val LAVENDER_SLATE = "lavender_slate"
        private const val MAX_STRETCH = 1.02f

        private val descriptions = HashMap<String, JSONObject>()
        private var entries: List<Entry>? = null

        /** All built-in skins, in the order they are offered. */
        fun catalog(context: Context): List<Entry> = entries ?: try {
            val list = JSONArray(
                context.assets.open("$DIRECTORY/index.json").bufferedReader().use { it.readText() }
            )
            (0 until list.length()).map {
                val item = list.getJSONObject(it)
                Entry(item.getString("id"), item.getString("name"), item.optString("family"))
            }
        } catch (e: IOException) {
            Log.error("[Skin] Can't read the list of skins: ${e.message}")
            listOf(Entry(LAVENDER_SLATE, "Lavender Slate", ""))
        } catch (e: JSONException) {
            Log.error("[Skin] Can't read the list of skins: ${e.message}")
            listOf(Entry(LAVENDER_SLATE, "Lavender Slate", ""))
        }.also { entries = it }

        /** The closed lid, for the cover screen */
        fun loadLid(context: Context, id: String): Bitmap? = try {
            context.assets.open("$DIRECTORY/$id/lid.webp").use {
                // Opaque, so half the memory of the usual format is enough
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                )
            }
        } catch (e: IOException) {
            null
        }

        /** The small picture shown in the picker */
        fun loadThumbnail(context: Context, id: String): Bitmap? = try {
            context.assets.open("$DIRECTORY/$id/thumb.webp").use { BitmapFactory.decodeStream(it) }
        } catch (e: IOException) {
            null
        }

        /** Opens the skin at the size it was drawn at. */
        fun openAtOwnSize(context: Context, id: String): Skin? = try {
            val json = descriptions.getOrPut(id) {
                JSONObject(
                    context.assets.open("$DIRECTORY/$id/skin.json")
                        .bufferedReader()
                        .use { it.readText() }
                )
            }
            Skin(id, json.getInt("width"), json.getInt("height"), json)
        } catch (e: IOException) {
            Log.error("[Skin] Can't open $id: ${e.message}")
            null
        } catch (e: JSONException) {
            Log.error("[Skin] Can't read $id: ${e.message}")
            null
        }

        /** Returns null if the skin isn't made for a surface of this shape. */
        fun open(context: Context, id: String, width: Int, height: Int): Skin? = try {
            val json = descriptions.getOrPut(id) {
                JSONObject(
                    context.assets.open("$DIRECTORY/$id/skin.json")
                        .bufferedReader()
                        .use { it.readText() }
                )
            }
            val stretch = (width / json.getInt("width").toFloat()) /
                (height / json.getInt("height").toFloat())
            if (stretch in 1 / MAX_STRETCH..MAX_STRETCH) Skin(id, width, height, json) else null
        } catch (e: IOException) {
            Log.error("[Skin] Can't open $id: ${e.message}")
            null
        } catch (e: JSONException) {
            Log.error("[Skin] Can't read $id: ${e.message}")
            null
        }
    }
}
