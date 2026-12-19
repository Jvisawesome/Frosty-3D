// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import org.citra.citra_emu.display.skin.SkinStore
import org.citra.citra_emu.utils.Log

/**
 * Stores the background pictures. Each surface size has its own picture, so that the inner and
 * the cover display of a foldable, and portrait and landscape, don't share one.
 */
object LayoutBackground {
    private const val DIRECTORY = "layout_backgrounds"
    private const val PREF_PENDING = "layoutBackgroundPendingSize"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainThread = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Runnable>()

    fun addListener(listener: Runnable) = listeners.add(listener)

    fun removeListener(listener: Runnable) = listeners.remove(listener)

    /** Call this from the main thread after the picture or the screen layout has changed. */
    fun notifyChanged() = listeners.forEach { it.run() }

    private fun file(context: Context, size: String) =
        File(File(context.filesDir, DIRECTORY).apply { mkdirs() }, size)

    private fun sizeName(width: Int, height: Int) = "${width}x$height"

    fun exists(context: Context, width: Int, height: Int) =
        SkinStore.selected(context, width, height) != null ||
            file(context, sizeName(width, height)).exists()

    /** Changes whenever a different picture is stored. 0 if there is none. */
    fun stamp(context: Context, width: Int, height: Int) =
        if (SkinStore.selected(context, width, height) != null) {
            // Different for every skin, so switching skins reloads the picture
            SKIN_STAMP - (SkinStore.selectedId(context, width, height)?.hashCode() ?: 0)
                .toLong().and(0x7fffffff)
        } else {
            file(context, sizeName(width, height)).lastModified()
        }

    /** Remembers which size the picture is for, because the picker can outlive this process. */
    fun prepareImport(context: Context, width: Int, height: Int) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(PREF_PENDING, sizeName(width, height))
            .apply()
    }

    fun importPicture(context: Context, uri: Uri, onResult: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        val size = PreferenceManager.getDefaultSharedPreferences(appContext)
            .getString(PREF_PENDING, null)
        if (size == null) {
            onResult(false)
            return
        }
        executor.execute {
            val target = file(appContext, size)
            val temporary = File(target.path + ".tmp")
            val success = try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("Can't open the picture")
                input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temporary.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IOException("Not a supported picture")
                }
                temporary.renameTo(target)
            } catch (e: Exception) {
                Log.error("[LayoutBackground] Import failed: ${e.message}")
                false
            }
            temporary.delete()
            mainThread.post {
                if (success) SkinStore.clear(appContext, size)
                notifyChanged()
                onResult(success)
            }
        }
    }

    /** Uses the built-in skin for this size, instead of the user's own picture. */
    fun useSkin(context: Context, width: Int, height: Int, id: String) {
        SkinStore.select(context, width, height, id)
        notifyChanged()
    }

    fun remove(context: Context, width: Int, height: Int) {
        SkinStore.clear(context, sizeName(width, height))
        file(context, sizeName(width, height)).delete()
        notifyChanged()
    }

    /** Decodes the picture for a surface size on a worker thread. */
    fun load(context: Context, width: Int, height: Int, onLoaded: (Bitmap?) -> Unit) {
        val appContext = context.applicationContext
        val skin = SkinStore.selected(appContext, width, height)
        val source = file(appContext, sizeName(width, height))
        executor.execute {
            val bitmap = when {
                skin != null -> skin.loadBackground(appContext)
                source.exists() -> decode(source, width, height)
                else -> null
            }
            mainThread.post { onLoaded(bitmap) }
        }
    }

    private fun decode(source: File, width: Int, height: Int): Bitmap? = try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= width &&
            options.outHeight / (sample * 2) >= height
        ) {
            sample *= 2
        }
        // Never keep anything much larger than the display in memory
        while (options.outWidth.toLong() / sample * (options.outHeight / sample) > MAX_PIXELS) {
            sample *= 2
        }
        BitmapFactory.decodeFile(
            source.path,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    } catch (e: OutOfMemoryError) {
        Log.error("[LayoutBackground] The picture is too large")
        null
    }

    private const val SKIN_STAMP = -2L
    private const val MAX_PIXELS = 16_000_000L
}
