package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Everything one vegetation generation depends on (SDD §6.2): equal parameters give equal geometry (REQ-07).
 * [layerPads]: board x of the plant pads per layer (front plane, art px), from the PCB.
 */
data class VegetationParams(
    val artW: Int,
    val artH: Int,
    val hud: HudPosition,
    val dayKey: Int,
    val biome: Biome,
    val layerPads: List<List<Float>>,
    /** LEDs on the screen at neutral Δ: x, y, radius (art px) of the lens and its halo. Layer 3 keeps clear of them. */
    val leds: List<Float> = emptyList(),
    val amber: AmberHangers = AmberHangers.FEW,
    /** Bus ends of the PCB near the horizon: x (front plane, art px) and depth s per bus. */
    val traceEnds: List<Float> = emptyList(),
    /** Season of the day (SDD §6.4): leaf density, buds, autumn colour, winter frost. */
    val season: Season = Season.SUMMER,
    /** Free band at the top as a fraction of the height; 0 = the scene runs to the top edge (SDD §5.3). */
    val topMargin: Float = VegetationGenerator.TOP_MARGIN,
)

/** Vertices and indices of one draw call; under 65 536 vertices, so short indices work on GLES 2. */
class VegetationChunk(val vertices: FloatArray, val indices: ShortArray)

/**
 * One layer, drawn in index order. The first [baseVertices] vertices are the permanent base (fixed seed):
 * they are the same every day (REQ-07).
 */
class VegetationLayer(val chunks: List<VegetationChunk>, val baseVertices: Int) {
    val vertexCount get() = chunks.sumOf { it.vertices.size / VegetationGenerator.FLOATS_PER_VERTEX }

    /** Highest screen y (neutral, art px) that geometry visible at growth [v] can reach. For the render checks. */
    fun visibleTop(v: Float): Float {
        val f = VegetationGenerator.FLOATS_PER_VERTEX
        var top = Float.NEGATIVE_INFINITY
        for (c in chunks) {
            val a = c.vertices
            var i = 0
            while (i < a.size) {
                if (a[i + 6] < v) top = max(top, max(a[i + 1], a[i + 3]) + max(0f, a[i + 5]) * a[i + 10])
                i += f
            }
        }
        return top
    }
}

class VegetationGeometry(val layers: List<VegetationLayer>)

/**
 * Procedural vegetation (SDD §6.2), biome `LOW_VEGETATION`: ferns, rhododendrons, grass and vines that frame the
 * screen, after the original KETTEN artwork. Pure Kotlin, no GL: runs on a worker thread and in unit tests.
 *
 * Coordinates are art pixels on the screen at neutral Δ, origin bottom left. A layer at depth s_i stands on the
 * PCB row at s_i (y = VP0.y·(1 − s_i)); the shader adds the layer's displacement round((1 − s_i)·Δ).
 *
 * The vines grow by space colonization: attraction points cover the growth area of the layer except the free
 * zones, and branches grow from the pads towards them, so plants climb the sides and arch over the HUD block.
 * Everything gets a birth window t0..t1 in [0, 1]; the shader shows a part when the layer growth v_i passes it.
 * Parts with t1 ≤ b_i (the permanent base) come from a fixed seed; the rest grows on from the base with a day seed.
 *
 * Vertex: anchor xy, target xy, offset xy, t0, t1, intensity, wind weight, thickening (factor, tEnd), rim. The shader
 * draws mix(anchor, target, smoothstep(f)) + offset·thick with f = clamp((v − t0)/(t1 − t0), 0, 1), so a stem grows
 * from its start and a leaf unfolds from its base; at f = 0 every primitive collapses onto its anchor. A stem thickens
 * from its start width to factor × that width while the vine above it grows (until tEnd). Rim (0..1) says how much a
 * part glows when backlit: edges and thin stems a lot, leaf fills little (the LEDs stand behind layer 3).
 */
class VegetationGenerator(private val seed: Long = SEED) {

    fun generate(p: VegetationParams): VegetationGeometry =
        VegetationGeometry(List(DepthModel.LAYER_DEPTHS.size) { LayerBuilder(p, it).build() })

    // ------------------------------------------------------------------------------------------------ styles

    /** Intensities and sizes per layer, back to front (SDD §6.2). */
    private class Style(
        val stem: Float, val trunk: Float, val bark: Float, val highlight: Float,
        val leafFill: Float, val leafEdge: Float, val vein: Float,
        val size: Float, val step: Float, val tipR: Float, val maxR: Float,
        val influence: Float, val baseAttractors: Int, val dayAttractors: Int, val baseHeight: Float,
        val branch: Float, val leafChance: Float,
    )

    /** The shape language of a biome (SDD §6.2). */
    private enum class Form { FERNS, CROWNS, CONIFERS, LIANAS, MYCELIUM }

    /**
     * A biome as parameters of the same generator: [attractors] scales the vines' growth targets, [tropism] their
     * upward pull, [leafScale] the leaves, [alongLeaves] the chance of a leaf along a stem (not only at its tip),
     * [fern] the chance of a fern frond instead of a leaf. [evergreen]: no bare twigs in autumn and winter;
     * [deciduous]: bare in winter.
     */
    private class Profile(
        val form: Form, val attractors: Float, val tropism: Float, val leafScale: Float, val alongLeaves: Float,
        val fern: Float, val evergreen: Boolean, val deciduous: Boolean,
    )

    companion object {
        const val FLOATS_PER_VERTEX = 23

        private fun profile(b: Biome) = when (b) {
            Biome.LOW_VEGETATION -> Profile(Form.FERNS, 1f, 0.18f, 1f, 0f, 0.08f, evergreen = false, deciduous = false)
            Biome.DECIDUOUS_FOREST -> Profile(Form.CROWNS, 1.1f, 0.12f, 1f, 0.12f, 0f, evergreen = false, deciduous = true)
            Biome.PINE_FOREST -> Profile(Form.CONIFERS, 0.35f, 0.25f, 1f, 0f, 0f, evergreen = true, deciduous = false)
            Biome.JUNGLE -> Profile(Form.LIANAS, 1.6f, 0.1f, 1.55f, 0.3f, 0.22f, evergreen = true, deciduous = false)
            Biome.MICRO_BIOLOGY -> Profile(Form.MYCELIUM, 1.3f, 0.04f, 1f, 0f, 0f, evergreen = true, deciduous = false)
        }
        const val SEED = 0x4B455454454EL

        /** Largest |Δx| and |Δy| of the depth model as fractions of the art size (SDD §5.2). */
        const val MAX_DX = 0.08f
        const val MAX_DY = 0.03f

        /** Margin around the HUD block in art px (SDD §5.3), plus the wind of phase 5 (SDD §6.3). */
        const val ZONE_MARGIN = 2f
        const val WIND_BASE = 3.2f
        val WIND_FACTOR = floatArrayOf(0.2f, 0.3f, 0.4f, 0.6f, 1.1f, 1.6f)

        /**
         * Free band at the top as a fraction of the height. 0 since the owner's decision of 18-12-2026: the scene runs
         * to the top edge of the screen, behind the status bar and the camera (it was 48 dp / the cutout before).
         */
        const val TOP_MARGIN = 0f

        private const val MAX_NODES = 5000

        /** Base radius of the near layer's hero trunks, in art px at k = 1. */
        private const val HERO_R = 9f
        private const val LEAF_TIME = 0.03f

        /** Part of the height that already stands at sunrise, and the growth at which a front trunk is complete. */
        private const val SEEDLING = 0.14f
        private const val TRUNK_DONE = 0.72f

        /** Width of fresh wood in the avenue rows relative to the full width in the evening. */
        private const val YOUNG = 0.3f
        private const val YOUNG_VINE = 0.4f
        private const val MAX_CHUNK = 65000

        /** Amber accents: negative intensities (see shaders/veg.frag), amber ramp 1/3, 2/3. */
        private const val AMBER_MID = -0.67f
        private const val AMBER_LIGHT = -1f

        /** Pine: the boughs above this fraction of the trunk grow during the day, the rest is the base. */
        private const val CROWN_FROM = 0.6f

        /** A fully grown vine may get this much thicker than the base style's maxR. */
        private const val FULL_R = 2f

        // Back to front. The three background layers darken with depth, so the light front stands out (original
        // artwork); the deepest stays below tint 1 (I < 0.2) and may grow behind the HUD (REQ-06).
        private val STYLES = arrayOf(
            // 0-3: the far rows of the avenue. Dark against the light on the horizon, clearer towards the viewer.
            // 0 deepest
            Style(stem = 0.13f, trunk = 0.13f, bark = 0.15f, highlight = 0.17f, leafFill = 0.12f, leafEdge = 0.16f, vein = 0.14f,
                size = 0.8f, step = 3f, tipR = 0.5f, maxR = 2.5f, influence = 60f, baseAttractors = 0, dayAttractors = 0,
                baseHeight = 0f, branch = 0f, leafChance = 0f),
            // 1
            Style(stem = 0.18f, trunk = 0.18f, bark = 0.21f, highlight = 0.25f, leafFill = 0.17f, leafEdge = 0.22f, vein = 0.19f,
                size = 0.8f, step = 3f, tipR = 0.5f, maxR = 2.5f, influence = 60f, baseAttractors = 0, dayAttractors = 0,
                baseHeight = 0f, branch = 0f, leafChance = 0f),
            // 2
            Style(stem = 0.25f, trunk = 0.25f, bark = 0.29f, highlight = 0.34f, leafFill = 0.24f, leafEdge = 0.3f, vein = 0.26f,
                size = 0.8f, step = 3f, tipR = 0.5f, maxR = 2.5f, influence = 60f, baseAttractors = 0, dayAttractors = 0,
                baseHeight = 0f, branch = 0f, leafChance = 0f),
            // 3
            Style(stem = 0.34f, trunk = 0.33f, bark = 0.39f, highlight = 0.45f, leafFill = 0.32f, leafEdge = 0.41f, vein = 0.35f,
                size = 0.8f, step = 3f, tipR = 0.5f, maxR = 2.5f, influence = 60f, baseAttractors = 0, dayAttractors = 0,
                baseHeight = 0f, branch = 0f, leafChance = 0f),
            // 4 middle: airy, lit
            Style(stem = 0.58f, trunk = 0.5f, bark = 0.66f, highlight = 0.9f, leafFill = 0.42f, leafEdge = 0.66f, vein = 0.6f,
                size = 0.85f, step = 4f, tipR = 0.5f, maxR = 4.6f, influence = 90f, baseAttractors = 40, dayAttractors = 200,
                baseHeight = 0.2f, branch = 0.08f, leafChance = 0.24f),
            // 5 near: two heavy trunks with a neon core and few leaves, high contrast
            Style(stem = 0.78f, trunk = 0.66f, bark = 0.8f, highlight = 1f, leafFill = 0.52f, leafEdge = 0.86f, vein = 0.75f,
                size = 1.25f, step = 5f, tipR = 0.6f, maxR = 6.5f, influence = 110f, baseAttractors = 14, dayAttractors = 110,
                baseHeight = 0.08f, branch = 0.06f, leafChance = 0.22f),
        )
    }

    // ------------------------------------------------------------------------------------------------ layer

