// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.preference.PreferenceManager
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.activities.EmulationActivity

/**
 * Folding the phone closes the console: the cover screen shows the lid and the game goes to
 * sleep like on a 3DS. Unfolding opens it again, with the lid swinging up out of the way.
 *
 * Android recreates the game screen when the phone folds, so the state lives here.
 */
@SuppressLint("StaticFieldLeak") // let go when the next game screen appears or the game ends
object FoldLid {
    private const val PREFERENCE = "foldLid"
    private const val LAST_SKIN = "lastSkinId"
    private const val LARGE_DISPLAY_DP = 600

    /** Whether the game was last seen on the large inner screen. Null before the first game. */
    private var wasOpen: Boolean? = null

    /** True while the console is closed by folding */
    var isClosed = false
        private set

    /** Asks the hinge for as long as one game screen lives */
    private var hingeWatch: HingeWatch? = null

    /** The lid on the current game screen */
    private var closedFrame: View? = null

    /** True from unfolding until the opening has been seen */
    private var opening = false

    /**
     * True after opening until folded again, so the console stays upright even if the phone
     * is turned
     */
    private var holdingUpright = false

    fun isWanted(activity: Activity) =
        PreferenceManager.getDefaultSharedPreferences(activity).getBoolean(PREFERENCE, true)

    fun setWanted(activity: Activity, wanted: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
            .putBoolean(PREFERENCE, wanted).apply()

    /** Remembers the skin in use, whose lid the cover screen shows when folded. */
    fun rememberSkin(activity: Activity, id: String) =
        PreferenceManager.getDefaultSharedPreferences(activity).edit()
            .putString(LAST_SKIN, id).apply()

    /** The skin last used in a game, for drawing its lid or console elsewhere */
    fun lastSkinId(activity: Activity) = lastSkin(activity)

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
        hingeWatch?.stop()
        hingeWatch = null
        closedFrame = null
        when {
            // Also when the screen was made again while opening, for example to turn it
            open && (isClosed || opening) -> openLid(activity)

            open && holdingUpright -> watchForUpright(activity)

            // Still folded, but the screen was made again (for example after turning the phone)
            !open && isClosed -> {
                closeLid(activity, animate = false)
                // With a TV the inner screen counts as small too, so only the hinge can tell
                askHinge(activity) { folded ->
                    if (folded || !isOnTv(activity)) return@askHinge false
                    wasOpen = true
                    openAtOnce(activity)
                    true
                }
            }

            !open && gameRunning && previous == true && isWanted(activity) ->
                closeIfFolded(activity)

            !open -> askHinge(activity) { folded ->
                wasOpen = !folded
                true
            }
        }
    }

    /**
     * The screen got small. That is not always from folding: while the phone is mirrored to a TV,
     * its picture has the TV's shape, which makes the inner screen small as well. The hinge knows.
     */
    private fun closeIfFolded(activity: Activity) {
        // Dark until it is clear, so that nothing flashes up before the lid
        val cover = frame(activity)
        activity.addContentView(cover, ViewGroup.LayoutParams(MATCH, MATCH))
        var known = false
        // Until then nothing has changed, also if the screen is made again meanwhile
        wasOpen = true
        fun decide(folded: Boolean) {
            if (known || activity.isDestroyed) return
            known = true
            wasOpen = !folded
            if (folded) closeLid(activity)
            remove(cover)
        }
        val asked = askHinge(activity) { folded ->
            decide(folded)
            true
        }
        if (!asked) {
            decide(!isOnTv(activity))
        } else {
            cover.postDelayed({ decide(!isOnTv(activity)) }, HINGE_PATIENCE)
        }
    }

    /**
     * Reports whether the phone is folded, now and whenever the hinge moves, until [onFolded]
     * returns true or the screen is made again. Returns false if there is no hinge to ask.
     */
    private fun askHinge(activity: Activity, onFolded: (Boolean) -> Boolean): Boolean {
        val watch = HingeWatch(activity) { angle ->
            if (onFolded(angle < OPEN_ANGLE)) {
                hingeWatch?.stop()
                hingeWatch = null
            }
        }
        if (!watch.isAvailable) return false
        hingeWatch = watch
        watch.start()
        return true
    }

    /** Whether the game has a TV, or another screen that isn't part of the phone */
    private fun isOnTv(activity: Activity) =
        (activity as? EmulationActivity)?.secondaryDisplayManager?.availableDisplays
            ?.isNotEmpty() == true

