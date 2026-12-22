package nl.ketten.livewallpaper.android

import com.badlogic.gdx.ApplicationListener
import com.badlogic.gdx.backends.android.AndroidWallpaperListener
import nl.ketten.livewallpaper.KettenWallpaperApp

/** Passes the wallpaper-only callbacks (launcher swipe, picker preview) on to the core app. LibGDX calls them on the GL thread. */
class AndroidWallpaperAdapter(private val app: KettenWallpaperApp) : ApplicationListener by app, AndroidWallpaperListener {
    override fun offsetChange(
        xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float, xPixelOffset: Int, yPixelOffset: Int
    ) {
        app.homeOffsetChanged(xOffset)
    }

    override fun previewStateChange(isPreview: Boolean) {
        app.previewChanged(isPreview)
    }

    override fun iconDropped(x: Int, y: Int) {
        // Dropping an icon does nothing; taps arrive through KettenEngine.
    }
}
