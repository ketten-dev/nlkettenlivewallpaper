package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.ApplicationListener
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.PixmapIO
import java.io.File
import java.util.zip.Deflater

/**
 * `--screenshot <file.png>`: render the app, save its own framebuffer as PNG and exit.
 * A first step towards `--export` (SDD §11); it reads only this window's GL framebuffer.
 */
class ScreenshotListener(private val app: ApplicationListener, private val out: File) : ApplicationListener by app {
    private var frames = 0

    override fun render() {
        app.render()
        frames++
        if (frames < 3) {
            Gdx.graphics.requestRendering()
            return
        }
        val w = Gdx.graphics.backBufferWidth
        val h = Gdx.graphics.backBufferHeight
        val pixmap = Pixmap.createFromFrameBuffer(0, 0, w, h)
        out.absoluteFile.parentFile?.mkdirs()
        PixmapIO.writePNG(Gdx.files.absolute(out.absolutePath), pixmap, Deflater.DEFAULT_COMPRESSION, true)
        pixmap.dispose()
        Gdx.app.log("KETTEN", "screenshot saved: ${out.absolutePath} (${w}x$h)")
        Gdx.app.exit()
    }
}
