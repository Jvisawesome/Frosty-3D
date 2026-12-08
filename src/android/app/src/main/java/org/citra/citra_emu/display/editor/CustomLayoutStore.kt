// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.editor

import android.content.Context
import androidx.preference.PreferenceManager
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.display.PortraitScreenLayout
import org.citra.citra_emu.display.ScreenLayout
import org.citra.citra_emu.features.settings.model.AbstractSetting
import org.citra.citra_emu.features.settings.model.BooleanSetting
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.features.settings.utils.SettingsFile

/** Reads and writes the custom screen layout of the current orientation. */
object CustomLayoutStore {
    data class State(val layoutOption: Int, val top: ScreenBox, val bottom: ScreenBox)

    private val settings get() = CitraSettings.activeSettings

    private val portrait get() = NativeLibrary.isPortraitMode()

    private val layoutSetting
        get() = if (portrait) IntSetting.PORTRAIT_SCREEN_LAYOUT else IntSetting.SCREEN_LAYOUT

    private val customOption
        get() = if (portrait) {
            PortraitScreenLayout.CUSTOM_PORTRAIT_LAYOUT.int
        } else {
            ScreenLayout.CUSTOM_LAYOUT.int
        }

    private val boxSettings
        get() = if (portrait) {
            listOf(
                IntSetting.PORTRAIT_TOP_X,
                IntSetting.PORTRAIT_TOP_Y,
                IntSetting.PORTRAIT_TOP_WIDTH,
                IntSetting.PORTRAIT_TOP_HEIGHT,
                IntSetting.PORTRAIT_BOTTOM_X,
                IntSetting.PORTRAIT_BOTTOM_Y,
                IntSetting.PORTRAIT_BOTTOM_WIDTH,
                IntSetting.PORTRAIT_BOTTOM_HEIGHT
            )
        } else {
            listOf(
                IntSetting.LANDSCAPE_TOP_X,
                IntSetting.LANDSCAPE_TOP_Y,
                IntSetting.LANDSCAPE_TOP_WIDTH,
                IntSetting.LANDSCAPE_TOP_HEIGHT,
                IntSetting.LANDSCAPE_BOTTOM_X,
                IntSetting.LANDSCAPE_BOTTOM_Y,
                IntSetting.LANDSCAPE_BOTTOM_WIDTH,
                IntSetting.LANDSCAPE_BOTTOM_HEIGHT
            )
        }

    /** True if the two boxes describe what is on the screen right now. */
    val isActive: Boolean
        get() = settings.get(layoutSetting) == customOption &&
            !settings.get(BooleanSetting.UPRIGHT_SCREEN)

    /** False as long as the user has never changed the custom layout of this orientation. */
    val isCustomized: Boolean
        get() = boxSettings.any { settings.get(it) != it.defaultValue }

    fun read(): State {
        val v = boxSettings.map { settings.get(it) }
        return State(
            settings.get(layoutSetting),
            ScreenBox(v[0], v[1], v[2], v[3]),
            ScreenBox(v[4], v[5], v[6], v[7])
        )
    }

    /**
     * The settings only have room for one custom layout per orientation, but the two displays of a
     * foldable need different ones. Call this whenever the surface size is known, to exchange the
     * layout if the game has moved to another display.
     */
    fun onSurfaceSize(context: Context, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || !isActive) return
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val size = "${width}x$height"
        val lastSizeKey = if (portrait) "layoutLastSizePortrait" else "layoutLastSizeLandscape"
        if (preferences.getString(lastSizeKey, size) != size) {
            val stored = preferences.getString("layoutBoxes-$size", null)
                ?.split(',')
                ?.mapNotNull { it.toIntOrNull() }
            val current = read()
            val geometry = LayoutGeometry(width, height)
            if (stored?.size == 8) {
                apply(
                    ScreenBox(stored[0], stored[1], stored[2], stored[3]),
                    ScreenBox(stored[4], stored[5], stored[6], stored[7])
                )
            } else if (!geometry.fits(current.top) || !geometry.fits(current.bottom)) {
                val (top, bottom) = geometry.defaults(
                    LayoutGeometry.RATIO_TOP,
                    LayoutGeometry.RATIO_BOTTOM
                )
                apply(top, bottom)
            }
        }
        val boxes = read().let { listOf(it.top, it.bottom) }
            .flatMap { listOf(it.x, it.y, it.width, it.height) }
            .joinToString(",")
        preferences.edit()
            .putString(lastSizeKey, size)
            .putString("layoutBoxes-$size", boxes)
            .apply()
    }

    /** Switches to the custom layout with these boxes, and shows it immediately. */
    fun apply(top: ScreenBox, bottom: ScreenBox) = apply(State(customOption, top, bottom))

    fun apply(state: State) {
        val values = listOf(
            state.top.x,
            state.top.y,
            state.top.width,
            state.top.height,
            state.bottom.x,
            state.bottom.y,
            state.bottom.width,
            state.bottom.height
        )
        val changed = ArrayList<AbstractSetting<*>>()
        (boxSettings.zip(values) + Pair(layoutSetting, state.layoutOption))
            .forEach { (setting, value) ->
                if (settings.get(setting) != value) {
                    settings.setByCurrentState(setting, value)
                    changed.add(setting)
                }
            }
        if (changed.isEmpty()) return
        SettingsFile.saveSettings(changed, settings)
        NativeLibrary.reloadSettings()
        NativeLibrary.updateFramebuffer(portrait)
        LayoutBackground.notifyChanged()
    }
}
