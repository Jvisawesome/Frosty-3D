package org.citra.citra_emu

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.preference.PreferenceManager
import java.io.File
import org.citra.citra_emu.display.shelf.ShelfView
import org.citra.citra_emu.model.Game
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShelfPreviewTest {
    private fun shot(name: String, w: Int, h: Int, count: Int, hinge: Rect? = null) {
        RuntimeEnvironment.setQualifiers("w${(w / 2.625).toInt()}dp-h${(h / 2.625).toInt()}dp-420dpi")
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).also {
            it.get().setTheme(R.style.Theme_Citra_Main)
        }.create().start().resume().get()
        val names = listOf(
            "Poochy & Yoshi's Woolly World", "SUPER MARIO 3D LAND", "Kirby: Planet Robobot",
            "The Legend of Zelda: A Link Between Worlds", "Mario Kart 7", "Animal Crossing: New Leaf",
            "Fire Emblem Awakening", "Pokémon Ultra Sun", "Luigi's Mansion: Dark Moon", "Tomodachi Life",
            "Star Fox 64 3D"
        )
        val games = names.take(count).mapIndexed { i, t ->
            Game(valid = true, title = t, company = "Nintendo", path = "/g$i", titleId = i.toLong(), filename = "g$i.3ds")
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        games.forEachIndexed { i, g ->
            if (i < 6) prefs.edit().putLong(g.keyLastPlayedTime, System.currentTimeMillis() - i * 86400000L * 5).commit()
        }
        val view = ShelfView(activity, object : ShelfView.Actions {
            override fun onPlay(game: Game, view: View) = Unit
            override fun onProperties(game: Game, view: View) = Unit
            override fun onSearch() = Unit
            override fun onSettings() = Unit
            override fun onOptions() = Unit
        })
        activity.setContentView(view)
        view.setInsets(Insets.of(0, 63, 0, 42))
        view.setHinge(hinge)
        view.setGames(games)
        repeat(6) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, w, h)
            Thread.sleep(250)
            ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(b))
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun wide() = shot("wide", 2448, 1848, 11)

    @Test fun tall() = shot("tall", 1848, 2448, 11)

    @Test fun folded() = shot("cover", 1248, 1972, 11)

    @Test fun half() = shot("half", 1848, 2448, 5, Rect(0, 1224, 1848, 1224))

    @Test fun empty() = shot("empty", 2448, 1848, 0)

    @Test fun side() = shot("coverside", 1972, 1248, 11)
}
