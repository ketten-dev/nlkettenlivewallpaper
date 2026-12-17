package nl.ketten.livewallpaper.android

import android.content.Context
import nl.ketten.livewallpaper.AmberHangers

/** The wallpaper's settings in SharedPreferences (SDD §3.3). The full settings screen follows in phase 6. */
object Settings {
    private const val FILE = "ketten_settings"
    private const val AMBER = "amber_hangers"

    fun amberHangers(c: Context): AmberHangers =
        runCatching { AmberHangers.valueOf(prefs(c).getString(AMBER, null) ?: "") }.getOrDefault(AmberHangers.FEW)

    fun setAmberHangers(c: Context, v: AmberHangers) {
        prefs(c).edit().putString(AMBER, v.name).apply()
    }

    private fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
