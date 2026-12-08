// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display

import android.content.Context
import org.citra.citra_emu.features.settings.model.BooleanSetting
import org.citra.citra_emu.features.settings.model.CitraSettings

object CutoutUtil {
    private const val LARGE_DISPLAY_DP = 600

    /**
     * True if the game may also use the area around the camera. Large displays always do, because
     * leaving out a whole strip for a small hole wastes more than it protects.
     */
    fun isExpanded(context: Context) =
        CitraSettings.activeSettings.get(BooleanSetting.EXPAND_TO_CUTOUT_AREA) ||
            context.resources.configuration.smallestScreenWidthDp >= LARGE_DISPLAY_DP
}
