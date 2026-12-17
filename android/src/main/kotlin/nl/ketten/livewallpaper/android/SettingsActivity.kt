package nl.ketten.livewallpaper.android

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import nl.ketten.livewallpaper.AmberHangers
import nl.ketten.livewallpaper.R

/**
 * Launcher activity and wallpaper settings (SDD §1.2). Phase 1 only has the "Set as wallpaper"
 * button; the settings themselves, onboarding and "About KETTEN" follow in phase 6.
 */
class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<TextView>(R.id.version).text = getString(R.string.version_label, versionName())
        findViewById<Button>(R.id.set_wallpaper).setOnClickListener { openWallpaperPicker() }
        val group = findViewById<RadioGroup>(R.id.amber_group)
        val ids = mapOf(AmberHangers.OFF to R.id.amber_off, AmberHangers.FEW to R.id.amber_few, AmberHangers.MANY to R.id.amber_many)
        group.check(ids.getValue(Settings.amberHangers(this)))
        group.setOnCheckedChangeListener { _, id ->
            ids.entries.firstOrNull { it.value == id }?.let { Settings.setAmberHangers(this, it.key) }
        }
    }

    /** REQ-29: opens the system picker with KETTEN already selected. */
    private fun openWallpaperPicker() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, KettenLiveWallpaperService::class.java)
        )
        try {
            startActivity(direct)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(this, R.string.set_wallpaper_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun versionName(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
}
