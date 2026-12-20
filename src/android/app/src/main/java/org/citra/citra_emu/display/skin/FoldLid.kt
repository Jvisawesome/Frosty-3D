// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.HapticFeedbackConstants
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
    }

    private fun lidView(activity: Activity, turn: Boolean): Pair<FrameLayout, CoverLid.LidView> {
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            // The lid takes every touch, like a closed console
            isClickable = true
            isFocusable = true
        }
        val lid = CoverLid.LidView(activity).apply {
            allowTurn = turn
            picture = Skin.loadLid(activity, lastSkin(activity))
            cameraDistance = 12000 * resources.displayMetrics.density
        }
        frame.addView(lid, FrameLayout.LayoutParams(MATCH, MATCH))
        activity.addContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
        return frame to lid
    }

    private fun closeLid(activity: Activity, animate: Boolean = true) {
        isClosed = true
        NativeLibrary.setShellClosed(true)
        // A closed console doesn't keep its screen on
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val (frame, lid) = lidView(activity, turn = true)
        if (!animate) return
        lid.rotationY = -85f
        lid.post {
            // The lid swings shut around its hinge, which is at the side when the lid is turned
            // to fit the cover screen, and shuts with a small click
            val turned = lid.width < lid.height
            if (turned) {
                lid.pivotX = 0f
                lid.pivotY = lid.height / 2f
            } else {
                lid.rotationY = 0f
                lid.rotationX = 85f
                lid.pivotX = lid.width / 2f
                lid.pivotY = lid.height.toFloat()
            }
            lid.animate()
                .rotationY(0f)
                .rotationX(0f)
                .setDuration(460)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .withEndAction { haptic(lid) }
                .start()
        }
    }

    private fun openLid(activity: Activity) {
        isClosed = false
        NativeLibrary.setShellClosed(false)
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
