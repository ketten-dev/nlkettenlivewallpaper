package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * HUD block (SDD §4.4, §5.3): KETTEN in relief, subtitle, time, date, battery, contact line, PREVIEW.
 *
 * Drawn at screen resolution into the intensity FBO, all in VT323 (owner, 17-12-2026: sharper text), sized by cap
 * height. The extrusion of KETTEN follows the parallax of the scene ([setTilt]: gyro and swipe), as if the letters
 * stood in the forest. Layouts are rebuilt only when a text, the position or the size changes; [draw] allocates
 * nothing.
 */
class HudRenderer : Disposable {
    private val batch = SpriteBatch()
    private var wordFont: BitmapFont? = null
    private var fontLarge: BitmapFont? = null
    private var fontSmall: BitmapFont? = null
    private var fontsFor = 0

    /** Where the back of the extrusion lies, per screen px of depth: the base direction plus the tilt. */
    private var tiltX = 0f
    private var tiltY = 0f

    private val wordmark = Line()

    /** KETTEN in relief (owner, 17-12-2026): extrusion layers to the lower right, back to front, and a lit top edge. */
    private val wordDepth = Array(MAX_DEPTH) { Line() }
    private val wordEdge = Line()
    private var depth = 0
    private var wordCap = 0f
    private val subtitle = Line()
    private val time = Line()
    private val date = Line()
    private val battery = Line()
    private val contact = Line()
    private val previewLabel = Line()
    private val lines = arrayOf(wordmark, subtitle, time, date, battery, contact, previewLabel)

    private var width = 0
    private var height = 0
    private var unit = 1
    private var position = HudPosition.LOW

    /**
     * The shadow of the HUD (owner, 17-12-2026): one rectangle per visible line, x0 y0 x1 y1 in screen px (row 0 =
     * bottom) with a margin. Plants grow through the block; veg.frag darkens them inside and softly around these
     * rectangles, so the text always stands out. [shadowCount] rectangles are valid.
     */
    val shadowRects = FloatArray(4 * MAX_SHADOWS)
    var shadowCount = 0
        private set

    private var timeText = ""
    private var dateText = ""
    private var batteryText = ""
    private var contactText = ""
    private var preview = false

    fun create() {}

    /** [outW]×[outH]: the size of the intensity FBO in screen pixels. */
    fun resize(outW: Int, outH: Int) {
        if (outW <= 0 || outH <= 0) return
        if (outW == width && outH == height) return
        width = outW
        height = outH
        batch.projectionMatrix.setToOrtho2D(0f, 0f, outW.toFloat(), outH.toFloat())
        // Size unit: 4 screen px on a 1080×2400 screen (one font pixel of the former pixel font).
        unit = max(1, (minOf(outW.toFloat(), 0.5f * outH) / 270f).roundToInt())
        createFonts()
        layout()
    }

    fun setPosition(p: HudPosition) {
        if (p == position) return
        position = p
        layout()
    }

    /**
     * Texts of the block. Empty texts are not drawn, but every line keeps its place (the lock screen hides the clock
     * without the layout jumping, SDD §5.4). [preview]: the small `PREVIEW` label while overrides are set (REQ-23).
     */
    fun setTexts(time: String, date: String, battery: String, contact: String = "", preview: Boolean = false) {
        if (time == timeText && date == dateText && battery == batteryText && contact == contactText && preview == this.preview) return
        timeText = time
        dateText = date
        batteryText = battery
        contactText = contact
        this.preview = preview
        layout()
    }

    /**
     * Parallax of the scene, −1..1 per axis (gyro and swipe, as Δ of the depth model): the back of KETTEN moves the
     * way the deeper layers move, the face stays where it is (REQ-11).
     */
    fun setTilt(x: Float, y: Float) {
        tiltX = x.coerceIn(-1f, 1f)
        tiltY = y.coerceIn(-1f, 1f)
    }

    fun draw() {
        if (width == 0) return
        batch.begin()
        batch.setColor(1f, 1f, 1f, 1f)
        // Extrusion: layer i lies (i + 1) / depth of the way to the back, along the base direction (lower right)
        // turned by the tilt.
        val bx = depth * (BASE_X + TILT * tiltX)
        val by = depth * (BASE_Y + TILT * tiltY)
        for (i in depth - 1 downTo 0) {
            val f = (i + 1f) / depth
            wordDepth[i].draw(batch, (bx * f).roundToInt().toFloat(), (by * f).roundToInt().toFloat())
        }
        wordEdge.draw(batch)
        for (l in lines) l.draw(batch)
        batch.end()
    }

    private fun layout() {
        if (width == 0) return
        val h = height.toFloat()
        val center = position.center * h

        // KETTEN in relief: an extrusion of 0.4 × the cap height in 1 px layers. Right behind the face a dark contour
        // of [unit] px separates it from the sides; the sides then run from just under the brightness of text down
        // to tint 1 at the back. A thin edge in tint 5 lights the top.
        val wordY = center + 0.080f * h
        depth = minOf(MAX_DEPTH, (0.4f * wordCap).roundToInt().coerceAtLeast(2))
        val rim = minOf(depth - 1, max(1, unit / 2))
        for (i in 0 until depth) {
            val f = (i - rim) / maxOf(1f, depth - 1f - rim)
            val t = if (i < rim) Palette.tint(1) * 0.3f else DEPTH_FRONT * (1f - f) + Palette.tint(1) * f
            depthTints[i].set(t, t, t, 1f)
            wordDepth[i].set(wordFont, "KETTEN", depthTints[i], wordY)
        }
        wordEdge.set(wordFont, "KETTEN", TINT_5, wordY, dy = max(1, unit / 2).toFloat())
        wordmark.set(wordFont, "KETTEN", TINT_4, wordY)
        subtitle.set(fontSmall, SUBTITLE, TINT_3, center + 0.037f * h)
        time.set(fontLarge, timeText, TINT_4, center - 0.005f * h)
        date.set(fontSmall, dateText, TINT_3, center - 0.045f * h)
        battery.set(fontSmall, batteryText, TINT_4, center - 0.080f * h)
        contact.set(fontSmall, contactText.uppercase(), TINT_3, center - 0.104f * h)
        previewLabel.set(fontSmall, if (preview) PREVIEW else "", TINT_3, center - 0.123f * h)
        updateShadow()
    }

