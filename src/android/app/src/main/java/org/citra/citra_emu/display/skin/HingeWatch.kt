// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build

/** Reports how far the phone is opened, in degrees: 0 folded shut, 180 flat. */
class HingeWatch(context: Context, private val onAngle: (Float) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val sensor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
    } else {
        null
    }
    private var running = false

    /** False on phones without a hinge sensor */
    val isAvailable get() = sensor != null

    fun start() {
        if (running) return
        val hinge = sensor ?: return
        running = sensors?.registerListener(this, hinge, SensorManager.SENSOR_DELAY_GAME) == true
    }

    fun stop() {
        if (!running) return
        running = false
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (running) onAngle(event.values[0])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
