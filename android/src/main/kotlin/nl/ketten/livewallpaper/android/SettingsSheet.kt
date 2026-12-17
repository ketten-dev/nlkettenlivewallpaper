package nl.ketten.livewallpaper.android

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The settings as a sheet over the live wallpaper (owner, 18-12-2026): drag it up to change settings, down to see
 * their effect. Three stops: [Stop.PEEK] (only the header), [Stop.HALF] (half the screen: change something and
 * watch the scene at once) and [Stop.FULL]. The sheet is anchored at the bottom and changes its height, so the list
 * always scrolls within what is visible.
 *
 * A drag on the header always moves the sheet. In the list, dragging up moves the sheet until it is full, and
 * dragging down moves it once the list is at its top; otherwise the list scrolls. A tap on the header toggles
 * between peek and half.
 */
@SuppressLint("ViewConstructor") // built only in code, never from a layout file
class SettingsSheet(context: Context, private val header: View, private val scroll: ScrollView) : LinearLayout(context) {
    enum class Stop { PEEK, HALF, FULL }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingSpeed = 1200f * resources.displayMetrics.density / 2.6f
    private var downY = 0f
    private var startH = 0
    private var dragging = false
    private var fromHeader = false
    private var tracker: VelocityTracker? = null
    private var anim: ValueAnimator? = null

    /** Space the sheet may fill (the window minus the status bar), and the bottom inset (navigation bar). */
    private var available = 0
    private var bottomInset = 0
    private var stop = Stop.FULL

    /** Called when the sheet settles at a stop. */
    var onSettled: (Stop) -> Unit = {}

    init {
        orientation = VERTICAL
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    val current get() = stop

    /** The window changed: [space] px above the bottom are available, [bottom] of them under the navigation bar. */
    fun setSpace(space: Int, bottom: Int) {
        if (space == available && bottom == bottomInset) return
        available = space
        bottomInset = bottom
        setPadding(paddingLeft, paddingTop, paddingRight, bottom)
        snapTo(stop, animate = false)
    }

    private fun heightOf(s: Stop): Int {
        val peek = (header.measuredHeight.takeIf { it > 0 } ?: measureHeader()) + bottomInset
        return when (s) {
            Stop.PEEK -> peek
            Stop.HALF -> maxOf(peek, (0.5f * available).roundToInt())
            Stop.FULL -> maxOf(peek, available)
        }
    }

    private fun measureHeader(): Int {
        header.measure(
            MeasureSpec.makeMeasureSpec(maxOf(1, width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return header.measuredHeight
    }

    fun snapTo(s: Stop, animate: Boolean = true) {
        stop = s
        if (available <= 0) return
        val target = heightOf(s)
        anim?.cancel()
        if (!animate) {
            setSheetHeight(target)
            onSettled(s)
            return
        }
        anim = ValueAnimator.ofInt(sheetHeight(), target).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { setSheetHeight(it.animatedValue as Int) }
            start()
        }
        onSettled(s)
    }

    private fun sheetHeight() = layoutParams?.height?.takeIf { it > 0 } ?: height

    private fun setSheetHeight(h: Int) {
        val lp = layoutParams ?: return
        val v = h.coerceIn(heightOf(Stop.PEEK), maxOf(heightOf(Stop.PEEK), available))
        if (lp.height == v) return
        lp.height = v
        layoutParams = lp
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(ev)
                fromHeader = ev.y < header.bottom
            }
            MotionEvent.ACTION_MOVE -> {
                track(ev)
                val dy = ev.rawY - downY
                if (abs(dy) > slop) {
                    val expand = dy < 0 && stop != Stop.FULL && sheetHeight() < available
                    val collapse = dy > 0 && !scroll.canScrollVertically(-1)
                    if (fromHeader || expand || collapse) {
                        dragging = true
                        downY = ev.rawY
                        startH = sheetHeight()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endTracking()
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(ev)
                fromHeader = ev.y < header.bottom
            }
            MotionEvent.ACTION_MOVE -> {
                track(ev)
                val dy = ev.rawY - downY
                if (!dragging && abs(dy) > slop) {
                    dragging = true
                    downY = ev.rawY
                    startH = sheetHeight()
                }
                if (dragging) setSheetHeight(startH - (ev.rawY - downY).roundToInt())
            }
            MotionEvent.ACTION_UP -> {
                track(ev)
                if (dragging) settle() else if (fromHeader) {
                    performClick()
                    snapTo(if (stop == Stop.PEEK) Stop.HALF else Stop.PEEK)
                }
                endTracking()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) settle()
                endTracking()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun begin(ev: MotionEvent) {
        anim?.cancel()
        downY = ev.rawY
        startH = sheetHeight()
        dragging = false
        tracker?.recycle()
        tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun track(ev: MotionEvent) {
        tracker?.addMovement(ev)
    }

    private fun endTracking() {
        dragging = false
        tracker?.recycle()
        tracker = null
    }

    /** To the stop in the direction of a fling, else the nearest. */
    private fun settle() {
        val t = tracker
        t?.computeCurrentVelocity(1000)
        val v = t?.yVelocity ?: 0f
        val h = sheetHeight()
        val stops = Stop.values()
        val target = when {
            v < -flingSpeed -> stops.firstOrNull { heightOf(it) > h + 1 } ?: Stop.FULL
            v > flingSpeed -> stops.lastOrNull { heightOf(it) < h - 1 } ?: Stop.PEEK
            else -> stops.minByOrNull { abs(heightOf(it) - h) } ?: Stop.HALF
        }
        snapTo(target)
    }
}
