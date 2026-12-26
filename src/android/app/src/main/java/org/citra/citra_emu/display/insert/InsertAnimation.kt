// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.insert

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.ImageView
import androidx.preference.PreferenceManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin
import org.citra.citra_emu.R
import org.citra.citra_emu.display.insert.InsertMeshes.XW
import org.citra.citra_emu.display.insert.InsertMeshes.YB
import org.citra.citra_emu.display.insert.InsertMeshes.ZD
import org.citra.citra_emu.display.skin.FoldLid
import org.citra.citra_emu.display.skin.Skin
import org.citra.citra_emu.display.skin.SkinStore
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.Log

/**
 * Starting a game: the game's card is shown, turned over and pushed into the front of a closed
 * New 3DS XL in the colours of the skin in use, which then opens and becomes the game screen.
 * Drawn with OpenGL over the game, which starts underneath. A tap skips it.
 */
@SuppressLint("ViewConstructor")
class InsertAnimation private constructor(
    private val activity: Activity,
    private val game: Game,
    @Volatile private var still: ImageView?,
    private val onDone: () -> Unit
) : GLSurfaceView(activity),
    GLSurfaceView.Renderer {

    companion object {
        private const val PREFERENCE = "insertAnimation"

        fun isWanted(activity: Activity) =
            PreferenceManager.getDefaultSharedPreferences(activity).getBoolean(PREFERENCE, true)

        fun setWanted(activity: Activity, wanted: Boolean) =
            PreferenceManager.getDefaultSharedPreferences(activity).edit()
                .putBoolean(PREFERENCE, wanted).apply()

        /** Plays the animation over [activity]'s content; [onDone] runs on the main thread after. */
        fun show(activity: Activity, game: Game, onDone: () -> Unit): Boolean = try {
            val full = ViewGroup.LayoutParams.MATCH_PARENT
            // the menu's last picture stays until the first frame here, which continues it
            val still = CardHandoff.take()?.let { picture ->
                ImageView(activity).apply {
                    setImageBitmap(picture)
                    scaleType = ImageView.ScaleType.FIT_XY
                    activity.addContentView(this, ViewGroup.LayoutParams(full, full))
                }
            }
            val view = InsertAnimation(activity, game, still, onDone)
            activity.addContentView(view, ViewGroup.LayoutParams(full, full))
            true
        } catch (e: Exception) {
            Log.error("[InsertAnimation] Can't start: ${e.message}")
            false
        }

        // the timeline, in seconds
        private const val PUSH = InsertPath.PUSH
        private const val CLICK = InsertPath.CLICK
        private const val ORB0 = InsertPath.ORB0
        private const val OPEN0 = 3.8f
        private const val OPEN1 = 5.1f
        private const val FADE0 = 5.2f
        private const val MORPH = .7f
        private const val OUT = .35f
        private const val END = FADE0 + MORPH + OUT
    }

    // --- loaded off the GL thread -----------------------------------------------------------
    private class Scene(
        val lid: Bitmap,
        val top: Bitmap?,
        val bottom: Bitmap?,
        val shell: FloatArray,
        /** Where the skin's halves are on the screen at the end, in pixels from the top-left */
        val topRect: FloatArray?,
        val bottomRect: FloatArray?
    )

    @Volatile private var scene: Scene? = null

    @Volatile private var label: Bitmap? = null

    @Volatile private var labelTried = false

    @Volatile private var labelChanged = false
    private var start = 0L
    private var started = false
    private var skipTo = -1f
    private var finished = false

    private val sounds = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val cues = listOf(
        1.3f to sounds.load(activity, R.raw.insert_whoosh, 1),
        2.62f to sounds.load(activity, R.raw.insert_slide, 1),
        CLICK to sounds.load(activity, R.raw.insert_click, 1),
        3.35f to sounds.load(activity, R.raw.insert_chime, 1),
        3.82f to sounds.load(activity, R.raw.lid_open, 1),
        5.08f to sounds.load(activity, R.raw.lid_settle, 1),
        FADE0 to sounds.load(activity, R.raw.game_start, 1)
    )
    private var nextCue = 0

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(this)
        renderMode = RENDERMODE_CONTINUOUSLY
        isClickable = true
        // the drawn label right away; the real card's label replaces it when it arrives
        label = try {
            CardArt.fallback(game)
        } catch (e: Exception) {
            Log.error("[InsertAnimation] No drawn label: ${e.message}")
            null
        }
        thread(name = "CardArt") {
            val real = try {
                CardArt.load(activity, game)
            } catch (e: Exception) {
                null
            }
            if (real != null) {
                label = real
                labelChanged = true
            } else {
                // say why, so a missing picture can be tracked down
                val why = CardArt.lastProblem
                activity.runOnUiThread {
                    android.widget.Toast.makeText(
                        activity,
                        "Card art: $why",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
            labelTried = true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && started) skipTo = FADE0 + MORPH
        return true
    }

    // --- GL state -------------------------------------------------------------------------
    private var width = 1
    private var height = 1
    private var prog3d = 0
    private var prog2d = 0
    private lateinit var console: InsertMeshes.Console
    private lateinit var card: InsertMeshes.Mesh
    private lateinit var cardLabel: InsertMeshes.Mesh
    private lateinit var cardContacts: InsertMeshes.Mesh
    private lateinit var light: InsertMeshes.Mesh
    private var texLid = 0
    private var texTop = 0
    private var texBottom = 0
    private var texFront = 0
    private var texContacts = 0
    private var texLabel = 0
    private var quadBuffer = ByteBuffer.allocateDirect(
        4 * 4 * 6
    ).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        prog3d = program(VERTEX_3D, FRAGMENT_3D)
        prog2d = program(VERTEX_2D, FRAGMENT_2D)
        console = InsertMeshes.Console()
        card = InsertMeshes.loadCard(activity)
        cardLabel = InsertMeshes.cardLabel()
        cardContacts = InsertMeshes.cardContacts()
        light = InsertMeshes.disc(-(XW - 40f), -5.4f, ZD + .1f, 1.1f)
        texContacts = texture(InsertTextures.contacts())
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w
        height = h
        GLES30.glViewport(0, 0, w, h)
        val picture = (still?.drawable as? BitmapDrawable)?.bitmap
        if (picture != null) {
            // the game turned the screen: start from the beginning instead
            handedOver = picture.width == w && picture.height == h
            if (!handedOver) dropStill(0)
        }
        if (scene == null) thread(name = "InsertScene") { scene = loadScene(w, h) }
    }

    /** True if the card comes from the menu, already in full view */
    private var handedOver = false

    private fun dropStill(delay: Long) {
        val view = still ?: return
        still = null
        postDelayed({ (view.parent as? ViewGroup)?.removeView(view) }, delay)
    }

    /** The skin in use for this screen size, its lid, and its two halves with the screens dark */
    private fun loadScene(w: Int, h: Int): Scene? = try {
        val selected = SkinStore.selectedId(activity, w, h)
        val id = selected ?: FoldLid.lastSkinId(activity)
        val lid = Skin.loadLid(activity, id) ?: Skin.loadLid(activity, Skin.LAVENDER_SLATE)!!
        val own = Skin.openAtOwnSize(activity, id)
        val bg = own?.loadBackground(activity)
        var top: Bitmap? = null
        var bottom: Bitmap? = null
        var topRect: FloatArray? = null
        var bottomRect: FloatArray? = null
        if (own != null && bg != null) {
            val dark = bg.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(dark)
            val black = Paint().apply { color = Color.BLACK }
            for (s in listOf(own.topScreen, own.bottomScreen)) {
                c.drawRect(
                    s.x.toFloat(),
                    s.y.toFloat(),
                    (s.x + s.width).toFloat(),
                    (s.y + s.height).toFloat(),
                    black
                )
            }
            val hinge = ((own.topScreen.y + own.topScreen.height + own.bottomScreen.y) / 2)
                .coerceIn(dark.height / 4, dark.height * 3 / 4)
            top = Bitmap.createBitmap(dark, 0, 0, dark.width, hinge)
            bottom = Bitmap.createBitmap(dark, 0, hinge, dark.width, dark.height - hinge)
            if (selected != null) {
                // the skin fills the game's screen, so its halves end up across the whole view
                val hy = h * hinge.toFloat() / dark.height
                topRect = floatArrayOf(0f, 0f, w.toFloat(), hy)
                bottomRect = floatArrayOf(0f, hy, w.toFloat(), h.toFloat())
            }
        }
        Scene(lid, top, bottom, shellColor(lid), topRect, bottomRect)
    } catch (e: Exception) {
        Log.error("[InsertAnimation] No scene: ${e.message}")
        null
    }

    /** The plastic colour of the lid picture, from its middle */
    private fun shellColor(lid: Bitmap): FloatArray {
        val small = Bitmap.createScaledBitmap(lid, 16, 10, true)
        var r = 0f
        var g = 0f
        var b = 0f
        var n = 0
        for (y in 3..6) {
            for (x in 2..13) {
                val p = small.getPixel(x, y)
                r += Color.red(p)
                g += Color.green(p)
                b += Color.blue(p)
                n++
            }
        }
        return floatArrayOf(r / n / 255f, g / n / 255f, b / n / 255f)
    }

    // --- the frame ------------------------------------------------------------------------
    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (finished) return
        val s = scene
        if (s == null) {
            if (still == null) drawBackground(floatArrayOf(.1f, .1f, .1f), 0f, 1f, null)
            return
        }
        if (!started) {
            // give the card picture a moment to arrive
            if (start == 0L) start = SystemClock.uptimeMillis()
            if (!labelTried && SystemClock.uptimeMillis() - start < 3000) {
                if (still == null) drawBackground(s.shell, 0f, 1f, null)
                return
            }
            setUp(s)
            started = true
            start = SystemClock.uptimeMillis()
            if (handedOver) start -= (InsertPath.HANDOFF * 1000).toLong()
            dropStill(250)
        }
        if (texLabel == 0 || labelChanged) {
            labelChanged = false
            label?.let {
                if (texLabel != 0) GLES30.glDeleteTextures(1, intArrayOf(texLabel), 0)
                texLabel = texture(it)
            }
        }
        var t = (SystemClock.uptimeMillis() - start) / 1000f
        if (skipTo > 0 && t < skipTo) {
            start -= ((skipTo - t) * 1000).toLong()
            t = skipTo
            nextCue = cues.size
        }
        while (nextCue < cues.size && t >= cues[nextCue].first) {
            sounds.play(cues[nextCue].second, .9f, .9f, 1, 0, 1f)
            nextCue++
        }
        if (t >= END) {
            finish()
            return
        }
        drawScene(s, t)
    }

    private fun setUp(s: Scene) {
        texLid = texture(s.lid)
        s.top?.let { texTop = texture(it) }
        s.bottom?.let { texBottom = texture(it) }
        texFront = texture(InsertTextures.front(s.shell))
    }

    private fun finish() {
        if (finished) return
        finished = true
        post {
            sounds.release()
            dropStill(0)
            (parent as? ViewGroup)?.removeView(this)
            onDone()
        }
    }

    // --- motion -------------------------------------------------------------------------------
    private fun lidAngle(t: Float) =
        Math.toRadians(172.0).toFloat() * eio((t - OPEN0) / (OPEN1 - OPEN0))

    /** Turns the lid about the hinge along the back edge (y = 0, z = -ZD) */
    private fun lidModel(ang: Float): FloatArray {
        val c = cos(ang)
        val s = sin(ang)
        // y' = y c + z s, z' = -y s + z c, about the hinge
        val m = identity()
        m[5] = c
        m[6] = -s
        m[9] = s
        m[10] = c
        // translate: p' = R (p - h) + h, h = (0, 0, -ZD)
        val hz = -ZD
        m[13] = -(s * hz) // y offset: -(c*0 + s*hz) + 0
        m[14] = -(c * hz) + hz // z offset
        return m
    }

    // --- drawing --------------------------------------------------------------------------
    private fun drawScene(s: Scene, t: Float) {
        val cam = InsertPath.camera(t, width, height)
        val vp = InsertPath.viewProj(cam, width, height)
        val shell = s.shell
        // the console comes up out of the dark; a card from the menu is there from the start
        val fadeIn = if (handedOver) ease((t - InsertPath.HANDOFF) / .5f) else ease(t / .35f)
        val morph = eio((t - FADE0) / MORPH)
        val out = 1f - ease((t - FADE0 - MORPH) / OUT)
        val alpha = out

        // background and the console's soft shadow on the table
        val c0 = InsertPath.project(cam, floatArrayOf(0f, YB, 4f), width, height)
        drawBackground(
            shell,
            fadeIn * (1 - morph),
            alpha,
            floatArrayOf(
                c0[0],
                c0[1] + 20f * height / 1440f,
                560f * height / 1440f
            )
        )

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(prog3d)
        uniformMatrix(prog3d, "uViewProj", vp)
        GLES30.glUniform3fv(loc(prog3d, "uEye"), 1, cam.eye, 0)
        val l = norm(floatArrayOf(-.5f, 1f, .55f))
        GLES30.glUniform3fv(loc(prog3d, "uLight"), 1, l, 0)
        GLES30.glUniform1f(loc(prog3d, "uAlpha"), alpha * fadeIn * (1 - morph))
        GLES30.glUniform1i(loc(prog3d, "uClip"), 0)

        // lower half
        val ident = identity()
        uniformMatrix(prog3d, "uModel", ident)
        for ((i, band) in console.baseBands.withIndex()) {
            drawLit(band, scale(shell, if (console.baseGroove[i]) .62f else .9f), .10f, 18f)
        }
        if (texBottom !=
            0
        ) {
            drawTextured(console.baseInner, texBottom)
        } else {
            drawLit(console.baseInner, scale(shell, .8f), .1f, 18f)
        }
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-1f, -2f)
        drawTextured(console.front, texFront)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        val on = ease((t - CLICK - .2f) / .35f)
        GLES30.glUniform1i(loc(prog3d, "uMode"), 2)
        GLES30.glUniform3fv(
            loc(prog3d, "uColor"),
            1,
            lerp3(scale(shell, .35f), floatArrayOf(.35f, .72f, 1f), on),
            0
        )
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-2f, -4f)
        light.draw()
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)

        // lid
        val ang = lidAngle(t)
        uniformMatrix(prog3d, "uModel", lidModel(ang))
        for ((i, band) in console.lidBands.withIndex()) {
            drawLit(band, scale(shell, if (console.lidGroove[i]) .62f else .9f), .10f, 18f)
        }
        drawTextured(console.lidTop, texLid)
        if (texTop !=
            0
        ) {
            drawTextured(console.lidInner, texTop)
        } else {
            drawLit(console.lidInner, scale(shell, .8f), .1f, 18f)
        }

        // card, cut off where it passes into the slot
        if (t < ORB0 + .5f) {
            val (model, _) = InsertPath.cardPose(t)
            uniformMatrix(prog3d, "uModel", model)
            if (handedOver) GLES30.glUniform1f(loc(prog3d, "uAlpha"), alpha * (1 - morph))
            GLES30.glUniform1i(loc(prog3d, "uClip"), if (t >= PUSH - .02f) 1 else 0)
            GLES30.glUniform1f(loc(prog3d, "uClipZ"), ZD)
            drawLit(card, floatArrayOf(.86f, .86f, .84f), .08f, 14f)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(-1f, -2f)
            if (texLabel != 0) drawTextured(cardLabel, texLabel)
            drawTextured(cardContacts, texContacts)
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glUniform1i(loc(prog3d, "uClip"), 0)
        }
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)

        // the end: the opened halves slide flat into the game screen
        if (morph > 0 && s.topRect != null && s.bottomRect != null && texTop != 0 &&
            texBottom != 0
        ) {
            val lidM = lidModel(ang)
            val topSrc = console.lidInnerCorners.map {
                InsertPath.project(cam, transform(lidM, it), width, height)
            }
            val bottomSrc = console.baseInnerCorners.map {
                InsertPath.project(cam, it, width, height)
            }
            drawMorph(texTop, topSrc, rectCorners(s.topRect), morph, alpha)
            drawMorph(texBottom, bottomSrc, rectCorners(s.bottomRect), morph, alpha)
        }
    }

    private fun drawLit(mesh: InsertMeshes.Mesh, color: FloatArray, sheen: Float, rough: Float) {
        GLES30.glUniform1i(loc(prog3d, "uMode"), 0)
        GLES30.glUniform3fv(loc(prog3d, "uColor"), 1, color, 0)
        GLES30.glUniform1f(loc(prog3d, "uSheen"), sheen)
        GLES30.glUniform1f(loc(prog3d, "uRough"), rough)
        mesh.draw()
    }

    private fun drawTextured(mesh: InsertMeshes.Mesh, tex: Int) {
        GLES30.glUniform1i(loc(prog3d, "uMode"), 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glUniform1i(loc(prog3d, "uTex"), 0)
        mesh.draw()
    }

    /** Full-screen background; [shadow] is the shadow's centre x, y and radius in pixels */
    private fun drawBackground(
        shell: FloatArray,
        amount: Float,
        alpha: Float,
        shadow: FloatArray?
    ) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(prog2d)
        GLES30.glUniform1i(loc(prog2d, "uMode"), 0)
        GLES30.glUniform2f(loc(prog2d, "uSize"), width.toFloat(), height.toFloat())
        val top = floatArrayOf(
            .09f + shell[0] * .05f,
            .09f + shell[1] * .05f,
            .09f + shell[2] * .05f
        )
        val bottom = floatArrayOf(
            .04f + shell[0] * .02f,
            .04f + shell[1] * .02f,
            .04f + shell[2] * .02f
        )
        GLES30.glUniform3fv(loc(prog2d, "uTop"), 1, scale(top, amount), 0)
        GLES30.glUniform3fv(loc(prog2d, "uBottom"), 1, scale(bottom, amount), 0)
        val sh = shadow ?: floatArrayOf(0f, 0f, 1f)
        GLES30.glUniform3f(loc(prog2d, "uShadow"), sh[0], height - sh[1], sh[2])
        GLES30.glUniform1f(loc(prog2d, "uShadowA"), if (shadow == null) 0f else .55f * amount)
        GLES30.glUniform1f(loc(prog2d, "uAlpha"), alpha)
        drawQuad2d(
            listOf(
                floatArrayOf(-1f, 1f),
                floatArrayOf(1f, 1f),
                floatArrayOf(1f, -1f),
                floatArrayOf(-1f, -1f)
            )
        )
    }

    private fun rectCorners(r: FloatArray) = listOf(
        floatArrayOf(r[0], r[1]),
        floatArrayOf(r[2], r[1]),
        floatArrayOf(r[2], r[3]),
        floatArrayOf(r[0], r[3])
    )

    private fun drawMorph(
        tex: Int,
        from: List<FloatArray>,
        to: List<FloatArray>,
        k: Float,
        alpha: Float
    ) {
        GLES30.glUseProgram(prog2d)
        GLES30.glUniform1i(loc(prog2d, "uMode"), 1)
        GLES30.glUniform1f(loc(prog2d, "uAlpha"), alpha)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glUniform1i(loc(prog2d, "uTex"), 0)
        val ndc = from.indices.map { i ->
            val x = lerp(from[i][0], to[i][0], k)
            val y = lerp(from[i][1], to[i][1], k)
            floatArrayOf(2 * x / width - 1, 1 - 2 * y / height)
        }
        drawQuad2d(ndc)
    }

    /** Corners top-left, top-right, bottom-right, bottom-left in NDC, picture mapped across */
    private fun drawQuad2d(c: List<FloatArray>) {
        val uv =
            listOf(
                floatArrayOf(0f, 0f),
                floatArrayOf(1f, 0f),
                floatArrayOf(1f, 1f),
                floatArrayOf(0f, 1f)
            )
        quadBuffer.position(0)
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
            quadBuffer.put(c[i][0])
            quadBuffer.put(c[i][1])
            quadBuffer.put(uv[i][0])
            quadBuffer.put(uv[i][1])
        }
        quadBuffer.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        quadBuffer.position(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
        quadBuffer.position(2)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        quadBuffer.position(0)
    }

    // --- GL helpers -----------------------------------------------------------------------
    private val locations = HashMap<String, Int>()
    private fun loc(prog: Int, name: String) =
        locations.getOrPut("$prog:$name") { GLES30.glGetUniformLocation(prog, name) }

    private fun uniformMatrix(prog: Int, name: String, m: FloatArray) =
        GLES30.glUniformMatrix4fv(loc(prog, name), 1, false, m, 0)

    private fun texture(bmp: Bitmap): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR_MIPMAP_LINEAR
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_WRAP_S,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_WRAP_T,
            GLES30.GL_CLAMP_TO_EDGE
        )
        val upload = if (bmp.config ==
            Bitmap.Config.ARGB_8888
        ) {
            bmp
        } else {
            bmp.copy(Bitmap.Config.ARGB_8888, false)
        }
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, upload, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        return ids[0]
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.error("[InsertAnimation] Shader: ${GLES30.glGetShaderInfoLog(s)}")
            return s
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        return p
    }
}