    private inner class LayerBuilder(val p: VegetationParams, val li: Int) {
        val w = p.artW.toFloat()
        val h = p.artH.toFloat()
        // Size unit: the art width, but no more than half the height, so leaves keep their size on wide screens.
        val k = min(w, 0.5f * h) / 540f
        val s = DepthModel.LAYER_DEPTHS[li]
        val vpx = DepthModel.VP_X * w
        val vpy = DepthModel.VP_Y * h
        val groundY = vpy * (1f - s)
        val st = STYLES[li]
        val bio = profile(p.biome)
        val base = GrowthClock.LAYER_BASE[li]
        val out = Mesh()

        // Free zones (SDD §5.3), widened by the largest displacement of this layer and the wind, so no tilt,
        // swipe or gust can ever bring a plant into them (REQ-06).
        val windReserve = ceil(WIND_BASE * WIND_FACTOR[li])
        val mx = ceil((1f - s) * (MAX_DX * w + 1f)) + windReserve + ZONE_MARGIN
        val my = ceil((1f - s) * (MAX_DY * h + 1f)) + windReserve + ZONE_MARGIN
        // Without a top margin the plants grow past the top edge by the largest displacement, so tilting never
        // shows a bare strip there.
        val top = if (p.topMargin <= 0f) h + my else h * (1f - p.topMargin) - my

        /** Plant feet: pads of this layer on the screen. */
        val feet: FloatArray = p.layerPads[li].map { vpx + (it - vpx) * s }.sorted().toFloatArray()

        /** LED windows (near layer only): x, y, radius widened by the relative displacement and the wind. */
        val ledWindows: FloatArray = if (li != DepthModel.NEAR) FloatArray(0) else FloatArray(p.leds.size) { i ->
            if (i % 3 == 2) p.leds[i] + ceil(0.3f * (MAX_DX * w + 1f)) + windReserve + ZONE_MARGIN else p.leds[i]
        }

        fun free(x: Float, y: Float, r: Float = 0f): Boolean {
            if (y + r > top || y < 0f || x < -0.08f * w || x > 1.08f * w) return false
            var i = 0
            while (i + 2 < ledWindows.size) {
                val rr = ledWindows[i + 2] + r
                val dx = x - ledWindows[i]
                val dy = y - ledWindows[i + 1]
                if (dx * dx + dy * dy < rr * rr) return false
                i += 3
            }
            // Plants grow through the HUD block (owner, 17-12-2026): veg.frag darkens them behind every line of the
            // HUD (the shadow), so the text stands out while the trees run on. See HudRenderer.shadowRects.
            return true
        }

        fun nearestFoot(x: Float): Float {
            var best = x
            var bd = Float.MAX_VALUE
            for (f in feet) if (abs(f - x) < bd) { bd = abs(f - x); best = f }
            return best
        }

        fun wind(y: Float) = ((y - groundY) / (0.7f * h)).coerceIn(0f, 1f)

        fun build(): VegetationLayer {
            val baseRnd = Rng(seed * 31 + p.biome.ordinal * 7919L + li * 104729L)
            val dayRnd = Rng(seed * 17 + p.dayKey * 2654435761L + p.biome.ordinal * 7919L + li * 104729L + 1)
            if (li < DepthModel.MIDDLE) return avenueRow(baseRnd, dayRnd)
            return when (bio.form) {
                Form.CONIFERS -> spruceLayer(baseRnd, dayRnd)
                Form.MYCELIUM -> fungiLayer(baseRnd, dayRnd)
                else -> organicLayer(baseRnd, dayRnd)
            }
        }

        // ------------------------------------------------------------------------------------------ vines

        // ------------------------------------------------------------------------------------------ biome shapes

        fun curl(rnd: Rng, x0: Float, y0: Float, t: Float) {
            var x = x0
            var y = y0
            var a = -PI.toFloat() / 2f
            val turn = (if (rnd.chance(0.5f)) 1f else -1f) * 0.42f
            val size = st.size * k * rnd.range(10f, 18f)
            for (i in 0 until 14) {
                a += turn * (1f + i / 5f)
                val l = size / 14f * (1.4f - i / 14f)
                val x1 = x + cos(a) * l
                val y1 = y + sin(a) * l
                if (!free(x1, y1, 1f)) return
                out.segment(x, y, x1, y1, 0.5f, 0.5f, t, t, st.stem, wind(y), wind(y1))
                x = x1
                y = y1
            }
        }

        /**
         * A mushroom of height [ht] and cap width [capW]: a slightly bent stalk with a light band, a domed cap with a
         * bright rim, gills underneath and glowing spots. The stalk grows first, then the cap unfolds from its middle.
         */
        fun mushroom(rnd: Rng, x0: Float, y0: Float, ht: Float, capW0: Float, ta: Float, tb: Float) {
            if (ht < 3f) return
            val grows = tb > ta
            val n = max(4, (ht / (6f * k)).toInt()).coerceAtMost(26)
            val lean = rnd.range(-0.1f, 0.1f) * ht
            val curl = rnd.range(-0.05f, 0.05f) * ht
            fun sx(u: Float) = x0 + lean * u * u + curl * sin(PI.toFloat() * u)
            val x = sx(1f)
            val y = y0 + ht
            // From below a cap shows its underside, from above only its top: the eye is at the vanishing point.
            val view = ((y - vpy) / (0.3f * h)).coerceIn(0f, 1f)
            val m = if (capW0 > 60f * k) 26 else if (capW0 > 16f * k) 16 else 10
            val cx = FloatArray(m + 1); val cy = FloatArray(m + 1); val ca = FloatArray(m + 1); val wd = FloatArray(m + 1); val lip = FloatArray(m + 1)
            val hRatio = rnd.range(0.38f, 0.52f)
            val bell = rnd.range(0.42f, 0.6f)
            val tilt = rnd.range(-0.06f, 0.06f)
            var capW = capW0
            var capH = 0f
            var fits = false
            while (!fits && capW >= 3f * k * s) {
                capH = capW * hRatio
                fits = true
                for (i in 0..m) {
                    // Denser towards the edges, where the outline turns.
                    val u = -cos(PI.toFloat() * i / m)
                    val round = sqrt(max(0f, 1f - u * u))
                    lip[i] = capW * (0.035f + 0.15f * view) * round
                    val top = capH * round.pow(2f * bell)
                    cx[i] = x + 0.5f * capW * u
                    // Below the horizon the near lip of the dome hangs over the front.
                    val low = -capW * 0.07f * (1f - view) * round
                    wd[i] = max(0.3f, 0.5f * (top - low))
                    cy[i] = y + tilt * capW * u + 0.5f * (top + low)
                    if (!free(cx[i], cy[i] + wd[i]) || !free(cx[i], y - lip[i])) { fits = false; break }
                }
                if (!fits) capW *= 0.8f
            }
            if (!fits) return
            val r0 = max(0.6f, capW * 0.05f + ht * 0.012f)
            for (i in 1..n) if (!free(sx(i.toFloat() / n), y0 + ht * i / n, r0 + 1f)) return
            // Everything unfolds from the foot, so a young mushroom is a small mushroom, never a bare stalk.
            val wt = wind(y) * 0.25f
            fun edge(i: Int) = y + tilt * capW * (cx[i] - x) / (0.5f * capW)
            out.rim = 0.4f
            out.kind = 3f
            out.strip(x0, y0, cx, cy, ca, wd, 0f, ta, tb, st.leafEdge, wt)
            out.kind = 0f
            if (view > 0.02f) {
                // The underside: a dark bowl with gills that glow from within, brightest at the stalk.
                out.rim = 0f
                out.strip(x0, y0, cx, FloatArray(m + 1) { edge(it) }, ca, FloatArray(m + 1) { max(0.3f, lip[it]) }, 0f, ta, tb, st.leafFill, wt)
                val gills = (capW / (4.2f * k)).toInt().coerceIn(4, 40)
                val glowing = li >= DepthModel.MIDDLE
                for (g in 0 until gills) {
                    val an = 2f * PI.toFloat() * (g + 0.5f) / gills
                    val u = cos(an)
                    val gx = x + 0.5f * capW * u * 0.96f
                    val gy = y + tilt * capW * u + capW * (0.035f + 0.15f * view) * sin(an) * 0.94f
                    if (glowing) out.emit = 1f
                    out.line(x0, y0, x + (gx - x) * 0.2f, y + (gy - y) * 0.2f, gx, gy, max(0.5f, 0.55f * k), ta, tb, if (glowing) (if (g % 2 == 0) 0.85f else 0.55f) * (if (li == DepthModel.NEAR) 1f else 0.8f) else st.vein, wt)
                    out.emit = 0f
                }
                out.rim = 0.6f
                for (i in 1..m) out.line(x0, y0, cx[i - 1], edge(i - 1) - lip[i - 1], cx[i], edge(i) - lip[i], max(0.5f, 1f * k * s), ta, tb, st.highlight, wt)
            }
            // The stalk: thicker at the foot, with a frill under the cap of a large one.
            out.rim = 0.5f
            out.kind = 4f
            val top = 1f - 0.02f * view
            val px = FloatArray(n + 1) { sx(top * it / n) }
            val py = FloatArray(n + 1) { y0 + ht * top * it / n }
            val pa = FloatArray(n + 1) { i -> val q = max(1, i); atan2(py[q] - py[q - 1], px[q] - px[q - 1]) }
            out.strip(x0, y0, px, py, pa, FloatArray(n + 1) { val u = it.toFloat() / n; r0 * (0.8f + 0.75f * (1f - u).pow(5) + 0.35f * u.pow(8)) }, 0f, ta, tb, st.trunk, wt)
            out.kind = 0f
            if (capW > 40f * k) {
                val fy = y0 + ht * 0.8f
                val fx = sx(0.8f)
                val down = FloatArray(6) { -PI.toFloat() / 2f }
                val drop = floatArrayOf(0f, 0.25f, 0.6f, 1.0f, 1.35f, 1.5f)
                val wide = floatArrayOf(0.85f, 1.05f, 1.3f, 1.62f, 1.75f, 1.5f)
                out.kind = 4f
                out.strip(x0, y0, FloatArray(6) { fx }, FloatArray(6) { fy - drop[it] * r0 }, down, FloatArray(6) { wide[it] * r0 }, 0f, ta, tb, st.leafEdge, wt)
                out.kind = 0f
            }
            out.rim = 0f
            // Lights on the cap; amber now and then.
            val spots = (capW / (11f * k)).toInt().coerceIn(1, 11)
            repeat(spots) {
                val i = rnd.int(2, m - 1).coerceIn(1, m - 1)
                val v = rnd.range(-0.35f, 0.72f)
                out.disc(cx[i], cy[i] + wd[i] * v, max(0.7f, capW * rnd.range(0.012f, 0.03f)), if (grows) tb else ta, if (grows) min(1f, tb + 0.02f) else ta, if (li < DepthModel.MIDDLE) min(1f, 1.6f * st.highlight) else if (rnd.chance(0.3f)) AMBER_LIGHT else 0.95f, wt)
            }
        }

        // ------------------------------------------------------------------------------------------ avenue

        /** Height of the trees of this row on the screen: everything in a far row scales with its depth. */
        val rowH = (Avenue.TREE_HEIGHT * h + vpy) * s

        /** How much of its own BioLight reaches height [y] of a tree. */
        fun litAt(y: Float) = exp(-max(0f, y - groundY) / (0.13f * rowH))

        /**
         * One far row of the [Avenue]: undergrowth beside the path, then the trees from the outside in, each with a
         * BioLight at its foot. The shapes are fixed (REQ-07); the day decides about blossom and fireflies.
         */
        fun avenueRow(rnd: Rng, dayRnd: Rng): VegetationLayer {
            out.lit = 0f
            var x = 0f
            while (x < w) {
                val off = abs(x - vpx) / (w * s)
                val ht = rnd.range(50f, 110f) * k * s * (if (off > 1.2f) 1.7f else 1f)
                if (off > 0.62f) { out.lit = 0.12f; bush(rnd, x, ht) }
                x += rnd.range(0.05f, 0.16f) * w * s
            }
            val tips = FloatList()
            for (c in Avenue.COLUMNS.indices.reversed()) for (sd in floatArrayOf(-1f, 1f)) {
                val fx = vpx + sd * Avenue.COLUMNS[c] * w * s
                val grown = rowH * rnd.range(0.82f, 1.08f)
                if (fx < -0.1f * w || fx > 1.1f * w) continue
                when (bio.form) {
                    Form.CONIFERS -> avenuePine(rnd, fx, grown)
                    Form.MYCELIUM -> {
                        out.lit = 0.4f
                        val ht = grown * rnd.range(0.3f, 0.46f)
                        mushroom(rnd, fx, groundY, ht, ht * rnd.range(0.5f, 0.68f), 0f, 0.95f)
                        for (q in 0 until 2) {
                            val small = ht * rnd.range(0.18f, 0.34f)
                            mushroom(rnd, fx + sd * rnd.range(0.05f, 0.16f) * w * s, groundY, small, small * 0.9f, 0f, rnd.range(0.4f, 0.9f))
                        }
                    }
                    else -> avenueTree(rnd, fx, sd, grown, tips)
                }
                biolight(fx - sd * 0.13f * w * s)
            }
            val baseVertices = out.total
            // Blossom: some of the twig ends carry a light by the evening, other ones every day.
            out.lit = 0f
            var i = 0
            while (i < tips.size) {
                if (dayRnd.chance(0.05f)) {
                    val t = max(tips[i + 2], dayRnd.range(0.35f, 0.95f))
                    val amber = dayRnd.chance(0.5f)
                    out.disc(tips[i], tips[i + 1], max(0.6f, 3.2f * k * s), t, min(1f, t + 0.03f), if (amber) -min(1f, 0.45f + s) else min(1f, 0.5f + s), wind(tips[i + 1]))
                }
                i += 3
            }
            sparkles(dayRnd, 7, base, 0.95f)
            return VegetationLayer(out.finish(), baseVertices)
        }

        /** The BioLight of an avenue tree: a lens on the board that burns by itself. */
        fun biolight(x: Float) {
            val r = max(1f, 8f * k * s)
            out.lit = 1f
            out.segment(x, groundY, x, groundY + 2.6f * r, r, r, 0f, 0f, 0.9f, 0f, 0f)
            out.disc(x, groundY + 2.6f * r, r * 1.15f, 0f, 0f, 1f, 0f)
        }

        /**
         * A tree of the avenue, grown rather than split: a leading shoot keeps going and wanders towards the light,
         * thinner side branches leave it at wider angles, all wood is bent, and the trunk stands on roots that spread
         * over the board. A part is born when the growth has come as far along the wood as its foot, so the whole tree
         * climbs out of the board during the day. Twig ends go to [tips] as x, y, time.
         */
        fun avenueTree(rnd: Rng, x0: Float, sd: Float, height: Float, tips: FloatList) {
            val levels = if (s < 0.15f) 5 else 6
            val lush = bio.form == Form.LIANAS
            val reach = height * 1.12f
            val r00 = max(0.8f, 0.0155f * height)
            fun time(way: Float) = ((way / reach - 0.1f) / 0.9f).coerceIn(0f, 1f) * 0.94f
            fun branch(x: Float, y: Float, a0: Float, len: Float, r0: Float, r1: Float, level: Int, way0: Float) {
                val n = when (level) { 0 -> 12; 1 -> 7; 2 -> 5; 3 -> 4; else -> 3 }
                var a = a0
                var px = x
                var py = y
                var way = way0
                // Two slow waves: no straight piece anywhere, no two trees alike.
                val ph = rnd.range(0f, 6.3f)
                val wave = rnd.range(0.10f, 0.2f) * (if (level == 0) 0.6f else 1.5f)
                val up = if (level in 1..3) 0.09f else 0.02f
                val lx = FloatList()
                for (i in 1..n) {
                    val u = i.toFloat() / n
                    a += wave * cos(ph + 5f * u) * 6f / n * 0.5f + (PI.toFloat() / 2f - a) * up
                    val qx = px + cos(a) * len / n
                    val qy = py + sin(a) * len / n
                    fun rad(v: Float, yy: Float) = (r0 + (r1 - r0) * v) * (if (level == 0) 1f + 0.7f * exp(-(yy - groundY) / (0.026f * height)) else 1f)
                    val ra = rad((i - 1f) / n, py)
                    val rb = rad(u, qy)
                    out.lit = litAt(0.5f * (py + qy))
                    val ta = time(way)
                    val tb = time(way + len / n)
                    out.kind = if (rb > 1.6f) 2f else 0f
                    out.segment(px, py, qx, qy, ra * YOUNG, rb * YOUNG, ta, tb, if (level < 2) st.trunk else st.stem, wind(py), wind(qy), 1f / YOUNG, 1f / YOUNG, 0.95f, 0.95f, way)
                    out.kind = 0f
                    if (level < 3 && rb > 1.2f) { lx.add(px); lx.add(py); lx.add(qx); lx.add(qy); lx.add(ra); lx.add(rb); lx.add(ta); lx.add(tb) }
                    px = qx
                    py = qy
                    way += len / n
                    // Small twigs along the way.
                    if (level in 1..2 && i in 2 until n && rnd.chance(0.3f)) branch(px, py, a + (if (rnd.chance(0.5f)) 1f else -1f) * rnd.range(0.7f, 1.2f), len * 0.42f, r0 * 0.3f, r0 * 0.12f, levels - 1, way)
                }
                // The side that faces the path catches the light: over the finished wood, so the line runs on.
                var b = 0
                while (b < lx.size) {
                    out.lit = litAt(0.5f * (lx[b + 1] + lx[b + 3]))
                    out.band(lx[b], lx[b + 1], lx[b + 2], lx[b + 3], lx[b + 4], lx[b + 5], sd, max(lx[b + 6], 0.6f), max(lx[b + 7], 0.7f), st.highlight, wind(lx[b + 1]), wind(lx[b + 3]), 1f, 1f, 0f, 0f, 0.6f, 0.92f)
                    b += 8
                }
                val t = time(way)
                if (level >= levels - 2) foliage(rnd, px, py, a, height, t, lush)
                if (level == levels - 1) {
                    tips.add(px); tips.add(py); tips.add(min(1f, t + 0.02f))
                    return
                }
                // The leader, a side branch, and low down sometimes a third one.
                val side = if (rnd.chance(0.5f)) 1f else -1f
                val open = if (lush) 1.15f else 1f
                branch(px, py, a + side * rnd.range(0.08f, 0.3f) * open + (if (level < 2) sd * 0.03f else 0f), len * rnd.range(0.7f, 0.86f), r1, r1 * 0.68f, level + 1, way)
                branch(px, py, a - side * rnd.range(0.5f, 0.95f) * open, len * rnd.range(0.58f, 0.78f), r1 * 0.72f, r1 * 0.42f, level + 1, way)
                if (level < 2 && rnd.chance(0.5f)) branch(px, py, a + side * rnd.range(0.85f, 1.2f), len * rnd.range(0.5f, 0.66f), r1 * 0.55f, r1 * 0.3f, level + 1, way)
            }
            // Roots first, so the trunk stands on them.
            for (q in 0 until 5) {
                val dx = (q - 2f) / 2f + rnd.range(-0.12f, 0.12f)
                val l = r00 * rnd.range(2.4f, 4.2f)
                out.lit = 0.8f
                val mx = x0 + dx * l * 0.55f
                val my = groundY - 0.05f * l
                out.segment(x0 + dx * r00 * 1.2f, groundY + 1.1f * r00, mx, my, r00 * 0.55f, r00 * 0.36f, 0f, 0.12f, st.trunk, 0f, 0f)
                out.segment(mx, my, x0 + dx * l + rnd.range(-0.2f, 0.2f) * l, groundY - (0.16f + 0.2f * (1f - abs(dx))) * l, r00 * 0.32f, r00 * 0.08f, 0.1f, 0.3f, st.trunk, 0f, 0f)
            }
            branch(x0, groundY - 0.4f * r00, PI.toFloat() / 2f - sd * rnd.range(-0.03f, 0.1f), height * rnd.range(0.26f, 0.33f), r00, r00 * 0.72f, 0, 0f)
            seedLeaves(x0, groundY + height * 0.1f, height * 0.03f)
        }

        /** The first pair of leaves of a seedling at sunrise; later they are lost among the wood. */
        fun seedLeaves(x: Float, y: Float, len: Float) {
            out.lit = 0.25f
            for (sd in floatArrayOf(-1f, 1f)) blade(x, y, PI.toFloat() / 2f - sd * 0.75f, len, 0.24f * len, 0f, 0f, st.leafEdge)
        }

        /** The leaves at a twig: a few simple blades; amber in autumn, almost none in winter. */
        fun foliage(rnd: Rng, x: Float, y: Float, a: Float, height: Float, t: Float, lush: Boolean) {
            val keep = when {
                bio.evergreen -> 0.32f
                p.season == Season.WINTER -> if (bio.deciduous) 0f else 0.25f
                p.season == Season.AUTUMN -> 0.3f
                else -> 0.3f
            }
            // Leaves sit in clumps with air between them, not everywhere a little.
            if (rnd.float() > keep * 1.25f) return
            val n = if (s < 0.2f) 4 else if (lush) 6 else 7
            for (i in 0 until n) {
                val la = mixAngle(a + (i - (n - 1) / 2f) * 0.8f + rnd.range(-0.35f, 0.35f), -PI.toFloat() / 2f, if (lush) 0.35f else 0.15f)
                val len = height * rnd.range(0.02f, 0.034f) * (if (lush) 1.55f else 1f)
                val amber = p.season == Season.AUTUMN && !bio.evergreen && rnd.chance(0.5f)
                val bright = rnd.chance(0.35f)
                val back = rnd.range(0f, 0.03f) * height
                if (len < 1.2f) continue
                out.lit = litAt(y) * 0.8f
                val inten = if (amber) -(1.1f * st.highlight).coerceIn(0.32f, 0.6f) else if (bright) st.leafEdge else st.leafFill
                softLeaf(x - cos(a) * back, y - sin(a) * back, la, len, 0.23f * len, t, min(1f, t + 0.06f), inten, rnd.range(-0.5f, 0.5f))
            }
        }

        /** A small bent leaf with a round outline. */
        fun softLeaf(x: Float, y: Float, a0: Float, len: Float, hw: Float, ta: Float, tb: Float, inten: Float, bend: Float) {
            if (len < 5f) { blade(x, y, a0, len, hw, ta, tb, inten); return }
            val n = 5
            val cx = FloatArray(n + 1); val cy = FloatArray(n + 1); val ca = FloatArray(n + 1); val wd = FloatArray(n + 1)
            cx[0] = x; cy[0] = y; ca[0] = a0
            for (i in 0..n) {
                val u = i.toFloat() / n
                if (i > 0) {
                    ca[i] = a0 + bend * u
                    cx[i] = cx[i - 1] + cos(ca[i]) * len / n
                    cy[i] = cy[i - 1] + sin(ca[i]) * len / n
                }
                wd[i] = max(0.05f * hw, hw * sin(PI.toFloat() * u.pow(0.75f)))
            }
            out.strip(x, y, cx, cy, ca, wd, 0f, ta, tb, inten, wind(y))
        }

        fun blade(x: Float, y: Float, a: Float, len: Float, hw: Float, ta: Float, tb: Float, inten: Float) {
            val cx = floatArrayOf(x, x + cos(a) * len * 0.4f, x + cos(a) * len)
            val cy = floatArrayOf(y, y + sin(a) * len * 0.4f, y + sin(a) * len)
            out.strip(x, y, cx, cy, floatArrayOf(a, a, a), floatArrayOf(0.15f * hw, hw, 0.05f * hw), 0f, ta, tb, inten, wind(y))
        }

        /** A spruce of the avenue: a slightly bent trunk and boughs that sag and lift their tips. */
        fun avenuePine(rnd: Rng, x: Float, height: Float) {
            fun time(rel: Float) = ((rel - 0.12f) / 0.88f).coerceIn(0f, 1f) * 0.9f
            val sway = rnd.range(-0.012f, 0.012f) * height
            fun tx(rel: Float) = x + sway * sin(rel * 4f)
            val n = 14
            val r0 = 0.013f * height
            for (i in 0 until n) {
                val u0 = i / n.toFloat()
                val u1 = (i + 1f) / n
                fun rad(u: Float) = max(0.5f, r0 * (1f - 0.93f * u) * (1f + 0.9f * exp(-u * 45f)))
                val ya = groundY + height * u0
                val yb = groundY + height * u1
                out.lit = litAt(0.5f * (ya + yb))
                out.kind = if (rad(u1) > 1.6f) 2f else 0f
                out.segment(tx(u0), ya, tx(u1), yb, rad(u0), rad(u1), time(u0), time(u1), st.trunk, wind(ya), wind(yb), ua = u0 * height)
                out.kind = 0f
            }
            val fine = s >= 0.24f
            var rel = 0.97f
            while (rel > 0.12f) {
                val y = groundY + height * rel
                val len = height * (0.012f + 0.19f * (1f - rel).pow(0.85f)) * rnd.range(0.72f, 1.12f)
                val t = time(rel)
                out.lit = litAt(y) * 0.9f
                for (sd in floatArrayOf(-1f, 1f)) needleBough(rnd, tx(rel), y, sd, len, t, min(1f, t + 0.1f), if (fine) 1 else 0, winter = p.season == Season.WINTER && fine)
                rel -= rnd.range(0.022f, 0.036f) * (if (s < 0.2f) 1.35f else 1f)
            }
        }

        /**
         * A bough of a spruce: it sags and lifts its tip. [detail] 0: a tapering bent blade; 1: needles hanging from
         * the rib; 2: side twigs with needles too.
         */
        fun needleBough(rnd: Rng, x0: Float, y0: Float, sd: Float, len: Float, ta: Float, tb: Float, detail: Int, winter: Boolean) {
            val n = if (detail == 0) 5 else max(5, (len / (if (detail == 2) 3.6f * k else 7f * k * (0.4f + s))).toInt()).coerceAtMost(46)
            val cx = FloatArray(n + 1); val cy = FloatArray(n + 1); val ca = FloatArray(n + 1); val wd = FloatArray(n + 1)
            val sag = rnd.range(0.35f, 0.62f)
            cx[0] = x0; cy[0] = y0
            for (i in 0..n) {
                val u = i.toFloat() / n
                val pitch = -0.1f - sag * sin(PI.toFloat() * min(1f, u * 1.05f)).coerceAtLeast(0f) + 0.25f * u * u
                ca[i] = if (sd > 0f) pitch else PI.toFloat() - pitch
                if (i > 0) {
                    cx[i] = cx[i - 1] + cos(ca[i]) * len / n
                    cy[i] = cy[i - 1] + sin(ca[i]) * len / n
                    if (detail == 2 && !free(cx[i], cy[i], 8f * k)) return
                }
                wd[i] = max(0.4f, (if (detail == 0) 0.075f else 0.02f) * len * sin(PI.toFloat() * (0.15f + 0.85f * u)))
            }
            val wt = wind(y0) * (if (detail == 2) 0.9f else 1f)
            if (detail == 0) { out.strip(x0, y0, cx, cy, ca, wd, 0f, ta, tb, if (rnd.chance(0.4f)) st.leafEdge else st.leafFill, wt); return }
            for (i in 1..n) {
                val u = i.toFloat() / n
                val nl = len * (if (detail == 2) 0.15f else 0.2f) * (1f - 0.62f * u) * rnd.range(0.8f, 1.15f) + 2f * k * s
                val hw = max(0.5f, 0.75f * k * s)
                // Needles, dark below and lit above.
                for (q in floatArrayOf(-1f, 1f)) {
                    val na = ca[i] + q * sd * rnd.range(0.55f, 0.85f)
                    out.line(x0, y0, cx[i], cy[i], cx[i] + cos(na) * nl, cy[i] + sin(na) * nl, hw, ta, tb, if (q > 0f) st.leafEdge else st.leafFill, wt)
                }
                if (detail == 2 && i % 5 == 2 && u < 0.88f) {
                    // A hanging side twig.
                    val tl = len * 0.3f * (1f - 0.7f * u)
                    val tw = ca[i] - sd * rnd.range(0.6f, 0.95f)
                    val m = max(3, (tl / (4f * k)).toInt())
                    for (j in 1..m) {
                        val vx = cx[i] + cos(tw) * tl * j / m
                        val vy = cy[i] + sin(tw) * tl * j / m
                        if (!free(vx, vy, 4f * k)) break
                        val l2 = nl * 0.7f * (1f - 0.5f * j / m)
                        for (q in floatArrayOf(-1f, 1f)) out.line(x0, y0, vx, vy, vx + cos(tw + q * 0.6f) * l2, vy + sin(tw + q * 0.6f) * l2, hw, ta, tb, if (q * sd > 0f) st.leafEdge else st.leafFill, wt)
                    }
                    out.line(x0, y0, cx[i], cy[i], cx[i] + cos(tw) * tl, cy[i] + sin(tw) * tl, 0.8f * k, ta, tb, st.stem, wt)
                }
            }
            for (i in 1..n) {
                val hw = max(0.5f, (if (detail == 2) 1.5f * k else 1f * k * s) * (1f - 0.6f * i / n))
                out.line(x0, y0, cx[i - 1], cy[i - 1], cx[i], cy[i], hw, ta, tb, st.stem, wt)
                // Snow lies on the rib.
                if (winter && i in 1 until n && i % 5 != 0) out.line(x0, y0, cx[i - 1], cy[i - 1] + 1.8f * k * s, cx[i], cy[i] + 1.8f * k * s, max(0.6f, 1.9f * k * s * (1f - 0.5f * i / n)), ta, tb, st.highlight, wt)
            }
        }

        /** A hanging cone: overlapping scales around an amber light. */
        fun cone(x: Float, y: Float, size: Float, ta: Float, tb: Float) {
            if (!free(x, y - size, size * 0.6f)) return
            val down = -PI.toFloat() / 2f
            out.segment(x, y + 0.5f * size, x, y, 0.8f * k, 0.8f * k, ta, ta, st.stem, wind(y), wind(y))
            out.disc(x, y - size * 0.5f, size * 0.24f, tb, min(1f, tb + 0.03f), AMBER_LIGHT, wind(y))
            for (row in 3 downTo 0) {
                val yy = y - size * 0.22f * row
                val wide = 0.95f - 0.17f * row
                for (sd in floatArrayOf(-1f, 1f)) sepal(x, yy, down + sd * wide, -sd * wide * 1.3f, size * (0.46f - 0.04f * row), ta, tb)
            }
        }

        // ------------------------------------------------------------------------------------------ organic vines

        // ------------------------------------------------------------------------------------------ organic vines

        /** A smooth line with its arc length. */
        inner class Line(val x: FloatArray, val y: FloatArray) {
            val n = x.size - 1
            val way = FloatArray(x.size)
            init { for (i in 1..n) way[i] = way[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1]) }
            val total get() = way[n]
            fun angle(i: Int): Float {
                val a = max(0, i - 1)
                val b = min(n, i + 1)
                return atan2(y[b] - y[a], x[b] - x[a])
            }
            fun at(u: Float): Int { var i = 0; while (i < n && way[i] < u * total) i++; return i }
        }

