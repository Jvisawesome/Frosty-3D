// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.content.Context
import android.content.res.Resources
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.model.Game

/** What the game menu remembers, and which look all the menus have */
class ShelfPrefs(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    /** One of the two looks, or the plain screens and game list */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit {
            putBoolean(KEY_ENABLED, value)
            putLong(KEY_WORN, System.currentTimeMillis())
        }

    /** Which of the two */
    val look: Int
        get() = prefs.getInt(KEY_LOOK, LOOK_GLASS)

    /** In one go, so that the screens change once */
    fun wear(look: Int) = prefs.edit {
        putInt(KEY_LOOK, look)
        putBoolean(KEY_ENABLED, true)
        // not a setting: something that surely changes, once
        putLong(KEY_WORN, System.currentTimeMillis())
    }

    val cream get() = look == LOOK_CREAM

    /** Which music: the look's own, or always the same */
    var tune: Int
        get() = prefs.getInt("shelfTune", TUNE_OF_LOOK)
        set(value) = prefs.edit { putInt("shelfTune", value) }

    val bouncy get() = if (tune == TUNE_OF_LOOK) cream else tune == TUNE_BOUNCY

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
        const val KEY_ENABLED = "shelfEnabled"
        const val KEY_LOOK = "shelfLook"
        const val KEY_WORN = "shelfWorn"

        const val LOOK_GLASS = 0
        const val LOOK_CREAM = 1

        const val TUNE_OF_LOOK = 0
        const val TUNE_GLASS = 1
        const val TUNE_BOUNCY = 2

        const val SORT_RECENT = 0
        const val SORT_TITLE = 1
        const val SORT_PLAYED = 2

        /** Panes as wide as an unfolded screen are hard to read across; what stays free beside them */
        fun spareSide(resources: Resources): Int {
            val metrics = resources.displayMetrics
            return ((metrics.widthPixels - 760 * metrics.density) / 2).toInt().coerceAtLeast(0)
        }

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
