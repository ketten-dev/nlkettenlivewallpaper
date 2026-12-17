package nl.ketten.livewallpaper.android

import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidLiveWallpaperService
import nl.ketten.livewallpaper.KettenWallpaperApp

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

        override fun onDestroy() {
            engineVisibility(this, false)
            super.onDestroy()
        }
    }
}
