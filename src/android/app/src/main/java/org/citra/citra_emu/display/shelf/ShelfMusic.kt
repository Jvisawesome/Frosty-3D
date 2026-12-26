// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import org.citra.citra_emu.R
import org.citra.citra_emu.utils.Log

/**
 * The menu's music: the opening theme once per app start, then the calm loop for as long as the menu
 * is there. Decoded and played as one unbroken stream, so the loop has no gap. Main thread only.
 */
object ShelfMusic {
    private const val RATE = 48000
    private const val FRAME_BYTES = 4

    /** The loop's exact length; the decoder may add a few samples */
    private const val LOOP_FRAMES = 4507826

    /** The opening ends on the loop's first eight seconds, so the loop is entered after them */
    private const val LOOP_ENTRY = 8 * RATE
    private const val OPENING_FRAMES = 4992000

    /** The bouncy tune; it has no opening, its first bars are one */
    private const val BOUNCY_FRAMES = 3229091

    private val main = Handler(Looper.getMainLooper())
    private var player: Player? = null
    private var openingPlayed = false

    /** The menu has been shown, so coming back to the app may start the music again */
    private var wanted = false
    private var fade: ValueAnimator? = null
    private var level = 0f

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    /** The menu is on screen */
    fun enter(context: Context) {
        wanted = true
        resume(context)
    }

    /** The plain list is in use */
    fun leave() {
        wanted = false
        stop(400)
    }

    fun resume(context: Context) {
        main.removeCallbacks(pauseTask)
        retry?.let { main.removeCallbacks(it) }
        start(context.applicationContext, 6)
    }

    private val pauseTask = Runnable { stop(350) }
    private var retry: Runnable? = null

