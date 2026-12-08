// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.citra.citra_emu.display.skin.Skin

/** The skin's Circle Pad cap. It slides around in the socket that is part of the background. */
class SkinCap(private val picture: Bitmap, private val stick: Skin.Stick) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private val socket = Path().apply {
        addCircle(stick.socketX, stick.socketY, stick.socketRadius, Path.Direction.CW)
    }

    val range get() = stick.range

    fun draw(canvas: Canvas, xAxis: Float, yAxis: Float) {
        bounds.set(stick.cap)
        bounds.offset(xAxis * stick.travel, yAxis * stick.travel)
        canvas.save()
        // Keeps the shadow from falling onto the shell
        canvas.clipPath(socket)
        canvas.drawBitmap(picture, null, bounds, paint)
        canvas.restore()
    }
}
