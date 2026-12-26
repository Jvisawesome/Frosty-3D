// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.citra.citra_emu.display.insert.InsertMeshes
import org.citra.citra_emu.display.insert.InsertPath
import org.citra.citra_emu.display.insert.InsertTextures
import org.citra.citra_emu.display.insert.dot
import org.citra.citra_emu.display.insert.ease
import org.citra.citra_emu.display.insert.eio
import org.citra.citra_emu.display.insert.lerp
import org.citra.citra_emu.display.insert.norm
import org.citra.citra_emu.utils.Log

/**
 * The live bubble: glass, rings and cartridge, how they move, and the cartridge's flight to where
 * the insert animation takes it over. In millimetres of the real card, seen from the origin along
 * -z. Everything here belongs to the thread that has the GL context.
 */
internal class GlassScene(
    private val context: Context,
    /** The card on its own, larger, without the glass around it */
    private val bare: Boolean
) {
    /** How many millimetres the bubble's view is wide */
    private val span = if (bare) BARE_WIDTH else WIDTH

    /** Where the bubble was when the flight began, in pixels of the full view */
    class Flight(val x: Float, val y: Float, val size: Float)

    private var ball = 0
    private var solid = 0
    private lateinit var quad: InsertQuad
    private lateinit var card: InsertMeshes.Mesh
    private lateinit var label: InsertMeshes.Mesh
    private lateinit var contacts: InsertMeshes.Mesh
    private lateinit var ringWide: InsertMeshes.Mesh
    private lateinit var ringThin: InsertMeshes.Mesh
    private var texContacts = 0
    private var texLabel = 0
    private var texCity = 0
    private val cityRect = FloatArray(4)

    var hasGame = false

    // how the card is turned, on top of its resting pose
    private var yaw = 0f
    private var pitch = 0f
    private var yawSpeed = 0f
    private var pitchSpeed = 0f
    private var held = false
    private var letGo = -100f
    private var tiltX = 0f
    private var tiltY = 0f
    private var popped = -100f
    private var clock = 0f

    private var flight: Flight? = null
    private var flightTime = 0f
    private var lamp = floatArrayOf(0f, 1f, 0f)
    private var from = Pose(floatArrayOf(0f, 0f, -DISTANCE), floatArrayOf(1f, 0f, 0f, 0f))

    /** True once the card is where the insert animation expects it */
    val arrived get() = flight != null && flightTime >= FLIGHT

    fun create() {
        ball = program(GLASS_QUAD_VS, GLASS_BALL_FS)
        solid = program(GLASS_MESH_VS, GLASS_MESH_FS)
        quad = InsertQuad()
        card = InsertMeshes.loadCard(context)
        label = InsertMeshes.cardLabel()
        contacts = InsertMeshes.cardContacts()
        ringWide = InsertMeshes.ring(BALL * 1.16f, BALL * .020f)
        ringThin = InsertMeshes.ring(BALL * 1.24f, BALL * .007f)
        texContacts = texture(InsertTextures.contacts())
    }

    fun setLabel(picture: Bitmap?) {
        if (texLabel != 0) GLES30.glDeleteTextures(1, intArrayOf(texLabel), 0)
        texLabel = picture?.let { texture(it) } ?: 0
    }

    /** The scenery around the bubble, and where it lies from the bubble view's corner */
    fun setCity(picture: Bitmap, left: Float, top: Float, width: Float, height: Float) {
        if (texCity != 0) GLES30.glDeleteTextures(1, intArrayOf(texCity), 0)
        texCity = texture(picture)
        cityRect[0] = left
        cityRect[1] = top
        cityRect[2] = width
        cityRect[3] = height
    }

    val hasCity get() = texCity != 0

    // --- being touched and turned --------------------------------------------------------------

    /** Another game has come into the bubble */
    fun pop() {
        popped = clock
        yaw = -.9f
        pitch = 0f
        yawSpeed = 0f
        pitchSpeed = 0f
        letGo = clock - 1.2f
    }

    fun hold() {
        held = true
        yawSpeed = 0f
        pitchSpeed = 0f
    }

    /** By how much the finger has turned it, in radians */
    fun drag(x: Float, y: Float) {
        yaw += x
        pitch = (pitch + y).coerceIn(-1.1f, 1.1f)
    }

    /** With the finger's speed, in radians a second */
    fun release(x: Float, y: Float) {
        held = false
        yawSpeed = x.coerceIn(-22f, 22f)
        pitchSpeed = y.coerceIn(-8f, 8f)
        letGo = clock
    }

    /** The phone's own turning in this moment, as seen on the screen, in radians */
    fun tilt(x: Float, y: Float) {
        tiltX = (tiltX + x).coerceIn(-.55f, .55f)
        tiltY = (tiltY + y).coerceIn(-.55f, .55f)
    }

    private fun move(dt: Float) {
        clock += dt
        // it settles again in the new position, however the phone is held
        val back = exp(-dt / 1.6f)
        tiltX *= back
        tiltY *= back
        if (held) return
        val idle = clock - letGo
        val turn = PI.toFloat()
        // first it spins out, then rests on a side, and after a while comes round to the front
        val rest = if (idle < 3f) {
            (yaw / turn).roundToInt() * turn
        } else {
            (yaw / (2 * turn)).roundToInt() * 2 * turn
        }
        if (abs(yawSpeed) < 3.2f || idle > 3f) {
            yawSpeed += (-26f * (yaw - rest) - 7.5f * yawSpeed) * dt
        } else {
            yawSpeed *= exp(-dt * 1.25f)
        }
        pitchSpeed += (-24f * pitch - 7f * pitchSpeed) * dt
        yaw += yawSpeed * dt
        pitch += pitchSpeed * dt
    }

    // --- poses ---------------------------------------------------------------------------------
    private class Pose(val at: FloatArray, val turn: FloatArray)

    /** The card in the middle of the bubble */
    private fun cardPose(): Pose {
        val x = .13f + sin(clock * 1.21f) * .035f + pitch + tiltY * .75f
        val y = -.20f + sin(clock * .83f) * .06f + yaw - tiltX * .75f
        val z = .05f + sin(clock * 1.03f) * .025f
        return Pose(
            floatArrayOf(-tiltX * 5f, sin(clock * 1.35f + .8f) * .7f + tiltY * 5f, 0f),
            times(times(about(0, x), about(1, y)), about(2, z))
        )
    }

    /** Where the insert animation starts, in this scene's terms */
    private fun handoffPose(w: Int, h: Int): Pose {
        val t = InsertPath.HANDOFF
        val eye = InsertPath.camera(t, w, h)
        val (m, at) = InsertPath.cardPose(t)
        val away = floatArrayOf(at[0] - eye.eye[0], at[1] - eye.eye[1], at[2] - eye.eye[2])

        // the card's own axes: picture right is its -x, picture up its -z, out of it its +y
        fun seen(x: Float, y: Float, z: Float): FloatArray {
            val d = floatArrayOf(
                m[0] * x + m[4] * y + m[8] * z,
                m[1] * x + m[5] * y + m[9] * z,
                m[2] * x + m[6] * y + m[10] * z
            )
            return floatArrayOf(dot(eye.r, d), dot(eye.u, d), -dot(eye.f, d))
        }
        return Pose(
            floatArrayOf(dot(eye.r, away), dot(eye.u, away), -dot(eye.f, away)),
            quaternion(seen(-1f, 0f, 0f), seen(0f, 0f, -1f), seen(0f, 1f, 0f))
        )
    }

    /** The model matrix: the card mesh turned to face the eye, then posed */
    private fun matrix(pose: Pose, size: Float): FloatArray {
        val r = rotation(pose.turn)
        val m = FloatArray(16)
        for (i in 0..2) {
            m[i] = -r[i * 3] * size
            m[4 + i] = r[i * 3 + 2] * size
            m[8 + i] = -r[i * 3 + 1] * size
            m[12 + i] = pose.at[i]
        }
        m[15] = 1f
        return m
    }

    // --- the flight ----------------------------------------------------------------------------
    fun fly(flight: Flight) {
        this.flight = flight
        flightTime = 0f
        from = cardPose()
        // unwind whole turns, so it goes the short way
        held = false
    }

    fun land() {
        flight = null
        flightTime = 0f
        letGo = clock - 10f
        yaw = 0f
        pitch = 0f
    }

    // --- drawing -------------------------------------------------------------------------------

    /** One frame of the bubble in its own square view */
    fun draw(w: Int, h: Int, dt: Float) {
        move(dt)
        GLES30.glViewport(0, 0, w, h)
        clear()
        val focal = w * DISTANCE / span
        val eye = Eye(w, h, focal, w / 2f, h / 2f)
        val bob = sin(clock * 1.21f) * .8f
        val centre = floatArrayOf(0f, bob, -DISTANCE)
        glass(eye, centre, 0, 1f, 1f)
        rings(eye, centre, -1f, .62f, 1f)
        if (hasGame) {
            val p = cardPose()
            val since = clock - popped
            val size = if (since < .5f) .45f + .55f * springy(since / .5f) else 1f
            card(eye, Pose(add(centre, p.at), p.turn), size, 1f, 1f)
        }
        glass(eye, centre, 1, 1f, 1f)
        rings(eye, centre, 1f, 1f, 1f)
    }

    /** One frame of the flight in the full view: the bubble bursts, it gets dark, the card comes */
    fun drawFlight(w: Int, h: Int, dt: Float) {
        val start = flight ?: return
        flightTime = min(flightTime + dt, FLIGHT)
        clock += dt
        val t = flightTime
        GLES30.glViewport(0, 0, w, h)
        clear()
        // night falls behind the card
        val night = ease((t - .10f) / .42f)
        GLES30.glClearColor(0f, 0f, 0f, night)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val insert = InsertPath.camera(InsertPath.HANDOFF, w, h)
        val eye = Eye(w, h, insert.focal, w / 2f, h * .47f)
        // as far away as makes the bubble as big as it was
        val far = insert.focal * span / start.size
        val centre = floatArrayOf(
            (start.x - eye.px) * far / eye.focal,
            (eye.py - start.y) * far / eye.focal,
            -far
        )
        val burst = ease(t / .30f)
        if (burst < 1f) {
            glass(eye, centre, 1, 1f + .22f * burst, 1f - burst)
        }
        val open = ease(t / .42f)
        if (open < 1f) rings(eye, centre, 0f, 1f - open, 1f + .9f * open)

        val to = handoffPose(w, h)
        val k = eio((t - .04f) / (FLIGHT - .04f))
        val at = FloatArray(3) { lerp(centre[it] + from.at[it], to.at[it], k) }
        at[1] += sin(k * PI.toFloat()) * 14f
        val shine = 1f - ease((t - .2f) / .55f)
        val sun = floatArrayOf(-.5f, 1f, .55f)
        lamp = norm(
            floatArrayOf(dot(insert.r, sun), dot(insert.u, sun), -dot(insert.f, sun))
        )
        card(eye, Pose(at, between(from.turn, to.turn, k)), 1f, 1f, shine)
    }

    private class Eye(val w: Int, val h: Int, val focal: Float, val px: Float, val py: Float) {
        val projection = FloatArray(16).also { m ->
            val near = 8f
            val far = 4000f
            m[0] = 2 * focal / w
            m[5] = 2 * focal / h
            m[8] = 1 - 2 * px / w
            m[9] = 2 * py / h - 1
            m[10] = -(far + near) / (far - near)
            m[11] = -1f
            m[14] = -2 * far * near / (far - near)
        }
    }

    private fun clear() {
        GLES30.glDepthMask(true)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun glass(eye: Eye, centre: FloatArray, pass: Int, size: Float, alpha: Float) {
        if (bare) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(ball)
        GLES30.glUniform1i(at(ball, "uPass"), pass)
        GLES30.glUniform2f(at(ball, "uView"), eye.w.toFloat(), eye.h.toFloat())
        GLES30.glUniform3f(at(ball, "uCentre"), centre[0], centre[1], centre[2])
        GLES30.glUniform1f(at(ball, "uRadius"), BALL * size)
        GLES30.glUniform1f(at(ball, "uFocal"), eye.focal)
        GLES30.glUniform2f(at(ball, "uPrincipal"), eye.px, eye.py)
        GLES30.glUniform2f(at(ball, "uTilt"), tiltX, tiltY)
        GLES30.glUniform4fv(at(ball, "uCityRect"), 1, cityRect, 0)
        GLES30.glUniform1f(at(ball, "uAlpha"), alpha)
        bind(texCity)
        GLES30.glUniform1i(at(ball, "uCity"), 0)
        quad.draw()
    }

    private fun solid(eye: Eye, model: FloatArray, alpha: Float, shine: Float) {
        GLES30.glUseProgram(solid)
        GLES30.glUniformMatrix4fv(at(solid, "uProj"), 1, false, eye.projection, 0)
        GLES30.glUniformMatrix4fv(at(solid, "uModel"), 1, false, model, 0)
        GLES30.glUniform2f(at(solid, "uTilt"), tiltX, tiltY)
        GLES30.glUniform1f(at(solid, "uAlpha"), alpha)
        GLES30.glUniform1f(at(solid, "uShine"), shine)
        GLES30.glUniform3fv(at(solid, "uLamp"), 1, lamp, 0)
        GLES30.glUniform1i(at(solid, "uTex"), 0)
        GLES30.glUniform3f(at(solid, "uHalf"), 0f, 0f, 0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
    }

    private fun card(eye: Eye, pose: Pose, size: Float, alpha: Float, shine: Float) {
        solid(eye, matrix(pose, size), alpha, shine)
        GLES30.glUniform1i(at(solid, "uKind"), 0)
        card.draw()
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-1f, -2f)
        if (texLabel != 0) {
            GLES30.glUniform1i(at(solid, "uKind"), 1)
            bind(texLabel)
            label.draw()
        }
        GLES30.glUniform1i(at(solid, "uKind"), 2)
        bind(texContacts)
        contacts.draw()
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
    }

    /** @param half -1 the part behind the ball, 1 the part in front, 0 all */
    private fun rings(eye: Eye, centre: FloatArray, half: Float, alpha: Float, size: Float) {
        if (bare) return
        val turn = times(about(2, -.24f + tiltX * .3f), about(0, .28f + tiltY * .6f))
        val r = rotation(turn)
        val m = FloatArray(16)
        for (i in 0..2) {
            for (j in 0..2) m[j * 4 + i] = r[i * 3 + j] * size
            m[12 + i] = centre[i]
        }
        m[15] = 1f
        solid(eye, m, alpha, 1f)
        // over or under the rest by order, since the glass has no depth; among themselves by depth
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUniform1i(at(solid, "uKind"), 3)
        GLES30.glUniform3f(at(solid, "uHalf"), centre[2], half, BALL)
        ringWide.draw()
        ringThin.draw()
    }

    /** The two triangles over the whole view */
    private class InsertQuad {
        private val vbo = IntArray(1)

        init {
            val data = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val buffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder())
                .asFloatBuffer().apply {
                    put(data)
                    position(0)
                }
            GLES30.glGenBuffers(1, vbo, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 32, buffer, GLES30.GL_STATIC_DRAW)
        }

        fun draw() {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    // --- GL odds and ends ------------------------------------------------------------------------
    private val places = HashMap<String, Int>()
    private fun at(program: Int, name: String) =
        places.getOrPut("$program:$name") { GLES30.glGetUniformLocation(program, name) }

    private fun bind(texture: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
    }

    private fun texture(picture: Bitmap): Int {
        val id = IntArray(1)
        GLES30.glGenTextures(1, id, 0)
        bind(id[0])
        val target = GLES30.GL_TEXTURE_2D
        GLES30.glTexParameteri(
            target,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR_MIPMAP_LINEAR
        )
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        val upload = if (picture.config == Bitmap.Config.ARGB_8888) {
            picture
        } else {
            picture.copy(Bitmap.Config.ARGB_8888, false)
        }
        GLUtils.texImage2D(target, 0, upload, 0)
        GLES30.glGenerateMipmap(target)
        return id[0]
    }

    private fun program(vertex: String, fragment: String): Int {
        fun shader(type: Int, source: String): Int {
            val id = GLES30.glCreateShader(type)
            GLES30.glShaderSource(id, source)
            GLES30.glCompileShader(id)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: ${GLES30.glGetShaderInfoLog(id)}" }
            return id
        }
        val id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, shader(GLES30.GL_VERTEX_SHADER, vertex))
        GLES30.glAttachShader(id, shader(GLES30.GL_FRAGMENT_SHADER, fragment))
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "program: ${GLES30.glGetProgramInfoLog(id)}" }
        Log.debug("[Shelf] Glass program $id ready")
        return id
    }

    companion object {
        /** The bubble's radius around the 35 mm card */
        const val BALL = 30.1f
        private const val BARE_WIDTH = 58f

        /** How far the eye is, and how much it sees across the view at that distance */
        private const val DISTANCE = 200f
        const val WIDTH = 77.6f
        private const val FLIGHT = .82f

        private fun springy(x: Float): Float {
            val t = x.coerceIn(0f, 1f) - 1
            return t * t * (2.8f * t + 1.8f) + 1
        }

        private fun add(a: FloatArray, b: FloatArray) = FloatArray(3) { a[it] + b[it] }

        // quaternions as w, x, y, z
        private fun about(axis: Int, angle: Float) = FloatArray(4).also {
            it[0] = cos(angle / 2)
            it[axis + 1] = sin(angle / 2)
        }

        private fun times(a: FloatArray, b: FloatArray) = floatArrayOf(
            a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
            a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
            a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
            a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]
        )

        /** Row by row */
        private fun rotation(q: FloatArray): FloatArray {
            val (w, x, y, z) = q
            return floatArrayOf(
                1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
                2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
                2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)
            )
        }

        /** From where the three axes go */
        private fun quaternion(x: FloatArray, y: FloatArray, z: FloatArray): FloatArray {
            val trace = x[0] + y[1] + z[2]
            val q = when {
                trace > 0 -> {
                    val s = sqrt(trace + 1) * 2
                    floatArrayOf(s / 4, (y[2] - z[1]) / s, (z[0] - x[2]) / s, (x[1] - y[0]) / s)
                }

                x[0] > y[1] && x[0] > z[2] -> {
                    val s = sqrt(1 + x[0] - y[1] - z[2]) * 2
                    floatArrayOf((y[2] - z[1]) / s, s / 4, (y[0] + x[1]) / s, (z[0] + x[2]) / s)
                }

                y[1] > z[2] -> {
                    val s = sqrt(1 + y[1] - x[0] - z[2]) * 2
                    floatArrayOf((z[0] - x[2]) / s, (y[0] + x[1]) / s, s / 4, (z[1] + y[2]) / s)
                }

                else -> {
                    val s = sqrt(1 + z[2] - x[0] - y[1]) * 2
                    floatArrayOf((x[1] - y[0]) / s, (z[0] + x[2]) / s, (z[1] + y[2]) / s, s / 4)
                }
            }
            return unit(q)
        }

        private fun unit(q: FloatArray): FloatArray {
            val l = max(1e-6f, sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]))
            return FloatArray(4) { q[it] / l }
        }

        /** The short way round, evenly enough for less than a second */
        private fun between(a: FloatArray, b: FloatArray, k: Float): FloatArray {
            val same = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3] >= 0
            return unit(FloatArray(4) { lerp(a[it], if (same) b[it] else -b[it], k) })
        }
    }
}
