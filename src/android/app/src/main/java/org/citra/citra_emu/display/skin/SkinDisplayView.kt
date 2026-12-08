// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.BatteryManager
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.View
import java.util.Date
import org.citra.citra_emu.R
import org.citra.citra_emu.display.editor.CustomLayoutStore
import org.citra.citra_emu.display.editor.LayoutBackground
import org.citra.citra_emu.utils.EmulationStatus
import org.citra.citra_emu.utils.Log
import org.citra.citra_emu.utils.TurboHelper

/**
 * Fills the skin's small display with the time, the battery level, the game speed and the age of
 * the last quick save. It has to cover exactly the same area as the emulation surface.
 */
class SkinDisplayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = try {
            Typeface.createFromAsset(context.assets, "${Skin.DIRECTORY}/barlow_medium.ttf")
        } catch (e: RuntimeException) {
            Log.error("[SkinDisplayView] Can't load the font: ${e.message}")
            Typeface.DEFAULT
        }
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private val onChanged = Runnable { postInvalidate() }
    private val onMinute = object : Runnable {
        override fun run() {
            if (gameStarted) EmulationStatus.readLastQuickSave()
            invalidate()
            schedule()
        }
    }

    /** Set this as soon as the running game can be asked for its save states. */
    var gameStarted = false
        set(value) {
            field = value
            if (value) EmulationStatus.readLastQuickSave()
            invalidate()
        }

    private fun schedule() {
        removeCallbacks(onMinute)
        postDelayed(onMinute, MINUTE - System.currentTimeMillis() % MINUTE + 50)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        EmulationStatus.addListener(onChanged)
        LayoutBackground.addListener(onChanged)
        schedule()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(onMinute)
        EmulationStatus.removeListener(onChanged)
        LayoutBackground.removeListener(onChanged)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val skin = SkinStore.selected(context, width, height) ?: return
        if (!CustomLayoutStore.isActive) return

        // From here on, everything is measured in the skin's own pixels
        canvas.save()
        canvas.translate(skin.display.left.toFloat(), skin.display.exactCenterY())
        canvas.scale(skin.scale, skin.scale)
        val right = skin.display.width() / skin.scale

        drawClock(canvas)
        drawBattery(canvas)
        linePaint.color = DIVIDER
        canvas.drawLine(DIVIDER_1, -20f, DIVIDER_1, 20f, linePaint)
        canvas.drawLine(DIVIDER_2, -20f, DIVIDER_2, 20f, linePaint)
        drawSpeed(canvas, (DIVIDER_1 + DIVIDER_2) / 2)

        textPaint.color = if (EmulationStatus.lastQuickSave == null) DIM else BRIGHT
        textPaint.textSize = 36f
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(saveText(), (DIVIDER_2 + right) / 2, 13f, textPaint)
        canvas.restore()
    }

    private fun drawClock(canvas: Canvas) {
        textPaint.color = BRIGHT
        textPaint.textSize = 44f
        textPaint.textAlign = Paint.Align.LEFT
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        canvas.drawText(DateFormat.format(pattern, Date()).toString(), 40f, 15f, textPaint)
    }

    private fun drawBattery(canvas: Canvas) {
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (level !in 0..100) return
        val charging = battery.isCharging
        val color = when {
            charging -> CHARGING
            level <= 15 -> LOW
            else -> BRIGHT
        }
        linePaint.color = color
        canvas.drawRoundRect(192f, -12f, 236f, 12f, 3f, 3f, linePaint)
        canvas.drawLine(241f, -4f, 241f, 4f, linePaint)
        fillPaint.color = color
        canvas.drawRect(197f, -7f, 197f + 34f * level / 100, 7f, fillPaint)
        textPaint.color = color
        textPaint.textSize = 36f
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("$level%", 260f, 13f, textPaint)
    }

    private fun drawSpeed(canvas: Canvas, center: Float) {
        val fast = TurboHelper.isTurboSpeedEnabled()
        val limit = TurboHelper.turboLimit
        val text = when {
            !fast -> context.getString(R.string.skin_speed_normal)
            limit == 0 -> context.getString(R.string.skin_speed_unlimited)
            limit % 100 == 0 -> "${limit / 100}x"
            else -> "${limit / 100f}x"
        }
        textPaint.color = if (fast) BRIGHT else DIM
        textPaint.textSize = 36f
        textPaint.textAlign = Paint.Align.LEFT
        val left = center - (ICON_WIDTH + ICON_GAP + textPaint.measureText(text)) / 2
        linePaint.color = textPaint.color
        path.rewind()
        for (x in floatArrayOf(left, left + 19)) {
            path.moveTo(x, -12f)
            path.lineTo(x + 14, 0f)
            path.lineTo(x, 12f)
            path.close()
        }
        canvas.drawPath(path, linePaint)
        canvas.drawText(text, left + ICON_WIDTH + ICON_GAP, 13f, textPaint)
    }

    private fun saveText(): String {
        val saved = EmulationStatus.lastQuickSave
            ?: return context.getString(R.string.skin_not_saved)
        val minutes = ((System.currentTimeMillis() - saved) / MINUTE).coerceAtLeast(0)
        return when {
            minutes < 1 -> context.getString(R.string.skin_saved_now)
            minutes < 60 -> context.getString(R.string.skin_saved_minutes, minutes)
            minutes < 24 * 60 -> context.getString(R.string.skin_saved_hours, minutes / 60)
            else -> context.getString(R.string.skin_saved_days, minutes / (24 * 60))
        }
    }

    companion object {
        private const val MINUTE = 60_000L
        private const val DIVIDER_1 = 410f
        private const val DIVIDER_2 = 740f
        private const val ICON_WIDTH = 33f
        private const val ICON_GAP = 18f
        private val BRIGHT = Color.rgb(216, 208, 236)
        private val DIM = Color.rgb(125, 118, 148)
        private val DIVIDER = Color.rgb(74, 69, 96)
        private val LOW = Color.rgb(232, 150, 132)
        private val CHARGING = Color.rgb(164, 214, 178)
    }
}
