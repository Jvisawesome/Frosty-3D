// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.app.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import org.citra.citra_emu.R

/** The music and the look of the menu */
object ShelfOptions {
    fun show(activity: Activity, onReload: () -> Unit, onClassic: () -> Unit) {
        val prefs = ShelfPrefs(activity)
        val dp = activity.resources.displayMetrics.density
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
        }
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        fun switch(name: Int, on: Boolean, change: (Boolean) -> Unit) =
            MaterialSwitch(activity).apply {
                setText(name)
                isChecked = on
                setOnCheckedChangeListener { _, checked -> change(checked) }
                list.addView(this, LinearLayout.LayoutParams(full, wrap))
            }

        val slider = Slider(activity)
        switch(R.string.shelf_music, prefs.music) { on ->
            prefs.music = on
            slider.isEnabled = on
            if (on) ShelfMusic.resume(activity) else ShelfMusic.stop(400)
        }
        list.addView(TextView(activity).apply { setText(R.string.shelf_volume) })
        slider.apply {
            valueFrom = 0f
            valueTo = 100f
            value = (prefs.volume * 100).coerceIn(0f, 100f)
            isEnabled = prefs.music
            contentDescription = activity.getString(R.string.shelf_volume)
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    prefs.volume = value / 100
                    ShelfMusic.setVolume(value / 100)
                }
            }
        }
        list.addView(slider, LinearLayout.LayoutParams(full, wrap))
        switch(R.string.shelf_opening, prefs.opening) { prefs.opening = it }
        switch(R.string.shelf_sounds, prefs.sounds) { prefs.sounds = it }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.shelf_options)
            .setView(list)
            .setPositiveButton(R.string.shelf_done, null)
            .setNeutralButton(R.string.shelf_classic) { _, _ -> onClassic() }
            .setNegativeButton(R.string.shelf_reload) { _, _ -> onReload() }
            .show()
    }
}
