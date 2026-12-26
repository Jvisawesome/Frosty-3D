// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import org.citra.citra_emu.display.insert.InsertMeshes.SLOT_X
import org.citra.citra_emu.display.insert.InsertMeshes.SLOT_Y
import org.citra.citra_emu.display.insert.InsertMeshes.ZD

/**
 * Where the eye and the card are during the insert animation. The menu uses the same to bring the
 * card to exactly where the animation picks it up.
 */
internal object InsertPath {
    /** The animation starts here when the menu has brought the card along */
    const val HANDOFF = .8f
    const val PUSH = 2.62f
    const val CLICK = 3.1f
    const val ORB0 = 3.45f
    const val ORB1 = 4.95f

    class Camera(
        val eye: FloatArray,
        val r: FloatArray,
        val u: FloatArray,
        val f: FloatArray,
        val focal: Float
    )

    fun camera(t: Float, width: Int, height: Int): Camera {
        val tc = min(t, ORB0)
        val drift = ease(tc / ORB0)
        val eye0 =
            floatArrayOf(lerp(6f, -3f, drift), lerp(232f, 220f, drift), lerp(168f, 158f, drift))
        val tgt0 = floatArrayOf(0f, -6f, 22f)
        val rel = sub(eye0, tgt0)
        val r0 = len(rel)
        var ph0 = atan2(rel[0], -rel[2])
        if (ph0 < 0) ph0 += (2 * PI).toFloat()
        val th0 = asin(rel[1] / r0)
        val k = eio((t - ORB0) / (ORB1 - ORB0))
        val tgt = lerp3(tgt0, floatArrayOf(0f, 0f, -ZD), k)
        val rr = lerp(r0, 330f, k)
        val ph = lerp(ph0, PI.toFloat(), k)
        val th = lerp(th0, Math.toRadians(79.0).toFloat(), k)
        val eye = floatArrayOf(
            tgt[0] + rr * sin(ph) * cos(th),
            tgt[1] + rr * sin(th),
            tgt[2] - rr * cos(ph) * cos(th)
        )
        val f = norm(sub(tgt, eye))
        val r = norm(cross(floatArrayOf(0f, 1f, 0f), f))
        val u = cross(f, r)
        val focal = min(1650f * height / 1440f, 1650f * width / 1080f)
        return Camera(eye, r, u, f, focal)
    }

    /** As the sketches: x = W/2 + f*vx/vz, y = .47H - f*vy/vz, in pixels from the top-left */
    fun project(c: Camera, p: FloatArray, width: Int, height: Int): FloatArray {
        val d = sub(p, c.eye)
        val vx = dot(c.r, d)
        val vy = dot(c.u, d)
        val vz = dot(c.f, d)
        return floatArrayOf(width / 2f + c.focal * vx / vz, height * .47f - c.focal * vy / vz)
    }

    /** View and projection together, column-major, matching [project] */
    fun viewProj(c: Camera, width: Int, height: Int): FloatArray {
        val near = 10f
        val far = 3000f
        val fx = 2 * c.focal / width
        val fy = 2 * c.focal / height
        val a = (far + near) / (far - near)
        val b = -2 * far * near / (far - near)
        val ex = -dot(c.r, c.eye)
        val ey = -dot(c.u, c.eye)
        val ez = -dot(c.f, c.eye)
        // rows of P*V: [fx*r, fx*ex], [fy*u + .06*f, fy*ey + .06*ez], [a*f, a*ez + b], [f, ez]
        val row0 = floatArrayOf(fx * c.r[0], fx * c.r[1], fx * c.r[2], fx * ex)
        val row1 = floatArrayOf(
            fy * c.u[0] + .06f * c.f[0],
            fy * c.u[1] + .06f * c.f[1],
            fy * c.u[2] + .06f * c.f[2],
            fy * ey + .06f * ez
        )
        val row2 = floatArrayOf(a * c.f[0], a * c.f[1], a * c.f[2], a * ez + b)
        val row3 = floatArrayOf(c.f[0], c.f[1], c.f[2], ez)
        val m = FloatArray(16)
        for (col in 0 until 4) {
            m[col * 4] = row0[col]
            m[col * 4 + 1] = row1[col]
            m[col * 4 + 2] = row2[col]
            m[
                col *
                    4 +
                    3
            ] =
                row3[col]
        }
        return m
    }

