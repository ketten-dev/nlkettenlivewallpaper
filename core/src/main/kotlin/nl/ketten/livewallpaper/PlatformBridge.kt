package nl.ketten.livewallpaper

/** Everything the wallpaper needs from the platform (SDD §2: core knows nothing about Android). */
interface PlatformBridge {
    /** Language code of the app, e.g. "nl" or "en". Decides the month abbreviations (SDD §3.2). */
    fun languageCode(): String

    /**
     * Called once from [KettenWallpaperApp.create]. From then on the platform pushes battery,
     * time and visibility changes into [events]. While the wallpaper is hidden the platform
     * delivers nothing, so nothing wakes up (SDD §3.1, §7).
     */
    fun attach(events: WallpaperEvents)

    /**
     * Asks for one more frame after [delayMs] (the animation tier of SDD §7: wind and particles at max_fps). Called
     * after every animated frame while visible; when hidden nothing is asked, so nothing wakes up.
     */
    fun requestFrameIn(delayMs: Long) {
        if (!frameTask.isScheduled) com.badlogic.gdx.utils.Timer.schedule(frameTask, delayMs / 1000f)
    }

    /** The user's settings (SDD §3.3). Read at start and after every [WallpaperEvents.settingsChanged]. */
    fun settings(): WallpaperSettings = WallpaperSettings()

    /** The user tapped an LED on or off: keep it (bits as in [LedLights.out]). */
    fun saveLedsOut(out: Int) {}

    /** True while the keyguard (lock screen) is up (SDD §5.4). */
    fun keyguardLocked(): Boolean = false

    /** Lowest edge of the display cutout at the top, in screen px; 0 = none (SDD §5.3, free zone 2). */
    fun cutoutTopPx(): Int = 0
}

/** One reused timer task for [PlatformBridge.requestFrameIn]: no allocation per frame. */
private val frameTask = object : com.badlogic.gdx.utils.Timer.Task() {
    override fun run() {
        com.badlogic.gdx.Gdx.graphics.requestRendering()
    }
}

/** Events the platform pushes into the wallpaper. Safe to call from any thread. */
interface WallpaperEvents {
    /** 0..100, or -1 when unknown; [charging] = connected to power. */
    fun batteryChanged(percent: Int, charging: Boolean = false)

    /** A tap on an empty spot of the home screen, screen px, row 0 = top. */
    fun tapped(x: Int, y: Int) {}

    /** Minute tick, or the clock, date or time zone changed. */
    fun timeChanged()

    /** The wallpaper became visible or hidden. Hidden means 0 fps (REQ-16). */
    fun visibilityChanged(visible: Boolean)

    /** A setting changed (SDD §3.3: applied at once). */
    fun settingsChanged() {}

    /** The keyguard came up or went away (SDD §5.4). */
    fun lockChanged() {}

    /** Gyro horizon −1..1 per axis (SDD §3.1); 0, 0 when the gyro stops. */
    fun horizonChanged(x: Float, y: Float) {}
}
