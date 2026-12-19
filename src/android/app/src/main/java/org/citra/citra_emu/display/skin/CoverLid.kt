// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.graphics.Bitmap
import android.graphics.Color
import android.widget.ImageView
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
    private var starting = false

    init {
        controller?.let { controller ->
            activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    controller.windowAreaInfos.collect { infos ->
                        area = infos.firstOrNull {
                            it.type == WindowAreaInfo.Type.TYPE_REAR_FACING
                        }
                        update()
                    }
                }
            }
        }
    }

    private val status
        get() = area?.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA)
            ?.status

    /** False if this phone never lets apps draw on its other screen. */
    val isSupported
        get() = controller != null && area != null &&
            status != WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNSUPPORTED

    /** Shows this picture as the lid, or removes the lid if it is null. */
    fun show(lid: Bitmap?) {
        picture = lid
        update()
    }

    private fun update() {
        val lid = picture
        val current = session
        if (lid == null) {
            current?.close()
            return
        }
        if (current != null) {
            current.setContentView(view(current, lid))
            return
        }
        val info = area ?: return
        if (starting || status != WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE) return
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

    private fun view(session: WindowAreaSessionPresenter, lid: Bitmap) =
        ImageView(session.context).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(lid)
            keepScreenOn = true
        }

    override fun onSessionStarted(session: WindowAreaSessionPresenter) {
        starting = false
        this.session = session
        val lid = picture
        if (lid == null) session.close() else session.setContentView(view(session, lid))
    }

    override fun onSessionEnded(t: Throwable?) {
        starting = false
        session = null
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
