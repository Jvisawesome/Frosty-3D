// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View

/**
 * Draws the background picture above the emulation surface, with openings where the two emulated
 * screens are. It has to cover exactly the same area as the emulation surface.
 */
class LayoutBackgroundView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = Rect()
    private var bitmap: Bitmap? = null
    private var loadedStamp = -1L
    private var loadedWidth = 0
    private var loadedHeight = 0
    private val onChanged = Runnable { refresh() }

    /** While the layout is being edited, the openings follow these boxes. */
    var editedBoxes: Pair<ScreenBox, ScreenBox>? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        LayoutBackground.addListener(onChanged)
        refresh()
    }

    override fun onDetachedFromWindow() {
        LayoutBackground.removeListener(onChanged)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refresh()
    }

    private fun refresh() {
        invalidate()
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val stamp = LayoutBackground.stamp(context, w, h)
        if (stamp == loadedStamp && w == loadedWidth && h == loadedHeight) return
        loadedStamp = stamp
        loadedWidth = w
        loadedHeight = h
        LayoutBackground.load(context, w, h) {
            // Ignore the result if another picture or size has been requested meanwhile
            if (stamp == loadedStamp && w == loadedWidth && h == loadedHeight) {
                bitmap = it
                invalidate()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val picture = bitmap ?: return
        if (!CustomLayoutStore.isActive) return
        val (first, second) = editedBoxes
            ?: CustomLayoutStore.read().let { Pair(it.top, it.bottom) }

        canvas.save()
        canvas.clipOutRect(first.x, first.y, first.right, first.bottom)
        canvas.clipOutRect(second.x, second.y, second.right, second.bottom)
        target.set(0, 0, width, height)
        canvas.drawBitmap(picture, null, target, paint)
        canvas.restore()
    }
}
