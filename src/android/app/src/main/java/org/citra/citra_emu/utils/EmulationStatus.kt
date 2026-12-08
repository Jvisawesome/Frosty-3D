// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.utils

import android.content.Context
import android.widget.Toast
import java.util.concurrent.CopyOnWriteArraySet
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R

/** Quick saves, and telling the skin's display when something on it has changed. */
object EmulationStatus {
    private val listeners = CopyOnWriteArraySet<Runnable>()

    /** When the running game was quick saved, or null if it never was. */
    var lastQuickSave: Long? = null
        private set

    fun addListener(listener: Runnable) = listeners.add(listener)

    fun removeListener(listener: Runnable) = listeners.remove(listener)

    fun notifyChanged() = listeners.forEach { it.run() }

    /** Looks for the quick save of the running game. Only call this once a game has started. */
    fun readLastQuickSave() {
        lastQuickSave = NativeLibrary.getSavestateInfo()
            ?.firstOrNull { it.slot == NativeLibrary.QUICKSAVE_SLOT }
            ?.time
            ?.time
    }

    fun quickSave(context: Context) {
        NativeLibrary.saveState(NativeLibrary.QUICKSAVE_SLOT)
        // The file is written later by the emulation thread
        lastQuickSave = System.currentTimeMillis()
        Toast.makeText(context, R.string.saving, Toast.LENGTH_SHORT).show()
        notifyChanged()
    }

    fun quickLoad(context: Context) {
        val wasLoaded = NativeLibrary.loadStateIfAvailable(NativeLibrary.QUICKSAVE_SLOT)
        Toast.makeText(
            context,
            if (wasLoaded) R.string.loading else R.string.quickload_not_found,
            Toast.LENGTH_SHORT
        ).show()
    }
}
