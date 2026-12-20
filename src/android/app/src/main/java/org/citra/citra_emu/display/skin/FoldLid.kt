// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.preference.PreferenceManager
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
        frame.alpha = 0f
        lid.scaleX = 1.12f
        lid.scaleY = 1.12f
        lid.post {
            // The lid comes down and settles, with a small click when it shuts
            frame.animate().alpha(1f).setDuration(180).start()
            lid.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(420)
                .setInterpolator(DecelerateInterpolator(2f))
                .withEndAction { haptic(lid) }
                .start()
        }
    }

    private fun openLid(activity: Activity) {
        isClosed = false
        NativeLibrary.setShellClosed(false)
        val (frame, lid) = lidView(activity, turn = false)
        lid.post {
            // The lid swings up around its hinge at the bottom and away, showing the console
            lid.pivotX = lid.width / 2f
            lid.pivotY = lid.height.toFloat()
            haptic(lid)
            lid.animate()
                .rotationX(88f)
                .alpha(0f)
                .setStartDelay(120)
                .setDuration(520)
                .setInterpolator(AccelerateInterpolator(1.4f))
                .start()
            frame.animate()
                .alpha(0f)
                .setStartDelay(260)
                .setDuration(420)
                .withEndAction { (frame.parent as? ViewGroup)?.removeView(frame) }
                .start()
        }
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