    /** Without the animation, which needs the inner screen in its own shape */
    private fun openAtOnce(activity: Activity) {
        isClosed = false
        closedOrientation = null
        NativeLibrary.setShellClosed(false)
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyOrientation(activity)
        closedFrame?.let { remove(it) }
        closedFrame = null
    }

    /** Called when the game ends, so the next game starts with the lid open. */
    fun reset() {
        if (isClosed) NativeLibrary.setShellClosed(false)
        isClosed = false
        opening = false
        stopWatching()
        hingeWatch?.stop()
        hingeWatch = null
        closedFrame = null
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

    /**
     * The orientation for the game screen, given the orientation [setting]: the cover screen's
     * while closed, and upright while opening, since the console opens upright. After opening,
     * the console stays upright too, unless a fixed orientation was chosen in the settings.
     */
    fun orientation(setting: Int): Int = closedOrientation
        ?: when {
            opening -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

            holdingUpright && setting == ActivityInfo.SCREEN_ORIENTATION_USER ->
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT

            else -> setting
        }

    private fun applyOrientation(activity: Activity) {
        val emulation = activity as? EmulationActivity
        if (emulation != null) {
            emulation.applyOrientationSettings()
        } else {
            activity.requestedOrientation =
                orientation(ActivityInfo.SCREEN_ORIENTATION_USER)
        }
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
        stopWatching()
        isClosed = true
        NativeLibrary.setShellClosed(true)
        lockOrientation(activity)
        // A closed console doesn't keep its screen on
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val frame = frame(activity)
        closedFrame = frame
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
        // The lid is turned to fit a tall screen, which puts its hinge on the right
        val tall = w < h
        val base = lowerHalf(activity)?.let { lower ->
            val turned = Bitmap.createBitmap(
                lower,
                0,
                0,
                lower.width,
                lower.height,
                Matrix().apply { postRotate(if (tall) 90f else 0f) },
                true
            )
            CoverLid.LidView(activity).apply {
                allowTurn = false
                picture = turned
                // Hidden until the lid starts to fold
                alpha = 0f
                frame.addView(this, FrameLayout.LayoutParams(MATCH, MATCH))
            }
        }
        frame.addView(lid, FrameLayout.LayoutParams(MATCH, MATCH))
        // The lid starts upright, its free edge toward the viewer
        // The hinge is along the top of the lid's picture: on the right once turned to fit
        if (tall) {
            lid.pivotX = w.toFloat()
            lid.pivotY = h / 2f
            lid.rotationY = 88f * towardViewer(lid, aroundX = false, w, h, freeAtEnd = false)
        } else {
            lid.pivotX = w / 2f
            lid.pivotY = 0f
            lid.rotationX = 88f * towardViewer(lid, aroundX = true, w, h, freeAtEnd = true)
        }
        lid.animate()
            .rotationY(0f)
            .rotationX(0f)
            .setDuration(620)
            // Wait for the cover screen to turn on, so the fold can be seen
            .setStartDelay(450)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .withStartAction { base?.animate()?.alpha(1f)?.setDuration(120)?.start() }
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
        opening = true
        closedOrientation = null
        NativeLibrary.setShellClosed(false)
        // Turn upright at once, without the screen spinning around
        activity.window.attributes = activity.window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
        }
        applyOrientation(activity)
        // The screen is about to be made again upright: open on that one
        if (activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            // Hide the sideways screen until then
            activity.addContentView(frame(activity), ViewGroup.LayoutParams(MATCH, MATCH))
            return
        }
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }
        activity.addContentView(frame, ViewGroup.LayoutParams(MATCH, MATCH))
        frame.post {
            val skin = Skin.open(activity, lastSkin(activity), frame.width, frame.height)
            val inside = skin?.loadBackground(activity)
            if (skin == null || inside == null) {
                opening = false
                watchForUpright(activity)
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
        // The lid's hinge is along the top of its picture, where it meets the lower half
        val lidPicture = Skin.loadLid(activity, lastSkin(activity))
        val lid = CoverLid.LidView(activity).apply {
            allowTurn = false
            picture = lidPicture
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
            visibility = View.INVISIBLE
        }
        frame.addView(top, FrameLayout.LayoutParams(w, upperHeight))

        lid.post {
            lid.pivotX = w / 2f
            lid.pivotY = 0f
            top.pivotX = w / 2f
            top.pivotY = upperHeight.toFloat()
            // Both swing with their free edge toward the viewer, the lid up and the upper half
            // down from upright
            val lidHeight = upperHeight.coerceAtMost(lowerHeight)
            val up = 90f * towardViewer(lid, aroundX = true, w, lidHeight, freeAtEnd = true)
            top.rotationX = 90f * towardViewer(top, aroundX = true, w, upperHeight)
            openWithHinge(frame) { swingOpen(lid, up, top, frame, activity) }
        }
    }

    /**
     * Follows the hinge while the phone opens: the console is blurred while the phone is barely
     * open and sharpens as it opens, then [swing] plays once it is open far enough. Without a
     * hinge sensor, the swing plays after a moment, once the inner screen is on.
     */
    private fun openWithHinge(frame: FrameLayout, swing: () -> Unit) {
        var swung = false
        var current = 0f
        var watch: HingeWatch? = null
        val maxBlur = OPEN_BLUR_DP * frame.resources.displayMetrics.density
        fun blur(amount: Float) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            frame.setRenderEffect(
                if (amount <= 0.01f) {
                    null
                } else {
                    val r = amount * maxBlur
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                }
            )
        }
        fun go() {
            if (swung) return
            swung = true
            watch?.stop()
            // Whatever blur is left clears as the lid lifts
            ValueAnimator.ofFloat(current, 0f).apply {
                duration = 260
                addUpdateListener { blur(it.animatedValue as Float) }
                start()
            }
            swing()
        }
        val hinge = HingeWatch(frame.context) { angle ->
            if (swung) return@HingeWatch
            val amount = ((OPEN_ANGLE - angle) / (OPEN_ANGLE - OPEN_BLUR_FROM)).coerceIn(0f, 1f)
            current = amount
            blur(amount)
            if (angle >= OPEN_ANGLE) go()
        }
        if (hinge.isAvailable) {
            watch = hinge
            hinge.start()
        }
        // Never wait long: some phones turn the inner screen on only once it is fully open
        frame.postDelayed({ go() }, if (hinge.isAvailable) 600L else 350L)
    }

