// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import org.citra.citra_emu.utils.Log

/**
 * Draws the [GlassScene] on a thread of its own: into the bubble's view, and for the flight into a
 * second one that covers everything. The public functions are for the main thread.
 */
internal class GlassEngine(
    context: Context,
    bare: Boolean,
    /** The bubble has its first live frame; on the main thread */
    private val onReady: () -> Unit
) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("GlassBubble").apply { start() }
    private val worker = Handler(thread.looper)
    private val sensors = this.context.getSystemService(SensorManager::class.java)

    // --- all of these belong to the worker
    private val scene = GlassScene(this.context, bare)
    private var display: EGLDisplay? = null
    private var egl: EGLContext? = null
    private var config: EGLConfig? = null
    private var small: Target? = null
    private var full: Target? = null
    private var running = false
    private var last = 0L
    private var ready = false
    private var broken = false
    private var onArrived: ((Boolean) -> Unit)? = null
    private var asleep = false

    /** How the display is turned, 0 to 3 quarter turns */
    @Volatile var rotation = 0

    private class Target(val surface: EGLSurface, var width: Int, var height: Int)

    private fun run(name: String, action: () -> Unit) {
        worker.post {
            if (broken) return@post
            try {
                action()
            } catch (e: Exception) {
                // the still picture stays, and games start without the flight
                Log.error("[Shelf] The live bubble failed at $name: ${e.message}")
                broken = true
                running = false
                onArrived?.let { done -> main.post { done(false) } }
                onArrived = null
            }
        }
    }

    private fun open() {
        check(variant != "off") { "switched off" }
        if (egl != null) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no display" }
        // with smoothed edges if the phone can
        config = choose(4) ?: choose(0) ?: error("no config")
        val made = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
            0
        )
        check(made != null && made != EGL14.EGL_NO_CONTEXT) { "no context" }
        egl = made
    }

    private val variant = try {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.frosty.v")).inputStream.bufferedReader().readText().trim()
    } catch (_: Exception) { "" }

    private fun choose(samples: Int): EGLConfig? {
        if (variant == "flat" && samples > 0) return null
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x40, // OpenGL ES 3
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0,
            EGL14.EGL_SAMPLES, samples,
            EGL14.EGL_NONE
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val ok = EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
        return if (ok && count[0] > 0) found[0] else null
    }

    private fun target(texture: SurfaceTexture, width: Int, height: Int): Target {
        open()
        val surface = EGL14.eglCreateWindowSurface(
            display,
            config,
            texture,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        check(surface != null && surface != EGL14.EGL_NO_SURFACE) { "no surface" }
        return Target(surface, width, height)
    }

    private fun use(target: Target) {
        check(EGL14.eglMakeCurrent(display, target.surface, target.surface, egl)) {
            "can't draw: ${EGL14.eglGetError()}"
        }
    }

    private fun drop(target: Target?) {
        target ?: return
        EGL14.eglMakeCurrent(
            display,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_CONTEXT
        )
        EGL14.eglDestroySurface(display, target.surface)
    }

    // --- frames ----------------------------------------------------------------------------------
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!running) return
            val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceIn(.001f, .05f)
            last = now
            run("drawing") { draw(dt) }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun draw(dt: Float) {
        val over = full
        if (over != null) {
            use(over)
            scene.drawFlight(over.width, over.height, dt)
            EGL14.eglSwapBuffers(display, over.surface)
            if (scene.arrived) {
                running = false
                // the last frame has to reach the view before a picture is taken of it
                onArrived?.let { done -> main.postDelayed({ done(true) }, 34) }
                onArrived = null
            }
            return
        }
        val view = small ?: return
        if (!scene.hasCity) return
        use(view)
        scene.draw(view.width, view.height, dt)
        EGL14.eglSwapBuffers(display, view.surface)
        if (!ready) {
            ready = true
            main.postDelayed(onReady, 34)
        }
    }

    private fun go() {
        if (running || asleep || broken || (small == null && full == null)) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    // --- from the menu -----------------------------------------------------------------------------
    private var waiting = ArrayList<() -> Unit>()

    /** GL calls need the context; before there is one they are kept for later */
    private fun withScene(name: String, action: () -> Unit) = run(name) {
        val view = small
        if (view == null) {
            waiting.add(action)
        } else {
            use(view)
            action()
        }
    }

    val bubbleListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) =
            run("start") {
                val first = egl == null
                small = target(texture, w, h).also { use(it) }
                if (first) scene.create()
                for (action in waiting) action()
                waiting.clear()
                go()
            }

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) =
            run("resize") {
                small?.width = w
                small?.height = h
            }

        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            worker.post {
                val gone = small
                small = null
                if (full == null) running = false
                drop(gone)
                texture.release()
            }
            return false
        }

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    }

    fun setGame(present: Boolean, label: Bitmap?) = withScene("label") {
        scene.hasGame = present
        scene.setLabel(label)
    }

    fun setCity(picture: Bitmap, left: Float, top: Float, width: Float, height: Float) =
        withScene("city") { scene.setCity(picture, left, top, width, height) }

    fun pop() = run("pop") { scene.pop() }

    fun hold() = run("hold") { scene.hold() }

    fun drag(x: Float, y: Float) = run("drag") { scene.drag(x, y) }

    fun release(x: Float, y: Float) = run("release") { scene.release(x, y) }

    /**
     * The card leaves the bubble for where the insert animation starts.
     * @param view covers the whole menu
     * @param onStarted the view has its first frame, so the bubble below can go
     * @param onArrived with false if it failed; both run on the main thread
     */
    fun fly(
        view: TextureView,
        flight: GlassScene.Flight,
        onStarted: () -> Unit,
        onArrived: (Boolean) -> Unit
    ) {
        var started = false
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) =
                run("flight") {
                    this@GlassEngine.onArrived = onArrived
                    full = target(texture, w, h)
                    scene.fly(flight)
                    go()
                }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                worker.post {
                    val gone = full
                    full = null
                    scene.land()
                    drop(gone)
                    texture.release()
                    if (small != null && !broken) go()
                }
                return false
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                if (!started) onStarted()
                started = true
            }
        }
    }

    // --- the phone's turning -------------------------------------------------------------------------
    private var turnedAt = 0L
    private val gyro = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val dt = (event.timestamp - turnedAt) / 1e9f
            turnedAt = event.timestamp
            if (dt <= 0 || dt > .1f) return
            val x = event.values[0]
            val y = event.values[1]
            // about the screen's upright axis, and about its level one
            val (level, upright) = when (rotation) {
                Surface.ROTATION_90 -> -y to x
                Surface.ROTATION_180 -> -x to -y
                Surface.ROTATION_270 -> y to -x
                else -> x to y
            }
            scene.tilt(upright * dt, level * dt)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    fun resume() {
        worker.post {
            asleep = false
            go()
        }
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        sensors.registerListener(gyro, sensor, SensorManager.SENSOR_DELAY_GAME, worker)
    }

    fun pause() {
        sensors?.unregisterListener(gyro)
        worker.post {
            asleep = true
            running = false
        }
    }

    fun close() {
        pause()
        worker.post {
            running = false
            broken = true
            drop(small)
            drop(full)
            small = null
            full = null
            if (egl != null) {
                EGL14.eglDestroyContext(display, egl)
                EGL14.eglReleaseThread()
            }
            egl = null
            thread.quitSafely()
        }
    }
}
