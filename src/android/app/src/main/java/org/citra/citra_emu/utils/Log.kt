// Copyright 2023 Citra Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

package org.citra.citra_emu.utils

object Log {
    // Tracks whether we should share the old log or the current log
    var gameLaunched = false

    fun debug(message: String) { android.util.Log.i("Citra", message) }

    fun warning(message: String) { android.util.Log.i("Citra", message) }

    fun info(message: String) { android.util.Log.i("Citra", message) }

    fun error(message: String) { android.util.Log.i("Citra", message) }

    fun critical(message: String) { android.util.Log.i("Citra", message) }
}