        /** Catmull-Rom through [pts] (x, y pairs in fractions of the screen; x mirrored for the right side). */
        fun curve(pts: FloatArray, right: Boolean): Line {
            val m = pts.size / 2
            fun px(i: Int) = pts[2 * i.coerceIn(0, m - 1)].let { if (right) 1f - it else it } * w
            fun py(i: Int) = pts[2 * i.coerceIn(0, m - 1) + 1] * h
            val xs = FloatList()
            val ys = FloatList()
            for (i in 0 until m - 1) {
                val len = hypot(px(i + 1) - px(i), py(i + 1) - py(i))
                val q = max(2, (len / (7f * k)).toInt())
                for (j in 0 until q) {
                    val t = j.toFloat() / q
                    fun cr(a: Float, b: Float, c: Float, d: Float) =
                        0.5f * (2f * b + (c - a) * t + (2f * a - 5f * b + 4f * c - d) * t * t + (3f * b - a - 3f * c + d) * t * t * t)
                    xs.add(cr(px(i - 1), px(i), px(i + 1), px(i + 2)))
                    ys.add(cr(py(i - 1), py(i), py(i + 1), py(i + 2)))
                }
            }
            xs.add(px(m - 1)); ys.add(py(m - 1))
            return Line(xs.toArray(), ys.toArray())
        }

