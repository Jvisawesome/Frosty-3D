package org.citra.citra_emu

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.AndroidJUnitRunner
import java.io.File
import org.citra.citra_emu.display.insert.InsertAnimation
import org.citra.citra_emu.display.shelf.GlassButton
import org.citra.citra_emu.display.shelf.ShelfView
import org.citra.citra_emu.model.Game
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

class LiveRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, name: String, context: Context): Application =
        super.newApplication(cl, Application::class.java.name, context)
}

@RunWith(AndroidJUnit4::class)
class LiveBubbleTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val out by lazy { File(tools.targetContext.getExternalFilesDir(null), "live").apply { deleteRecursively(); mkdirs() } }
    private val shots = ArrayList<Pair<String, Bitmap>>()
    private var t0 = 0L

    private fun shot(name: String) {
        val at = SystemClock.uptimeMillis() - t0
        shots += "$name-${at}ms" to tools.uiAutomation.takeScreenshot()
    }

    private fun touch(view: View, action: Int, x: Float, y: Float, down: Long) = tools.runOnMainSync {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test fun live() {
        val names = listOf("Poochy & Yoshi's Woolly World", "Super Mario 3D Land", "Kirby Planet Robobot", "A Link Between Worlds", "Mario Kart 7", "New Leaf", "Fire Emblem", "Ultra Sun")
        val keys = listOf("poochyandyoshiswoollyworld", "supermario3dland", "kirbyplanetrobobot", "alinkbetweenworlds", "mariokart7", "newleaf", "fireemblem", "ultrasun")
        val tints = listOf(0xFF4FA545, 0xFFD8402C, 0xFFE070A0, 0xFF2E8A5B, 0xFF2A70C0, 0xFF7AB040, 0xFF3A4FA0, 0xFFE08A20)
        val dir = File(tools.targetContext.filesDir, "card_art").apply { mkdirs() }
        names.indices.forEach { i ->
            val b = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(tints[i].toInt())
            val p = Paint(1).apply { color = Color.WHITE; textSize = 60f; textAlign = Paint.Align.CENTER }
            c.drawRect(0f, 0f, 500f, 90f, p)
            c.drawCircle(250f, 260f, 90f, p)
            c.drawText(names[i].take(14), 250f, 430f, p)
            for (key in listOf(keys[i], "poochyyoshiswoollyworld")) File(dir, "lb-$key.img").takeIf { key == keys[i] || i == 0 }?.outputStream()?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val games = names.mapIndexed { i, t -> Game(valid = true, title = t, path = "/g$i", titleId = i.toLong(), filename = "g$i.3ds") }
        val prefs = PreferenceManager.getDefaultSharedPreferences(tools.targetContext)
        games.forEachIndexed { i, g -> prefs.edit().putLong(g.keyLastPlayedTime, System.currentTimeMillis() - i * 86400000L).commit() }

        lateinit var shelf: ShelfView
        var played = 0L
        ActivityScenario.launch(LiveActivity::class.java).use { scene ->
            t0 = SystemClock.uptimeMillis()
            scene.onActivity { a ->
                shelf = ShelfView(a, object : ShelfView.Actions {
                    override fun onPlay(game: Game, view: View) {
                        played = SystemClock.uptimeMillis()
                        // as when the game's own screen comes: over everything, from the picture handed on
                        InsertAnimation.show(a, game) {}
                    }
                    override fun onProperties(game: Game, view: View) = Unit
                    override fun onSearch() = Unit
                    override fun onSettings() = Unit
                    override fun onOptions() = Unit
                })
                a.setContentView(shelf)
                shelf.setGames(games)
            }
            Thread.sleep(6000)
            shot("1-still")
            // the live view is the only TextureView
            val views = (0 until shelf.childCount).map { shelf.getChildAt(it) }
            val live = views.first { it is android.view.TextureView }
            val cx = (live.left + live.right) / 2f
            val cy = (live.top + live.bottom) / 2f
            val down = SystemClock.uptimeMillis()
            touch(shelf, MotionEvent.ACTION_DOWN, cx, cy, down)
            for (k in 1..12) {
                touch(shelf, MotionEvent.ACTION_MOVE, cx + k * live.width * .014f, cy + k * 1.5f, down)
                Thread.sleep(30)
            }
            Thread.sleep(300)
            shot("2-turned")
            touch(shelf, MotionEvent.ACTION_UP, cx + live.width * .168f, cy + 18f, down)
            Thread.sleep(5500)
            shot("3-back")
            // a quick flick takes the next game
            val flick = SystemClock.uptimeMillis()
            touch(shelf, MotionEvent.ACTION_DOWN, cx, cy, flick)
            for (k in 1..5) { touch(shelf, MotionEvent.ACTION_MOVE, cx - k * 34f, cy, flick); Thread.sleep(12) }
            touch(shelf, MotionEvent.ACTION_UP, cx - 180f, cy, flick)
            Thread.sleep(2500)
            shot("4-next")
            t0 = SystemClock.uptimeMillis()
            scene.onActivity { views.first { it is GlassButton && it.width == it.height && it.width > live.width / 3 && it.isShown }.performClick() }
            repeat(9) { shot("5-fly"); Thread.sleep(40) }
            Thread.sleep(700)
            repeat(3) { shot("6-insert"); Thread.sleep(500) }
        }
        shots.forEachIndexed { i, (n, b) -> File(out, "%02d-%s.png".format(i, n)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        assertTrue("the game was started", played > 0)
    }
}
