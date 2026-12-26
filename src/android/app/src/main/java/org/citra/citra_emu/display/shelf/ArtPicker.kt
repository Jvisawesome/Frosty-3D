// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.concurrent.thread
import org.citra.citra_emu.R
import org.citra.citra_emu.display.insert.CardArt
import org.citra.citra_emu.model.Game

/** The pictures found for a game's cartridge, each on a cartridge, to pick the one to show */
object ArtPicker {
    fun show(activity: Activity, game: Game, onPicked: () -> Unit) {
        val builder = MaterialAlertDialogBuilder(activity)
        val context = builder.context
        val dp = context.resources.displayMetrics.density
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val app = activity.applicationContext
        val art = ShelfArt(activity)

        val status = TextView(context).apply { setText(R.string.art_looking) }
        val busy = LinearProgressIndicator(context).apply { isIndeterminate = true }
        val grid = Cells(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = (20 * dp).toInt()
            setPadding(side, (8 * dp).toInt(), side, 0)
            addView(status, LinearLayout.LayoutParams(full, wrap))
            addView(
                busy,
                LinearLayout.LayoutParams(full, wrap).apply { topMargin = (8 * dp).toInt() }
            )
            addView(
                grid,
                LinearLayout.LayoutParams(full, wrap).apply { topMargin = (8 * dp).toInt() }
            )
        }

        var open = true
        val dialog = builder
            .setTitle(R.string.art_title)
            .setView(NestedScrollView(context).apply { addView(list) })
            .setPositiveButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.art_automatic) { _, _ ->
                thread(name = "ArtPick") { CardArt.choose(app, game, null) }
                onPicked()
            }
            .setOnDismissListener { open = false }
            .show()

        thread(name = "ArtChoices") {
            val now = CardArt.chosen(app, game)
            var first = true
            CardArt.choices(app, game) { choice ->
                // without a pick, it is the first that is shown
                val current = if (now == null) first else now == choice.url
                first = false
                activity.runOnUiThread {
                    if (!open) return@runOnUiThread
                    val cell = Cell(context, art, choice, current)
                    cell.setOnClickListener {
                        thread(name = "ArtPick") { CardArt.choose(app, game, choice) }
                        dialog.dismiss()
                        onPicked()
                    }
                    grid.addView(cell)
                }
                open
            }
            activity.runOnUiThread {
                if (!open) return@runOnUiThread
                busy.visibility = View.GONE
                status.setText(if (grid.childCount > 1) R.string.art_pick else R.string.art_none)
            }
        }
    }

    /** As many next to each other as fit */
    private class Cells(context: Context) : ViewGroup(context) {
        private val wanted = 132 * resources.displayMetrics.density
        private var columns = 2

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val w = MeasureSpec.getSize(widthSpec)
            columns = (w / wanted).toInt().coerceIn(2, 5)
            val size = w / columns
            val tall = (size * Cell.TALL).toInt()
            for (i in 0 until childCount) {
                getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY)
                )
            }
            setMeasuredDimension(w, (childCount + columns - 1) / columns * tall)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) {
                val v = getChildAt(i)
                val x = i % columns * v.measuredWidth
                val y = i / columns * v.measuredHeight
                v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private class Cell(
        context: Context,
        private val art: ShelfArt,
        private val choice: CardArt.Choice,
        private val current: Boolean
    ) : View(context) {
        private val dp = resources.displayMetrics.density
        private val name = context.getString(
            when (choice.kind) {
                CardArt.Kind.CARD, CardArt.Kind.LABEL -> R.string.art_card
                CardArt.Kind.BOX -> R.string.art_box
                CardArt.Kind.DRAWN -> R.string.art_drawn
            }
        )
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            isClickable = true
            isFocusable = true
            isSelected = current
            contentDescription = name
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val m = 4 * dp
            val r = 16 * dp
            val h = height - m
            paint.style = Paint.Style.FILL
            paint.color = MaterialColors.getColor(
                this,
                if (isPressed) {
                    MaterialR.attr.colorPrimaryContainer
                } else {
                    MaterialR.attr.colorSurfaceVariant
                }
            )
            canvas.drawRoundRect(m, m, w - m, h, r, r, paint)
            if (current || isFocused) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3 * dp
                paint.color = MaterialColors.getColor(this, MaterialR.attr.colorPrimary)
                canvas.drawRoundRect(m, m, w - m, h, r, r, paint)
                paint.style = Paint.Style.FILL
            }
            val size = w * .76f
            art.drawCard(canvas, choice.label, w / 2 - size * .48f, m + w * .07f, size)
            paint.color = MaterialColors.getColor(this, MaterialR.attr.colorOnSurface)
            paint.typeface = art.textFont
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 13 * dp
            canvas.drawText(name, w / 2, h - w * .075f, paint)
        }

        companion object {
            const val TALL = 1.14f
        }
    }
}
