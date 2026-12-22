package nl.ketten.livewallpaper.android

import android.app.WallpaperManager
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidLiveWallpaperService
import nl.ketten.livewallpaper.KettenWallpaperApp
import kotlin.math.hypot

/**
 * The live wallpaper (SDD §2.1).
 *
 * LibGDX does not call ApplicationListener.pause() when a wallpaper is hidden, so each engine
 * reports its own visibility here. The wallpaper counts as visible while at least one engine
 * (home screen or picker preview) is visible.
 */
class KettenLiveWallpaperService : AndroidLiveWallpaperService() {
    private lateinit var bridge: AndroidPlatformBridge
    private val visibleEngines = HashSet<Engine>()

    override fun onCreate() {
        super.onCreate()
        bridge = AndroidPlatformBridge(this)
    }

    override fun onCreateApplication() {
        super.onCreateApplication()
        val config = AndroidApplicationConfiguration().apply {
            useAccelerometer = false        // LibGDX sensors off: the gyro is handled by GyroController (SDD §3.1)
            useGyroscope = false
            useCompass = false
            useRotationVectorSensor = false
            r = 8; g = 8; b = 8; a = 0      // no RGB565: palette colours must be exact
            numSamples = 0                  // no MSAA: pixel art
        }
        initialize(AndroidWallpaperAdapter(KettenWallpaperApp(bridge)), config)
    }

    override fun onCreateEngine(): Engine = KettenEngine()

    override fun onDestroy() {
        bridge.setVisible(false)
        super.onDestroy()
    }

    private fun engineVisibility(engine: Engine, visible: Boolean) {
        if (visible) visibleEngines.add(engine) else visibleEngines.remove(engine)
        bridge.setVisible(visibleEngines.isNotEmpty())
    }

    inner class KettenEngine : AndroidWallpaperEngine() {
        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            // isVisible is the state Android really reports; LibGDX filters its fake events the same way.
            engineVisibility(this, isVisible)
        }

        private var downAt = -10_000L
        private var downX = 0f
        private var downY = 0f
        private var candidate = false

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            // Not every launcher passes taps on as a command (Samsung's does not), so listen to the touches themselves.
            setTouchEventsEnabled(true)
        }

        /** Only short taps count; swipes between home screens do nothing. LibGDX input is not used. */
        override fun onTouchEvent(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downAt = SystemClock.uptimeMillis()
                    downX = event.x
                    downY = event.y
                    candidate = event.rawY < sheetTop
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> candidate = false
                MotionEvent.ACTION_UP -> {
                    val slop = 1.5f * ViewConfiguration.get(this@KettenLiveWallpaperService).scaledTouchSlop
                    if (candidate && event.eventTime - event.downTime < TAP_MS && hypot(event.x - downX, event.y - downY) < slop) {
                        bridge.tapped(event.x.toInt(), event.y.toInt())
                    }
                    candidate = false
                }
            }
        }

        /** Launchers that report a tap on an empty spot as a command; skipped when the touch itself arrived too. */
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP && SystemClock.uptimeMillis() - downAt > 2000L) bridge.tapped(x, y)
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onDestroy() {
            engineVisibility(this, false)
            super.onDestroy()
        }
    }

    companion object {
        private const val TAP_MS = 350L

        /** Top edge of the settings sheet on the screen: touches on it are not for the wallpaper behind it. */
        @Volatile
        var sheetTop = Float.MAX_VALUE
    }
}