        fun lerpT(a: Float, b: Float, u: Float) = (a + (b - a) * u).coerceIn(0f, 1f)

        /** Wood along [l]: a round body of strands wound around each other, thinner towards the end. */
        fun wood(rnd: Rng, l: Line, r0: Float, r1: Float, ta: Float, tb: Float, flare: Float = 0f) {
            fun rad(i: Int): Float {
                val u = l.way[i] / l.total
                return (r1 + (r0 - r1) * (1f - u).pow(0.85f)) * (1f + flare * exp(-l.way[i] / (16f * k)))
            }
            fun piece(i: Int, oa: Float, ob: Float, ha: Float, hb: Float, inten: Float) {
                val a0 = l.angle(i - 1)
                val a1 = l.angle(i)
                out.segment(l.x[i - 1] - sin(a0) * oa, l.y[i - 1] + cos(a0) * oa, l.x[i] - sin(a1) * ob, l.y[i] + cos(a1) * ob, ha * YOUNG_VINE, hb * YOUNG_VINE,
                    lerpT(ta, tb, l.way[i - 1] / l.total), lerpT(ta, tb, l.way[i] / l.total), inten, wind(l.y[i - 1]), wind(l.y[i]), 1f / YOUNG_VINE, 1f / YOUNG_VINE, 0.95f, 0.95f, l.way[i - 1])
            }
            out.rim = 0.4f
            out.kind = 2f
            for (i in 1..l.n) piece(i, 0f, 0f, rad(i - 1), rad(i), st.trunk)
            if (r0 > 3.5f * k) {
                val twist = 1f / (rnd.range(26f, 34f) * k)
                val tones = floatArrayOf(st.leafFill, st.highlight, st.stem)
                for ((q, tone) in tones.withIndex()) {
                    val ph = q * 2.1f + rnd.range(-0.3f, 0.3f)
                    fun off(i: Int) = sin(l.way[i] * twist + ph) * 0.72f * rad(i)
                    for (i in 1..l.n) if (rad(i) > 2.6f * k) piece(i, off(i - 1), off(i), 0.2f * rad(i - 1), 0.2f * rad(i), tone)
                }
            }
            out.kind = 0f
            out.rim = 0f
        }

        /** A thread of light that wanders around the wood [l], with beads on it; some stretches are amber. */
        fun thread(rnd: Rng, l: Line, spread: Float, ta: Float, tb: Float, from: Float = 0f, to: Float = 1f) {
            val turn = 1f / (rnd.range(20f, 34f) * k)
            val ph = rnd.range(0f, 6f)
            var amber = 0
            var bead = rnd.range(14f, 50f) * k
            out.rim = 1f
            var px = Float.NaN
            var py = 0f
            for (i in l.at(from)..l.at(to)) {
                val u = l.way[i] / l.total
                val a = l.angle(i)
                val o = sin(l.way[i] * turn + ph) * spread * (1f - 0.5f * u) * (0.75f + 0.25f * sin(l.way[i] * turn * 0.37f))
                val x = l.x[i] - sin(a) * o
                val y = l.y[i] + cos(a) * o
                val t = lerpT(ta, tb, u)
                if (amber > 0) amber-- else if (rnd.chance(0.05f)) amber = rnd.int(3, 9)
                // The thread fades and lights up along the way, as if the light travels.
                val light = 0.66f + 0.24f * sin(l.way[i] * turn * 0.6f + 1.7f * ph)
                if (!px.isNaN() && free(x, y, 2f * k)) {
                    out.emit = 1f
                    out.segment(px, py, x, y, 0.7f * k, 0.7f * k, t, min(1f, t + 0.01f), if (amber > 0) -light else light, wind(py), wind(y))
                    out.emit = 0f
                    bead -= hypot(x - px, y - py)
                    if (bead < 0f) {
                        bead = rnd.range(22f, 80f) * k
                        out.disc(x, y, 1.9f * k, t, min(1f, t + 0.02f), if (amber > 0) AMBER_LIGHT else 1f, wind(y))
                    }
                }
                px = x; py = y
            }
            out.rim = 0f
        }

        /** A big leaf: a curved midrib with a lit and a shaded half. */
        fun bigLeaf(rnd: Rng, x: Float, y: Float, a: Float, len: Float, ta: Float, tb: Float, amber: Boolean = false) {
            // Only large leaves carry the outline of their biome.
            val shape = if (len > 34f * k) bio.form else Form.FERNS
            val n = if (shape == Form.LIANAS) 30 else if (shape == Form.CROWNS) 24 else 14
            val cx = FloatArray(n + 1); val cy = FloatArray(n + 1); val ca = FloatArray(n + 1); val wd = FloatArray(n + 1)
            val bend = rnd.range(-0.55f, 0.55f)
            val hw = len * rnd.range(0.2f, 0.27f)
            cx[0] = x; cy[0] = y; ca[0] = a - bend * 0.5f
            for (i in 0..n) {
                val u = i.toFloat() / n
                if (i > 0) {
                    ca[i] = a + bend * (u - 0.5f)
                    cx[i] = cx[i - 1] + cos(ca[i]) * len / n
                    cy[i] = cy[i - 1] + sin(ca[i]) * len / n
                }
                wd[i] = hw * sin(PI.toFloat() * u.pow(0.72f)).coerceAtLeast(0f) * (1f - 0.25f * u)
                // Oak: round lobes. Jungle: a broad leaf with cuts between the veins.
                if (shape == Form.CROWNS) wd[i] *= 1.28f * (0.76f + 0.24f * cos(2f * PI.toFloat() * 3.5f * u))
                if (shape == Form.LIANAS) wd[i] *= 1.45f * (1f - 0.55f * abs(sin(PI.toFloat() * 5f * u)).pow(9))
                if (!free(cx[i], cy[i], wd[i])) return
            }
            val sgn = if (amber) -1f else 1f
            val wt = wind(y)
            out.rim = 0.4f
            out.kind = 1f
            out.strip(x, y, cx, cy, ca, wd, 0f, ta, tb, sgn * st.leafEdge, wt)
            out.kind = 0f
            out.rim = 0f
        }

        /** A spiral tendril; [size] is about its length. */
        fun spiral(rnd: Rng, x0: Float, y0: Float, a0: Float, size: Float, dir: Float, ta: Float, tb: Float): Boolean {
            val n = 26
            val xs = FloatArray(n + 1); val ys = FloatArray(n + 1)
            xs[0] = x0; ys[0] = y0
            var a = a0
            val tight = rnd.range(0.42f, 0.56f)
            for (i in 1..n) {
                val u = i.toFloat() / n
                a += dir * (0.02f + tight * u.pow(1.4f))
                val l = size / n * (1.75f - 1.2f * u)
                xs[i] = xs[i - 1] + cos(a) * l
                ys[i] = ys[i - 1] + sin(a) * l
                if (!free(xs[i], ys[i], 2f * k)) return false
            }
            out.rim = 0.7f
            for (i in 1..n) out.segment(xs[i - 1], ys[i - 1], xs[i], ys[i], (1.7f - 1.1f * (i - 1f) / n) * k, (1.7f - 1.1f * i / n) * k, lerpT(ta, tb, (i - 1f) / n), lerpT(ta, tb, i.toFloat() / n), st.stem, wind(ys[i - 1]), wind(ys[i]))
            out.rim = 0f
            return true
        }