    fun cardPose(t: Float): Pair<FloatArray, FloatArray> {
        val hand = floatArrayOf(sin(t * 2.3f) * .6f, sin(t * 3.1f) * .5f, 0f)
        val p00 = floatArrayOf(0f, 80f, 175f)
        val p0 = floatArrayOf(2f, 128f, 136f)
        val p1 = floatArrayOf(SLOT_X, SLOT_Y + 1.2f, ZD + 17.5f + 9f)
        val p1b = floatArrayOf(p1[0], p1[1] - 1.2f, p1[2] - 2f)
        val p2 = floatArrayOf(SLOT_X, SLOT_Y, ZD - 17.5f + .2f)
        val p2over = floatArrayOf(p2[0], p2[1], p2[2] - .9f)
        val showA = Math.toRadians(31.0).toFloat()
        val pi = PI.toFloat()
        var pos: FloatArray
        var a: Float
        var b: Float
        when {
            t < 1.35f -> {
                val k = 1 - (1 - ((t - .2f) / .9f).coerceIn(0f, 1f)).let { it * it * it }
                pos = lerp3(p00, p0, k)
                pos[1] += sin(t * 2.4f) * 1.4f * k
                a = showA + (1 - k) * .35f
                b = Math.toRadians(10.0).toFloat() * (1 - k) + sin(t * 1.6f) * .05f
            }

            t < 2.3f -> {
                val k = eio((t - 1.35f) / .95f)
                pos = lerp3(p0, p1, k)
                pos[1] += sin(k * pi) * 14f
                for (i in 0..2) pos[i] += hand[i] * k
                a = lerp(showA, pi, k)
                b = sin(1.35f * 1.6f) * .05f * (1 - k)
            }

            t < PUSH -> {
                val k = ease((t - 2.3f) / (PUSH - 2.3f))
                pos = lerp3(p1, p1b, k)
                for (i in 0..2) pos[i] += hand[i] * .5f
                a = pi
                b = 0f
            }

            t < CLICK -> {
                pos = lerp3(p1b, p2over, eio((t - PUSH) / (CLICK - PUSH)))
                a = pi
                b =
                    0f
            }

            t < CLICK + .18f -> {
                pos = lerp3(p2over, p2, ease((t - CLICK) / .18f))
                a = pi
                b = 0f
            }

            else -> {
                pos = p2
                a = pi
                b = 0f
            }
        }
        // model = T(pos) * Ry(b) * Rx(a)
        val ca = cos(a)
        val sa = sin(a)
        val cb = cos(b)
        val sb = sin(b)
        val rx =
            arrayOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, ca, -sa), floatArrayOf(0f, sa, ca))
        val ry =
            arrayOf(floatArrayOf(cb, 0f, sb), floatArrayOf(0f, 1f, 0f), floatArrayOf(-sb, 0f, cb))
        val m = identity()
        for (i in 0..2) {
            for (j in 0..2) {
                var v = 0f
                for (k in 0..2) v += ry[i][k] * rx[k][j]
                m[j * 4 + i] = v
            }
        }
        m[12] = pos[0]
        m[13] = pos[1]
        m[14] = pos[2]
        return Pair(m, pos)
    }
}

// --- small math
internal fun ease(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}
internal fun eio(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return if (t < .5f) 4 * t * t * t else 1 - (-2 * t + 2).let { it * it * it } / 2
}
internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun lerp3(a: FloatArray, b: FloatArray, t: Float) =
    floatArrayOf(lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t))
internal fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(
    a[0] - b[0],
    a[1] - b[1],
    a[2] - b[2]
)
internal fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
internal fun len(a: FloatArray) = sqrt(dot(a, a))
internal fun norm(a: FloatArray): FloatArray {
    val l = len(a)
    return floatArrayOf(
        a[0] / l,
        a[1] / l,
        a[2] / l
    )
}
internal fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
    a[1] * b[2] - a[2] * b[1],
    a[2] * b[0] - a[0] * b[2],
    a[0] * b[1] - a[1] * b[0]
)
internal fun scale(c: FloatArray, f: Float) = floatArrayOf(c[0] * f, c[1] * f, c[2] * f)
internal fun identity() = FloatArray(16).apply {
    this[0] = 1f
    this[5] = 1f
    this[10] = 1f
    this[15] =
        1f
}
internal fun transform(m: FloatArray, p: FloatArray) = floatArrayOf(
    m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12],
    m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13],
    m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14]
)
