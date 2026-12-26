// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import com.google.android.material.R as MaterialR
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import org.citra.citra_emu.R
import org.citra.citra_emu.display.look.LookThumb

/** Which look the menus have, and what plays in them */
object ShelfOptions {
    /** @param onReload looks through the games folder again, or null where that makes no sense */
    fun show(activity: Activity, onReload: (() -> Unit)?) {
        val prefs = ShelfPrefs(activity)
        val builder = MaterialAlertDialogBuilder(activity)
        val context = builder.context
        val dp = activity.resources.displayMetrics.density
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (12 * dp).toInt(), (24 * dp).toInt(), 0)
        }
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        var dialog: AlertDialog? = null

        // --- the look
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
        val now = when {
            !prefs.enabled -> LookThumb.Kind.CLASSIC
            prefs.cream -> LookThumb.Kind.CREAM
            else -> LookThumb.Kind.GLASS
        }
        for (kind in LookThumb.Kind.entries) {
            val thumb = LookThumb(context, kind, kind == now)
            thumb.setOnClickListener {
                // closed first, since the screen below is made anew in the other look
                dialog?.dismiss()
                if (kind != now) wear(activity, prefs, kind)
            }
            row.addView(thumb, LinearLayout.LayoutParams(0, wrap, 1f))
        }
        list.addView(row, LinearLayout.LayoutParams(full, wrap))

        // --- the music
        fun switch(name: Int, on: Boolean, change: (Boolean) -> Unit) =
            MaterialSwitch(context).apply {
                setText(name)
                isChecked = on
                setOnCheckedChangeListener { _, checked -> change(checked) }
                list.addView(this, LinearLayout.LayoutParams(full, wrap))
            }

        fun heading(name: Int) = TextView(context).apply {
            setText(name)
            TextViewCompat.setTextAppearance(
                this,
                style(context, MaterialR.attr.textAppearanceTitleSmall)
            )
            setPadding(0, (10 * dp).toInt(), 0, 0)
            list.addView(this)
        }

        val parts = ArrayList<View>()
        val opening: MaterialSwitch
        switch(R.string.shelf_music, prefs.music) { on ->
            prefs.music = on
            parts.forEach { it.isEnabled = on }
            if (on) ShelfMusic.resume(activity) else ShelfMusic.stop(400)
        }
        heading(R.string.look_tune)
        val songs = ChipGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val names = listOf(
            R.string.look_tune_match,
            R.string.look_tune_glass,
            R.string.look_tune_bouncy
        )
        names.forEachIndexed { tune, name ->
            val chip = Chip(context, null, MaterialR.attr.chipStyle).apply {
                setText(name)
                isCheckable = true
                isEnabled = prefs.music
                id = View.generateViewId()
            }
            songs.addView(chip)
            parts += chip
            if (prefs.tune == tune) songs.check(chip.id)
            chip.setOnClickListener {
                prefs.tune = tune
                ShelfMusic.resume(activity)
            }
        }
        list.addView(songs, LinearLayout.LayoutParams(full, wrap))
        heading(R.string.shelf_volume)
        val slider = Slider(context).apply {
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
        parts += slider
        list.addView(slider, LinearLayout.LayoutParams(full, wrap))
        opening = switch(R.string.shelf_opening, prefs.opening) { prefs.opening = it }
        opening.isEnabled = prefs.music
        parts += opening
        switch(R.string.shelf_sounds, prefs.sounds) { prefs.sounds = it }

        builder
            .setTitle(R.string.shelf_options)
            .setView(NestedScrollView(context).apply { addView(list) })
            .setPositiveButton(R.string.shelf_done, null)
        if (onReload != null) {
            builder.setNegativeButton(R.string.shelf_reload) { _, _ -> onReload() }
        }
        dialog = builder.show()
    }

    /** MainActivity listens for this and starts anew in the other look */
    private fun wear(activity: Activity, prefs: ShelfPrefs, kind: LookThumb.Kind) {
        if (kind == LookThumb.Kind.CLASSIC) {
            ShelfMusic.leave()
            prefs.enabled = false
            return
        }
        val look = if (kind ==
            LookThumb.Kind.CREAM
        ) {
            ShelfPrefs.LOOK_CREAM
        } else {
            ShelfPrefs.LOOK_GLASS
        }
        prefs.wear(look)
        ShelfMusic.soundSelect(activity)
    }

    private fun style(context: android.content.Context, attr: Int): Int {
        val a = context.obtainStyledAttributes(intArrayOf(attr))
        return a.getResourceId(0, 0).also { a.recycle() }
    }
}
