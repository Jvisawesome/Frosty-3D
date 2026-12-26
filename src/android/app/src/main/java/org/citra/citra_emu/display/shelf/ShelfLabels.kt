// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors
import org.citra.citra_emu.display.insert.CardArt
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.Log

/**
 * The label pictures of the games on the shelf. A drawn label comes first; the real one follows once
 * it is on the phone. Fetching is left to [CardArt.prefetch], which tells when a picture has come.
 */
class ShelfLabels(context: Context, private val onChanged: (Game) -> Unit) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val asked = HashSet<String>()
    private val labels = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        override fun entryRemoved(evicted: Boolean, key: String, old: Bitmap, new: Bitmap?) {
            if (evicted) asked.remove(key)
        }
    }

    private val fetched: (Game) -> Unit = { game -> main.post { load(game) } }

    init {
        CardArt.onFetched = fetched
    }

    /** The label if it is ready; otherwise it is on its way. Main thread only. */
    fun get(game: Game): Bitmap? {
        labels.get(game.path)?.let { return it }
        if (asked.add(game.path)) load(game)
        return null
    }

    private fun load(game: Game) {
        if (worker.isShutdown) return
        worker.execute {
            if (labels.get(game.path) == null) {
                deliver(game) { CardArt.fallback(game) }
            }
            deliver(game) {
                if (CardArt.isCached(context, game)) CardArt.load(context, game) else null
            }
        }
    }

    private fun deliver(game: Game, make: () -> Bitmap?) {
        val made = try {
            make()
        } catch (e: Throwable) {
            Log.error("[Shelf] No label for ${game.title}: ${e.message}")
            null
        } ?: return
        val width = minOf(WIDTH, made.width)
        val label = Bitmap.createScaledBitmap(made, width, made.height * width / made.width, true)
        main.post {
            labels.put(game.path, label)
            onChanged(game)
        }
    }

    fun close() {
        // after folding, the new menu is there before the old one goes
        if (CardArt.onFetched === fetched) CardArt.onFetched = null
        worker.shutdownNow()
    }

    companion object {
        private const val WIDTH = 420
    }
}
