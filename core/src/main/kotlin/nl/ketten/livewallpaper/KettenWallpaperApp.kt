package nl.ketten.livewallpaper

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.utils.ScreenUtils
import java.time.LocalDateTime

/**
 * Shared by all platforms. Phase 1: black screen with the HUD block and a live battery value,
 * rendered on request only (SDD §2.1, §7).
 */
class KettenWallpaperApp(private val platform: PlatformBridge) : ApplicationAdapter(), WallpaperEvents {

    /** Frames rendered since start. Written on the GL thread only; read by the frame log (REQ-16). */
    @Volatile
    var framesRendered = 0L
        private set

    @Volatile private var batteryPercent = -1
    @Volatile private var visible = true
    @Volatile private var framesAtHide = 0L
    @Volatile private var framesAtTick = 0L

    /** Launcher swipe 0..1 (SDD §3.1). Stored now, used by the depth model from phase 3. */
    var homeOffsetX = 0.5f
        private set

    /** True while the wallpaper picker shows the preview. */
    var isPreview = false
        private set

    private var hud: HudRenderer? = null

    override fun create() {
        Gdx.graphics.isContinuousRendering = false
        hud = HudRenderer().also { it.create() }
        hud?.resize(Gdx.graphics.width, Gdx.graphics.height)
        refreshTexts()
        platform.attach(this)
        Gdx.app.log(TAG, "created, continuous rendering = ${Gdx.graphics.isContinuousRendering}")
        Gdx.graphics.requestRendering()
    }

    override fun resize(width: Int, height: Int) {
        hud?.resize(width, height)
        Gdx.graphics.requestRendering()
    }

    override fun render() {
        framesRendered++
        ScreenUtils.clear(0f, 0f, 0f, 1f)
        hud?.draw()
    }

    override fun resume() {
        refreshTexts()
        Gdx.graphics.requestRendering()
    }

    override fun dispose() {
        hud?.dispose()
        hud = null
    }

    // ---- WallpaperEvents: may arrive on any thread ----

    override fun batteryChanged(percent: Int) {
        if (percent == batteryPercent) return
        batteryPercent = percent
        onGlThread { refreshTexts() }
    }

    override fun timeChanged() {
        val now = framesRendered
        Gdx.app.log(TAG, "frames since previous time event: ${now - framesAtTick}")
        framesAtTick = now
        onGlThread { refreshTexts() }
    }

    override fun visibilityChanged(visible: Boolean) {
        if (visible == this.visible) return
        this.visible = visible
        if (visible) {
            Gdx.app.log(TAG, "visible; frames rendered while hidden: ${framesRendered - framesAtHide}")
            onGlThread { refreshTexts() }
        } else {
            framesAtHide = framesRendered
            Gdx.app.log(TAG, "hidden; rendering stops")
        }
    }

    // ---- Called by the Android wallpaper adapter, on the GL thread ----

    fun homeOffsetChanged(xOffset: Float) {
        homeOffsetX = xOffset
    }

    fun previewChanged(preview: Boolean) {
        isPreview = preview
    }

    private fun onGlThread(block: () -> Unit) {
        Gdx.app.postRunnable { block() }
        // Never wake the GPU while hidden: the runnable then waits for the next visible frame.
        if (visible) Gdx.graphics.requestRendering()
    }

    private fun refreshTexts() {
        val now = LocalDateTime.now()
        hud?.setTexts(
            HudFormat.time(now.toLocalTime()),
            HudFormat.date(now.toLocalDate(), platform.languageCode()),
            HudFormat.battery(batteryPercent)
        )
    }

    companion object {
        const val TAG = "KETTEN"
    }
}