        /** A fern frond: a bent rib with pinnae that get shorter towards the tip. */
        fun bigFern(rnd: Rng, x0: Float, y0: Float, a0: Float, len: Float, bend: Float, ta: Float, tb: Float) {
            val n = 22
            var x = x0
            var y = y0
            var a = a0
            for (i in 1..n) {
                val u = i.toFloat() / n
                a += bend / n
                val x1 = x + cos(a) * len / n
                val y1 = y + sin(a) * len / n
                if (!free(x1, y1, 3f * k)) return
                val t0 = lerpT(ta, tb, (i - 1f) / n)
                val t1 = lerpT(ta, tb, u)
                out.rim = 0.6f
                out.segment(x, y, x1, y1, 1.3f * k, 1.2f * k, t0, t1, st.highlight, wind(y), wind(y1))
                out.rim = 0.4f
                if (i > 1) {
                    val pl = len * 0.36f * sin(PI.toFloat() * (0.18f + 0.8f * u)).coerceAtLeast(0.12f)
                    for (sd in floatArrayOf(-1f, 1f)) blade(x1, y1, a + sd * rnd.range(0.75f, 0.95f), pl, 1.7f * k, t1, min(1f, t1 + 0.05f), if (sd > 0f) st.leafEdge else st.leafFill)
                }
                x = x1; y = y1
            }
            out.rim = 0f
        }

        /** A bud on a short stem: a cup of leaves with an amber light in it. */
        fun lantern(rnd: Rng, x0: Float, y0: Float, a: Float, len: Float, ta: Float, tb: Float) {
            val x = x0 + cos(a) * len
            val y = y0 + sin(a) * len
            if (!free(x, y, 14f * k)) return
            val tm = lerpT(ta, tb, 0.5f)
            out.segment(x0, y0, x, y, 1.4f * k, 1.2f * k, ta, tm, st.stem, wind(y0), wind(y))
            val sz = rnd.range(15f, 22f) * k
            out.disc(x + cos(a) * sz * 0.72f, y + sin(a) * sz * 0.72f, 3.6f * k, tb, min(1f, tb + 0.03f), AMBER_LIGHT, wind(y))
            // The sepals cup the light from below.
            for (sd in floatArrayOf(-1f, 1f, 0f)) sepal(x, y, a + sd * 0.75f, -sd * 1.1f, sz * (if (sd == 0f) 0.62f else 0.95f), tm, tb)
        }

        /** An open flower: two rings of petals around a cluster of light. */
        fun flower(rnd: Rng, x0: Float, y0: Float, a: Float, len: Float, ta: Float, tb: Float) {
            val x = x0 + cos(a) * len
            val y = y0 + sin(a) * len
            if (!free(x, y, 24f * k)) return
            val tm = lerpT(ta, tb, 0.4f)
            out.segment(x0, y0, x, y, 1.5f * k, 1.3f * k, ta, tm, st.stem, wind(y0), wind(y))
            val sz = rnd.range(20f, 27f) * k * (if (li == DepthModel.NEAR) 1f else 0.75f)
            for (ring in 0..1) for (q in 0 until 6) {
                val pa = a + (q + 0.5f * ring) * PI.toFloat() / 3f
                sepal(x, y, pa - 0.25f, 0.5f, sz * (1f - 0.32f * ring), tm, tb)
            }
            for (q in 0 until 5) out.disc(x + cos(a + q * 1.257f) * sz * 0.17f, y + sin(a + q * 1.257f) * sz * 0.17f, 1.5f * k, tb, min(1f, tb + 0.03f), AMBER_LIGHT, wind(y))
            out.disc(x, y, 2.6f * k, tb, min(1f, tb + 0.03f), AMBER_LIGHT, wind(y))
        }

        private fun sepal(x: Float, y: Float, a0: Float, bend: Float, len: Float, ta: Float, tb: Float) {
            val n = 8
            val cx = FloatArray(n + 1); val cy = FloatArray(n + 1); val ca = FloatArray(n + 1); val wd = FloatArray(n + 1)
            cx[0] = x; cy[0] = y; ca[0] = a0
            for (i in 0..n) {
                val u = i.toFloat() / n
                if (i > 0) {
                    ca[i] = a0 + bend * u
                    cx[i] = cx[i - 1] + cos(ca[i]) * len / n
                    cy[i] = cy[i - 1] + sin(ca[i]) * len / n
                }
                wd[i] = len * 0.24f * sin(PI.toFloat() * (0.12f + 0.88f * u).pow(0.75f)).coerceAtLeast(0f)
            }
            out.rim = 0.4f
            out.kind = 1f
            out.strip(x, y, cx, cy, ca, wd, 0f, ta, tb, st.leafEdge, wind(y))
            out.kind = 0f
            out.rim = 0f
        }

        /** A thread that hangs down with amber charms, or in the jungle with leaves. */
        fun hangingThread(rnd: Rng, x0: Float, y0: Float, len: Float, charms: Boolean, ta: Float, tb: Float) {
            val n = 10
            var x = x0
            var y = y0
            var a = -PI.toFloat() / 2f + rnd.range(-0.3f, 0.3f)
            for (i in 1..n) {
                a += rnd.range(-0.16f, 0.16f) + (-PI.toFloat() / 2f - a) * 0.15f
                val x1 = x + cos(a) * len / n
                val y1 = y + sin(a) * len / n
                if (!free(x1, y1, 3f * k)) return
                val t0 = lerpT(ta, tb, (i - 1f) / n)
                val t1 = lerpT(ta, tb, i.toFloat() / n)
                out.rim = 0.6f
                out.segment(x, y, x1, y1, 1.1f * k, 1.1f * k, t0, t1, st.stem, wind(y), wind(y1))
                out.rim = 0f
                if (!charms || i == 3) { if (i % 2 == 1) bigLeaf(rnd, x1, y1, a + (if (i % 4 == 1) 0.7f else -0.7f), rnd.range(20f, 34f) * k * (if (charms) 0.7f else 1.2f), t1, min(1f, t1 + 0.05f)) }
                else if (i >= 5 && i % 2 == 0) out.disc(x1, y1, (if (i == n) 3f else 2.2f) * k, t1, min(1f, t1 + 0.03f), AMBER_LIGHT, wind(y1))
                x = x1; y = y1
            }
        }

        /** Roots that spread over the board from the foot, fork, and carry beads of light into the traces. */
        fun rootsOver(rnd: Rng, x0: Float, y0: Float, r0: Float) {
            fun root(x: Float, y: Float, a0: Float, len: Float, rr: Float, level: Int) {
                val n = max(4, (len / (6f * k)).toInt())
                val xs = FloatList(); val ys = FloatList()
                xs.add(x); ys.add(y)
                var a = a0
                var px = x
                var py = y
                var forks = 0
                for (i in 1..n) {
                    a += rnd.range(-0.34f, 0.34f) + (a0 - a) * 0.12f
                    // The board lies flat: steps towards the viewer look shorter than steps sideways.
                    px += cos(a) * len / n
                    py += sin(a) * len / n * 0.62f
                    if (py < 2f * k || !free(px, py, 3f * k)) break
                    xs.add(px); ys.add(py)
                    if (level < 2 && forks < 2 && i > 2 && rnd.chance(0.2f)) {
                        forks++
                        root(px, py, a + (if (rnd.chance(0.5f)) 0.8f else -0.8f), len * 0.5f, rr * 0.55f, level + 1)
                    }
                }
                if (xs.size < 3) return
                val l = Line(xs.toArray(), ys.toArray())
                out.rim = 0.4f
                for (i in 1..l.n) {
                    fun rad(j: Int) = max(1.2f * k, rr * (1f - 0.8f * j / l.n))
                    out.segment(l.x[i - 1], l.y[i - 1], l.x[i], l.y[i], rad(i - 1), rad(i), 0f, 0f, if (level == 0) st.trunk else st.stem, 0f, 0f)
                }
                out.rim = 0f
                if (level < 2 && rnd.chance(0.75f)) thread(rnd, l, 0.4f * rr, 0f, 0f)
            }
            val m = if (li == DepthModel.NEAR) 7 else 4
            for (i in 0 until m) {
                // From flat left over straight down to flat right.
                val a = -PI.toFloat() * (0.02f + 0.96f * (i + rnd.range(0.2f, 0.8f)) / m)
                root(x0 + cos(a) * r0 * 0.5f, y0, a, rnd.range(70f, 120f) * k * (if (li == DepthModel.NEAR) 1f else 0.6f), r0 * 0.42f, 0)
            }
        }

        /**
         * The pine forest in front: on each side a tall spruce on its roots, boughs that sag towards the path and get
         * shorter to the top, threads of light around the trunk, and cones that carry an amber light.
         */
        fun spruceLayer(rnd: Rng, dayRnd: Rng): VegetationLayer {
            val near = li == DepthModel.NEAR
            val g = groundY / h
            val winter = p.season == Season.WINTER
            val trunks = ArrayList<Line>()
            val cones = FloatList()
            for (right in booleanArrayOf(false, true)) {
                fun j(v: Float) = v + rnd.range(-0.007f, 0.007f)
                val u0 = if (near) DepthModel.HERO_FEET[0] - 0.03f else 0.5f - Avenue.COLUMNS[0] * s
                val top = (if (near) 0.95f else 0.8f) + rnd.range(-0.02f, 0.02f)
                val l = curve(floatArrayOf(u0, g, j(u0 - 0.012f), 0.2f, j(u0 - 0.02f), 0.38f, j(u0 - 0.008f), 0.56f, j(u0 - 0.016f), 0.76f, u0 - 0.01f, top), right)
                val r0 = (if (near) 12f else 7f) * k
                wood(rnd, l, r0, 0.8f * k, 0f, 0.86f, flare = 0.5f)
                rootsOver(rnd, l.x[0], l.y[0] + 5f * k, r0 * 1.2f)
                trunks += l
                // From the top down, so lower boughs hang in front of nothing but the trunk.
                var d = l.total * 0.985f
                while (d > l.total * (if (near) 0.13f else 0.1f)) {
                    val i = l.at(d / l.total)
                    val u = d / l.total
                    val t = lerpT(0f, 0.86f, u)
                    for (sd in floatArrayOf(-1f, 1f)) {
                        val inward = (sd > 0f) != right
                        val full = (if (near) 0.27f else 0.2f) * w * (0.06f + 0.94f * (1f - u).pow(0.62f))
                        val len = full * rnd.range(0.7f, 1.08f) * (if (inward) 1f else 0.8f)
                        out.rim = 0.32f + 0.22f * rnd.float()
                        needleBough(rnd, l.x[i], l.y[i], sd, len, t, min(1f, t + 0.13f), 2, winter)
                        if (inward && u < 0.93f) { cones.add(l.x[i] + sd * len * rnd.range(0.45f, 0.8f)); cones.add(l.y[i] - len * 0.27f); cones.add(min(1f, t + 0.13f)) }
                    }
                    d -= l.total * (0.015f + 0.02f * (1f - u)) * rnd.range(0.85f, 1.15f)
                }
                out.rim = 0f
            }
            val baseVertices = out.total
            var i = 0
            while (i < cones.size) {
                if (dayRnd.chance(0.42f)) cone(cones[i], cones[i + 1], dayRnd.range(17f, 25f) * k * (if (near) 1f else 0.75f), cones[i + 2], min(1f, cones[i + 2] + 0.06f))
                i += 3
            }
            repeat(if (near) 4 else 6) {
                val u = dayRnd.range(0.01f, 0.26f).let { if (dayRnd.chance(0.5f)) 1f - it else it }
                if (dayRnd.chance(0.5f)) bigFern(dayRnd, u * w, groundY, PI.toFloat() / 2f + dayRnd.range(-0.7f, 0.7f), dayRnd.range(60f, 95f) * k, dayRnd.range(-0.6f, 0.6f), 0.3f, 0.6f)
                else tuft(dayRnd, u * w, groundY, dayRnd.range(30f, 60f) * k)
            }
            for (l in trunks) repeat(2) { thread(dayRnd, l, (if (near) 15f else 9f) * k * (if (it == 0) 0.7f else 1.3f), 0f, 0.86f) }
            sparkles(dayRnd, if (near) 14 else 10, base, 0.95f)
            return VegetationLayer(out.finish(), baseVertices)
        }

