// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaInfo
import androidx.window.area.WindowAreaPresentationSessionCallback
import androidx.window.area.WindowAreaSessionPresenter
import androidx.window.core.ExperimentalWindowApi
import kotlinx.coroutines.launch
import org.citra.citra_emu.utils.Log

/**
 * Shows the closed lid of the console on the cover screen of an unfolded foldable, using Android's
 * dual screen mode. Phones that don't offer the mode to apps simply report [isSupported] false.
 */
@OptIn(ExperimentalWindowApi::class)
class CoverLid(private val activity: AppCompatActivity) : WindowAreaPresentationSessionCallback {
    private val controller: WindowAreaController? = try {
        WindowAreaController.getOrCreate()
    } catch (e: Throwable) {
        Log.error("[CoverLid] Not available: ${e.message}")
        null
    }
    private var area: WindowAreaInfo? = null
    private var session: WindowAreaSessionPresenter? = null
    private var picture: Bitmap? = null
    private var pictureId: String? = null
    private var lidView: LidView? = null
    private var starting = false
    private var retries = 0
    private val retry = Runnable { update() }

    init {
        controller?.let { controller ->
            activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    controller.windowAreaInfos.collect { infos ->
                        area = infos.firstOrNull {
                            it.type == WindowAreaInfo.Type.TYPE_REAR_FACING
                        }
                        // While the lid is showing, these updates only report that it is.
                        if (session == null) update()
                    }
                }
            }
        }
    }

    private val status
        get() = area?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)
            ?.status

    val isShowing get() = session != null

    /** False if this phone never lets apps draw on its other screen. */
    val isSupported
        get() = controller != null && area != null &&
            status != WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNSUPPORTED

    /** Shows the lid of this skin, or removes the lid if the id is null. */
    fun show(skinId: String?) {
        if (skinId != pictureId) {
            pictureId = skinId
            picture = skinId?.let { Skin.loadLid(activity, it) }
        }
        retries = 0
        update()
    }

    private fun update() {
        val lid = picture
        val current = session
        Log.info(
            "[CoverLid] update lid=${lid != null} session=${current != null} " +
                "area=${area != null} status=$status starting=$starting retries=$retries"
        )
        if (lid == null) {
            current?.close()
            return
        }
        if (current != null) {
            // Only touch the cover screen when the picture really changed
            lidView?.let { if (it.picture !== lid) it.show(lid) }
            return
        }
        val info = area
        if (info == null ||
            status != WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE
        ) {
            // Right after unfolding, the cover screen takes a moment to become available
            if (retries < 40) {
                retries++
                activity.window.decorView.removeCallbacks(retry)
                activity.window.decorView.postDelayed(retry, 500)
            }
            return
        }
        if (starting) return
        starting = true
        try {
            controller?.presentContentOnWindowArea(
                info.token,
                activity,
                ContextCompat.getMainExecutor(activity),
                this
            )
        } catch (e: RuntimeException) {
            starting = false
            Log.error("[CoverLid] Can't start: ${e.message}")
        }
    }

    /** Ends the lid when this game screen goes away. */
    fun release() {
        activity.window.decorView.removeCallbacks(retry)
        retries = Int.MAX_VALUE
        session?.close()
        session = null
        lidView = null
    }

    private fun LidView.show(lid: Bitmap) {
        picture = lid
    }

    private fun view(session: WindowAreaSessionPresenter, lid: Bitmap) =
        LidView(session.context).apply {
            show(lid)
            // The cover screen faces away while the phone is held upside down to play
            upsideDown = true
            isFocusable = false
            // A still picture: ask for the slowest refresh, so the cover screen costs little
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_LOW
            }
            lidView = this
        }

    /** Fills the screen with the lid, turned to match the way the screen is held. */
    class LidView(context: android.content.Context) : View(context) {
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        private val matrix = android.graphics.Matrix()

        /** Turns the picture by a quarter if the screen is the other shape than the picture. */
        var allowTurn = true

        /** Turns the picture over, for a screen that is upside down to the way it is held */
        var upsideDown = false

        var picture: Bitmap? = null
            set(value) {
                field = value
                invalidate()
            }

        override fun onDraw(canvas: android.graphics.Canvas) {
            canvas.drawColor(Color.BLACK)
            val lid = picture ?: return
            val turn = allowTurn && (width > height) != (lid.width > lid.height)
            val w = if (turn) lid.height else lid.width
            val h = if (turn) lid.width else lid.height
            val scale = maxOf(width / w.toFloat(), height / h.toFloat())
            matrix.reset()
            matrix.postTranslate(-lid.width / 2f, -lid.height / 2f)
            if (turn) matrix.postRotate(90f)
            if (upsideDown) matrix.postRotate(180f)
            matrix.postScale(scale, scale)
            matrix.postTranslate(width / 2f, height / 2f)
            canvas.drawBitmap(lid, matrix, paint)
        }
    }

    override fun onSessionStarted(session: WindowAreaSessionPresenter) {
        Log.info("[CoverLid] session started")
        starting = false
        this.session = session
        val lid = picture
        if (lid == null) session.close() else session.setContentView(view(session, lid))

    }

    override fun onSessionEnded(t: Throwable?) {
        starting = false
        session = null
        lidView = null
        t?.let { Log.error("[CoverLid] Ended: ${it.message}") }
    }

    override fun onContainerVisibilityChanged(isVisible: Boolean) {}

    companion object {
        const val PREFERENCE = "coverLid"

        fun isWanted(activity: AppCompatActivity) =
            PreferenceManager.getDefaultSharedPreferences(activity).getBoolean(PREFERENCE, false)

        fun setWanted(activity: AppCompatActivity, wanted: Boolean) =
            PreferenceManager.getDefaultSharedPreferences(activity).edit()
                .putBoolean(PREFERENCE, wanted).apply()
    }
}