    private fun start(context: Context, tries: Int) {
        val prefs = ShelfPrefs(context)
        if (!wanted || !prefs.music) return
        // another tune was chosen
        if (player != null && player?.bouncy != prefs.bouncy) stop(350)
        if (player == null) {
            // Something else is playing. If it is the game that was just left, it ends in a moment;
            // if it is the user's own music, leave it be.
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio?.isMusicActive == true) {
                if (tries > 0) {
                    retry = Runnable { start(context, tries - 1) }
                        .also { main.postDelayed(it, 500) }
                }
                return
            }
            val bouncy = prefs.bouncy
            val opening = prefs.opening && !openingPlayed && !bouncy
            openingPlayed = true
            level = 0f
            player = Player(context, opening, bouncy).apply { start() }
        }
        fadeTo(prefs.volume, 900)
    }

    /** The app has gone away; not at once, since turning the phone also does this for a moment */
    fun pause() {
        retry?.let { main.removeCallbacks(it) }
        main.postDelayed(pauseTask, 500)
    }

    /** Fades out for the game that is starting */
    fun fadeForGame() = stop(700)

    fun setVolume(volume: Float) {
        fade?.cancel()
        level = volume
        player?.setGain(volume)
    }

    fun stop(millis: Long) {
        val stopping = player ?: return
        player = null
        fade?.cancel()
        val from = level
        level = 0f
        ValueAnimator.ofFloat(from, 0f).apply {
            duration = millis
            addUpdateListener { stopping.setGain(it.animatedValue as Float) }
            start()
        }
        main.postDelayed({ stopping.quit() }, millis + 60)
    }

    private fun fadeTo(volume: Float, millis: Long) {
        fade?.cancel()
        fade = ValueAnimator.ofFloat(level, volume).apply {
            duration = millis
            addUpdateListener {
                level = it.animatedValue as Float
                player?.setGain(level)
            }
            start()
        }
    }

    private class Player(
        private val context: Context,
        private val opening: Boolean,
        val bouncy: Boolean
    ) : Thread("ShelfMusic") {
        @Volatile private var running = true

        @Volatile private var gain = 0f
        private val lock = Any()
        private var track: AudioTrack? = null

        fun setGain(value: Float) {
            // hearing is not linear: square it so the slider feels even
            gain = value * value
            synchronized(lock) { track?.setVolume(gain) }
        }

        fun quit() {
            running = false
            synchronized(lock) {
                try {
                    track?.pause()
                    track?.flush()
                } catch (_: IllegalStateException) {
                }
            }
        }

        override fun run() {
            try {
                val least = AudioTrack.getMinBufferSize(
                    RATE,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val output = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(least, RATE * FRAME_BYTES * 3 / 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                synchronized(lock) { track = output }
                output.setVolume(gain)
                output.play()
                var skip = 0
                if (opening) {
                    decode(R.raw.shelf_opening, 0, OPENING_FRAMES, once = true)
                    skip = LOOP_ENTRY
                }
                if (!running) return
                if (bouncy) {
                    decode(R.raw.shelf_bouncy, 0, BOUNCY_FRAMES, once = false)
                } else {
                    decode(R.raw.shelf_menu, skip, LOOP_FRAMES, once = false)
                }
            } catch (e: Exception) {
                Log.error("[ShelfMusic] ${e.message}")
            } finally {
                synchronized(lock) {
                    track?.release()
                    track = null
                }
            }
        }

        /** Plays the file once, or round and round; @param skip frames left out the first time */
        private fun decode(resource: Int, skip: Int, frames: Int, once: Boolean) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                context.resources.openRawResourceFd(resource).use {
                    extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
                extractor.selectTrack(0)
                val format = extractor.getTrackFormat(0)
                codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var fed = false
                var frame = 0
                var from = skip
                while (running) {
                    if (!fed) {
                        val i = codec.dequeueInputBuffer(5000)
                        if (i >= 0) {
                            val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    i,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                fed = true
                            } else {
                                codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 5000)
                    if (o < 0) continue
                    val count = info.size / FRAME_BYTES
                    // the part of this buffer that lies between the entry point and the end
                    val start = (from - frame).coerceIn(0, count)
                    val end = (frames - frame).coerceIn(start, count)
                    if (end > start) {
                        val data = codec.getOutputBuffer(o)!!
                        data.position(info.offset + start * FRAME_BYTES)
                        data.limit(info.offset + end * FRAME_BYTES)
                        while (running && data.hasRemaining()) {
                            // never waiting inside the track, so quitting can't get stuck there
                            val wrote = track?.write(
                                data,
                                data.remaining(),
                                AudioTrack.WRITE_NON_BLOCKING
                            ) ?: -1
                            if (wrote < 0) running = false
                            if (wrote == 0) sleep(20)
                        }
                    }
                    frame += count
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        if (once) return
                        codec.flush()
                        extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        fed = false
                        frame = 0
                        from = 0
                    }
                }
            } finally {
                try {
                    codec?.stop()
                } catch (_: IllegalStateException) {
                }
                codec?.release()
                extractor.release()
            }
        }
    }

    // --- the small sounds ---------------------------------------------------------------
    private var pool: SoundPool? = null
    private var select = 0
    private var play = 0
    private var pop = 0
    private var plink = 0

    fun prepareSounds(context: Context) {
        if (pool != null) return
        pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attributes).build().also {
            select = it.load(context.applicationContext, R.raw.shelf_select, 1)
            play = it.load(context.applicationContext, R.raw.shelf_play, 1)
            pop = it.load(context.applicationContext, R.raw.shelf_pop, 1)
            plink = it.load(context.applicationContext, R.raw.shelf_plink, 1)
        }
    }

    fun soundSelect(context: Context) = sound(context, select, pop, .35f)

    fun soundPlay(context: Context) = sound(context, play, plink, .55f)

    private fun sound(context: Context, glass: Int, cream: Int, volume: Float) {
        val prefs = ShelfPrefs(context)
        val id = if (prefs.cream) cream else glass
        if (prefs.sounds) pool?.play(id, volume, volume, 1, 0, 1f)
    }
}