private const val VERTEX_3D = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNor;
layout(location = 2) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uViewProj;
out vec3 vWorld;
out vec3 vNor;
out vec2 vUv;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    vWorld = w.xyz;
    vNor = mat3(uModel) * aNor;
    vUv = aUv;
    gl_Position = uViewProj * w;
}
"""

private const val FRAGMENT_3D = """#version 300 es
precision highp float;
in vec3 vWorld;
in vec3 vNor;
in vec2 vUv;
uniform int uMode;        // 0 matte plastic, 1 picture, 2 round light
uniform vec3 uColor;
uniform sampler2D uTex;
uniform vec3 uEye;
uniform vec3 uLight;
uniform float uSheen;
uniform float uRough;
uniform int uClip;        // 1: hide what is inside the console (behind its front face)
uniform float uClipZ;
uniform float uAlpha;
out vec4 outColor;
void main() {
    if (uClip == 1 && vWorld.z < uClipZ) discard;
    if (uMode == 1) {
        vec4 t = texture(uTex, vUv);
        if (t.a < 0.02) discard;
        outColor = vec4(t.rgb, t.a) * uAlpha;   // pictures arrive premultiplied
        return;
    }
    if (uMode == 2) {
        if (length(vUv - 0.5) > 0.5) discard;
        outColor = vec4(uColor, 1.0) * uAlpha;
        return;
    }
    vec3 n = normalize(vNor);
    vec3 v = normalize(uEye - vWorld);
    if (dot(n, v) < 0.0) n = -n;
    float dif = max(dot(n, uLight), 0.0) * 0.62 + 0.30 + 0.08 * max(n.y, 0.0);
    vec3 h = normalize(uLight + v);
    float spec = uSheen * pow(max(dot(n, h), 0.0), uRough);
    vec3 c = clamp(uColor * dif + spec, 0.0, 1.0);
    outColor = vec4(c, 1.0) * uAlpha;
}
"""

private const val VERTEX_2D = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform vec2 uSize;
out vec2 vUv;
out vec2 vPx;
void main() {
    vUv = aUv;
    vPx = (aPos * 0.5 + 0.5) * uSize;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

private const val FRAGMENT_2D = """#version 300 es
precision highp float;
in vec2 vUv;
in vec2 vPx;
uniform int uMode;        // 0 background, 1 picture
uniform vec3 uTop;
uniform vec3 uBottom;
uniform vec3 uShadow;     // centre (from the bottom-left) and radius, in pixels
uniform float uShadowA;
uniform sampler2D uTex;
uniform float uAlpha;
out vec4 outColor;
void main() {
    if (uMode == 1) {
        vec4 t = texture(uTex, vUv);
        outColor = vec4(t.rgb, t.a) * uAlpha;
        return;
    }
    vec3 c = mix(uTop, uBottom, vUv.y);
    vec2 d = (vPx - uShadow.xy) / vec2(uShadow.z, uShadow.z * 0.45);
    float s = clamp(1.0 - length(d), 0.0, 1.0);
    c *= 1.0 - uShadowA * s;
    outColor = vec4(c, 1.0) * uAlpha;
}
"""
