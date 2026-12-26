// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The shapes of the insert animation, in millimetres: the closed console (a rounded slab with
 * bevelled halves) and the 3DS game card. The console lies with its top on +y and its front edge,
 * with the card slot, on +z; the hinge runs along the back edge (z = -[ZD]).
 */
object InsertMeshes {
    const val XW = 78f // half width
    const val ZD = 46.5f // half depth
    const val YT = 11f // top of the lid
    const val YB = -11f // bottom of the lower half
    const val R = 13f // corner radius
    const val SLOT_X = 40f // card slot, on the front edge below the d-pad
    const val SLOT_Y = -5.6f

    /** Interleaved position, normal and texture position, as triangles */
    class Mesh(data: FloatArray) {
        val count = data.size / 8
        private val buffer: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(data)
                position(0)
            }
        private var vbo = 0

        fun draw() {
            if (vbo == 0) {
                val ids = IntArray(1)
                GLES30.glGenBuffers(1, ids, 0)
                vbo = ids[0]
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
                GLES30.glBufferData(
                    GLES30.GL_ARRAY_BUFFER,
                    count * 32,
                    buffer,
                    GLES30.GL_STATIC_DRAW
                )
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
        }
    }

    private class Builder {
        val data = ArrayList<Float>()
        fun vertex(p: FloatArray, n: FloatArray, u: Float = 0f, v: Float = 0f) {
            data.add(p[0])
            data.add(p[1])
            data.add(p[2])
            data.add(n[0])
            data.add(n[1])
            data.add(n[2])
            data.add(u)
            data.add(v)
        }
        fun build() = Mesh(data.toFloatArray())
    }

    /** A rounded rectangle in the x-z plane, counter-clockwise from above (as the Python sketches). */
    fun outline(hx: Float, hz: Float, r: Float, n: Int = 10): List<FloatArray> {
        val pts = ArrayList<FloatArray>()
        val corners = listOf(
            Triple(hx - r, hz - r, 0f),
            Triple(-hx + r, hz - r, 90f),
            Triple(-hx + r, -hz + r, 180f),
            Triple(hx - r, -hz + r, 270f)
        )
        for ((ox, oz, a0) in corners) {
            for (k in 0..n) {
                val a = Math.toRadians((a0 + 90f * k / n).toDouble())
                pts.add(floatArrayOf(ox + r * cos(a).toFloat(), oz + r * sin(a).toFloat()))
            }
        }
        return pts
    }

    private fun consoleOutline(inset: Float) = outline(XW - inset, ZD - inset, R - inset)

