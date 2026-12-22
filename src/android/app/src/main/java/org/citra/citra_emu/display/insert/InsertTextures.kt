// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import org.citra.citra_emu.display.insert.InsertMeshes.R
import org.citra.citra_emu.display.insert.InsertMeshes.SLOT_X
import org.citra.citra_emu.display.insert.InsertMeshes.SLOT_Y
import org.citra.citra_emu.display.insert.InsertMeshes.XW
import org.citra.citra_emu.display.insert.InsertMeshes.YB

/** Pictures drawn for the animation: the console's front edge and the card's contacts. */
object InsertTextures {
    private fun rgb(c: FloatArray, f: Float) = Color.rgb(
        (c[0] * f * 255).toInt().coerceIn(0, 255),
        (c[1] * f * 255).toInt().coerceIn(0, 255),
        (c[2] * f * 255).toInt().coerceIn(0, 255)
    )

    /**
     * The front edge of the lower half (New 3DS XL): the card slot in its finger scoop on the left
     * below the d-pad, the stylus and power button on the right. Transparent elsewhere.
     */
    fun front(shell: FloatArray): Bitmap {
        val x0 = XW - R // the picture spans x from +x0 (left) to -x0 (right)
        val yTop = -1f
        val yBot = YB + 1.4f
        val w = 2048
        val h = (w * (yTop - yBot) / (2 * x0)).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        fun px(x: Float) = (x0 - x) / (2 * x0) * w
        fun py(y: Float) = (yTop - y) / (yTop - yBot) * h
        fun rect(xa: Float, xb: Float, ya: Float, yb: Float) = RectF(px(xa), py(yb), px(xb), py(ya))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // finger scoop around the slot
        val scoop = rect(
            SLOT_X + 24,
            SLOT_X - 24,
            (SLOT_Y - 4.4f).coerceAtLeast(yBot),
            SLOT_Y + 4.4f
        )
        p.shader =
            LinearGradient(
                0f,
                scoop.top,
                0f,
                scoop.bottom,
                rgb(shell, .42f),
                rgb(shell, .62f),
                Shader.TileMode.CLAMP
            )
        c.drawRoundRect(scoop, scoop.height() * .45f, scoop.height() * .45f, p)
        p.shader = null
        // slot lip and opening
        val lip = rect(SLOT_X + 20.5f, SLOT_X - 20.5f, SLOT_Y - 3.1f, SLOT_Y + 3.1f)
        p.color = rgb(shell, .45f)
        c.drawRoundRect(lip, 6f, 6f, p)
        val hole = rect(SLOT_X + 19.5f, SLOT_X - 19.5f, SLOT_Y - 2.3f, SLOT_Y + 2.3f)
        p.shader =
            LinearGradient(
                0f,
                hole.top,
                0f,
                hole.bottom,
                Color.rgb(4, 4, 5),
                Color.rgb(18, 18, 20),
                Shader.TileMode.CLAMP
            )
        c.drawRect(hole, p)
        p.shader = null
        p.color = Color.argb(30, 255, 255, 255)
        p.strokeWidth = 3f
        c.drawLine(lip.left, lip.bottom, lip.right, lip.bottom, p)
        // stylus end
        val sx = px(-(XW - 16))
        val sy = py(-5.4f)
        val unit = w / (2 * x0)
        p.color = Color.rgb(13, 13, 15)
        c.drawCircle(sx, sy, 2.6f * unit, p)
        p.color = Color.rgb(43, 43, 48)
        c.drawCircle(sx, sy - .4f * unit, 1.6f * unit, p)
        // power button
        p.color = rgb(shell, .5f)
        c.drawRoundRect(rect(-(XW - 34), -(XW - 26), -6.6f, -4.2f), 8f, 8f, p)
        return bmp
    }

    /** The contact window on the back of the card: 17 gold pins between ribs */
    fun contacts(): Bitmap {
        val w = 1024
        val h = 150
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(77, 77, 77))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val unit = w / 26.8f
        for (k in 0 until 17) {
            val x0 = (.5f + k * 1.52f) * unit
            val x1 = x0 + 1.02f * unit
            p.shader = LinearGradient(
                x0,
                0f,
                x1,
                0f,
                intArrayOf(
                    Color.rgb(158, 120, 51),
                    Color.rgb(237, 199, 107),
                    Color.rgb(168, 128, 56)
                ),
                floatArrayOf(0f, .45f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(x0, h * .1f, x1, h * .97f, p)
        }
        return bmp
    }
}
