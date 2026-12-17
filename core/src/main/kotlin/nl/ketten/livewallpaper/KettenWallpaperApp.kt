package nl.ketten.livewallpaper

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.utils.ScreenUtils

/** Shared by all platforms. Placeholder from the project skeleton: draws pure black. Built out from phase 1 (SDD §12). */
class KettenWallpaperApp : ApplicationAdapter() {
    override fun render() {
        ScreenUtils.clear(0f, 0f, 0f, 1f)
    }
}