        /**
         * Microbiology in front: groups of large mushrooms with glowing gills on each side, and behind them a thread
         * of mycelium that climbs to the top with small caps on it.
         */
        fun fungiLayer(rnd: Rng, dayRnd: Rng): VegetationLayer {
            val near = li == DepthModel.NEAR
            val g = groundY / h
            val lines = ArrayList<Line>()
            for (right in booleanArrayOf(false, true)) {
                fun j(v: Float) = v + rnd.range(-0.015f, 0.015f)
                fun at(u: Float) = (if (right) 1f - u else u) * w
                val main = if (near) curve(floatArrayOf(0.05f, g, j(0.03f), 0.2f, j(0.09f), 0.36f, j(0.04f), 0.52f, j(0.1f), 0.67f, j(0.05f), 0.8f, j(0.13f), 0.9f, j(0.27f), 0.935f, j(0.38f), 0.915f), right)
                else curve(floatArrayOf(0.2f, g, j(0.15f), 0.27f, j(0.2f), 0.4f, j(0.13f), 0.54f, j(0.17f), 0.68f, j(0.24f), 0.77f), right)
                wood(rnd, main, (if (near) 5.5f else 4f) * k, 0.9f * k, 0f, 0.86f, flare = 0.6f)
                rootsOver(rnd, main.x[0], main.y[0] + 3f * k, (if (near) 11f else 8f) * k)
                lines += main
                // Small caps along the thread, on short stalks that rise from it.
                var d = 0.3f
                while (d < 0.97f) {
                    val i = main.at(d)
                    val t = lerpT(0f, 0.86f, d)
                    val hh = rnd.range(26f, 58f) * k * (if (near) 1f else 0.75f)
                    mushroom(rnd, main.x[i], main.y[i], hh, hh * rnd.range(0.8f, 1.15f), t, min(1f, t + 0.12f))
                    d += rnd.range(0.05f, 0.09f)
                }
                for (u in floatArrayOf(0.35f, 0.62f, 0.84f)) {
                    val i = main.at(u + rnd.range(-0.04f, 0.04f))
                    val t = lerpT(0f, 0.86f, u)
                    spiral(rnd, main.x[i], main.y[i], (if (right) 0.75f else 0.25f) * PI.toFloat(), rnd.range(80f, 130f) * k, if (right) -1f else 1f, t, min(1f, t + 0.15f))
                }
                // The group on the board: tall ones at the back, small ones in front.
                val group = if (near) floatArrayOf(0.115f, 0.33f, 0.36f, 0.27f, 0.17f, 0.21f, 0.04f, 0.13f, 0.17f, 0.2f, 0.075f, 0.11f, 0.33f, 0.05f, 0.075f)
                else floatArrayOf(0.2f, 0.27f, 0.25f, 0.06f, 0.2f, 0.2f, 0.3f, 0.12f, 0.13f, 0.13f, 0.07f, 0.09f)
                for (q in 0 until group.size / 3) {
                    val ht = group[3 * q + 1] * h * rnd.range(0.88f, 1.12f)
                    val foot = groundY - (if (near) 0.004f * h * q else 0f)
                    mushroom(rnd, at(group[3 * q] + rnd.range(-0.012f, 0.012f)), foot, ht, group[3 * q + 2] * w * rnd.range(0.9f, 1.08f), 0f, 0.5f + 0.4f * group[3 * q + 1] / 0.33f)
                }
            }
            val baseVertices = out.total
            repeat(if (near) 7 else 9) {
                val u = dayRnd.range(0.02f, 0.34f).let { if (dayRnd.chance(0.5f)) 1f - it else it }
                val hh = dayRnd.range(22f, 60f) * k
                val t = dayRnd.range(0.1f, 0.75f)
                mushroom(dayRnd, u * w, groundY + dayRnd.range(-0.008f, 0.008f) * h, hh, hh * dayRnd.range(0.7f, 1.1f), t, min(1f, t + 0.2f))
            }
            for (l in lines) repeat(2) { thread(dayRnd, l, (if (it == 0) 5f else 13f) * k, 0f, 0.86f) }
            for (l in lines) if (near) for (u in floatArrayOf(0.8f, 0.9f)) {
                val i = l.at(u)
                hangingThread(dayRnd, l.x[i], l.y[i], dayRnd.range(60f, 130f) * k, charms = p.amber != AmberHangers.OFF, ta = lerpT(0f, 0.86f, u), tb = min(1f, u + 0.12f))
            }
            sparkles(dayRnd, if (near) 18 else 12, base, 0.95f)
            return VegetationLayer(out.finish(), baseVertices)
        }

        /** A tuft of curved grass with a point of light on some of the blades. */
        fun tuft(rnd: Rng, x0: Float, y0: Float, ht: Float) {
            val m = rnd.int(5, 9)
            for (j in 0 until m) {
                var a = PI.toFloat() / 2f + (j - (m - 1) / 2f) * 0.16f
                val bend = (j - (m - 1) / 2f) * 0.05f + rnd.range(-0.05f, 0.05f)
                var x = x0 + (j - (m - 1) / 2f) * 3.4f * k
                var y = y0
                val len = ht * rnd.range(0.5f, 1f)
                val t = rnd.range(0f, 0.5f)
                if (!free(x, y + len, 3f * k)) continue
                out.rim = 0.5f
                for (i in 1..6) {
                    val x1 = x + cos(a) * len / 6f
                    val y1 = y + sin(a) * len / 6f
                    out.segment(x, y, x1, y1, 1.1f * k, 1.1f * k, lerpT(t, t + 0.3f, (i - 1) / 6f), lerpT(t, t + 0.3f, i / 6f), if (j % 2 == 0) st.stem else st.leafFill, 0f, wind(y1))
                    a -= bend * 2.2f
                    x = x1; y = y1
                }
                out.rim = 0f
                if (rnd.chance(0.25f)) out.disc(x, y, 1.8f * k, min(1f, t + 0.3f), min(1f, t + 0.33f), if (rnd.chance(0.4f)) AMBER_LIGHT else 1f, wind(y))
            }
        }

        /**
         * The front plants in the drawing of the original artwork: on each side a vine of wound strands rises in an S
         * from its roots on the board and arches over the top, a creeper runs back to the traces in the middle, threads
         * of light wander along them, and leaves, ferns, spirals, buds and charms sit on them. The black in between is
         * part of the picture, so there are few parts, and large ones. The vines are the same every day; what grows on
         * them follows the day.
         */
        fun organicLayer(rnd: Rng, dayRnd: Rng): VegetationLayer {
            val near = li == DepthModel.NEAR
            val g = groundY / h
            val lines = ArrayList<Line>()
            for (right in booleanArrayOf(false, true)) {
                fun j(v: Float) = v + rnd.range(-0.012f, 0.012f)
                val main = if (near) curve(floatArrayOf(DepthModel.HERO_FEET[0], g, j(0.125f), 0.13f, j(0.075f), 0.24f, j(0.06f), 0.36f, j(0.115f), 0.49f, j(0.075f), 0.63f, j(0.06f), 0.77f, j(0.12f), 0.885f, j(0.25f), 0.94f, j(0.37f), 0.925f, j(0.45f), 0.945f), right)
                else curve(floatArrayOf(0.5f - Avenue.COLUMNS[0] * s, g, j(0.225f), 0.19f, j(0.16f), 0.30f, j(0.2f), 0.42f, j(0.15f), 0.55f, j(0.19f), 0.68f, j(0.14f), 0.79f, j(0.2f), 0.855f, j(0.255f), 0.85f, 0.268f, 0.826f, 0.245f, 0.818f), right)
                val r0 = (if (near) 13f else 7.5f) * k * (if (bio.form == Form.CROWNS) 1.35f else 1f)
                wood(rnd, main, r0, 0.9f * k, 0f, 0.86f, flare = 0.45f)
                rootsOver(rnd, main.x[0], main.y[0] + 5f * k, r0 * 1.25f)
                lines += main
                if (near) {
                    // The creeper: out of the foot, over the board, down into the bus.
                    val creeper = curve(floatArrayOf(DepthModel.HERO_FEET[0] + 0.01f, g + 0.025f, 0.2f, j(0.135f), 0.275f, j(0.15f), 0.335f, 0.118f, 0.39f, 0.088f, 0.45f, 0.06f), right)
                    wood(rnd, creeper, 4.6f * k, 1.2f * k, 0f, 0.35f)
                    lines += creeper
                }
                // Side vines that leave the main one and end in a spiral.
                for (u in if (near) floatArrayOf(0.2f, 0.47f, 0.66f) else floatArrayOf(0.3f, 0.6f)) {
                    val i = main.at(u + rnd.range(-0.03f, 0.03f))
                    val inward = if (right) PI.toFloat() * 0.78f else PI.toFloat() * 0.22f
                    val t = lerpT(0f, 0.86f, main.way[i] / main.total)
                    spiral(rnd, main.x[i], main.y[i], inward + rnd.range(-0.25f, 0.25f), rnd.range(120f, 175f) * k * (if (near) 1f else 0.75f), if (right) -1f else 1f, t, min(1f, t + 0.16f))
                }
            }
            val baseVertices = out.total

            // ---- what grows on the vines today
            val lush = when (bio.form) { Form.LIANAS -> 1.7f; Form.CROWNS -> 1.35f; else -> 1f }
            val leafy = when (p.season) { Season.SUMMER -> 1f; Season.SPRING -> 0.8f; Season.AUTUMN -> 0.75f; Season.WINTER -> if (bio.evergreen) 1f else 0.3f }
            for ((q, l) in lines.withIndex()) {
                val creeper = near && q % 2 == 1
                val end = if (creeper) 0.35f else 0.86f
                var side = if (dayRnd.chance(0.5f)) 1f else -1f
                var ferns = 0
                var d = (if (creeper) 30f else 46f) * k
                while (d < l.total * (if (creeper) 0.72f else 1f) - 6f * k) {
                    val i = l.at(d / l.total)
                    val u = d / l.total
                    val a = l.angle(i)
                    val t = lerpT(0f, end, u)
                    val out1 = a + side * dayRnd.range(0.7f, 1.15f)
                    val roll = dayRnd.float()
                    val x = l.x[i]
                    val y = l.y[i]
                    val high = y > 0.72f * h
                    when {
                        creeper && roll < 0.35f -> spiral(dayRnd, x, y, PI.toFloat() / 2f + dayRnd.range(-0.3f, 0.3f), dayRnd.range(60f, 90f) * k, side, t, min(1f, t + 0.15f))
                        creeper && roll < 0.55f -> lantern(dayRnd, x, y, PI.toFloat() / 2f + dayRnd.range(-0.3f, 0.3f), dayRnd.range(18f, 44f) * k, t, min(1f, t + 0.2f))
                        !creeper && !high && u < 0.45f && ferns < 2 && roll < 0.35f + bio.fern -> { ferns++;  bigFern(dayRnd, x, y, PI.toFloat() / 2f + (if (l.x[i] < vpx) -0.75f else 0.75f), dayRnd.range(105f, 140f) * k * (if (near) 1f else 0.75f), (if (l.x[i] < vpx) -0.5f else 0.5f), t, min(1f, t + 0.2f)) }
                        high && roll < 0.3f -> hangingThread(dayRnd, x, y, dayRnd.range(60f, 130f) * k, charms = p.amber != AmberHangers.OFF && (p.amber == AmberHangers.MANY || dayRnd.chance(0.6f)), ta = t, tb = min(1f, t + 0.15f))
                        roll < 0.42f && (bio.form == Form.LIANAS && dayRnd.chance(0.6f) || p.season == Season.SPRING && dayRnd.chance(0.45f)) -> flower(dayRnd, x, y, out1, dayRnd.range(20f, 34f) * k, t, min(1f, t + 0.15f))
                        roll < 0.42f -> lantern(dayRnd, x, y, out1, dayRnd.range(14f, 32f) * k, t, min(1f, t + 0.15f))
                        roll < 0.52f -> spiral(dayRnd, x, y, out1, dayRnd.range(60f, 100f) * k, side, t, min(1f, t + 0.12f))
                        else -> if (dayRnd.float() < leafy) {
                            val sl = dayRnd.range(10f, 26f) * k
                            val sx = x + cos(out1) * sl
                            val sy = y + sin(out1) * sl
                            val tm = min(1f, t + 0.03f)
                            out.segment(x, y, sx, sy, 1.5f * k, 1.2f * k, t, tm, st.stem, wind(y), wind(sy))
                            val amber = p.season == Season.AUTUMN && !bio.evergreen && dayRnd.chance(0.55f)
                            val size = dayRnd.range(46f, 74f) * k * (if (near) 1f else 0.72f) * (if (creeper) 0.6f else 1f) * (if (lush > 1.5f) 1.25f else 1f)
                            bigLeaf(dayRnd, sx, sy, mixAngle(out1, -PI.toFloat() / 2f, if (high) 0.35f else 0f), size, tm, min(1f, t + 0.14f), amber)
                        }
                    }
                    side = -side
                    d += dayRnd.range(26f, 50f) * k / lush * (if (near) 1f else 0.85f)
                }
            }
            // Jungle: leafy threads from the top edge.
            if (bio.form == Form.LIANAS) repeat(if (near) 5 else 7) {
                val t = dayRnd.range(0.2f, 0.8f)
                hangingThread(dayRnd, dayRnd.range(0.04f, 0.96f) * w, h, dayRnd.range(120f, 330f) * k, charms = false, ta = t, tb = min(1f, t + 0.2f))
            }
            repeat(if (near) 4 else 7) {
                val u = dayRnd.range(0.01f, 0.24f).let { if (dayRnd.chance(0.5f)) 1f - it else it }
                tuft(dayRnd, u * w, groundY + dayRnd.range(0f, 0.01f) * h, dayRnd.range(34f, 78f) * k * (if (near) 1f else 0.8f))
            }
            // The light on top of everything else.
            for ((q, l) in lines.withIndex()) {
                val creeper = near && q % 2 == 1
                val end = if (creeper) 0.35f else 0.86f
                repeat(if (near) 2 else 1) { thread(dayRnd, l, (if (creeper) 5f else if (near) 17f else 10f) * k * (if (it == 0) 0.6f else 1.25f), 0f, end) }
            }
            sparkles(dayRnd, if (near) 14 else 10, base, 0.95f)
            return VegetationLayer(out.finish(), baseVertices)
        }