    private fun updateShadow() {
        val k = minOf(width.toFloat(), 0.5f * height) / 1080f
        val px = SHADOW_PAD_X * k
        val py = SHADOW_PAD_Y * k
        shadowCount = 0
        for (l in lines) {
            if (!l.visible) continue
            val o = 4 * shadowCount++
            // The wordmark's shadow takes its extrusion along, in whatever direction the tilt turns it.
            val extra = if (l === wordmark) depth * (BASE_X + TILT) else 0f
            shadowRects[o] = l.left - extra - px; shadowRects[o + 1] = l.bottom - extra - py
            shadowRects[o + 2] = l.right + extra + px; shadowRects[o + 3] = l.top + extra + py
        }
    }

    /** VT323 for every line, sized by cap height: KETTEN and the time 15 units, the small lines 5.5. */
    private fun createFonts() {
        if (unit == fontsFor) return
        disposeFonts()
        fontsFor = unit
        wordFont = font(15f * unit, 3f)
        wordCap = wordFont?.capHeight ?: 0f
        fontLarge = font(15f * unit, 3f)
        fontSmall = font(5.5f * unit, 1f)
    }

    /** [FONT_FILE] at the size whose cap height is [capHeight] screen px. */
    private fun font(capHeight: Float, fallbackScale: Float): BitmapFont = try {
        val g = FreeTypeFontGenerator(Gdx.files.internal(FONT_DIR + FONT_FILE))
        try {
            val probe = g.generateFont(params(100).apply { characters = "H" })
            val cap = probe.capHeight
            probe.dispose()
            val size = max(6, (100f * capHeight / cap).roundToInt())
            g.generateFont(params(size)).apply { setUseIntegerPositions(true) }
        } finally {
            g.dispose()
        }
    } catch (e: Exception) {
        // SDD §9: missing or broken font -> log and fall back to LibGDX's built-in font, never crash.
        Gdx.app.error(TAG, "Font $FONT_FILE unusable, falling back to the default font", e)
        fallbackFont(fallbackScale * unit)
    }

    private fun params(size: Int) = FreeTypeFontGenerator.FreeTypeFontParameter().apply {
        this.size = size
        mono = false
        color = Color.WHITE
        minFilter = Texture.TextureFilter.Linear
        magFilter = Texture.TextureFilter.Linear
        hinting = FreeTypeFontGenerator.Hinting.AutoMedium
        characters = FreeTypeFontGenerator.DEFAULT_CHARS + "—"
    }

    private fun fallbackFont(scale: Float) = BitmapFont().apply {
        data.setScale(scale)
        setUseIntegerPositions(true)
        region.texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
    }

    private fun disposeFonts() {
        wordFont?.dispose(); wordFont = null
        fontSmall?.dispose(); fontSmall = null
        fontLarge?.dispose(); fontLarge = null
        fontsFor = 0
    }

    override fun dispose() {
        disposeFonts()
        batch.dispose()
    }

    /** One centred line of text with its layout cached. */
    private inner class Line {
        private val layout = GlyphLayout()
        private var font: BitmapFont? = null
        private var x = 0f
        private var y = 0f

        val visible get() = font != null && layout.width > 0f
        val left get() = x
        val right get() = x + layout.width
        val top get() = y
        val bottom get() = y - layout.height

        fun set(f: BitmapFont?, text: String, tint: Color, centerY: Float, dx: Float = 0f, dy: Float = 0f) {
            font = f
            if (f == null) return
            layout.setText(f, text, tint, 0f, Align.left, false)
            x = ((width - layout.width) / 2f).roundToInt().toFloat() + dx
            y = (centerY + layout.height / 2f).roundToInt().toFloat() + dy
        }

        fun draw(b: SpriteBatch, ox: Float = 0f, oy: Float = 0f) {
            font?.draw(b, layout, x + ox, y + oy)
        }
    }

    companion object {
        private const val TAG = "KETTEN"
        private const val FONT_DIR = "fonts/"
        private const val FONT_FILE = "VT323-Regular.ttf"

        /** Extrusion direction per px of depth: lower right at rest, turned up to [TILT] by the parallax. */
        private const val BASE_X = 0.7f
        private const val BASE_Y = -0.7f
        private const val TILT = 0.8f

        /** Brightest side layer: just below the text threshold of the render checks. */
        private val DEPTH_FRONT = Palette.tint(2) * 1.3f
        private const val SUBTITLE = "— ORGANIC // HARDWARE —"
        private const val PREVIEW = "PREVIEW"

        /** Shadow rectangles: one per line; margin around each in screen px on a 1080-wide screen. */
        const val MAX_SHADOWS = 8
        private const val SHADOW_PAD_X = 12f
        private const val SHADOW_PAD_Y = 6f

        private const val MAX_DEPTH = 64
        private val depthTints = Array(MAX_DEPTH) { Color() }

        private val TINT_3 = Color(Palette.tint(3), Palette.tint(3), Palette.tint(3), 1f)
        private val TINT_4 = Color(Palette.tint(4), Palette.tint(4), Palette.tint(4), 1f)
        private val TINT_5 = Color(Palette.tint(5), Palette.tint(5), Palette.tint(5), 1f)
    }
}
