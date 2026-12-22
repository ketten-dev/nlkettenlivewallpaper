package nl.ketten.livewallpaper.lwjgl3

import nl.ketten.livewallpaper.PlatformBridge
import nl.ketten.livewallpaper.WallpaperEvents
import java.util.Locale
import java.util.Timer
import kotlin.concurrent.timerTask

/** Fake platform for the desktop preview: fixed battery value, real clock with a minute tick. */
class DesktopPlatformBridge : PlatformBridge {
    private val timer = Timer("ketten-minute-tick", true)

    override fun languageCode(): String = Locale.getDefault().language

    override fun attach(events: WallpaperEvents) {
        events.batteryChanged(FAKE_BATTERY)
        val msToNextMinute = 60_000L - System.currentTimeMillis() % 60_000L
        timer.scheduleAtFixedRate(timerTask { events.timeChanged() }, msToNextMinute, 60_000L)
    }

    private companion object {
        const val FAKE_BATTERY = 73
    }
}