        // ------------------------------------------------------------------------------------------ other plants

        /**
         * A rounded bush: a few short stems fanning out from the ground, each crowned with a cluster of leaves that
         * point mostly upwards and outwards. Outlined, so the shape reads in the dark, but without veins.
         */
        fun bush(rnd: Rng, x0: Float, ht: Float, gy: Float = groundY) {
            val stems = rnd.int(3, 6)
            for (i in 0 until stems) {
                val spread = (i - (stems - 1) / 2f) / max(1f, (stems - 1) / 2f)
                val a = PI.toFloat() / 2f + spread * rnd.range(0.5f, 0.9f)
                val len = ht * rnd.range(0.45f, 0.75f) * (1f - 0.3f * abs(spread))
                val x1 = x0 + cos(a) * len
                val y1 = gy + sin(a) * len
                if (!free(x1, y1, 2f * k)) continue
                out.rim = 0.6f
                out.segment(x0, gy, x1, y1, 0.9f * k * st.size, 0.5f, 0f, 0f, st.trunk, 0f, wind(y1))
                out.rim = 0f
                val n = rnd.int(5, 9)
                for (j in 0 until n) {
                    val la = PI.toFloat() / 2f + spread * 0.6f + rnd.range(-1.6f, 1.6f)
                    val sz = ht * rnd.range(0.17f, 0.26f)
                    val bx = x1 + rnd.range(-0.08f, 0.08f) * ht
                    val by = y1 + rnd.range(-0.08f, 0.04f) * ht
                    softLeaf(bx, by, la, 0.85f * sz, 0.24f * sz, 0f, 0f, if (j % 3 == 0) st.leafEdge else st.leafFill, rnd.range(-0.6f, 0.6f))
                }
            }
        }

        /** A fern: arched fronds with lobed pinnae, smaller towards the tip (the fractal leaf of SDD §6.2). */
        fun fern(rnd: Rng, u: Float, fronds: Int, ta: Float, tb: Float, lean: Float = 1f) {
            val fx = nearestFoot((u + rnd.range(-0.03f, 0.03f)) * w)
            val outward = (if (fx < vpx) 1f else -1f) * lean
            for (f in 0 until fronds) {
                val spread = (f - (fronds - 1) / 2f) / max(1f, (fronds - 1) / 2f)
                val a0 = PI.toFloat() / 2f + outward * (0.25f + 0.25f * spread) + rnd.range(-0.12f, 0.12f)
                val len = rnd.range(0.12f, 0.2f) * h * st.size * (1f - 0.25f * abs(spread))
                val bend = outward * rnd.range(0.9f, 1.5f)
                val start = ta + (tb - ta) * f / (fronds + 1f) * 0.6f
                frond(fx + rnd.range(-3f, 3f) * k, groundY, a0, len, bend, len * 0.2f, start, tb)
            }
        }

        fun frond(x0: Float, y0: Float, a0: Float, len: Float, bend: Float, pinna: Float, ta: Float, tb: Float) {
            val n = 22
            val px = FloatArray(n + 1)
            val py = FloatArray(n + 1)
            val pa = FloatArray(n + 1)
            px[0] = x0; py[0] = y0; pa[0] = a0
            for (i in 1..n) {
                val u = i.toFloat() / n
                pa[i] = a0 + bend * u * u
                px[i] = px[i - 1] + cos(pa[i]) * len / n
                py[i] = py[i - 1] + sin(pa[i]) * len / n
                if (!free(px[i], py[i], 2f * k)) return
            }
            for (i in 0 until n) {
                val tt0 = ta + (tb - ta) * i / n
                val tt1 = ta + (tb - ta) * (i + 1) / n
                val r0 = max(0.5f, 1.3f * k * st.size * (1f - i.toFloat() / n))
                val r1 = max(0.5f, 1.3f * k * st.size * (1f - (i + 1f) / n))
                out.rim = 0.8f
                out.segment(px[i], py[i], px[i + 1], py[i + 1], r0, r1, tt0, tt1, st.vein, wind(py[i]), wind(py[i + 1]))
                out.rim = 0f
            }
            for (i in 2..n) {
                val u = i.toFloat() / n
                val pl = pinna * sin(PI.toFloat() * min(1f, (u - 0.04f) / 0.98f)).coerceAtLeast(0f).pow(0.6f) * (1f - 0.35f * u)
                if (pl < 2f) continue
                val tt = ta + (tb - ta) * i / n
                for (sd in floatArrayOf(-1f, 1f)) {
                    val a = pa[i] + sd * (1.05f - 0.35f * u)
                    leaf(px[i], py[i], a, pl, pl * 0.1f + 0.4f, tt, min(1f, tt + 0.04f), curve = -sd * 0.25f, outline = false, veins = false, lobes = max(2, (pl / (2.2f * k)).toInt()))
                }
            }
        }

        /** A small static spark: a plus with a bright centre. Fireflies and moving particles follow in phase 5. */
        fun sparkle(x: Float, y: Float, r: Float, ta: Float, tb: Float, inten: Float) {
            if (!free(x, y, r + 1f)) return
            out.rim = 1f
            out.emit = 1f
            out.line(x, y, x - r, y, x + r, y, 0.5f, ta, tb, inten, wind(y))
            out.line(x, y, x, y - r, x, y + r, 0.5f, ta, tb, inten, wind(y))
            out.emit = 0f
            out.rim = 0f
        }

        fun sparkles(rnd: Rng, n: Int, ta: Float, tb: Float) {
            var placed = 0
            var tries = 0
            while (placed < n && tries < n * 40) {
                tries++
                val x = rnd.float() * w
                val y = groundY + rnd.float() * (top - groundY)
                val u = x / w
                val edge = exp(-(min(u, 1f - u) / 0.2f).pow(2))
                if (rnd.float() > edge + 0.05f || !free(x, y, 6f * k)) continue
                val t = ta + (tb - ta) * rnd.float()
                val amber = rnd.chance(0.45f)
                // Amber only up front: in the depth a bright amber point would jump forward.
                sparkle(x, y, rnd.range(1.5f, 3f) * k * st.size, t, min(1f, t + 0.03f), if (amber && li >= DepthModel.MIDDLE) AMBER_LIGHT else st.highlight)
                placed++
            }
        }

        // ------------------------------------------------------------------------------------------ leaf

