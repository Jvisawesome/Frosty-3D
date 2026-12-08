// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.editor

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.hypot
import org.citra.citra_emu.R

/**
 * Lets the user move and resize the two emulated screens with their fingers or with sliders.
 * It has to cover exactly the same area as the emulation surface.
 */
class LayoutEditorView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    interface Listener {
        /** The boxes are being dragged. Called for every frame. */
        fun onPreview(top: ScreenBox, bottom: ScreenBox)

        /** A change is complete and should be applied to the running game. */
        fun onCommit(top: ScreenBox, bottom: ScreenBox)

        fun onChooseBackground()
        fun onRemoveBackground()
        fun onUseSkin()
        fun onEditButtons()
        fun onCancel()
        fun onDone()
    }

    private enum class Shape(val label: Int, val ratio: Float?) {
        ORIGINAL(R.string.layout_editor_shape_original, 0f),
        WIDE(R.string.layout_editor_shape_wide, 16f / 9f),
        FREE(R.string.layout_editor_shape_free, null)
    }

    private class Row(val value: TextView, val slider: SeekBar)

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val handleRadius = 9 * density
    private val touchRadius = 30 * density
    private val snapDistance = (7 * density).toInt()

    private var geometry = LayoutGeometry(1, 1)
    private val boxes = arrayOf(ScreenBox(0, 0, 1, 1), ScreenBox(0, 0, 1, 1))
    private val shapes = arrayOf(Shape.ORIGINAL, Shape.ORIGINAL)
    private var swapped = false
    private var selected = 0
    private var updatingPanel = false

    private var dragPointer = MotionEvent.INVALID_POINTER_ID
    private var dragCorner: Corner? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var dragMoved = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var guideX: Int? = null
    private var guideY: Int? = null

    private val colors = intArrayOf(Color.rgb(64, 156, 255), Color.rgb(255, 92, 92))
    private val fillPaint = Paint()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.YELLOW
        pathEffect = DashPathEffect(floatArrayOf(8 * density, 6 * density), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 16 * density
        setShadowLayer(3 * density, 0f, density, Color.BLACK)
    }

    private val panel: View
    private val panelContent: View
    private val title: TextView
    private val areaSize: TextView
    private val shapeButton: TextView
    private val removeButton: View
    private val skinButton: View
    private val collapseButton: TextView
    private val rows: List<Row>

    init {
        setWillNotDraw(false)
        isClickable = true
        LayoutInflater.from(context).inflate(R.layout.view_layout_editor, this, true)
        panel = findViewById(R.id.layout_editor_panel)
        panelContent = findViewById(R.id.layout_editor_content)
        title = findViewById(R.id.layout_editor_title)
        areaSize = findViewById(R.id.layout_editor_area_size)
        shapeButton = findViewById(R.id.layout_editor_shape)
        removeButton = findViewById(R.id.layout_editor_remove_background)
        skinButton = findViewById(R.id.layout_editor_use_skin)
        collapseButton = findViewById(R.id.layout_editor_collapse)

        rows = listOf(
            bindRow(R.id.layout_editor_row_x, R.string.layout_editor_x) { box, value ->
                geometry.moveTo(box, value, box.y)
            },
            bindRow(R.id.layout_editor_row_y, R.string.layout_editor_y) { box, value ->
                geometry.moveTo(box, box.x, value)
            },
            bindRow(R.id.layout_editor_row_width, R.string.layout_editor_width) { box, value ->
                geometry.withWidth(box, value, ratio(selected))
            },
            bindRow(R.id.layout_editor_row_height, R.string.layout_editor_height) { box, value ->
                geometry.withHeight(box, value, ratio(selected))
            }
        )

        title.setOnClickListener { select(1 - selected) }
        shapeButton.setOnClickListener {
            val next = Shape.entries[(shapes[selected].ordinal + 1) % Shape.entries.size]
            shapes[selected] = next
            val ratio = ratio(selected)
            if (ratio != null) {
                change(geometry.withWidth(boxes[selected], boxes[selected].width, ratio), true)
            }
            updatePanel()
        }
        click(R.id.layout_editor_center_horizontally) {
            change(geometry.centerHorizontally(boxes[selected]), true)
        }
        click(R.id.layout_editor_center_vertically) {
            change(geometry.centerVertically(boxes[selected]), true)
        }
        click(R.id.layout_editor_reset) {
            shapes.fill(Shape.ORIGINAL)
            val (first, second) = defaultBoxes(geometry, swapped)
            boxes[0] = first
            boxes[1] = second
            updatePanel()
            invalidate()
            commit()
        }
        click(R.id.layout_editor_choose_background) { listener?.onChooseBackground() }
        removeButton.setOnClickListener { listener?.onRemoveBackground() }
        skinButton.setOnClickListener { listener?.onUseSkin() }
        click(R.id.layout_editor_buttons) { listener?.onEditButtons() }
        click(R.id.layout_editor_cancel) { listener?.onCancel() }
        click(R.id.layout_editor_done) { listener?.onDone() }
        click(R.id.layout_editor_move_panel) {
            val params = panel.layoutParams as LayoutParams
            val toTop = params.gravity and Gravity.BOTTOM == Gravity.BOTTOM
            params.gravity =
                (if (toTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            panel.layoutParams = params
        }
        collapseButton.setOnClickListener {
            val show = panelContent.visibility != View.VISIBLE
            panelContent.visibility = if (show) View.VISIBLE else View.GONE
            collapseButton.setText(
                if (show) R.string.layout_editor_hide else R.string.layout_editor_show
            )
        }
    }

    val isOpen get() = visibility == View.VISIBLE

    /**
     * @param first The box stored as "top". It shows the bottom screen if the screens are swapped.
     * @param second The box stored as "bottom"
     */
    fun open(
        area: LayoutGeometry,
        first: ScreenBox,
        second: ScreenBox,
        screensSwapped: Boolean,
        hasBackground: Boolean,
        hasSkin: Boolean
    ) {
        skinButton.visibility = if (hasSkin) View.VISIBLE else View.GONE
        geometry = area
        boxes[0] = area.clamp(first)
        boxes[1] = area.clamp(second)
        swapped = screensSwapped
        for (i in boxes.indices) {
            shapes[i] = Shape.entries.firstOrNull { matches(boxes[i], ratio(i, it)) } ?: Shape.FREE
        }
        selected = 0
        dragPointer = MotionEvent.INVALID_POINTER_ID
        setHasBackground(hasBackground)
        updatePanel()
        visibility = View.VISIBLE
        invalidate()
    }

    fun close() {
        visibility = View.GONE
    }

    fun setHasBackground(hasBackground: Boolean) {
        removeButton.visibility = if (hasBackground) View.VISIBLE else View.GONE
    }

    fun commit() {
        listener?.onPreview(boxes[0], boxes[1])
        listener?.onCommit(boxes[0], boxes[1])
    }

    private fun click(id: Int, action: () -> Unit) =
        findViewById<View>(id).setOnClickListener { action() }

    private fun matches(box: ScreenBox, ratio: Float?) =
        ratio != null && kotlin.math.abs(box.width / ratio - box.height) <= 2f

    /** Index 0 shows the 3DS top screen unless the screens are swapped. */
    private fun showsTopScreen(index: Int) = (index == 0) != swapped

    private fun ratio(index: Int, shape: Shape = shapes[index]): Float? = when {
        shape != Shape.ORIGINAL -> shape.ratio
        showsTopScreen(index) -> LayoutGeometry.RATIO_TOP
        else -> LayoutGeometry.RATIO_BOTTOM
    }

    private fun select(index: Int) {
        selected = index
        updatePanel()
        invalidate()
    }

    private fun change(box: ScreenBox, commit: Boolean) {
        boxes[selected] = box
        updatePanel()
        invalidate()
        if (commit) commit() else listener?.onPreview(boxes[0], boxes[1])
    }

    // region Panel

    private fun bindRow(rowId: Int, label: Int, modify: (ScreenBox, Int) -> ScreenBox): Row {
        val view = findViewById<ViewGroup>(rowId)
        view.findViewById<TextView>(R.id.layout_editor_row_label).setText(label)
        val value = view.findViewById<TextView>(R.id.layout_editor_row_value)
        val slider = view.findViewById<SeekBar>(R.id.layout_editor_row_slider)
        slider.contentDescription = context.getString(label)

        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !updatingPanel) change(modify(boxes[selected], progress), false)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) {
                updatePanel()
                commit()
            }
        })
        fun nudge(id: Int, amount: Int) {
            val button = view.findViewById<View>(id)
            button.setOnClickListener {
                change(modify(boxes[selected], slider.progress + amount), true)
            }
            button.setOnLongClickListener {
                change(modify(boxes[selected], slider.progress + amount * 10), true)
                true
            }
        }
        nudge(R.id.layout_editor_row_minus, -1)
        nudge(R.id.layout_editor_row_plus, 1)
        value.setOnClickListener {
            askForNumber(label, slider.progress) { change(modify(boxes[selected], it), true) }
        }
        return Row(value, slider)
    }

    private fun askForNumber(label: Int, current: Int, onNumber: (Int) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(5))
            setText(current.toString())
            selectAll()
        }
        val frame = FrameLayout(context).apply {
            val margin = (20 * density).toInt()
            setPadding(margin, 0, margin, 0)
            addView(input)
        }
        AlertDialog.Builder(context)
            .setTitle(label)
            .setView(frame)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                input.text.toString().toIntOrNull()?.let(onNumber)
            }
            .show()
    }

    private fun updatePanel() {
        val box = boxes[selected]
        updatingPanel = true
        title.setText(
            if (showsTopScreen(selected)) {
                R.string.layout_editor_top_screen
            } else {
                R.string.layout_editor_bottom_screen
            }
        )
        title.setTextColor(colors[selected])
        areaSize.text = context.getString(
            R.string.layout_editor_area_size,
            geometry.areaWidth,
            geometry.areaHeight
        )
        shapeButton.setText(shapes[selected].label)
        val values = intArrayOf(box.x, box.y, box.width, box.height)
        val limits = intArrayOf(
            geometry.areaWidth - box.width,
            geometry.areaHeight - box.height,
            geometry.areaWidth,
            geometry.areaHeight
        )
        rows.forEachIndexed { i, row ->
            row.slider.max = limits[i]
            row.slider.progress = values[i]
            row.value.text = values[i].toString()
        }
        updatingPanel = false
    }

    // endregion

    // region Touch

    private fun cornerX(box: ScreenBox, corner: Corner) =
        (if (corner.left) box.x else box.right).toFloat()

    private fun cornerY(box: ScreenBox, corner: Corner) =
        (if (corner.top) box.y else box.bottom).toFloat()

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> startDrag(event.x, event.y, event.getPointerId(0))

            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(dragPointer)
                if (index >= 0) drag(event.getX(index), event.getY(index))
            }

            MotionEvent.ACTION_POINTER_UP ->
                if (event.getPointerId(event.actionIndex) == dragPointer) endDrag()

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
        }
        return true
    }

    private fun startDrag(x: Float, y: Float, pointer: Int) {
        val current = boxes[selected]
        val corner = Corner.entries
            .minByOrNull { hypot(x - cornerX(current, it), y - cornerY(current, it)) }
            ?.takeIf { hypot(x - cornerX(current, it), y - cornerY(current, it)) <= touchRadius }
        if (corner == null && !current.contains(x, y)) {
            if (!boxes[1 - selected].contains(x, y)) return
            select(1 - selected)
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        val box = boxes[selected]
        dragCorner = corner
        dragOffsetX = x - if (corner == null) box.x.toFloat() else cornerX(box, corner)
        dragOffsetY = y - if (corner == null) box.y.toFloat() else cornerY(box, corner)
        dragStartX = x
        dragStartY = y
        dragMoved = false
        dragPointer = pointer
    }

    private fun drag(x: Float, y: Float) {
        // A tap that only selects a screen must not move it
        if (!dragMoved && hypot(x - dragStartX, y - dragStartY) < 4 * density) return
        dragMoved = true
        val corner = dragCorner
        val box = boxes[selected]
        if (corner != null) {
            change(
                geometry.dragCorner(
                    box,
                    corner,
                    x - dragOffsetX,
                    y - dragOffsetY,
                    ratio(selected)
                ),
                false
            )
            return
        }
        val moved = geometry.moveTo(box, (x - dragOffsetX).toInt(), (y - dragOffsetY).toInt())
        val snapped = geometry.snap(moved, boxes[1 - selected], snapDistance)
        guideX = snapped.guideX
        guideY = snapped.guideY
        change(snapped.box, false)
    }

    private fun endDrag() {
        if (dragPointer == MotionEvent.INVALID_POINTER_ID) return
        dragPointer = MotionEvent.INVALID_POINTER_ID
        guideX = null
        guideY = null
        invalidate()
        if (dragMoved) commit()
    }

    // endregion

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawBox(canvas, 1 - selected)
        drawBox(canvas, selected)
        guideX?.let { canvas.drawLine(it.toFloat(), 0f, it.toFloat(), height.toFloat(), guidePaint) }
        guideY?.let { canvas.drawLine(0f, it.toFloat(), width.toFloat(), it.toFloat(), guidePaint) }
    }

    private fun drawBox(canvas: Canvas, index: Int) {
        val box = boxes[index]
        val active = index == selected
        val left = box.x.toFloat()
        val top = box.y.toFloat()
        val right = box.right.toFloat()
        val bottom = box.bottom.toFloat()

        fillPaint.color = colors[index]
        fillPaint.alpha = if (active) 60 else 25
        canvas.drawRect(left, top, right, bottom, fillPaint)

        linePaint.color = colors[index]
        linePaint.strokeWidth = (if (active) 3 else 2) * density
        canvas.drawRect(left, top, right, bottom, linePaint)

        val name = context.getString(
            if (showsTopScreen(index)) {
                R.string.layout_editor_top_screen
            } else {
                R.string.layout_editor_bottom_screen
            }
        )
        val middle = (top + bottom) / 2
        canvas.drawText(name, (left + right) / 2, middle, labelPaint)
        canvas.drawText(
            "${box.width} × ${box.height}",
            (left + right) / 2,
            middle + labelPaint.textSize * 1.3f,
            labelPaint
        )
        if (!active) return
        for (corner in Corner.entries) {
            handlePaint.color = Color.WHITE
            canvas.drawCircle(cornerX(box, corner), cornerY(box, corner), handleRadius, handlePaint)
            handlePaint.color = colors[index]
            canvas.drawCircle(
                cornerX(box, corner),
                cornerY(box, corner),
                handleRadius * 0.65f,
                handlePaint
            )
        }
    }

    companion object {
        fun defaultBoxes(geometry: LayoutGeometry, swapped: Boolean) = if (swapped) {
            geometry.defaults(LayoutGeometry.RATIO_BOTTOM, LayoutGeometry.RATIO_TOP)
        } else {
            geometry.defaults(LayoutGeometry.RATIO_TOP, LayoutGeometry.RATIO_BOTTOM)
        }
    }
}
