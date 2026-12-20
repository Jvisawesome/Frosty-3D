// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.annotation.RequiresApi

/**
 * While the phone is being folded shut, blurs and darkens the game screen more the further the
 * hinge closes, following the hinge, so closing flows into the lid on the cover screen.
 *
 * The game is drawn on a surface that views can't blur, so a picture of the screen is taken when
 * folding starts and the picture is blurred. Opening the phone again before it shuts brings the
 * running game back.
 */
class FoldBlur(
    private val surface: SurfaceView,
    /** The views drawn over the game, such as the skin and the buttons, bottom first */
    private val layers: List<View>
) {
    private val watch = HingeWatch(surface.context) { onAngle(it) }
    private var picture: ImageView? = null
    private var capturing = false
    private var angle = 180f

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        watch.start()
    }

    fun stop() {
        watch.stop()
        removePicture()
    }

    private fun onAngle(degrees: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        angle = degrees
        val amount = amount(degrees)
        if (amount <= 0f) {
            removePicture()
            return
        }
        val shown = picture
        if (shown != null) {
            show(shown, amount)
        } else if (!capturing) {
            capture()
        }
    }

    /** 0 while open enough to play, rising to 1 just before the phone shuts */
    private fun amount(degrees: Float) =
        ((START - degrees) / (START - END)).coerceIn(0f, 1f)

    @RequiresApi(Build.VERSION_CODES.S)
    private fun capture() {
        val w = surface.width
        val h = surface.height
        if (w <= 0 || h <= 0 || !surface.holder.surface.isValid) return
        capturing = true
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                surface,
                bitmap,
                { result ->
                    capturing = false
                    if (result == PixelCopy.SUCCESS && amount(angle) > 0f) {
                        addPicture(bitmap)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: IllegalArgumentException) {
            capturing = false
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun addPicture(bitmap: Bitmap) {
        val parent = surface.parent as? ViewGroup ?: return
        // The skin and the buttons go on top of the game, as on the screen
        val canvas = Canvas(bitmap)
        for (layer in layers) {
            if (layer.visibility != View.VISIBLE || layer.width == 0) continue
            canvas.save()
            canvas.translate(
                (layer.left - surface.left).toFloat(),
                (layer.top - surface.top).toFloat()
            )
            layer.draw(canvas)
            canvas.restore()
        }
        val view = ImageView(surface.context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_XY
            isClickable = true
        }
        parent.addView(view, ViewGroup.LayoutParams(MATCH, MATCH))
        picture = view
        show(view, amount(angle))
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun show(view: ImageView, amount: Float) {
        val radius = 1f + amount * MAX_BLUR_DP * view.resources.displayMetrics.density
        view.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        view.colorFilter = PorterDuffColorFilter(
            Color.argb((amount * MAX_DIM * 255).toInt(), 0, 0, 0),
            PorterDuff.Mode.SRC_ATOP
        )
        // The screen sinks back a little, like the lid tipping away
        val scale = 1f - amount * 0.04f
        view.scaleX = scale
        view.scaleY = scale
    }

    private fun removePicture() {
        val view = picture ?: return
        picture = null
        view.animate()
            .alpha(0f)
            .setDuration(150)
            .withEndAction { (view.parent as? ViewGroup)?.removeView(view) }
            .start()
    }

    companion object {
        /** Below this angle the blur starts, above the angles used to play half folded */
        private const val START = 75f

        /** At this angle the blur is strongest */
        private const val END = 15f

        private const val MAX_BLUR_DP = 28f
        private const val MAX_DIM = 0.55f
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
