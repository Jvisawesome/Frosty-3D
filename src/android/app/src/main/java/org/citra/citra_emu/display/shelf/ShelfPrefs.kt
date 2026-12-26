// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.model.Game

/** What the glass city menu remembers */
class ShelfPrefs(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    /** The glass city menu, or the plain game list */
    var enabled: Boolean
        get() = prefs.getBoolean("shelfEnabled", true)
        set(value) = prefs.edit { putBoolean("shelfEnabled", value) }

    var music: Boolean
        get() = prefs.getBoolean("shelfMusic", true)
        set(value) = prefs.edit { putBoolean("shelfMusic", value) }

    /** The full theme once when the app opens, before the calm menu loop */
    var opening: Boolean
        get() = prefs.getBoolean("shelfOpening", true)
        set(value) = prefs.edit { putBoolean("shelfOpening", value) }

    /** 0 to 1 */
    var volume: Float
        get() = prefs.getFloat("shelfVolume", 0.7f)
        set(value) = prefs.edit { putFloat("shelfVolume", value) }

    var sounds: Boolean
        get() = prefs.getBoolean("shelfSounds", true)
        set(value) = prefs.edit { putBoolean("shelfSounds", value) }

    var sort: Int
        get() = prefs.getInt("shelfSort", SORT_RECENT)
        set(value) = prefs.edit { putInt("shelfSort", value) }

    fun lastPlayed(game: Game) = prefs.getLong(game.keyLastPlayedTime, 0L)

    fun sorted(games: List<Game>): List<Game> = when (sort) {
        SORT_TITLE -> games.sortedBy { title(it).lowercase() }

        SORT_PLAYED -> {
            val time = games.associateWith { playTime(it) }
            games.sortedByDescending { time[it] ?: 0L }
        }

        else -> games.sortedByDescending { lastPlayed(it) }
    }

    companion object {
        const val SORT_RECENT = 0
        const val SORT_TITLE = 1
        const val SORT_PLAYED = 2

        /** Titles can hold line breaks */
        fun title(game: Game) = game.title.replace(Regex("\\s+"), " ").trim()
            .ifEmpty { game.filename.substringBeforeLast('.') }

        /** In seconds */
        fun playTime(game: Game): Long = try {
            NativeLibrary.playTimeManagerGetPlayTime(game.titleId)
        } catch (_: Throwable) {
            0L
        }
    }
}