    private fun swingOpen(
        lid: CoverLid.LidView,
        up: Float,
        top: ImageView,
        frame: FrameLayout,
        activity: Activity
    ) {
        run {
            lid.animate()
                .rotationX(up)
                .setDuration(300)
                .withStartAction { haptic(lid) }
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
                                .withEndAction {
                                    opening = false
                                    remove(frame)
                                    watchForUpright(activity)
                                }
                                .start()
                        }
                        .start()
                }
                .start()
        }
    }

    /**
     * Returns 1 if a positive rotation brings the view's free edge toward the viewer, else -1.
     * The free edge is the one away from the pivot: the far end when [freeAtEnd] (right or
     * bottom), otherwise the start (left or top).
     */
    private fun towardViewer(
        view: View,
        aroundX: Boolean,
        w: Int,
        h: Int,
        freeAtEnd: Boolean = !aroundX
    ): Float {
        val oldX = view.rotationX
        val oldY = view.rotationY
        if (aroundX) {
            view.rotationX = 30f
            view.rotationY = 0f
        } else {
            view.rotationY = 30f
            view.rotationX = 0f
        }
        val edge = if (aroundX) {
            val y = if (freeAtEnd) h.toFloat() else 0f
            floatArrayOf(0f, y, w.toFloat(), y)
        } else {
            val x = if (freeAtEnd) w.toFloat() else 0f
            floatArrayOf(x, 0f, x, h.toFloat())
        }
        val length = if (aroundX) w.toFloat() else h.toFloat()
        view.matrix.mapPoints(edge)
        view.rotationX = oldX
        view.rotationY = oldY
        val seen = hypot(edge[2] - edge[0], edge[3] - edge[1])
        // A nearer edge looks longer
        return if (seen > length) 1f else -1f
    }

    /** Keeps the console upright until the phone is folded again or the game ends. */
    private fun watchForUpright(activity: Activity) {
        holdingUpright = true
        applyOrientation(activity)
    }

    private fun stopWatching() {
        holdingUpright = false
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

    /** How long to wait for the hinge's first word, in milliseconds */
    private const val HINGE_PATIENCE = 400L

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    /** Once open this far, in degrees, the lid swings up */
    private const val OPEN_ANGLE = 60f

    /** Opened this little, the console is fully blurred */
    private const val OPEN_BLUR_FROM = 10f
    private const val OPEN_BLUR_DP = 22f
}
