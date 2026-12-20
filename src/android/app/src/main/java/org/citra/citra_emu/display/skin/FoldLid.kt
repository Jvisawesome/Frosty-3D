// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.preference.PreferenceManager
import kotlin.math.roundToInt
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.activities.EmulationActivity

/**
 * Folding the phone closes the console: the cover screen shows the lid and the game goes to
 * sleep like on a 3DS. Unfolding opens it again, with the lid swinging up out of the way.
 *
 * Android recreates the game screen when the phone folds, so the state lives here.
 */
object FoldLid {
    private const val PREFERENCE = "foldLid"
    private const val LAST_SKIN = "lastSkinId"
    private const val LARGE_DISPLAY_DP = 600

    /** Whether the game was last seen on the large inner screen. Null before the first game. */
    private var wasOpen: Boolean? = null

    /** True while the console is closed by folding */
    var isClosed = false
        private set

    fun isWanted(activity: Activity) =
        PreferenceManager.getDefaultSharedPreferences(activity).getBoolean(PREFERENCE, true)

    fun setWanted(activity: Activity, wanted: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
            .putBoolean(PREFERENCE, wanted).apply()

    /** Remembers the skin in use, whose lid the cover screen shows when folded. */
    fun rememberSkin(activity: Activity, id: String) =
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
            .putString(LAST_SKIN, id).apply()

    private fun lastSkin(activity: Activity) =
        PreferenceManager.getDefaultSharedPreferences(activity)
            .getString(LAST_SKIN, Skin.LAVENDER_SLATE) ?: Skin.LAVENDER_SLATE

    /**
     * Call when the game screen was created, after setContentView.
     *
     * @param gameRunning True if a game was already running, so this is the screen being
     * recreated, for example because the phone was folded or unfolded.
     */
    fun onActivityCreated(activity: Activity, gameRunning: Boolean) {
        val open = activity.resources.configuration.smallestScreenWidthDp >= LARGE_DISPLAY_DP
        val previous = wasOpen
        wasOpen = open
        when {
            open && isClosed -> openLid(activity)
            // Still folded, but the screen was made again (for example after turning the phone)
            !open && isClosed -> closeLid(activity, animate = false)
            !open && gameRunning && previous == true && isWanted(activity) -> closeLid(activity)
        }
    }

    /** Called when the game ends, so the next game starts with the lid open. */
    fun reset() {
        if (isClosed) NativeLibrary.setShellClosed(false)
        isClosed = false
        wasOpen = null
        closedOrientation = null
    }

    /** The orientation the cover screen keeps while the console is closed, or null if open. */
    var closedOrientation: Int? = null
        private set

    private fun lockOrientation(activity: Activity) {
        if (closedOrientation == null) {
            val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display?.rotation ?: Surface.ROTATION_0
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay.rotation
            }
            closedOrientation = when (rotation) {
                Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                Surface.ROTATION_180 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
                Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
        closedOrientation?.let { activity.requestedOrientation = it }
    }

    private fun unlockOrientation(activity: Activity) {
        closedOrientation = null
        (activity as? EmulationActivity)?.applyOrientationSettings()
    }

    private fun frame(activity: Activity) = FrameLayout(activity).apply {
        setBackgroundColor(Color.BLACK)
        // The lid takes every touch, like a closed console
        isClickable = true
        isFocusable = true
    }

    private fun lid(activity: Activity, turn: Boolean) = CoverLid.LidView(activity).apply {
        allowTurn = turn
        picture = Skin.loadLid(activity, lastSkin(activity))
        cameraDistance = 12000 * resources.displayMetrics.density
    }

    private fun closeLid(activity: Activity, animate: Boolean = true) {
        isClosed = true
        NativeLibrary.setShellClosed(true)
        lockOrientation(activity)
        // A closed console doesn't keep its screen on
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val frame = frame(activity)
        activity.addContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
        val lid = lid(activity, turn = true)
        if (!animate) {
            frame.addView(lid, FrameLayout.LayoutParams(MATCH, MATCH))
            return
        }
        frame.post { closeLikeAConsole(activity, frame, lid) }
    }

    /**
     * The console closes the way a DS does: its lower half lies on the screen, and the lid,
     * with the cameras, folds down around the hinge onto it and shuts with a small click.
     */
    private fun closeLikeAConsole(activity: Activity, frame: FrameLayout, lid: CoverLid.LidView) {
        val w = frame.width
        val h = frame.height
        if (w == 0 || h == 0) {
            frame.addView(lid, FrameLayout.LayoutParams(MATCH, MATCH))
            return
        }
        // The lid is turned to fit a tall screen, which puts its hinge on the left
        val tall = w < h
        lowerHalf(activity)?.let { lower ->
            val turned = Bitmap.createBitmap(
                lower,
                0,
                0,
                lower.width,
                lower.height,
                Matrix().apply { postRotate(if (tall) -90f else 180f) },
                true
            )
            frame.addView(
                CoverLid.LidView(activity).apply {
                    allowTurn = false
                    picture = turned
                },
                FrameLayout.LayoutParams(MATCH, MATCH)
            )
        }
        frame.addView(lid, FrameLayout.LayoutParams(MATCH, MATCH))
        if (tall) {
            lid.pivotX = 0f
            lid.pivotY = h / 2f
            lid.rotationY = -88f
        } else {
            lid.pivotX = w / 2f
            lid.pivotY = h.toFloat()
            lid.rotationX = -88f
        }
        lid.alpha = 0f
        lid.animate()
            .rotationY(0f)
            .rotationX(0f)
            .alpha(1f)
            .setDuration(620)
            // Wait for the cover screen to turn on, so the fold can be seen
            .setStartDelay(450)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .withEndAction {
                haptic(lid)
                // Only the lid is seen now
                while (frame.childCount > 1) frame.removeViewAt(0)
            }
            .start()
    }

    /** The lower half of the console, with the controls, at the skin's own size. */
    private fun lowerHalf(activity: Activity): Bitmap? {
        val skin = Skin.openAtOwnSize(activity, lastSkin(activity)) ?: return null
        val inside = skin.loadBackground(activity) ?: return null
        val hinge = ((skin.topScreen.y + skin.topScreen.height + skin.bottomScreen.y) / 2)
            .coerceIn(inside.height / 4, inside.height * 3 / 4)
        return Bitmap.createBitmap(inside, 0, hinge, inside.width, inside.height - hinge)
    }

    private fun openLid(activity: Activity) {
        isClosed = false
        NativeLibrary.setShellClosed(false)
        unlockOrientation(activity)
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }
        activity.addContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
        frame.post {
            val skin = Skin.open(activity, lastSkin(activity), frame.width, frame.height)
            val inside = skin?.loadBackground(activity)
            if (skin == null || inside == null) {
                frame.animate().alpha(0f).setDuration(300).withEndAction { remove(frame) }.start()
                return@post
            }
            openLikeAConsole(activity, frame, skin, inside)
        }
    }

    /**
     * The console opens the way a DS does: the lid lies folded over the lower half, swings up
     * around the hinge, and turns into the upper half with its screens. Then the game fades in.
     */
    private fun openLikeAConsole(
        activity: Activity,
        frame: FrameLayout,
        skin: Skin,
        inside: Bitmap
    ) {
        val w = frame.width
        val h = frame.height
        val hinge = ((skin.topScreen.y + skin.topScreen.height + skin.bottomScreen.y) / 2f)
            .roundToInt()
            .coerceIn(h / 4, h * 3 / 4)
        val upperHeight = hinge
        val lowerHeight = h - hinge
        val scaled = Bitmap.createScaledBitmap(inside, w, h, true)
        val upper = Bitmap.createBitmap(scaled, 0, 0, w, upperHeight)
        val lower = Bitmap.createBitmap(scaled, 0, hinge, w, lowerHeight)
        val depth = 12000 * activity.resources.displayMetrics.density

        // The lower half, uncovered as the lid lifts
        frame.addView(
            ImageView(activity).apply { setImageBitmap(lower) },
            FrameLayout.LayoutParams(w, lowerHeight).apply { topMargin = hinge }
        )
        // The lid, lying over the lower half with its hinge at the top
        val lid = CoverLid.LidView(activity).apply {
            allowTurn = false
            picture = Skin.loadLid(activity, lastSkin(activity))
            cameraDistance = depth
        }
        frame.addView(
            lid,
            FrameLayout.LayoutParams(w, upperHeight.coerceAtMost(lowerHeight)).apply {
                topMargin = hinge
            }
        )
        // The upper half, which the lid becomes once it has passed upright
        val top = ImageView(activity).apply {
            setImageBitmap(upper)
            cameraDistance = depth
            rotationX = -90f
            visibility = View.INVISIBLE
        }
        frame.addView(top, FrameLayout.LayoutParams(w, upperHeight))

        lid.post {
            lid.pivotX = w / 2f
            lid.pivotY = 0f
            top.pivotX = w / 2f
            top.pivotY = upperHeight.toFloat()
            haptic(lid)
            lid.animate()
                .rotationX(90f)
                .setDuration(260)
                .setStartDelay(80)
                .setInterpolator(AccelerateInterpolator(1.2f))
                .withEndAction {
                    lid.visibility = View.INVISIBLE
                    top.visibility = View.VISIBLE
                    top.animate()
                        .rotationX(0f)
                        .setDuration(380)
                        .setInterpolator(OvershootInterpolator(0.6f))
                        .withEndAction {
                            // The screens light up: the game shows through
                            frame.animate()
                                .alpha(0f)
                                .setDuration(320)
                                .withEndAction { remove(frame) }
                                .start()
                        }
                        .start()
                }
                .start()
        }
    }

    private fun remove(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun haptic(view: View) {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
        )
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
}
