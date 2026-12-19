// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.content.Context
import androidx.preference.PreferenceManager

/** Remembers which skin is used for which surface size. Only for the main thread. */
object SkinStore {
    private var cached: Skin? = null
    private var cachedKey = ""

    private fun key(width: Int, height: Int) = "layoutSkin-${width}x$height"

    private fun preferences(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    /** The skin which can be offered for this surface size, if there is one. */
    fun available(context: Context, width: Int, height: Int): Skin? =
        if (width <= 0 || height <= 0) {
            null
        } else {
            Skin.open(context, Skin.LAVENDER_SLATE, width, height)
        }

    /** The id of the skin used for this size, or null. */
    fun selectedId(context: Context, width: Int, height: Int): String? =
        if (width <= 0 || height <= 0) {
            null
        } else {
            preferences(context).getString(key(width, height), null)
        }

    fun selected(context: Context, width: Int, height: Int): Skin? {
        if (width <= 0 || height <= 0) return null
        val id = preferences(context).getString(key(width, height), null) ?: return null
        val wanted = "$id ${width}x$height"
        if (cachedKey != wanted) {
            cached = Skin.open(context, id, width, height)
            cachedKey = wanted
        }
        return cached
    }

    fun select(context: Context, width: Int, height: Int, id: String) {
        preferences(context).edit()
            .putString(key(width, height), id)
            .apply()
    }

    /** @param size "width x height", without the spaces */
    fun clear(context: Context, size: String) {
        preferences(context).edit().remove("layoutSkin-$size").apply()
    }
}
