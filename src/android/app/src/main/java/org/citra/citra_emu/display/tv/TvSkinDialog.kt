// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.R as MaterialR
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.citra.citra_emu.R
import org.citra.citra_emu.display.skin.FoldLid

/** Chooses what a TV shows round the game */
object TvSkinDialog {
    /** @param onChanged The choice is stored already */
    fun show(activity: Activity, onChanged: () -> Unit) {
        val builder = MaterialAlertDialogBuilder(activity)
        val context = builder.context
        val dp = activity.resources.displayMetrics.density
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), 0)
        }

        val thumbs = ArrayList<Thumb>()
        fun update() {
            val style = TvSkin.style(activity)
            thumbs.forEach { it.show(TvSkin.stacked(activity), it.style == style) }
        }
        // All in one row where there is room, so that the screens' places are in sight below
        val columns = if (activity.resources.configuration.screenWidthDp >= 600) 4 else 2
        for (some in TvSkin.Style.entries.chunked(columns)) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
            for (style in some) {
                val thumb = Thumb(context, style, FoldLid.lastSkinId(activity))
                thumb.setOnClickListener {
                    TvSkin.setStyle(activity, style)
                    update()
                    onChanged()
                }
                thumbs += thumb
                row.addView(thumb, LinearLayout.LayoutParams(0, wrap, 1f))
            }
            list.addView(row, LinearLayout.LayoutParams(full, wrap))
        }

        list.addView(
            TextView(context).apply {
                setText(R.string.tv_skin_layout)
                setPadding((4 * dp).toInt(), (8 * dp).toInt(), 0, 0)
            }
        )
        val layouts = ChipGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        for (stacked in listOf(false, true)) {
            val chip = Chip(context, null, MaterialR.attr.chipStyle).apply {
                setText(if (stacked) R.string.tv_skin_stacked else R.string.tv_skin_wide)
                isCheckable = true
                id = View.generateViewId()
            }
            layouts.addView(chip)
            if (TvSkin.stacked(activity) == stacked) layouts.check(chip.id)
            chip.setOnClickListener {
                TvSkin.setStacked(activity, stacked)
                update()
                onChanged()
            }
        }
        list.addView(layouts, LinearLayout.LayoutParams(full, wrap))
        list.addView(
            TextView(context).apply {
                setText(R.string.tv_skin_description)
                alpha = .75f
                setPadding((4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt(), 0)
            }
        )
        update()

        builder
            .setTitle(R.string.tv_skin_title)
            .setView(NestedScrollView(context).apply { addView(list) })
            .setPositiveButton(R.string.shelf_done, null)
            .show()
    }

    /** A small TV with the skin on it, and its name below */
    @SuppressLint("ViewConstructor")
    private class Thumb(context: Context, val style: TvSkin.Style, private val skinId: String) :
        View(context) {
        private val dp = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val shape = Path()
        private var stacked = false
        private var chosen = false
        private var picture: Bitmap? = null
        private var pictureName = ""

        init {
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(style.label)
        }

        fun show(stacked: Boolean, chosen: Boolean) {
            this.stacked = stacked
            this.chosen = chosen
            isSelected = chosen
            val wanted = TvSkin.file(style, stacked, skinId)
            if (style != TvSkin.Style.OFF && wanted != pictureName) {
                pictureName = wanted
                picture = TvSkin.loadPicture(context, style, stacked, skinId, 4)
            }
            invalidate()
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val w = MeasureSpec.getSize(widthSpec)
            setMeasuredDimension(w, ((w - 8 * dp) * 9 / 16 + 34 * dp).toInt())
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            alpha = if (isPressed) .7f else 1f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val m = 4 * dp
            val area = RectF(m, m, width - m, m + (width - 2 * m) * 9 / 16)
            shape.reset()
            shape.addRoundRect(area, 10 * dp, 10 * dp, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(shape)
            canvas.drawColor(Color.BLACK)
            canvas.translate(area.left, area.top)
            val k = area.width() / TvSkin.WIDTH
            canvas.scale(k, k)
            val plan = TvSkin.plan(style, stacked)
            if (plan == null) {
                // just the other screen, as large as the TV
                paint.color = SCREEN
                canvas.drawRect(240f, 0f, 1680f, 1080f, paint)
            } else {
                paint.color = SCREEN
                canvas.drawRect(plan.top, paint)
                canvas.drawRect(plan.bottom, paint)
                paint.color = Color.WHITE
                picture?.let {
                    canvas.drawBitmap(
                        it,
                        null,
                        RectF(0f, 0f, TvSkin.WIDTH.toFloat(), TvSkin.HEIGHT.toFloat()),
                        paint
                    )
                }
            }
            canvas.restore()

            val strong = chosen || isFocused
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (strong) 3.5f else 1.2f) * dp
            paint.color = MaterialColors.getColor(
                this,
                if (strong) MaterialR.attr.colorPrimary else MaterialR.attr.colorOutline
            )
            canvas.drawPath(shape, paint)
            paint.style = Paint.Style.FILL
            paint.color = MaterialColors.getColor(this, MaterialR.attr.colorOnSurface)
            paint.textSize = 14 * dp
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(resources.getString(style.label), width / 2f, height - 9 * dp, paint)
        }

        private companion object {
            private val SCREEN = Color.rgb(132, 190, 226)
        }
    }
}