        /**
         * A leaf from (x, y) at angle [a]: ovate with a pointed tip, or lobed for fern pinnae. Outline, a dithered
         * fill (the dotted look of the original), a midrib and side veins. Skipped entirely if any part would touch
         * a free zone.
         */
        fun leaf(
            x: Float, y: Float, a: Float, len: Float, hw: Float, ta: Float, tb: Float, curve: Float,
            outline: Boolean, veins: Boolean, lobes: Int = 0,
        ) {
            if (len < 1.5f) return
            val n = (len / 2.2f).toInt().coerceIn(3, 10)
            val cx = FloatArray(n + 1)
            val cy = FloatArray(n + 1)
            val ca = FloatArray(n + 1)
            val wd = FloatArray(n + 1)
            cx[0] = x; cy[0] = y; ca[0] = a
            for (i in 1..n) {
                val u = i.toFloat() / n
                ca[i] = a + curve * u
                cx[i] = cx[i - 1] + cos(ca[i]) * len / n
                cy[i] = cy[i - 1] + sin(ca[i]) * len / n
            }
            for (i in 0..n) {
                val u = i.toFloat() / n
                // Lanceolate, as in the original artwork: widest at a third, a long pointed tip.
                var ww = hw * sin(PI.toFloat() * u.pow(0.6f)).coerceAtLeast(0f) * (1f - 0.3f * u)
                if (lobes > 0) ww = hw * (1f - u).pow(0.6f) * (0.45f + 0.55f * abs(sin(PI.toFloat() * lobes * u)))
                wd[i] = ww
            }
            for (i in 0..n) {
                val nxv = -sin(ca[i])
                val nyv = cos(ca[i])
                if (!free(cx[i] + nxv * wd[i], cy[i] + nyv * wd[i]) || !free(cx[i] - nxv * wd[i], cy[i] - nyv * wd[i])) return
            }
            val wt = wind(y)
            val big = outline && hw >= 2.2f
            if (big) {
                out.rim = 1f
                out.strip(x, y, cx, cy, ca, wd, 0f, ta, tb, st.leafEdge, wt)
                out.rim = 0.15f
                out.strip(x, y, cx, cy, ca, wd, 1f, ta, tb, st.leafFill, wt)
            } else {
                out.rim = 0.4f
                out.strip(x, y, cx, cy, ca, wd, 0f, ta, tb, st.leafFill, wt)
            }
            out.rim = 0.5f
            if (veins || big) {
                val m = (n * 0.85f).toInt().coerceAtLeast(1)
                out.line(x, y, cx[0], cy[0], cx[m], cy[m], 0.5f, ta, tb, st.vein, wt)
                if (veins && len >= 9f) {
                    for (j in 1..3) {
                        val i = (n * (0.18f + 0.2f * j)).toInt().coerceIn(1, n - 1)
                        for (sd in floatArrayOf(-1f, 1f)) {
                            val va = ca[i] + sd * 0.75f
                            val vl = wd[i] * 0.9f
                            out.line(x, y, cx[i], cy[i], cx[i] + cos(va) * vl, cy[i] + sin(va) * vl, 0.45f, ta, tb, st.vein, wt)
                        }
                    }
                }
            }
            out.rim = 0f
        }
    }

    // ------------------------------------------------------------------------------------------------ mesh

    /** Vertex and index lists, split into chunks of at most [MAX_CHUNK] vertices; a primitive never straddles two. */
    private class Mesh {
        private val chunks = ArrayList<VegetationChunk>()
        private val v = FloatList()
        private val idx = IntList()
        private var count = 0
        var total = 0
            private set

        /** Backlight response of the parts written next (0 = fill, 1 = rim). */
        var rim = 0f

        /** Avenue rows: share of the light of the BioLight at the foot, written instead of [rim]; −1 = use [rim]. */
        var lit = -1f

        /**
         * Drawn texture of the parts written next, repeating every [tileLen] art px along their local frame (u), across
         * from v = −1 to 1; null: shaded in the shader.
         */
        var tile: VegAtlas.Tile? = null
        var tileLen = 1f

        /** 1: the parts written next glow by themselves (light model, veg.frag); 0: they are lit. */
        var emit = 0f

        /** Atlas region of the sprite written next ([sprite] only). */
        private var spriteOf: VegAtlas.Sprite? = null

        private fun reserve(n: Int) {
            if (count + n > MAX_CHUNK) flush()
        }

        private fun flush() {
            if (count == 0) return
            chunks += VegetationChunk(v.toArray(), ShortArray(idx.size) { idx[it].toShort() })
            v.clear(); idx.clear(); count = 0
        }

        fun finish(): List<VegetationChunk> {
            flush()
            return chunks
        }

        /** What the next shaded parts are, for their fine structure: 0 plain, 1 leaf, 2 wood, 3 mushroom cap, 4 its stalk, −1 light. */
        var kind = 0f

        private fun vert(
            ax: Float, ay: Float, tx: Float, ty: Float, ox: Float, oy: Float, t0: Float, t1: Float, i: Float, wind: Float,
            thick: Float = 1f, tEnd: Float = 0f, lu: Float = 0f, lv: Float = 0f, lh: Float = 0f, su: Float = 0f, sv: Float = 0f,
        ): Int {
            v.add(ax); v.add(ay); v.add(tx); v.add(ty); v.add(ox); v.add(oy); v.add(t0); v.add(t1); v.add(i); v.add(wind)
            v.add(thick); v.add(tEnd); v.add(if (lit >= 0f) lit else rim); v.add(lu); v.add(lv); v.add(lh)
            // Texture: uv inside the region (v down, wrapped with fract in the shader) and the region in the atlas.
            // A tile runs upwards from its bottom row along the stem: v = −u / tileLen.
            val sp = spriteOf
            val t = tile
            when {
                sp != null -> { v.add(su); v.add(sv); region(sp.x, sp.y, sp.w, sp.h) }
                t != null -> { v.add(0.5f + 0.5f * lv); v.add(-lu / tileLen); region(t.x, t.y, t.w, t.h) }
                else -> { v.add(kind); v.add(0f); v.add(0f); v.add(0f); v.add(0f); v.add(0f) }
            }
            v.add(emit)
            total++
            return count++
        }

        private fun region(x: Int, y: Int, w: Int, h: Int) {
            // Half a pixel inside, so filtering never reaches the neighbour in the atlas.
            v.add((x + 0.5f) / VegAtlas.WIDTH); v.add((y + 0.5f) / VegAtlas.HEIGHT)
            v.add((w - 1f) / VegAtlas.WIDTH); v.add((h - 1f) / VegAtlas.HEIGHT)
        }

        private fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }

        companion object {
            /** Screen corners (x, y) × 4 of a sprite placed as in [sprite]: top left, top right, bottom right, bottom left. */
            fun spriteCorners(s: VegAtlas.Sprite, x: Float, y: Float, a: Float, len: Float, mirror: Boolean): FloatArray {
                val dx = s.tx - s.bx
                val dy = -(s.ty - s.by)
                val sc = len / max(hypot(dx, dy), 1e-3f)
                val a0 = atan2(dy, dx)
                val c0 = cos(-a0); val s0 = sin(-a0)
                val c1 = cos(a); val s1 = sin(a)
                val out = FloatArray(8)
                for (k in 0 until 4) {
                    val lx = (if (k == 1 || k == 2) s.w.toFloat() else 0f) - s.bx
                    val ly = -((if (k >= 2) s.h.toFloat() else 0f) - s.by)
                    val qx = lx * c0 - ly * s0
                    var qy = lx * s0 + ly * c0
                    if (mirror) qy = -qy
                    out[2 * k] = x + (qx * c1 - qy * s1) * sc
                    out[2 * k + 1] = y + (qx * s1 + qy * c1) * sc
                }
                return out
            }
        }

        /**
         * A stem piece that grows from its start: half-widths [ra] → [rb], square caps for closed joints. The caps and
         * widths are offsets, so they scale when the stem thickens by [fa] / [fb] until [ea] / [eb].
         */
        fun segment(
            x0: Float, y0: Float, x1: Float, y1: Float, ra: Float, rb: Float, t0: Float, t1: Float, inten: Float, w0: Float, w1: Float,
            fa: Float = 1f, fb: Float = 1f, ea: Float = 0f, eb: Float = 0f, ua: Float = Float.NaN,
        ) {
            val dx = x1 - x0
            val dy = y1 - y0
            val l = hypot(dx, dy)
            if (l < 1e-3f) return
            val ux = dx / l
            val uy = dy / l
            val nxv = -uy
            val nyv = ux
            val ha = max(0.5f, ra)
            val hb = max(0.5f, rb)
            // Local frame: u along the stem (continuous over a vine when ua is given), v across, so the LED-matrix
            // dots follow the stem and the shading makes it round.
            val u0 = if (ua.isNaN()) x0 * ux + y0 * uy else ua
            val u1 = u0 + l
            reserve(4)
            val a = vert(x0, y0, x0, y0, (nxv - ux * 0.6f) * ha, (nyv - uy * 0.6f) * ha, t0, t1, inten, w0, fa, ea, u0 - 0.6f * ha, 1f, ha)
            val b = vert(x0, y0, x0, y0, (-nxv - ux * 0.6f) * ha, (-nyv - uy * 0.6f) * ha, t0, t1, inten, w0, fa, ea, u0 - 0.6f * ha, -1f, ha)
            val c = vert(x0, y0, x1, y1, (nxv + ux * 0.6f) * hb, (nyv + uy * 0.6f) * hb, t0, t1, inten, w1, fb, eb, u1 + 0.6f * hb, 1f, hb)
            val d = vert(x0, y0, x1, y1, (-nxv + ux * 0.6f) * hb, (-nyv + uy * 0.6f) * hb, t0, t1, inten, w1, fb, eb, u1 + 0.6f * hb, -1f, hb)
            tri(a, b, c); tri(b, d, c)
        }

        /** Light band on one side ([side] ±1) of a thick stem, from 0.2 to 0.7 of its half-width; thickens with it. */
        fun band(
            x0: Float, y0: Float, x1: Float, y1: Float, ra: Float, rb: Float, side: Float, t0: Float, t1: Float, inten: Float,
            w0: Float, w1: Float, fa: Float, fb: Float, ea: Float, eb: Float, inner: Float = 0.2f, outer: Float = 0.7f,
            ua: Float = Float.NaN,
        ) {
            val dx = x1 - x0
            val dy = y1 - y0
            val l = hypot(dx, dy)
            if (l < 1e-3f) return
            val nxv = -dy / l * side
            val nyv = dx / l * side
            val u0 = if (ua.isNaN()) (x0 * dx + y0 * dy) / l else ua
            val u1 = u0 + l
            // v in the frame of the stem it lies on (the normal of segment() is the side −1 … +1 here times side).
            reserve(4)
            val a = vert(x0, y0, x0, y0, nxv * ra * inner, nyv * ra * inner, t0, t1, inten, w0, fa, ea, u0, side * inner, ra)
            val b = vert(x0, y0, x0, y0, nxv * ra * outer, nyv * ra * outer, t0, t1, inten, w0, fa, ea, u0, side * outer, ra)
            val c = vert(x0, y0, x1, y1, nxv * rb * inner, nyv * rb * inner, t0, t1, inten, w1, fb, eb, u1, side * inner, rb)
            val d = vert(x0, y0, x1, y1, nxv * rb * outer, nyv * rb * outer, t0, t1, inten, w1, fb, eb, u1, side * outer, rb)
            tri(a, b, c); tri(b, d, c)
        }

        /** A thin line that unfolds with a leaf from the leaf base (bx, by). */
        fun line(bx: Float, by: Float, x0: Float, y0: Float, x1: Float, y1: Float, hw: Float, t0: Float, t1: Float, inten: Float, wind: Float) {
            val dx = x1 - x0
            val dy = y1 - y0
            val l = hypot(dx, dy)
            if (l < 1e-3f) return
            val nxv = -dy / l * hw
            val nyv = dx / l * hw
            val u0 = (x0 * dx + y0 * dy) / l
            reserve(4)
            val a = vert(bx, by, x0 + nxv, y0 + nyv, 0f, 0f, t0, t1, inten, wind, lu = u0, lv = 1f, lh = hw)
            val b = vert(bx, by, x0 - nxv, y0 - nyv, 0f, 0f, t0, t1, inten, wind, lu = u0, lv = -1f, lh = hw)
            val c = vert(bx, by, x1 + nxv, y1 + nyv, 0f, 0f, t0, t1, inten, wind, lu = u0 + l, lv = 1f, lh = hw)
            val d = vert(bx, by, x1 - nxv, y1 - nyv, 0f, 0f, t0, t1, inten, wind, lu = u0 + l, lv = -1f, lh = hw)
            tri(a, b, c); tri(b, d, c)
        }

        /** Leaf body along stations (cx, cy) with half-widths [wd] minus [inset]; unfolds from (bx, by). */
        fun strip(bx: Float, by: Float, cx: FloatArray, cy: FloatArray, ca: FloatArray, wd: FloatArray, inset: Float, t0: Float, t1: Float, inten: Float, wind: Float) {
            val n = cx.size
            reserve(2 * n)
            var prevL = -1
            var prevR = -1
            // u along the midrib, from a start that differs per leaf, so no two leaves have the same dot pattern.
            var u = (cx[0] * 0.37f + cy[0] * 0.61f) % 7f
            for (i in 0 until n) {
                if (i > 0) u += hypot(cx[i] - cx[i - 1], cy[i] - cy[i - 1])
                val ww = max(0f, wd[i] - inset)
                val nxv = -sin(ca[i])
                val nyv = cos(ca[i])
                // The inset strip starts and ends a little inside the outline.
                val shift = if (inset > 0f) (if (i == 0) inset else if (i == n - 1) -inset else 0f) else 0f
                val px = cx[i] + cos(ca[i]) * shift
                val py = cy[i] + sin(ca[i]) * shift
                val l = vert(bx, by, px + nxv * ww, py + nyv * ww, 0f, 0f, t0, t1, inten, wind, lu = u, lv = 1f, lh = ww)
                val r = vert(bx, by, px - nxv * ww, py - nyv * ww, 0f, 0f, t0, t1, inten, wind, lu = u, lv = -1f, lh = ww)
                if (prevL >= 0) { tri(prevL, prevR, l); tri(prevR, r, l) }
                prevL = l
                prevR = r
            }
        }

        /** Disc that swells from its centre: glowing nodes, buds, flowers. */
        fun disc(x: Float, y: Float, r: Float, t0: Float, t1: Float, inten: Float, wind: Float, glow: Boolean = true) {
            val was = emit
            if (glow) emit = 1f
            val kindWas = kind
            kind = -1f
            val n = 12
            reserve(n + 1)
            val c = vert(x, y, x, y, 0f, 0f, t0, t1, inten, wind, lu = 0f, lv = 0f, lh = r)
            val first = count
            for (i in 0 until n) {
                val a = 2f * PI.toFloat() * i / n + PI.toFloat() / 8f
                vert(x, y, x + cos(a) * r * 1.08f, y + sin(a) * r * 1.08f, 0f, 0f, t0, t1, inten, wind, lu = cos(a) * r * 1.08f, lv = sin(a) * 1.08f, lh = r)
            }
            for (i in 0 until n) tri(c, first + i, first + (i + 1) % n)
            kind = kindWas
            emit = was
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Uniform grid of node indices for nearest-node queries. */
    private class NodeGrid(val cell: Float) {
    }

    private class Rng(seed: Long) {
        private var state = seed
        private fun next(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
        fun float(): Float = (next() ushr 40).toFloat() / (1L shl 24).toFloat()
        fun range(a: Float, b: Float) = a + (b - a) * float()
        fun int(a: Int, bExclusive: Int) = a + ((next() ushr 33) % (bExclusive - a).toLong()).toInt()
        fun chance(p: Float) = float() < p
    }

    private class FloatList {
        private var a = FloatArray(1024)
        var size = 0
            private set
        fun add(v: Float) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        operator fun get(i: Int) = a[i]
        operator fun set(i: Int, v: Float) { a[i] = v }
        fun clear() { size = 0 }
        fun toArray() = a.copyOf(size)
    }

    private class IntList {
        private var a = IntArray(256)
        var size = 0
            private set
        fun add(v: Int) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        operator fun get(i: Int) = a[i]
        operator fun set(i: Int, v: Int) { a[i] = v }
        fun clear() { size = 0 }
    }

    private class BooleanList {
        private var a = BooleanArray(256)
        var size = 0
            private set
        fun add(v: Boolean) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        operator fun get(i: Int) = a[i]
    }

}

private fun sign1(v: Float) = if (v < 0f) -1f else 1f

/** Angle [a] turned towards [target] by fraction [f], the short way round. */
private fun mixAngle(a: Float, target: Float, f: Float): Float {
    var d = target - a
    while (d > PI) d -= 2f * PI.toFloat()
    while (d < -PI) d += 2f * PI.toFloat()
    return a + d * f
}

private fun smoothstep(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private val TURNS = floatArrayOf(0f, 0.45f, -0.45f, 0.9f, -0.9f)
