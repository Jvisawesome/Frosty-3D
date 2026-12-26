// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.citra.citra_emu.R
import org.citra.citra_emu.display.insert.CardHandoff
import org.citra.citra_emu.display.insert.InsertAnimation
import org.citra.citra_emu.display.skin.FoldLid
import org.citra.citra_emu.model.Game

/**
 * The game menu. As a glass city: the chosen game floats in a bubble over the skyline, the library
 * stands below in glass blocks. Or on cream paper, with the cartridges lying on it. Three arrangements: wide, in two halves for a tall or half-folded
 * screen (the show above, touch below), and a carousel for the cover screen.
 */
@SuppressLint("ViewConstructor")
class ShelfView(private val activity: Activity, private val actions: Actions) :
    ViewGroup(activity) {
    interface Actions {
        fun onPlay(game: Game, view: View)
        fun onProperties(game: Game, view: View)
        fun onSearch()
        fun onSettings()
        fun onOptions()
    }

    private enum class Mode { WIDE, HALVES, COVER }

    private val prefs = ShelfPrefs(activity)
    private val art = ShelfArt(activity)
    private val labels = ShelfLabels(activity) { game -> onLabel(game) }
    private val dp = resources.displayMetrics.density

    private var games: List<Game> = emptyList()
    private var chosen = -1
    private var loading = false
    private var mode = Mode.WIDE
    private var bars = Insets.NONE
    private var hinge: Rect? = null

    private val backdrop = BackdropView(activity, art)
    private val stage = View(activity)
    private val before = BubbleView(activity, art, halo = false)
    private val after = BubbleView(activity, art, halo = false)
    private val bubble = BubbleView(activity, art, halo = true)

    // The live bubble lies over the still one, which goes once there is a live frame
    private var liveReady = false
    private val engine = GlassEngine(activity, art.cream) {
        liveReady = true
        bubble.retire()
    }
    private val live = TextureView(activity).apply {
        isOpaque = false
        surfaceTextureListener = engine.bubbleListener
    }
    private var liveLabel: Bitmap? = null
    private var liveGame: Boolean? = null
    private var city = ""

    /** Covers everything while the card flies out to the insert animation */
    private var flight: TextureView? = null
    private val panel = LinearLayout(activity)

    // Only on wide paper: a greeting, the last game, and the card at the side
    private val board = BoardView(activity)
    private val hero = HeroView(activity, art)
    private val hello = label(art.textFont, art.softInk)
    private val ask = label(art.titleFont, art.ink)
    private var latest: Game? = null
    private val mood = label(art.titleFont, art.softInk)
    private val title = label(art.titleFont, art.ink)
    private val detail = label(art.textFont, art.softInk)
    private val playOrb = GlassButton(activity, art, GlassButton.Shape.ORB)
    private val playPill = GlassButton(activity, art, GlassButton.Shape.PILL)
    private val clock = TextClock(activity)
    private val sorts = LinearLayout(activity)
    private val surprise = knob(R.drawable.ic_shelf_dice, R.string.shelf_surprise, true)
    private val search = knob(R.drawable.ic_shelf_search, R.string.home_search)
    private val music = knob(R.drawable.ic_shelf_music, R.string.shelf_options)
    private val settings = knob(R.drawable.ic_shelf_settings, R.string.grid_menu_core_settings)
    private val dots = DotsView(activity, art)
    private val grid = RecyclerView(activity)
    private val adapter = TileAdapter()
    private val places = HashMap<View, Rect>()

    init {
        ShelfMusic.prepareSounds(activity)

        panel.orientation = LinearLayout.VERTICAL
        if (!art.cream) panel.background = PanelDrawable(art, dp)
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        // a tag as wide as its words on paper, a line of text on glass
        panel.addView(mood, LinearLayout.LayoutParams(if (art.cream) wrap else full, wrap))
        if (art.cream) {
            mood.setPadding(
                (12 * dp).toInt(),
                (5 * dp).toInt(),
                (12 * dp).toInt(),
                (7 * dp).toInt()
            )
        }
        panel.addView(title, LinearLayout.LayoutParams(full, 0, 1f))
        panel.addView(detail, LinearLayout.LayoutParams(full, wrap))
        title.maxLines = 2
        // the name is as big as fits
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            title,
            14,
            27,
            1,
            TypedValue.COMPLEX_UNIT_DIP
        )

        clock.typeface = art.titleFont
        clock.setTextColor(art.ink)
        clock.gravity = Gravity.CENTER
        clock.background =
            if (art.cream) CreamPill(0xFFFFFFFF.toInt(), Cream.EDGE, dp) else BarDrawable(dp)
        clock.format12Hour = "h:mm a"
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)

        if (!art.cream) {
            sorts.background = BarDrawable(dp)
            val rim = (6 * dp).toInt()
            sorts.setPadding(rim, rim, rim, rim)
        }
        val names = listOf(
            R.string.shelf_sort_recent,
            R.string.shelf_sort_title,
            R.string.shelf_sort_played
        )
        names.forEachIndexed { i, name ->
            val tab = label(art.textFont, art.ink)
            tab.setText(name)
            tab.gravity = Gravity.CENTER
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            tab.setPadding((13 * dp).toInt(), 0, (13 * dp).toInt(), 0)
            tab.isClickable = true
            tab.isFocusable = true
            tab.setOnClickListener { sortBy(i) }
            sorts.addView(
                tab,
                LinearLayout.LayoutParams(wrap, full).apply {
                    if (art.cream) marginEnd = (6 * dp).toInt()
                }
            )
        }
        showSort()

        grid.adapter = adapter
        grid.itemAnimator = null
        grid.clipToPadding = false
        grid.overScrollMode = View.OVER_SCROLL_NEVER
        grid.isVerticalFadingEdgeEnabled = true
        grid.setFadingEdgeLength((18 * dp).toInt())

        val play = OnClickListener { v ->
            val game = games.getOrNull(chosen)
            when {
                game != null -> start(game, v)
                !loading -> actions.onSettings()
            }
        }
        playOrb.setOnClickListener(play)
        playPill.setOnClickListener(play)
        hero.setOnClickListener {
            val game = latest ?: return@setOnClickListener
            choose(games.indexOf(game))
            start(game, it)
        }
        before.tilt = 6f
        after.tilt = -6f
        before.setOnClickListener { step(-1) }
        after.setOnClickListener { step(1) }
        surprise.setOnClickListener { surprise() }
        search.setOnClickListener { actions.onSearch() }
        music.setOnClickListener { actions.onOptions() }
        settings.setOnClickListener { actions.onSettings() }

        // swipe the stage for the next game; tap it to play
        val gestures = GestureDetector(
            activity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true

                override fun onFling(
                    from: MotionEvent?,
                    to: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    if (abs(velocityX) < abs(velocityY) || abs(velocityX) < 300 * dp) return false
                    step(if (velocityX < 0) 1 else -1)
                    return true
                }

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    val r = places[bubble] ?: return false
                    val game = games.getOrNull(chosen) ?: return false
                    val x = (e.x + stage.left).toInt()
                    val y = (e.y + stage.top).toInt()
                    if (r.contains(x, y)) start(game, stage)
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    games.getOrNull(chosen)?.let { actions.onProperties(it, stage) }
                }
            }
        )
        @SuppressLint("ClickableViewAccessibility")
        stage.setOnTouchListener { _, event ->
            // turning the card is not a swipe, but a quick flick over it is
            if (spin(event)) {
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                gestures.onTouchEvent(cancel)
                cancel.recycle()
                true
            } else {
                gestures.onTouchEvent(event)
            }
        }

        for (view in listOf(
            backdrop, board, hello, ask, hero, stage, before, after, bubble, live, grid, panel,
            playOrb, playPill, dots, sorts, clock, surprise, search, music, settings
        )) {
            addView(view)
        }
        showChosen(false)
    }

    private fun label(face: android.graphics.Typeface, color: Int) = TextView(activity).apply {
        typeface = face
        setTextColor(color)
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 1
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun knob(icon: Int, name: Int, bright: Boolean = false) = GlassButton(
        activity,
        art,
        GlassButton.Shape.KNOB,
        AppCompatResources.getDrawable(activity, icon)?.mutate(),
        bright
    ).apply { contentDescription = activity.getString(name) }

    // --- the library -----------------------------------------------------------------------
    fun setGames(list: List<Game>) {
        val path = games.getOrNull(chosen)?.path ?: lastChosen
        games = prefs.sorted(list)
        // back from a game, that one is the newest again: stay with what was chosen
        chosen = games.indexOfFirst { it.path == path }
        if (chosen < 0 && games.isNotEmpty()) chosen = 0
        adapter.refresh()
        showChosen(false)
    }

    fun setLoading(loading: Boolean) {
        this.loading = loading
        showChosen(false)
    }

    /** Back in the menu: which skin and which times may have changed while a game ran */
    fun refresh() {
        endFlight()
        setGames(games)
    }

    private fun sortBy(sort: Int) {
        if (prefs.sort == sort) return
        prefs.sort = sort
        ShelfMusic.soundSelect(activity)
        showSort()
        games = prefs.sorted(games)
        chosen = if (games.isEmpty()) -1 else 0
        adapter.refresh()
        grid.scrollToPosition(0)
        showChosen(true)
    }

    private fun showSort() {
        for (i in 0 until sorts.childCount) {
            val tab = sorts.getChildAt(i) as TextView
            val on = i == prefs.sort
            tab.isSelected = on
            tab.setTextColor(if (on) 0xFFFFFFFF.toInt() else art.ink)
            if (art.cream) {
                tab.background = if (on) {
                    CreamPill(Cream.INK, 0xFF1F1713.toInt(), dp)
                } else {
                    CreamPill(0xFFFFFDF9.toInt(), Cream.EDGE, dp)
                }
                continue
            }
            tab.background = if (!on) {
                null
            } else {
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        ColorUtils.blendARGB(art.accent, 0xFF000000.toInt(), .32f),
                        ColorUtils.blendARGB(art.accent, 0xFF000000.toInt(), .54f)
                    )
                ).apply { cornerRadius = 40 * dp }
            }
        }
    }

    private fun step(by: Int) {
        if (games.size < 2) return
        choose((chosen + by + games.size) % games.size)
    }

    private fun surprise() {
        if (games.size < 2) return
        choose((chosen + 1 + (0 until games.size - 1).random()) % games.size)
    }

    private fun choose(index: Int) {
        if (index == chosen || index !in games.indices) return
        val old = chosen
        chosen = index
        ShelfMusic.soundSelect(activity)
        adapter.mark(old, index)
        val layout = grid.layoutManager as? GridLayoutManager
        if (layout != null && (
                index < layout.findFirstCompletelyVisibleItemPosition() ||
                    index > layout.findLastCompletelyVisibleItemPosition()
                )
        ) {
            grid.smoothScrollToPosition(index)
        }
        showChosen(true)
    }

    private fun start(game: Game, view: View) {
        if (flight != null) return
        ShelfMusic.soundPlay(activity)
        ShelfMusic.fadeForGame()
        val r = places[live]
        val fly = liveReady && r != null && InsertAnimation.isWanted(activity) && !FoldLid.isClosed
        if (!fly || r == null) {
            actions.onPlay(game, view)
            return
        }

        val over = TextureView(activity).apply {
            isOpaque = false
            isClickable = true
        }
        flight = over
        var gone = false
        fun go(arrived: Boolean) {
            if (gone || flight !== over) return
            gone = true
            // the insert animation goes on from this very picture
            if (arrived) {
                try {
                    over.bitmap?.let { CardHandoff.give(it) }
                } catch (_: OutOfMemoryError) {
                }
            }
            actions.onPlay(game, stage)
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(0, 0)
        }
        engine.fly(
            over,
            GlassScene.Flight(r.exactCenterX(), r.exactCenterY(), r.width().toFloat()),
            onStarted = { live.alpha = 0f },
            onArrived = { go(it) }
        )
        addView(over)
        // whatever happens, the game starts; and the menu is there again if it didn't
        postDelayed({ go(false) }, 2500)
        postDelayed({
            if (flight === over && isShown &&
                activity.hasWindowFocus()
            ) {
                endFlight()
            }
        }, 7000)
    }

    private fun endFlight() {
        val over = flight ?: return
        flight = null
        removeView(over)
        live.alpha = 1f
    }

    // --- the card in the bubble, turned with a finger ------------------------------------------
    private var fingerX = 0f
    private var fingerY = 0f
    private var downX = 0f
    private var downY = 0f
    private var onCard = false
    private var spinning = false
    private var speed: VelocityTracker? = null
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop

    /** @return true while the finger turns the card */
    private fun spin(event: MotionEvent): Boolean {
        val r = places[live] ?: return false
        // a finger's way across the card is about half a turn
        val turn = 1f / (r.width() * .20f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = event.x + stage.left - r.exactCenterX()
                val dy = event.y + stage.top - r.exactCenterY()
                onCard = liveReady && chosen >= 0 && hypot(dx, dy) < r.width() * .36f
                spinning = false
                downX = event.x
                downY = event.y
                fingerX = event.x
                fingerY = event.y
                speed?.recycle()
                speed = VelocityTracker.obtain().apply { addMovement(event) }
            }

            MotionEvent.ACTION_MOVE -> {
                if (!onCard) return false
                speed?.addMovement(event)
                if (!spinning) {
                    if (hypot(event.x - downX, event.y - downY) < slop) return false
                    spinning = true
                    fingerX = event.x
                    fingerY = event.y
                    engine.hold()
                }
                engine.drag((event.x - fingerX) * turn, (event.y - fingerY) * turn)
                fingerX = event.x
                fingerY = event.y
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!spinning) return false
                spinning = false
                val tracker = speed
                tracker?.addMovement(event)
                tracker?.computeCurrentVelocity(1000)
                val vx = tracker?.xVelocity ?: 0f
                val vy = tracker?.yVelocity ?: 0f
                val quick = event.eventTime - event.downTime < 230 && abs(vx) > 900 * dp &&
                    abs(vx) > abs(vy)
                if (quick && event.actionMasked == MotionEvent.ACTION_UP && games.size > 1) {
                    engine.release(0f, 0f)
                    step(if (vx < 0) 1 else -1)
                } else {
                    engine.release(vx * turn, vy * turn)
                }
                return true
            }
        }
        return false
    }

    /** Shows the live bubble the game, uploading only what is new */
    private fun tellEngine(game: Game?, picture: Bitmap?) {
        val present = game != null
        if (liveGame == present && liveLabel === picture) return
        liveGame = present
        liveLabel = picture
        engine.setGame(present, picture)
    }

    /** What the bubble bends: the scenery around it, as it is behind this very spot */
    private fun tellCity() {
        val r = places[live] ?: return
        if (r.width() <= 0 || backdrop.width == 0) return
        val now = "$r $mode ${backdrop.width}x${backdrop.height} $hinge"
        if (now == city) return
        city = now
        // Only what there is of it: past the screen's edge the picture's own edge goes on
        val margin = (r.width() * .45f).toInt()
        val part = Rect(r.left - margin, r.top - margin, r.right + margin, r.bottom + margin)
        if (!part.intersect(0, 0, backdrop.width, backdrop.height)) return
        val scale = min(1f, 1100f / max(part.width(), part.height()))
        val picture = Bitmap.createBitmap(
            max(1, (part.width() * scale).toInt()),
            max(1, (part.height() * scale).toInt()),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(picture)
        canvas.scale(scale, scale)
        canvas.translate(-part.left.toFloat(), -part.top.toFloat())
        backdrop.draw(canvas)
        engine.setCity(
            picture,
            (part.left - r.left).toFloat(),
            (part.top - r.top).toFloat(),
            part.width().toFloat(),
            part.height().toFloat()
        )
    }

    private fun showChosen(animated: Boolean) {
        val game = games.getOrNull(chosen)
        lastChosen = game?.path ?: lastChosen
        val play = context.getString(if (game != null) R.string.shelf_play else R.string.shelf_add)
        playOrb.text = play
        playPill.text = play
        dots.show(games.size, chosen)
        val picture = game?.let { labels.get(it) }
        bubble.show(game != null, picture, animated)
        paintBoard(picture)
        showHero()
        tellEngine(game, picture)
        if (animated) engine.pop()
        val left = neighbour(-1)
        val right = neighbour(1)
        before.show(left != null, left?.let { labels.get(it) }, false)
        after.show(right != null, right?.let { labels.get(it) }, false)
        if (game == null) {
            mood.setText(if (loading) R.string.shelf_loading else R.string.shelf_welcome)
            title.setText(if (loading) R.string.shelf_loading_title else R.string.shelf_empty)
            detail.setText(if (loading) R.string.shelf_loading_hint else R.string.shelf_empty_hint)
            return
        }
        title.text = ShelfPrefs.title(game)
        val last = prefs.lastPlayed(game)
        val played = ShelfPrefs.playTime(game)
        val days = daysSince(last)
        mood.text = when {
            last == 0L && played == 0L -> context.getString(R.string.shelf_mood_new)
            last == 0L -> context.getString(R.string.shelf_mood_ready)
            days == 0L -> context.getString(R.string.shelf_mood_today)
            days == 1L -> context.getString(R.string.shelf_mood_yesterday)
            days < 21 -> context.getString(R.string.shelf_mood_ready)
            else -> context.getString(R.string.shelf_mood_missed, days)
        }
        detail.text = story(game)
    }

    /** How long and when it was played */
    private fun story(game: Game): String {
        val last = prefs.lastPlayed(game)
        val played = ShelfPrefs.playTime(game)
        val days = daysSince(last)
        val parts = ArrayList<String>()
        if (played >= 60) parts += context.getString(R.string.shelf_played, duration(played))
        if (last > 0) {
            parts += when (days) {
                0L -> context.getString(R.string.shelf_last_today)

                1L -> context.getString(R.string.shelf_last_yesterday)

                else -> context.getString(
                    R.string.shelf_last,
                    DateUtils.formatDateTime(context, last, DateUtils.FORMAT_ABBREV_ALL)
                )
            }
        }
        if (parts.isEmpty() && game.company.isNotEmpty()) parts += game.company
        return parts.joinToString(" · ")
    }

    /** On paper, what is about the chosen game has its colour */
    private fun paintBoard(picture: Bitmap?) {
        if (!art.cream) return
        val tint = Cream.tint(picture)
        board.tint = tint
        val face = Cream.pale(tint)
        mood.background = CreamPill(face, face, dp)
        mood.setTextColor(Cream.mix(tint, 0xFF1E1A10.toInt(), .62f))
    }

    private fun showHero() {
        if (!art.cream) return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        hello.setText(
            when (hour) {
                in 5..11 -> R.string.shelf_hello_morning
                in 12..17 -> R.string.shelf_hello_afternoon
                else -> R.string.shelf_hello_evening
            }
        )
        ask.setText(if (hour in 5..17) R.string.shelf_ask_today else R.string.shelf_ask_tonight)
        val last = games.maxByOrNull { prefs.lastPlayed(it) }?.takeIf { prefs.lastPlayed(it) > 0 }
        // comes and goes with the first game
        if ((last == null) != (latest == null)) requestLayout()
        latest = last ?: return
        hero.show(ShelfPrefs.title(last), story(last), labels.get(last))
    }

    /** The tag under a card's name */
    private fun note(game: Game): String {
        val last = prefs.lastPlayed(game)
        val days = daysSince(last)
        return when {
            last == 0L -> context.getString(R.string.shelf_note_new)
            days == 0L -> context.getString(R.string.shelf_note_today)
            days == 1L -> context.getString(R.string.shelf_note_yesterday)
            days < 21 -> context.getString(R.string.shelf_note_days, days)
            else -> context.getString(R.string.shelf_note_missed)
        }
    }

    private fun neighbour(by: Int): Game? =
        if (games.size < 2) null else games[(chosen + by + games.size) % games.size]

    private fun daysSince(time: Long): Long {
        fun midnight(at: Long) = Calendar.getInstance().apply {
            timeInMillis = at
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val span = midnight(System.currentTimeMillis()) - midnight(time)
        // half a day more, so a night with a clock change still counts as one
        return TimeUnit.MILLISECONDS.toDays(span + TimeUnit.HOURS.toMillis(12)).coerceAtLeast(0)
    }

    private fun duration(seconds: Long): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    private fun onLabel(game: Game) {
        val picture: Bitmap? = labels.get(game)
        if (games.getOrNull(chosen)?.path == game.path) {
            bubble.setLabel(picture)
            tellEngine(game, picture)
        }
        if (games.getOrNull(chosen)?.path == game.path) paintBoard(picture)
        if (latest?.path == game.path) hero.show(ShelfPrefs.title(game), story(game), picture)
        if (neighbour(-1)?.path == game.path) before.setLabel(picture)
        if (neighbour(1)?.path == game.path) after.setLabel(picture)
        adapter.relabel(game)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        labels.close()
        engine.close()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) engine.resume() else engine.pause()
    }

    // --- where everything goes ----------------------------------------------------------------
    fun setInsets(insets: Insets) {
        if (bars == insets) return
        bars = insets
        requestLayout()
    }

    /** @param bounds the crease of a half-folded screen that lies across it, or null */
    fun setHinge(bounds: Rect?) {
        if (hinge == bounds) return
        hinge = bounds
        requestLayout()
    }

    private fun put(view: View, l: Float, t: Float, w: Float, h: Float) {
        view.visibility = VISIBLE
        places[view] = Rect(l.toInt(), t.toInt(), (l + w).toInt(), (t + h).toInt())
    }

    private fun widthOf(view: View, height: Float): Float {
        view.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(height.toInt(), MeasureSpec.EXACTLY)
        )
        return view.measuredWidth.toFloat()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        if (w == 0 || h == 0) return
        places.clear()
        mode = when {
            hinge != null -> Mode.HALVES
            w < 600 * dp && h > w -> Mode.COVER
            h > w * 1.05f -> Mode.HALVES
            else -> Mode.WIDE
        }
        bubble.spot = mode != Mode.WIDE
        when (mode) {
            Mode.WIDE -> if (art.cream) {
                arrangePaper(w.toFloat(), h.toFloat())
            } else {
                arrangeWide(w.toFloat(), h.toFloat())
            }

            Mode.HALVES -> arrangeHalves(w.toFloat(), h.toFloat())

            Mode.COVER -> arrangeCover(w.toFloat(), h.toFloat())
        }
        places[bubble]?.let { places[live] = Rect(it) }
        live.visibility = VISIBLE
        flight?.let { put(it, 0f, 0f, w.toFloat(), h.toFloat()) }
        for (i in 0 until childCount) {
            val view = getChildAt(i)
            val r = places[view]
            if (r == null) {
                view.visibility = GONE
                continue
            }
            view.measure(
                MeasureSpec.makeMeasureSpec(max(0, r.width()), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(max(0, r.height()), MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((view, p) in places) view.layout(p.left, p.top, p.right, p.bottom)
        engine.rotation = display?.rotation ?: 0
        tellCity()
    }

    private fun panelText(center: Boolean, side: Float, edge: Float, small: Float) {
        panel.setPadding(side.toInt(), edge.toInt(), side.toInt(), edge.toInt())
        val gravity = Gravity.CENTER_VERTICAL or if (center) Gravity.CENTER else Gravity.START
        for (view in listOf(mood, title, detail)) view.gravity = gravity
        if (art.cream) {
            panel.gravity = if (center) Gravity.CENTER_HORIZONTAL else Gravity.START
            if (!center) title.gravity = Gravity.TOP or Gravity.START
            title.setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        mood.setTextSize(TypedValue.COMPLEX_UNIT_DIP, small)
        detail.setTextSize(TypedValue.COMPLEX_UNIT_DIP, small)
    }

    /** @return the row's lower edge */
    private fun topRow(w: Float, pad: Float, withSorts: Boolean, knobs: List<View>): Float {
        val top = bars.top + 8 * dp
        val row = 54 * dp
        val bar = 44 * dp
        val y = top + (row - bar) / 2
        var right = w - bars.right - pad
        for (view in knobs.reversed()) {
            put(view, right - row, top, row, row)
            right -= row + 4 * dp
        }
        val time = widthOf(clock, bar) + 34 * dp
        if (withSorts) {
            put(sorts, bars.left + pad, y, widthOf(sorts, bar), bar)
            // the clock goes if there is no room for it
            if (right - time - 6 * dp > places[sorts]!!.right) {
                put(clock, right - time - 4 * dp, y, time, bar)
            }
        } else {
            put(clock, bars.left + pad, y, time, bar)
        }
        return top + row
    }

    private fun arrangeWide(w: Float, h: Float) {
        backdrop.arrange("world_main", h.toInt(), 0)
        put(backdrop, 0f, 0f, w, h)
        val pad = 20 * dp
        val left = bars.left + pad
        val right = w - bars.right - pad
        val top = topRow(w, pad, true, listOf(surprise, search, music, settings))
        val columns = max(3, ((right - left) / (142 * dp)).toInt())
        val tile = (right - left) / columns
        // two rows of blocks if the show above keeps enough room, else one and a bit
        val bottom = h - bars.bottom
        val room = bottom - top
        val rows = if (room - tile * 2 > 190 * dp) 2f else 1.25f
        val gridTop = max(top + min(room * .42f, 190 * dp), bottom - tile * rows - 10 * dp)
        val show = gridTop - top
        put(stage, 0f, top, w, show)

        val ball = min(show * .98f, w * .27f)
        val cy = top + show / 2
        put(bubble, left - 6 * dp, cy - ball / 2, ball, ball)
        val orb = min(show * .66f, w * .17f)
        put(playOrb, right - orb, cy - orb / 2, orb, orb)
        val panelLeft = left + ball + 2 * dp
        val panelHeight = min(show * .74f, 186 * dp)
        put(
            panel,
            panelLeft,
            cy - panelHeight / 2,
            right - orb - 6 * dp - panelLeft,
            panelHeight
        )
        panelText(false, 34 * dp, 26 * dp, 15f)
        grid(left, gridTop, right - left, h - gridTop, columns, bars.bottom + 10 * dp)
    }

    /** Wide paper: the shelf on the left, the chosen game's card on the right */
    private fun arrangePaper(w: Float, h: Float) {
        backdrop.arrange("", h.toInt(), 0)
        put(backdrop, 0f, 0f, w, h)
        val pad = 20 * dp
        val left = bars.left + pad
        val top = bars.top + 12 * dp
        val bottom = h - bars.bottom - 12 * dp

        val side = (w * .30f).coerceIn(min(230 * dp, w * .36f), 330 * dp)
        val boardLeft = w - bars.right - pad - side
        put(board, boardLeft, top, side, bottom - top)
        val play = 64 * dp
        val playTop = bottom - play - 20 * dp
        val head = min(side * .88f, (playTop - top) * .56f)
        board.head = head
        put(stage, boardLeft, top, side, head)
        val ball = head * 1.06f
        put(bubble, boardLeft + (side - ball) / 2, top + (head - ball) / 2, ball, ball)
        val panelTop = top + head + 6 * dp
        put(panel, boardLeft, panelTop, side, playTop - panelTop - 4 * dp)
        panelText(false, 20 * dp, 10 * dp, 14f)
        put(playPill, boardLeft + 16 * dp, playTop, side - 32 * dp, play)

        val right = boardLeft - 18 * dp
        val row = 54 * dp
        var x = right
        for (view in listOf(settings, music, search, surprise)) {
            put(view, x - row, top, row, row)
            x -= row + 4 * dp
        }
        hello.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        ask.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 21f)
        val room = x - left - 6 * dp
        put(hello, left + 4 * dp, top + 2 * dp, room, 20 * dp)
        put(ask, left + 4 * dp, top + 22 * dp, room, 30 * dp)

        var y = top + row + 10 * dp
        if (latest != null && bottom - y > 380 * dp) {
            val band = min(122 * dp, (bottom - y) * .24f)
            put(hero, left, y, right - left, band)
            y += band + 10 * dp
        }
        val bar = 42 * dp
        put(sorts, left, y, widthOf(sorts, bar), bar)
        y += bar + 2 * dp
        val columns = max(3, ((right - left) / (140 * dp)).toInt())
        grid(left, y, right - left, h - y, columns, bars.bottom + 10 * dp)
    }

    private fun arrangeHalves(w: Float, h: Float) {
        val fold = hinge
        val split: Float
        val gap: Float
        if (fold != null) {
            gap = max(fold.height().toFloat(), 14 * dp)
            split = fold.exactCenterY() - gap / 2
        } else {
            gap = 14 * dp
            split = h * .5f - gap / 2
        }
        backdrop.arrange("world_main", split.toInt(), gap.toInt())
        put(backdrop, 0f, 0f, w, h)
        val pad = 20 * dp
        val left = bars.left + pad
        val right = w - bars.right - pad
        val top = topRow(w, pad, false, listOf(search, music, settings))

        // above: the show
        val panelHeight = min(116 * dp, (split - top) * .32f)
        val panelTop = split - panelHeight - 8 * dp
        val show = panelTop - top
        put(stage, 0f, top, w, show)
        val ball = min(show * 1.10f, w * .46f)
        val cy = top + show * .49f
        put(bubble, w / 2 - ball / 2, cy - ball / 2, ball, ball)
        val small = min(ball * .56f, w * .23f)
        val x = (w / 2 - ball / 2) / 2 + left * .1f
        put(before, x - small / 2, cy - small * .42f, small, small)
        put(after, w - x - small / 2, cy - small * .42f, small, small)
        val panelWidth = min(w - 2 * pad, 560 * dp)
        put(panel, (w - panelWidth) / 2, panelTop, panelWidth, panelHeight)
        panelText(true, 28 * dp, 17 * dp, 14f)

        // below: touch
        val deck = split + gap
        val play = 78 * dp
        val rowTop = h - bars.bottom - play - 10 * dp
        val bar = 48 * dp
        put(sorts, left, rowTop + (play - bar) / 2, widthOf(sorts, bar), bar)
        val die = 64 * dp
        put(surprise, right - die, rowTop + (play - die) / 2, die, die)
        val pillLeft = places[sorts]!!.right + 8 * dp
        put(playPill, pillLeft, rowTop, right - die - 8 * dp - pillLeft, play)
        val columns = max(3, ((right - left) / (150 * dp)).toInt())
        val gridTop = deck + 8 * dp
        grid(left, gridTop, right - left, rowTop - gridTop - 4 * dp, columns, 4 * dp)
    }

    private fun arrangeCover(w: Float, h: Float) {
        backdrop.arrange("world_cover", h.toInt(), 0)
        put(backdrop, 0f, 0f, w, h)
        val pad = 16 * dp
        val top = topRow(w, pad, false, listOf(surprise, search, music, settings))
        val play = 84 * dp
        val playTop = h - bars.bottom - play - 12 * dp
        val dotsTop = playTop - 26 * dp
        val panelHeight = min(150 * dp, (dotsTop - top) * .34f)
        val panelTop = dotsTop - panelHeight - 4 * dp
        val show = panelTop - top
        put(stage, 0f, top, w, show)
        val ball = min(show * 1.04f, w * .82f)
        val cy = top + show * .49f
        val small = min(ball * .5f, w * .4f)
        put(before, -small * .62f, cy - small * .4f, small, small)
        put(after, w - small * .38f, cy - small * .4f, small, small)
        put(bubble, w / 2 - ball / 2, cy - ball / 2, ball, ball)
        put(panel, pad, panelTop, w - 2 * pad, panelHeight)
        panelText(true, 26 * dp, 22 * dp, 15f)
        put(dots, 0f, dotsTop, w, 24 * dp)
        val wide = min(w - 2 * pad, 400 * dp)
        put(playPill, (w - wide) / 2, playTop, wide, play)
    }

    private fun grid(l: Float, t: Float, w: Float, h: Float, columns: Int, below: Float) {
        // a little wider than the blocks, for the light around the chosen one
        val rim = 8 * dp
        put(grid, l - rim, t, w + 2 * rim, h)
        val layout = grid.layoutManager as? GridLayoutManager
        if (layout == null) {
            grid.layoutManager = GridLayoutManager(activity, columns)
        } else if (layout.spanCount != columns) {
            layout.spanCount = columns
        }
        grid.setPadding(rim.toInt(), rim.toInt(), rim.toInt(), below.toInt())
        // glass blocks to the end of the last row, and enough rows to fill what is seen
        val tall = w / columns * if (art.cream) TileView.PAPER_TALL else 1f
        adapter.arrange(columns, ceil((h - below) / tall - .3f).toInt().coerceAtLeast(1))
    }

    // --- the blocks ----------------------------------------------------------------------------
    private class Holder(val tile: TileView) : RecyclerView.ViewHolder(tile)

    private inner class TileAdapter : RecyclerView.Adapter<Holder>() {
        private var columns = 1
        private var rows = 1

        fun arrange(columns: Int, rows: Int) {
            if (this.columns == columns && this.rows == rows) return
            this.columns = columns
            this.rows = rows
            // called while measuring, when the list may not be told of changes
            grid.post { refresh() }
        }

        @SuppressLint("NotifyDataSetChanged")
        fun refresh() = notifyDataSetChanged()

        override fun getItemCount(): Int {
            val filled = (games.size + columns - 1) / columns
            return max(filled, rows) * columns
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(TileView(activity, art))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val game = games.getOrNull(position)
            val tile = holder.tile
            tile.tag = game?.path
            tile.bind(
                game?.let { ShelfPrefs.title(it) },
                game?.let { labels.get(it) },
                game != null && position == chosen,
                if (art.cream && game != null) note(game) else ""
            )
            if (game == null) {
                tile.setOnClickListener(null)
                tile.setOnLongClickListener(null)
                tile.isClickable = false
                tile.isLongClickable = false
                tile.onFocusChangeListener = null
                return
            }
            tile.setOnClickListener {
                val at = holder.bindingAdapterPosition
                if (at == chosen) start(game, it) else choose(at)
            }
            tile.setOnLongClickListener {
                choose(holder.bindingAdapterPosition)
                actions.onProperties(game, it)
                true
            }
            // with a controller, moving is choosing and A is playing
            tile.setOnFocusChangeListener { v, focused ->
                if (focused && !v.isInTouchMode) choose(holder.bindingAdapterPosition)
            }
        }

        fun mark(old: Int, new: Int) {
            for (at in intArrayOf(old, new)) {
                val holder = grid.findViewHolderForAdapterPosition(at) as? Holder ?: continue
                holder.tile.choose(at == new, true)
            }
            // the ones out of sight are bound anew when they come back
            if (grid.findViewHolderForAdapterPosition(old) == null &&
                old >= 0
            ) {
                notifyItemChanged(old)
            }
            if (grid.findViewHolderForAdapterPosition(new) == null) notifyItemChanged(new)
        }

        fun relabel(game: Game) {
            for (i in 0 until grid.childCount) {
                val tile = grid.getChildAt(i) as? TileView ?: continue
                if (tile.tag == game.path) tile.setLabel(labels.get(game))
            }
        }
    }

    companion object {
        /** The chosen game outlives folding, turning and visits to other screens */
        private var lastChosen: String? = null
    }
}
