// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.editor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Position and size of one emulated screen, in pixels of the emulation surface. */
data class ScreenBox(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
    val centerX get() = x + width / 2
    val centerY get() = y + height / 2

    fun contains(px: Float, py: Float) = px >= x && px < right && py >= y && py < bottom
}

enum class Corner(val left: Boolean, val top: Boolean) {
    TOP_LEFT(true, true),
    TOP_RIGHT(false, true),
    BOTTOM_LEFT(true, false),
    BOTTOM_RIGHT(false, false)
}

data class SnapResult(val box: ScreenBox, val guideX: Int?, val guideY: Int?)

/**
 * All the arithmetic of the layout editor, kept free of Android classes.
 * Every function returns a box which lies completely inside the [areaWidth] x [areaHeight] area.
 */
class LayoutGeometry(val areaWidth: Int, val areaHeight: Int) {

    fun clamp(box: ScreenBox): ScreenBox {
        val width = box.width.coerceIn(min(MIN_SIZE, areaWidth), areaWidth)
        val height = box.height.coerceIn(min(MIN_SIZE, areaHeight), areaHeight)
        return ScreenBox(
            box.x.coerceIn(0, areaWidth - width),
            box.y.coerceIn(0, areaHeight - height),
            width,
            height
        )
    }

    fun moveTo(box: ScreenBox, x: Int, y: Int): ScreenBox = clamp(box.copy(x = x, y = y))

    fun centerHorizontally(box: ScreenBox) = moveTo(box, (areaWidth - box.width) / 2, box.y)

    fun centerVertically(box: ScreenBox) = moveTo(box, box.x, (areaHeight - box.height) / 2)

    /** Sets the width. If [ratio] (width / height) isn't null, the height follows. */
    fun withWidth(box: ScreenBox, width: Int, ratio: Float?): ScreenBox {
        if (ratio == null) return clamp(box.copy(width = width))
        val fitted = fitWidth(width, areaWidth, areaHeight, ratio)
        return clamp(box.copy(width = fitted, height = (fitted / ratio).roundToInt()))
    }

    /** Sets the height. If [ratio] (width / height) isn't null, the width follows. */
    fun withHeight(box: ScreenBox, height: Int, ratio: Float?): ScreenBox {
        if (ratio == null) return clamp(box.copy(height = height))
        val lowest = min(MIN_SIZE, areaHeight)
        val highest = max(lowest, min(areaHeight, (areaWidth / ratio).toInt()))
        val fitted = height.coerceIn(lowest, highest)
        return clamp(box.copy(width = (fitted * ratio).roundToInt(), height = fitted))
    }

    /** Drags one corner to a point while the opposite corner stays where it is. */
    fun dragCorner(
        box: ScreenBox,
        corner: Corner,
        px: Float,
        py: Float,
        ratio: Float?
    ): ScreenBox {
        val fixedX = if (corner.left) box.right else box.x
        val fixedY = if (corner.top) box.bottom else box.y
        val roomX = if (corner.left) fixedX else areaWidth - fixedX
        val roomY = if (corner.top) fixedY else areaHeight - fixedY
        val wantedWidth = (if (corner.left) fixedX - px else px - fixedX).roundToInt()
        val wantedHeight = (if (corner.top) fixedY - py else py - fixedY).roundToInt()

        val width: Int
        val height: Int
        if (ratio == null) {
            width = wantedWidth.coerceIn(min(MIN_SIZE, roomX), roomX)
            height = wantedHeight.coerceIn(min(MIN_SIZE, roomY), roomY)
        } else {
            // Follow whichever direction the finger pulled further
            val follow = max(wantedWidth, (wantedHeight * ratio).roundToInt())
            width = fitWidth(follow, roomX, roomY, ratio)
            height = min(roomY, (width / ratio).roundToInt())
        }
        return clamp(
            ScreenBox(
                if (corner.left) fixedX - width else fixedX,
                if (corner.top) fixedY - height else fixedY,
                width,
                height
            )
        )
    }

    /** Pulls a moved box onto the area's edges and center and onto the other box's edges. */
    fun snap(box: ScreenBox, other: ScreenBox, threshold: Int): SnapResult {
        val (dx, guideX) = nearest(
            intArrayOf(box.x, box.centerX, box.right),
            intArrayOf(0, areaWidth / 2, areaWidth, other.x, other.centerX, other.right),
            threshold
        )
        val (dy, guideY) = nearest(
            intArrayOf(box.y, box.centerY, box.bottom),
            intArrayOf(0, areaHeight / 2, areaHeight, other.y, other.bottom),
            threshold
        )
        return SnapResult(moveTo(box, box.x + dx, box.y + dy), guideX, guideY)
    }

    /** Starting positions with room for touch controls around the lower screen. */
    fun defaults(topRatio: Float, bottomRatio: Float): Pair<ScreenBox, ScreenBox> {
        val empty = ScreenBox(0, 0, MIN_SIZE, MIN_SIZE)
        return if (areaHeight >= areaWidth) {
            var top = withWidth(empty, (areaWidth * 0.86f).toInt(), topRatio)
            top = centerHorizontally(moveTo(top, 0, (areaHeight * 0.05f).toInt()))
            var bottom = withWidth(empty, (areaWidth * 0.52f).toInt(), bottomRatio)
            bottom = centerHorizontally(
                moveTo(bottom, 0, top.bottom + (areaHeight * 0.1f).toInt())
            )
            Pair(top, bottom)
        } else {
            var top = withWidth(empty, (areaWidth * 0.6f).toInt(), topRatio)
            top = centerVertically(moveTo(top, (areaWidth * 0.02f).toInt(), 0))
            var bottom = withWidth(
                empty,
                min((areaWidth * 0.34f).toInt(), areaWidth - top.right),
                bottomRatio
            )
            bottom = centerVertically(moveTo(bottom, top.right + (areaWidth * 0.02f).toInt(), 0))
            Pair(top, bottom)
        }
    }

    fun fits(box: ScreenBox) = box.x >= 0 &&
        box.y >= 0 &&
        box.width > 0 &&
        box.height > 0 &&
        box.right <= areaWidth &&
        box.bottom <= areaHeight

    private fun fitWidth(width: Int, roomX: Int, roomY: Int, ratio: Float): Int {
        val highest = min(roomX, (roomY * ratio).toInt())
        val lowest = min(max(MIN_SIZE, (MIN_SIZE * ratio).roundToInt()), highest)
        return width.coerceIn(lowest, highest)
    }

    private fun nearest(edges: IntArray, targets: IntArray, threshold: Int): Pair<Int, Int?> {
        var best = threshold + 1
        var result: Pair<Int, Int?> = Pair(0, null)
        for (edge in edges) {
            for (target in targets) {
                val distance = abs(target - edge)
                if (distance < best) {
                    best = distance
                    result = Pair(target - edge, target)
                }
            }
        }
        return result
    }

    companion object {
        const val MIN_SIZE = 120
        const val RATIO_TOP = 400f / 240f
        const val RATIO_BOTTOM = 320f / 240f
    }
}