    private fun normalize(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-6f)
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[0] - b[0],
        a[1] - b[1],
        a[2] - b[2]
    )
    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]
    )

    /**
     * Side faces between rings (y, inset), with normals facing out from [center].
     * Each ring pair is one mesh, so each band can have its own shade.
     */
    private fun band(y0: Float, i0: Float, y1: Float, i1: Float, center: FloatArray): Mesh {
        val b = Builder()
        val a = consoleOutline(i0)
        val c = consoleOutline(i1)
        for (i in a.indices) {
            val j = (i + 1) % a.size
            val p0 = floatArrayOf(a[i][0], y0, a[i][1])
            val p1 = floatArrayOf(a[j][0], y0, a[j][1])
            val p2 = floatArrayOf(c[j][0], y1, c[j][1])
            val p3 = floatArrayOf(c[i][0], y1, c[i][1])
            var n = normalize(cross(sub(p1, p0), sub(p3, p0)))
            val mid = floatArrayOf((p0[0] + p2[0]) / 2, (p0[1] + p2[1]) / 2, (p0[2] + p2[2]) / 2)
            val out = sub(mid, center)
            if (n[0] * out[0] + n[1] * out[1] + n[2] * out[2] <
                0
            ) {
                n = floatArrayOf(-n[0], -n[1], -n[2])
            }
            for (p in listOf(p0, p1, p2, p0, p2, p3)) b.vertex(p, n)
        }
        return b.build()
    }

    /** A flat rounded cap at height y, with texture positions from [uv]. */
    private fun cap(
        y: Float,
        inset: Float,
        normalY: Float,
        uv: (Float, Float) -> Pair<Float, Float>
    ): Mesh {
        val b = Builder()
        val ring = consoleOutline(inset)
        val n = floatArrayOf(0f, normalY, 0f)
        val c = floatArrayOf(0f, y, 0f)
        val (cu, cv) = uv(0f, 0f)
        for (i in ring.indices) {
            val p = ring[i]
            val q = ring[(i + 1) % ring.size]
            val (pu, pv) = uv(p[0], p[1])
            val (qu, qv) = uv(q[0], q[1])
            b.vertex(c, n, cu, cv)
            b.vertex(floatArrayOf(p[0], y, p[1]), n, pu, pv)
            b.vertex(floatArrayOf(q[0], y, q[1]), n, qu, qv)
        }
        return b.build()
    }

    /** A flat rectangle facing +z on the front edge, for the slot and buttons picture */
    private fun frontStrip(): Mesh {
        val b = Builder()
        val x0 = XW - R
        val y0 = YB + 1.4f
        val y1 = -1f
        val z = ZD + .05f
        val n = floatArrayOf(0f, 0f, 1f)
        // u from the left of the picture (+x) to the right (-x), v from the top (y1) down
        val tl = floatArrayOf(x0, y1, z)
        val tr = floatArrayOf(-x0, y1, z)
        val br = floatArrayOf(-x0, y0, z)
        val bl = floatArrayOf(x0, y0, z)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(tr, n, 1f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(bl, n, 0f, 1f)
        return b.build()
    }

    /** The bands of the lower half (bottom first) and of the lid, and the textured caps. */
    class Console {
        val baseBands = listOf(
            band(YB, 1.6f, YB + 1.4f, 0f, floatArrayOf(0f, -5f, 0f)),
            band(YB + 1.4f, 0f, -1f, 0f, floatArrayOf(0f, -5f, 0f)),
            band(-1f, 0f, -.35f, .7f, floatArrayOf(0f, -5f, 0f))
        )
        val lidBands = listOf(
            band(.35f, .7f, 1f, 0f, floatArrayOf(0f, 5.5f, 0f)),
            band(1f, 0f, YT - 1.5f, 0f, floatArrayOf(0f, 5.5f, 0f)),
            band(YT - 1.5f, 0f, YT, 1.7f, floatArrayOf(0f, 5.5f, 0f))
        )

        /** Which bands meet the seam groove, drawn darker */
        val baseGroove = listOf(false, false, true)
        val lidGroove = listOf(true, false, false)

        // Texture positions: the picture's left edge is on +x, as the video sketches showed it
        val lidTop = cap(YT, 1.7f, 1f) { x, z ->
            val hx = XW - 1.7f
            val hz = ZD - 1.7f
            Pair((hx - x) / (2 * hx), (z + hz) / (2 * hz))
        }
        val lidInner = cap(.35f, .7f, -1f) { x, z ->
            val hx = XW - .7f
            val hz = ZD - .7f
            Pair((hx - x) / (2 * hx), (hz - z) / (2 * hz))
        }
        val baseInner = cap(-.35f, .7f, 1f) { x, z ->
            val hx = XW - .7f
            val hz = ZD - .7f
            Pair((hx - x) / (2 * hx), (z + hz) / (2 * hz))
        }
        val front = frontStrip()

        /** The corners of the inner faces, picture top-left, top-right, bottom-right, bottom-left */
        val lidInnerCorners = listOf(
            floatArrayOf(XW - .7f, .35f, ZD - .7f),
            floatArrayOf(-XW + .7f, .35f, ZD - .7f),
            floatArrayOf(-XW + .7f, .35f, -ZD + .7f),
            floatArrayOf(XW - .7f, .35f, -ZD + .7f)
        )
        val baseInnerCorners = listOf(
            floatArrayOf(XW - .7f, -.35f, -ZD + .7f),
            floatArrayOf(-XW + .7f, -.35f, -ZD + .7f),
            floatArrayOf(-XW + .7f, -.35f, ZD - .7f),
            floatArrayOf(XW - .7f, -.35f, ZD - .7f)
        )
    }

    // --- the game card: the 1:1 3DS cartridge model (Bebop182 on Printables) ---------------

    /**
     * The card, turned so that its contact end leads (+z), label on +y. The model's x runs across
     * 0..35, its y from the label's top (0) to the contact end (-35), its z from the back (0) to the
     * label (3.85).
     */
    fun loadCard(context: Context): Mesh {
        val bytes = context.assets.open("insert/card.stl").use { it.readBytes() }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val n = buf.getInt(80)
        val b = Builder()
        for (i in 0 until n) {
            val o = 84 + i * 50
            val nx = buf.getFloat(o)
            val ny = buf.getFloat(o + 4)
            val nz = buf.getFloat(o + 8)
            val normal = floatArrayOf(-nx, nz, -ny)
            for (k in 0 until 3) {
                val vo = o + 12 + k * 12
                val x = buf.getFloat(vo)
                val y = buf.getFloat(vo + 4)
                val z = buf.getFloat(vo + 8)
                b.vertex(floatArrayOf(-(x - 17.5f), z - 1.925f, -(y + 17.5f)), normal)
            }
        }
        return b.build()
    }

    /** A flat quad at height y, x and z from the given corners, with its picture corners. */
    fun quad(x0: Float, x1: Float, z0: Float, z1: Float, y: Float, normalY: Float): Mesh {
        // picture top-left at (x0, z1), top-right (x1, z1), bottom-right (x1, z0), bottom-left (x0, z0)
        val b = Builder()
        val n = floatArrayOf(0f, normalY, 0f)
        val tl = floatArrayOf(x0, y, z1)
        val tr = floatArrayOf(x1, y, z1)
        val br = floatArrayOf(x1, y, z0)
        val bl = floatArrayOf(x0, y, z0)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(tr, n, 1f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(bl, n, 0f, 1f)
        return b.build()
    }

    /** The label in the card's sticker recess (picture top at the end you hold) */
    fun cardLabel() = quad(14.5f, -12.4f, 15.0f, -14.5f, 3.65f - 1.925f + .02f, 1f)

    /** The contact window on the back of the card, at the contact end */
    fun cardContacts() = quad(-13.4f, 13.4f, 10.6f, 14.55f, -1.925f - .02f, -1f)

    /** A ring lying in the x-z plane */
    fun ring(radius: Float, thickness: Float): Mesh {
        val b = Builder()
        val around = 160
        val across = 14
        val full = (2 * Math.PI).toFloat()
        fun corner(i: Int, j: Int) {
            val u = full * i / around
            val v = full * j / across
            val out = cos(v)
            val n = floatArrayOf(cos(u) * out, sin(v), sin(u) * out)
            val p = floatArrayOf(
                cos(u) * (radius + thickness * out),
                sin(v) * thickness,
                sin(u) * (radius + thickness * out)
            )
            b.vertex(p, n)
        }
        for (i in 0 until around) {
            for (j in 0 until across) {
                corner(i, j)
                corner(i + 1, j)
                corner(i + 1, j + 1)
                corner(i, j)
                corner(i + 1, j + 1)
                corner(i, j + 1)
            }
        }
        return b.build()
    }

    /** A unit square in the x-y plane facing +z, for a light */
    fun disc(cx: Float, cy: Float, z: Float, r: Float): Mesh {
        val b = Builder()
        val n = floatArrayOf(0f, 0f, 1f)
        val tl = floatArrayOf(cx + r, cy + r, z)
        val tr = floatArrayOf(cx - r, cy + r, z)
        val br = floatArrayOf(cx - r, cy - r, z)
        val bl = floatArrayOf(cx + r, cy - r, z)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(tr, n, 1f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(tl, n, 0f, 0f)
        b.vertex(br, n, 1f, 1f)
        b.vertex(bl, n, 0f, 1f)
        return b.build()
    }
}
