// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import android.graphics.Bitmap
import android.os.SystemClock

/** The menu's last picture, with the card where [InsertAnimation] takes over. Main thread only. */
internal object CardHandoff {
    private var picture: Bitmap? = null
    private var at = 0L

    fun give(picture: Bitmap) {
        this.picture = picture
        at = SystemClock.uptimeMillis()
    }

    /** The picture, once, if it is from just now */
    fun take(): Bitmap? = picture.also { picture = null }
        ?.takeIf { SystemClock.uptimeMillis() - at < 5000 }
}
