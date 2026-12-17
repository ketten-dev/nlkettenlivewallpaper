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
}

/** Events the platform pushes into the wallpaper. Safe to call from any thread. */
interface WallpaperEvents {
    /** 0..100, or -1 when unknown. */
    fun batteryChanged(percent: Int)

    /** Minute tick, or the clock, date or time zone changed. */
    fun timeChanged()

    /** The wallpaper became visible or hidden. Hidden means 0 fps (REQ-16). */
    fun visibilityChanged(visible: Boolean)
}
