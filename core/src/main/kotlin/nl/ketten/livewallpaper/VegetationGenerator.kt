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
        const val WIND_BASE = 2f
        val WIND_FACTOR = floatArrayOf(0.4f, 0.5f, 0.6f, 1.1f, 1.6f)

        /**
         * Free band at the top as a fraction of the height. 0 since the owner's decision of 18-12-2026: the scene runs
         * to the top edge of the screen, behind the status bar and the camera (it was 48 dp / the cutout before).
         */
        const val TOP_MARGIN = 0f

        private const val MAX_NODES = 5000

        /** Base radius of the near layer's hero trunks, in art px at k = 1. */
        private const val HERO_R = 9f
        private const val LEAF_TIME = 0.03f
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
            // 0 deepest: a dark lattice over the whole background
            Style(stem = 0.13f, trunk = 0.12f, bark = 0.15f, highlight = 0.16f, leafFill = 0.1f, leafEdge = 0.16f, vein = 0.12f,
                size = 0.65f, step = 3f, tipR = 0.5f, maxR = 2.2f, influence = 60f, baseAttractors = 160, dayAttractors = 360,
                baseHeight = 0.5f, branch = 0.14f, leafChance = 0.3f),
            // 1 deep
            Style(stem = 0.21f, trunk = 0.2f, bark = 0.25f, highlight = 0.28f, leafFill = 0.15f, leafEdge = 0.25f, vein = 0.19f,
                size = 0.75f, step = 3f, tipR = 0.5f, maxR = 2.6f, influence = 65f, baseAttractors = 150, dayAttractors = 340,
                baseHeight = 0.42f, branch = 0.13f, leafChance = 0.3f),
            // 2 far: vines at the sides, shrubs and grass on the horizon
            Style(stem = 0.32f, trunk = 0.3f, bark = 0.38f, highlight = 0.42f, leafFill = 0.22f, leafEdge = 0.36f, vein = 0.3f,
                size = 0.85f, step = 3f, tipR = 0.5f, maxR = 3f, influence = 70f, baseAttractors = 150, dayAttractors = 320,
                baseHeight = 0.35f, branch = 0.12f, leafChance = 0.28f),
            // 3 middle: airy, lit
            Style(stem = 0.58f, trunk = 0.5f, bark = 0.66f, highlight = 0.9f, leafFill = 0.42f, leafEdge = 0.66f, vein = 0.6f,
                size = 0.85f, step = 4f, tipR = 0.5f, maxR = 4.6f, influence = 90f, baseAttractors = 40, dayAttractors = 200,
                baseHeight = 0.2f, branch = 0.08f, leafChance = 0.24f),
            // 4 near: two heavy trunks with a neon core and few leaves, high contrast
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
            if (feet.isEmpty()) return VegetationLayer(emptyList(), 0)
            val vines = Vines(baseRnd)

            // ---- permanent base: fixed seed
            when (li) {
                // The forest floor in the depth: rows of dark bushes, more and taller towards the front, so the eye
                // finds shapes in the dark without the background taking over.
                0 -> ground(baseRnd, 22f, 45f, 0.06f)
                1 -> ground(baseRnd, 30f, 60f, 0.07f)
                2 -> {
                    ground(baseRnd, 36f, 72f, 0.08f)
                    if (bio.form != Form.MYCELIUM) groundCover(baseRnd, 70, 0.4f)
                    for (i in 0 until p.traceEnds.size / 2) traceFeed(baseRnd, p.traceEnds[2 * i], p.traceEnds[2 * i + 1])
                }
            }
            if (bio.form == Form.MYCELIUM) mushrooms(baseRnd, day = false)
            vines.roots(baseRnd)
            vines.growBase()
            // The day's growth (day seed) is computed now, so the base stems know how thick they will get; the base
            // is written first and its shape does not depend on it (REQ-07).
            vines.growDay(dayRnd)
            vines.emit(day = false)
            vines.circuitVeins()
            if (bio.form == Form.LIANAS) vines.lianas(baseRnd, day = false)
            val baseVertices = out.total

            // The part of the biome's own shapes that grows during the day.
            when (bio.form) {
                Form.CONIFERS -> vines.coniferCrowns()
                Form.LIANAS -> vines.lianas(dayRnd, day = true)
                Form.MYCELIUM -> mushrooms(dayRnd, day = true)
                else -> {}
            }

            when (li) {
                // Distant fireflies: a few dim points between the far trees.
                1 -> sparkles(dayRnd, 6, base, 0.95f)
                2 -> sparkles(dayRnd, 8, base, 0.95f)
                // The board up front stays open for the components: no ground plants there.
                3 -> sparkles(dayRnd, 12, base, 0.95f)
                4 -> sparkles(dayRnd, 14, base, 0.95f)
            }
            vines.emit(day = true)
            return VegetationLayer(out.finish(), baseVertices)
        }

        // ------------------------------------------------------------------------------------------ vines

        inner class Vines(val baseRnd: Rng) {
            val nx = FloatList()
            val ny = FloatList()
            val parent = IntList()
            val iter = IntList()
            val day = BooleanList()
            val trunk = BooleanList()
            val children = IntList()
            val r = FloatList()
            val rFull = FloatList()
            val tEnd = FloatList()
            val t0 = FloatList()
            val t1 = FloatList()
            val side = IntList()
            var baseIters = 1
            var dayIters = 1
            val step = st.step * k
            val di = st.influence * k
            val dk = 2.2f * step
            val grid = NodeGrid(di)

            /** Designed width of the hero trunk nodes; the pipe model never makes them thinner. */
            val heroR = HashMap<Int, Float>()

            /** Node paths of the trunks, foot first. */
            val heroPaths = ArrayList<IntList>()

            /** Feet of the vines: towards the sides for the near layers, spread for the far one. */
            init {
                val targets = if (bio.form == Form.CROWNS) when (li) {
                    // Fewer trees with broad crowns.
                    0 -> floatArrayOf(0.08f, 0.36f, 0.64f, 0.92f)
                    1 -> floatArrayOf(0.05f, 0.27f, 0.73f, 0.95f)
                    2 -> floatArrayOf(0.04f, 0.2f, 0.8f, 0.96f)
                    3 -> floatArrayOf(0.06f, 0.94f)
                    else -> DepthModel.HERO_FEET
                } else when (li) {
                    0 -> floatArrayOf(0.04f, 0.18f, 0.32f, 0.44f, 0.56f, 0.68f, 0.82f, 0.96f)
                    1 -> floatArrayOf(0.03f, 0.12f, 0.22f, 0.32f, 0.68f, 0.78f, 0.88f, 0.97f)
                    2 -> floatArrayOf(0.03f, 0.1f, 0.18f, 0.28f, 0.72f, 0.82f, 0.9f, 0.97f)
                    3 -> floatArrayOf(0.035f, 0.2f, 0.8f, 0.965f)
                    // Beside the LEDs, on the sockets the PCB has for them.
                    else -> DepthModel.HERO_FEET
                }
                val used = HashSet<Float>()
                for (u in targets) {
                    val fx = nearestFoot(u * w)
                    if (!used.add(fx)) continue
                    // Mycelium has no trunks: its threads start at the pads and only follow the attractors.
                    val root = add(fx, groundY, -1, 0, isDay = false, isTrunk = bio.form != Form.MYCELIUM)
                    when (bio.form) {
                        Form.CONIFERS -> coniferTrunk(root)
                        Form.CROWNS -> crownTrunk(root)
                        Form.MYCELIUM -> {}
                        else -> heroTrunk(root)
                    }
                }
            }

            /**
             * The composition of the original artwork, on every layer: a trunk rises from the ground, bows out
             * towards the edge and comes back in, tapering gradually, and bends inwards at the top. Side branches
             * leave it at intervals; leaves grow only on the branches, never on the trunk itself. Fixed per install
             * (base seed); the day's growth continues from it.
             */
            fun heroTrunk(root: Int) {
                val near = li == DepthModel.NEAR
                val back = li < DepthModel.MIDDLE
                val sd = if (nx[root] < vpx) -1f else 1f
                val x0 = nx[root]
                val height = (top - groundY) * when {
                    near -> 0.8f
                    back -> baseRnd.range(0.6f, 0.92f)
                    else -> baseRnd.range(0.65f, 0.8f)
                }
                val shape = if (near) 1f else if (back) 0.4f else 0.7f
                val bow = baseRnd.range(0.05f, 0.07f) * w * shape
                val wig = baseRnd.range(0.035f, 0.05f) * w * shape
                val ph = baseRnd.range(-0.4f, 0.4f)
                val archW = (if (near) 0.14f else if (back) 0.06f else 0.1f) * w
                val r0 = if (near) HERO_R * k else max(st.maxR * (if (back) 1.6f else 1.15f) * k, 1f)
                heroR[root] = r0
                val n = (height / step).toInt()
                var prev = root
                val path = IntList()
                for (i in 1..n) {
                    val t = i.toFloat() / n
                    // An S: out towards the edge, back in, out again; at the top it bends inwards into the arch.
                    val arch = smoothstep(0.72f, 1f, t)
                    val x = x0 + sd * (bow * sin(PI.toFloat() * t) + wig * sin(2.6f * PI.toFloat() * t + ph) - archW * arch * arch)
                    val y = groundY + height * (t - 0.12f * arch * arch)
                    val rr = r0 * (1f - 0.78f * t.pow(0.8f))
                    if (!free(x, y, rr + 1f)) break
                    prev = add(x, y, prev, 0, isDay = false, isTrunk = true)
                    heroR[prev] = rr
                    path.add(prev)
                }
                heroPaths += path
                // Side branches, alternating left and right, curving upwards; the leaves sit on them.
                val reach = st.size / 1.25f
                var i = (path.size * (if (back) baseRnd.range(0.12f, 0.2f) else baseRnd.range(0.32f, 0.4f))).toInt()
                var alt = if (baseRnd.chance(0.5f)) 1f else -1f
                while (i < path.size - 2) {
                    val len = baseRnd.range(0.04f, 0.09f) * h * reach * (1f - 0.4f * i / path.size)
                    branch(path[i], PI.toFloat() / 2f + alt * baseRnd.range(0.6f, 1.15f), len, 0)
                    alt = -alt
                    i += max(2, (baseRnd.range(0.03f, 0.06f) * h / step).toInt())
                }
            }

            /** Pine (SDD §6.2): a straight trunk to near the top; the boughs follow in [coniferTiers]. */
            fun coniferTrunk(root: Int) {
                val near = li == DepthModel.NEAR
                val back = li < DepthModel.MIDDLE
                val x0 = nx[root]
                val height = (top - groundY) * when {
                    near -> 0.96f
                    back -> baseRnd.range(0.4f, 0.95f)
                    else -> baseRnd.range(0.62f, 0.85f)
                }
                val lean = baseRnd.range(-0.012f, 0.012f) * w
                val r0 = if (near) HERO_R * k * 0.8f else max(st.maxR * (if (back) 1.3f else 1.1f) * k, 1f)
                heroR[root] = r0
                val n = (height / step).toInt()
                var prev = root
                val path = IntList()
                for (i in 1..n) {
                    val t = i.toFloat() / n
                    val x = x0 + lean * t + sin(t * 9f + x0) * 0.5f * k
                    val y = groundY + height * t
                    val rr = r0 * (1f - 0.85f * t)
                    if (!free(x, y, rr + 1f)) break
                    prev = add(x, y, prev, 0, isDay = false, isTrunk = true)
                    heroR[prev] = rr
                    path.add(prev)
                }
                heroPaths += path
                coniferTiers(path, day = false)
            }

            /** The crowns of all conifers of the layer that grow during the day (their upper boughs). */
            fun coniferCrowns() {
                for (path in heroPaths) coniferTiers(path, day = true)
            }

            /**
             * Tiers of drooping boughs, longest at the bottom (a cone). The lower tiers belong to the permanent base;
             * the crown above [CROWN_FROM] grows during the day. Both phases draw from the same seed, each only its own
             * tiers, so the base stays the same every day (REQ-07).
             */
            fun coniferTiers(path: IntList, day: Boolean) {
                if (path.size < 6) return
                val rnd = Rng(seed * 19 + li * 131L + path[0] * 7L)
                val near = li == DepthModel.NEAR
                val front = li >= DepthModel.MIDDLE
                val maxLen = (if (near) 0.2f else if (front) 0.13f else 0.08f) * w * rnd.range(0.85f, 1.15f)
                val start = if (front) 0.2f else rnd.range(0.06f, 0.16f)
                var rel = start
                while (rel < 0.985f) {
                    val node = path[(rel * path.size).toInt().coerceIn(0, path.size - 1)]
                    val cone = ((1f - rel) / (1f - start)).pow(0.85f)
                    val len = maxLen * (0.22f + 0.78f * cone)
                    val inCrown = rel >= CROWN_FROM
                    val ta = if (inCrown) base + (1f - base) * ((rel - CROWN_FROM) / (1f - CROWN_FROM)) * 0.9f else 0f
                    val tb = if (inCrown) min(1f, ta + 0.04f) else 0f
                    val l1 = len * rnd.range(0.8f, 1.05f)
                    val l2 = len * rnd.range(0.8f, 1.05f)
                    // Lower boughs hang more than the young ones at the top.
                    val d1 = rnd.range(0.35f, 0.6f) * (1.2f - 0.5f * rel)
                    val d2 = rnd.range(0.35f, 0.6f) * (1.2f - 0.5f * rel)
                    if (inCrown == day) {
                        bough(nx[node], ny[node], -1f, l1, d1, ta, tb)
                        bough(nx[node], ny[node], 1f, l2, d2, ta, tb)
                    }
                    rel += (0.032f + 0.03f * rnd.float()) * (if (front) 1f else 1.25f)
                }
            }

            /**
             * Deciduous tree (SDD §6.2): a sturdy trunk to about half the height, then two to four limbs fanning out
             * into a broad crown, leaning towards the middle so the crowns of the front trees arch over the screen.
             */
            fun crownTrunk(root: Int) {
                val near = li == DepthModel.NEAR
                val back = li < DepthModel.MIDDLE
                val sd = if (nx[root] < vpx) -1f else 1f
                val x0 = nx[root]
                val trunkH = (top - groundY) * when {
                    near -> 0.42f
                    back -> baseRnd.range(0.3f, 0.5f)
                    else -> baseRnd.range(0.38f, 0.5f)
                }
                val r0 = if (near) HERO_R * k * 1.05f else max(st.maxR * (if (back) 1.7f else 1.3f) * k, 1f)
                heroR[root] = r0
                val n = (trunkH / step).toInt()
                val bow = baseRnd.range(0.01f, 0.025f) * w
                var prev = root
                val path = IntList()
                for (i in 1..n) {
                    val t = i.toFloat() / n
                    val x = x0 + sd * bow * sin(PI.toFloat() * t)
                    val y = groundY + trunkH * t
                    val rr = r0 * (1f - 0.3f * t)
                    if (!free(x, y, rr + 1f)) break
                    prev = add(x, y, prev, 0, isDay = false, isTrunk = true)
                    heroR[prev] = rr
                    path.add(prev)
                }
                heroPaths += path
                val fork = prev
                val rTop = heroR[fork] ?: (0.7f * r0)
                val limbs = if (near) 3 else baseRnd.int(2, 4)
                val room = top - ny[fork]
                for (j in 0 until limbs) {
                    val f = if (limbs == 1) 0f else j.toFloat() / (limbs - 1) - 0.5f
                    // Towards the middle of the screen: for a tree on the right that is to the left (+).
                    val a = PI.toFloat() / 2f + f * 1.5f + sd * 0.35f + baseRnd.range(-0.12f, 0.12f)
                    val len = (room * baseRnd.range(0.6f, 0.85f) / max(0.45f, sin(a))).coerceAtMost(0.55f * h)
                    limb(fork, a, len, rTop * 0.72f, 0)
                }
            }

            /** A limb of a crown: bends up slowly, forks once or twice, carries twigs where the leaves will sit. */
            fun limb(from: Int, a0: Float, len: Float, r0: Float, level: Int) {
                val n = max(3, (len / step).toInt())
                var a = a0
                var x = nx[from]
                var y = ny[from]
                var prev = from
                val forkAt = (n * baseRnd.range(0.4f, 0.6f)).toInt()
                for (j in 1..n) {
                    a += (PI.toFloat() / 2f - a) * 0.012f + baseRnd.range(-0.05f, 0.05f)
                    x += cos(a) * step
                    y += sin(a) * step
                    if (!free(x, y, r0 + 1f)) return
                    prev = add(x, y, prev, 0, isDay = false, isTrunk = level == 0)
                    heroR[prev] = max(0.6f, r0 * (1f - 0.6f * j / n))
                    if (level < 2 && j == forkAt) {
                        limb(prev, a + (if (baseRnd.chance(0.5f)) 1f else -1f) * baseRnd.range(0.45f, 0.8f), len * baseRnd.range(0.45f, 0.6f), r0 * 0.6f, level + 1)
                    } else if (level >= 1 && j % max(2, n / 3) == 0 && baseRnd.chance(0.6f)) {
                        branch(prev, a + (if (baseRnd.chance(0.5f)) 0.8f else -0.8f), len * 0.3f, 1)
                    }
                }
            }

            /**
             * Jungle lianas (SDD §6.2): ropes that sag between the trunks high up and between a trunk and the screen
             * edge, with big leaves hanging from them; and vines that hang down from the top edge. The base has a few,
             * the day adds more.
             */
            fun lianas(rnd: Rng, day: Boolean) {
                if (li < 1) return
                fun times(): Pair<Float, Float> {
                    if (!day) return 0f to 0f
                    val t = base + (1f - base) * rnd.range(0.05f, 0.85f)
                    return t to min(1f, t + 0.1f)
                }
                val paths = heroPaths.filter { it.size > 8 }.sortedBy { nx[it[0]] }
                val ropes = if (day) 2 else 1
                for (q in 0 until paths.size - 1) repeat(ropes) {
                    val pa = paths[q]
                    val pb = paths[q + 1]
                    val na = pa[(pa.size * rnd.range(0.55f, 0.95f)).toInt().coerceAtMost(pa.size - 1)]
                    val nb = pb[(pb.size * rnd.range(0.55f, 0.95f)).toInt().coerceAtMost(pb.size - 1)]
                    val (ta, tb) = times()
                    rope(rnd, nx[na], ny[na], nx[nb], ny[nb], rnd.range(0.05f, 0.16f) * h, ta, tb)
                }
                // Hanging from the top edge.
                val hangs = if (day) (if (li >= DepthModel.MIDDLE) 5 else 7) else 3
                repeat(hangs) {
                    val (ta, tb) = times()
                    hanging(rnd, rnd.range(0.03f, 0.97f) * w, rnd.range(0.06f, 0.3f) * h * (if (li >= DepthModel.MIDDLE) 1f else 0.7f), ta, tb)
                }
            }

            /**
             * The PCB feeds the trunks: from the socket at the foot, a few glowing copper lines run up into the trunk
             * of the front layers, with 45° jogs like traces, and end in a via a quarter of the way up.
             */
            fun circuitVeins() {
                if (li < DepthModel.MIDDLE) return
                val rnd = Rng(seed * 13 + li * 7L + 5)
                // The copper veins carry the board's current: they glow by themselves.
                out.emit = 1f
                for (path in heroPaths) {
                    if (path.size < 8) continue
                    val lanes = if (li == DepthModel.NEAR) floatArrayOf(-0.5f, -0.15f, 0.2f, 0.55f) else floatArrayOf(-0.35f, 0.3f)
                    for (lane in lanes) {
                        val end = (path.size * rnd.range(0.12f, 0.3f)).toInt().coerceAtLeast(3)
                        var o = lane
                        var target = lane
                        var px = Float.NaN
                        var py = Float.NaN
                        for (q in 0 until end) {
                            val n = path[q]
                            val nn = path[min(q + 1, path.size - 1)]
                            val dx = nx[nn] - nx[n]
                            val dy = ny[nn] - ny[n]
                            val l = max(1e-3f, hypot(dx, dy))
                            if (q % 5 == 4 && rnd.chance(0.35f)) target = (o + if (rnd.chance(0.5f)) 0.25f else -0.25f).coerceIn(-0.7f, 0.7f)
                            o += (target - o).coerceIn(-0.08f, 0.08f)
                            val rr = heroR[n] ?: r[n]
                            val x = nx[n] - dy / l * o * rr
                            val y = ny[n] + dx / l * o * rr
                            if (!px.isNaN()) {
                                out.rim = 1f
                                out.segment(px, py, x, y, 0.55f * k, 0.55f * k, 0f, 0f, st.highlight, 0f, 0f)
                            }
                            px = x; py = y
                        }
                        out.disc(px, py, 1.3f * k, 0f, 0f, if (rnd.chance(0.4f)) AMBER_LIGHT else st.highlight, 0f)
                    }
                }
                out.rim = 0f
                out.emit = 0f
            }

            /** A branch of [len] from node [from] at angle [a0], bending upwards, with an occasional twig. */
            fun branch(from: Int, a0: Float, len: Float, level: Int) {
                val n = max(2, (len / step).toInt())
                var a = a0
                var x = nx[from]
                var y = ny[from]
                var prev = from
                // Twigs stay fairly straight: a slight upward bend, hardly any wander.
                for (j in 1..n) {
                    a += (PI.toFloat() / 2f - a) * 0.025f + baseRnd.range(-0.03f, 0.03f)
                    x += cos(a) * step
                    y += sin(a) * step
                    if (!free(x, y, 2f * k)) return
                    prev = add(x, y, prev, 0, isDay = false, isTrunk = false)
                    if (level == 0 && j == (n * 0.6f).toInt() && baseRnd.chance(0.5f)) {
                        branch(prev, a + (if (baseRnd.chance(0.5f)) 0.6f else -0.6f), len * 0.4f, 1)
                    }
                }
            }

            fun add(x: Float, y: Float, par: Int, it: Int, isDay: Boolean, isTrunk: Boolean): Int {
                val id = nx.size
                nx.add(x); ny.add(y); parent.add(par); iter.add(it); day.add(isDay); trunk.add(isTrunk)
                children.add(0); r.add(0f); rFull.add(0f); tEnd.add(0f); t0.add(0f); t1.add(0f)
                side.add(if (par >= 0) side[par] else if (x < vpx) -1 else 1)
                if (par >= 0) children[par] = children[par] + 1
                grid.put(id, x, y)
                return id
            }

            fun density(x: Float, y: Float): Float {
                val u = x / w
                val vy = ((y - groundY) / (top - groundY)).coerceIn(0f, 1f)
                val edgeD = min(u, 1f - u)
                val edge = exp(-(edgeD / 0.13f).pow(2))
                val topBand = exp(-((1f - vy) / 0.1f).pow(2))
                when (bio.form) {
                    // Broad crowns: the upper half, all across.
                    Form.CROWNS -> return max(exp(-((vy - 0.78f) / 0.22f).pow(2)) * 0.9f, edge * 0.4f) + (if (li == 0) 0.3f else 0.03f)
                    // Dense all over, the middle too.
                    Form.LIANAS -> return max(edge, topBand) * 0.9f + (if (li == 0) 0.5f else if (li < DepthModel.MIDDLE) 0.2f else 0.07f)
                    // A net that is densest near the ground and thins out upwards.
                    Form.MYCELIUM -> return exp(-vy / 0.35f) * 0.8f + edge * 0.4f + (if (li < DepthModel.MIDDLE) 0.2f else 0.05f)
                    else -> {}
                }
                return when (li) {
                    0 -> max(edge * 0.6f, topBand * 0.6f) + 0.45f
                    1 -> max(edge * 0.9f, topBand * 0.7f) + 0.12f
                    2 -> max(edge * 0.9f, topBand * 0.7f) + 0.06f
                    3 -> max(edge, topBand * 0.6f) + 0.02f
                    // The near trunks climb about 9 % in from the sides, fully on screen.
                    else -> max(exp(-((edgeD - 0.09f) / 0.07f).pow(2)), topBand * 0.7f) + 0.006f
                }
            }

            fun attractors(rnd: Rng, n: Int, maxV: Float): FloatList {
                val a = FloatList()
                var tries = 0
                while (a.size / 2 < n && tries < n * 60) {
                    tries++
                    val x = rnd.range(-0.02f, 1.02f) * w
                    // The front layers keep the board clear: their growth starts a third of the way up. Mycelium
                    // creeps over the ground, so it starts low.
                    val lift = if (bio.form == Form.MYCELIUM) 0.04f else 0.33f
                    val y0 = groundY + (if (li >= DepthModel.MIDDLE) lift * (top - groundY) else 6f * k)
                    val y = y0 + rnd.float() * (top - y0) * maxV
                    if (!free(x, y, 4f * k)) continue
                    if (rnd.float() > density(x, y)) continue
                    a.add(x); a.add(y)
                }
                return a
            }

            fun growBase() {
                val a = attractors(baseRnd, (st.baseAttractors * bio.attractors).toInt(), st.baseHeight)
                baseIters = colonize(a, baseRnd, isDay = false, maxIter = 140)
                smooth(isDay = false)
                widths(isDay = false)
                times(isDay = false)
            }

            fun growDay(rnd: Rng) {
                val a = attractors(rnd, (st.dayAttractors * bio.attractors).toInt(), 1f)
                dayIters = colonize(a, rnd, isDay = true, maxIter = 500)
                smooth(isDay = true)
                widths(isDay = true)
                times(isDay = true)
                fullWidths()
            }

            /**
             * Secondary growth: the width each node reaches when the whole vine has grown (pipe model over base and
             * day), and the moment tEnd its last descendant is born. The shader thickens between the two.
             */
            fun fullWidths() {
                val acc = FloatArray(nx.size)
                val tip = max(st.tipR * k, 0.5f)
                // In the depth the vines stay slender: thick short stumps there read as blades, not as trees.
                val cap = max((if (li < DepthModel.MIDDLE) 1.1f else FULL_R) * st.maxR * k, 0.5f)
                for (n in nx.size - 1 downTo 0) {
                    val rr = if (acc[n] == 0f) tip else acc[n].pow(1f / 2.2f)
                    // Root flare: a trunk widens where it meets the board, as in the original artwork.
                    val flare = 1f + 0.35f * exp(-(ny[n] - groundY) / (0.03f * h))
                    rFull[n] = max(r[n], min(rr * flare, cap * flare))
                    tEnd[n] = max(tEnd[n], t1[n])
                    val par = parent[n]
                    if (par >= 0) {
                        acc[par] += rFull[n].pow(2.2f)
                        tEnd[par] = max(tEnd[par], tEnd[n])
                    }
                }
            }

            /** Space colonization. Returns the number of growth iterations. */
            fun colonize(a: FloatList, rnd: Rng, isDay: Boolean, maxIter: Int): Int {
                val na = a.size / 2
                val alive = BooleanArray(na) { true }
                var aliveCount = na
                // Attractors already within kill distance of existing nodes are taken.
                for (j in 0 until na) if (grid.nearest(a[2 * j], a[2 * j + 1], dk, nx, ny) >= 0) { alive[j] = false; aliveCount-- }
                var it = 0
                var idle = 0
                var lastGrowth = 1
                val accX = FloatList()
                val accY = FloatList()
                val hit = IntList()
                while (it < maxIter && idle < 40 && nx.size < MAX_NODES) {
                    it++
                    accX.clearTo(nx.size); accY.clearTo(nx.size)
                    hit.clear()
                    for (j in 0 until na) {
                        if (!alive[j]) continue
                        val ax = a[2 * j]
                        val ay = a[2 * j + 1]
                        val n = grid.nearest(ax, ay, di, nx, ny)
                        if (n < 0) continue
                        val dx = ax - nx[n]
                        val dy = ay - ny[n]
                        val d = hypot(dx, dy)
                        if (d < 1e-3f) continue
                        if (accX[n] == 0f && accY[n] == 0f) hit.add(n)
                        accX[n] = accX[n] + dx / d
                        accY[n] = accY[n] + dy / d
                    }
                    val before = nx.size
                    for (q in 0 until hit.size) {
                        val n = hit[q]
                        if (!canGrow(n, rnd)) continue
                        var dx = accX[n]
                        var dy = accY[n]
                        val l = hypot(dx, dy)
                        if (l < 1e-4f) continue
                        dx /= l; dy /= l
                        // A little upward tropism and a slow wander make vines instead of straight spokes.
                        dy += bio.tropism
                        val wob = sin(nx.size * 0.37f + n * 0.11f) * 0.22f
                        dx += -dy * wob; dy += dx * wob
                        tryGrow(n, dx, dy, it, isDay, isTrunk = false)
                    }
                    // Trunks rise until attraction reaches them.
                    for (n in 0 until before) {
                        if (!trunk[n] || children[n] != 0) continue
                        if (accX[n] != 0f || accY[n] != 0f) continue
                        if (depth(n) > (if (li == DepthModel.NEAR) 110 else 70)) continue
                        // The near trunks rise almost straight, slightly out, beside the HUD.
                        val lean = if (li == DepthModel.NEAR) {
                            0f
                        } else if (nx[n] < vpx) -0.08f else 0.08f
                        val wander = if (li == DepthModel.NEAR) 0.1f else 0.25f
                        val a0 = PI.toFloat() / 2f + sin(n * 1.7f + it * 0.3f) * wander + lean
                        tryGrow(n, cos(a0), sin(a0), it, isDay, isTrunk = true)
                    }
                    val grown = nx.size - before
                    if (grown == 0) idle++ else { idle = 0; lastGrowth = it }
                    for (m in before until nx.size) {
                        for (j in 0 until na) {
                            if (!alive[j]) continue
                            if (hypot(a[2 * j] - nx[m], a[2 * j + 1] - ny[m]) < dk) { alive[j] = false; aliveCount-- }
                        }
                    }
                    if (aliveCount == 0) break
                }
                return lastGrowth
            }

            fun depth(n: Int): Int {
                var c = n
                var d = 0
                while (parent[c] >= 0) { c = parent[c]; d++ }
                return d
            }

            fun canGrow(n: Int, rnd: Rng): Boolean = when (children[n]) {
                0 -> true
                1, 2 -> parent[n] >= 0 && rnd.chance(st.branch)
                else -> false
            }

            fun tryGrow(n: Int, dx: Float, dy: Float, it: Int, isDay: Boolean, isTrunk: Boolean) {
                val margin = 1.7f * FULL_R * st.maxR * k + 1f
                for (turn in TURNS) {
                    val c = cos(turn)
                    val sn = sin(turn)
                    val ex = dx * c - dy * sn
                    val ey = dx * sn + dy * c
                    val x = nx[n] + ex * step
                    val y = ny[n] + ey * step
                    if (!free(x, y, margin)) continue
                    // Two attractors pulling equally make a node grow on the same spot again and again.
                    val near = grid.nearest(x, y, step * 0.6f, nx, ny)
                    if (near >= 0 && near != n) return
                    add(x, y, n, it, isDay, isTrunk)
                    return
                }
            }

            /** Laplacian smoothing of one phase; nodes of the other phase stay put, so the base never changes. */
            fun smooth(isDay: Boolean) {
                val cx = FloatArray(nx.size)
                val cy = FloatArray(nx.size)
                val cn = IntArray(nx.size)
                for (n in 0 until nx.size) {
                    val par = parent[n]
                    if (par >= 0 && day[n] == isDay && day[par] == isDay) {
                        cx[par] += nx[n]; cy[par] += ny[n]; cn[par]++
                    }
                }
                repeat(2) {
                    for (n in 0 until nx.size) {
                        val par = parent[n]
                        if (day[n] != isDay || par < 0 || cn[n] != 1) continue
                        val x = 0.25f * nx[par] + 0.5f * nx[n] + 0.25f * cx[n]
                        val y = 0.25f * ny[par] + 0.5f * ny[n] + 0.25f * cy[n]
                        if (free(x, y, FULL_R * st.maxR * k + 1f)) { nx[n] = x; ny[n] = y }
                    }
                }
            }

            /** Pipe model within one phase: r^2.5 of a node is the sum over its children; tips are thin. */
            fun widths(isDay: Boolean) {
                val acc = FloatArray(nx.size)
                // Day shoots are born as thin tips and thicken in the shader. The base starts with some body, as if
                // its tips carried the previous days' growth; it thickens further during the day.
                val tip = if (isDay) max(st.tipR * k, 0.5f) else max(max(st.tipR * k, 0.35f * st.maxR * k), 0.5f)
                for (n in nx.size - 1 downTo 0) {
                    if (day[n] != isDay) continue
                    if (isDay) { r[n] = tip; continue }
                    val rr = if (acc[n] == 0f) tip else acc[n].pow(1f / 2.2f)
                    r[n] = min(rr, max(st.maxR * k, 0.5f))
                    val par = parent[n]
                    if (par >= 0 && day[par] == isDay) acc[par] += r[n].pow(2.2f)
                }
                if (isDay) for (n in 0 until nx.size) {
                    val par = parent[n]
                    if (day[n] && par >= 0) r[n] = min(r[n], r[par])
                } else for ((n, rr) in heroR) r[n] = max(r[n], rr)
            }

            fun times(isDay: Boolean) {
                for (n in 0 until nx.size) {
                    if (day[n] != isDay) continue
                    if (isDay) {
                        t0[n] = base + (1f - base) * ((iter[n] - 1).toFloat() / dayIters) * 0.97f
                        t1[n] = base + (1f - base) * (iter[n].toFloat() / dayIters) * 0.97f
                    } else {
                        t0[n] = 0f; t1[n] = 0f
                    }
                }
            }

            /** Roots over the PCB at the feet of the vines (always visible). */
            fun roots(rnd: Rng) {
                // The main trunks stand in sockets with PCB traces instead of roots.
                if (li >= 0) return
                for (n in 0 until nx.size) {
                    if (parent[n] >= 0) continue
                    val count = if (li == DepthModel.NEAR) rnd.int(3, 6) else rnd.int(2, 4)
                    repeat(count) { root(rnd, nx[n], ny[n], (if (rnd.chance(0.5f)) PI.toFloat() else 0f) + rnd.range(-0.9f, 0.9f), rnd.range(30f, 80f) * k * st.size, (st.maxR * k * 0.6f).coerceAtLeast(0.7f), 0) }
                }
            }

            fun root(rnd: Rng, x0: Float, y0: Float, a0: Float, len: Float, r0: Float, level: Int) {
                var x = x0
                var y = y0
                var a = a0
                // Roots run downwards and sideways; at the bottom edge they turn flat.
                if (sin(a) > 0f) a = -a
                val n = max(3, (len / (3f * k)).toInt())
                for (i in 0 until n) {
                    a += rnd.range(-0.35f, 0.35f)
                    if (sin(a) > 0.2f) a -= 0.5f * sign1(cos(a))
                    val l = len / n
                    var x1 = x + cos(a) * l
                    var y1 = y + sin(a) * l
                    if (y1 < 1.5f) { y1 = 1.5f + rnd.float() }
                    if (!free(x1, y1, r0)) return
                    val ra = r0 * (1f - i.toFloat() / n) + 0.5f
                    val rb = r0 * (1f - (i + 1f) / n) + 0.5f
                    out.rim = 0.6f
                    out.segment(x, y, x1, y1, ra, rb, 0f, 0f, if (level == 0) st.trunk else st.stem, 0f, 0f)
                    // Energy in the roots: green and amber points, as in the original artwork.
                    if (rnd.chance(0.14f)) out.disc(x1, y1, 0.9f * k, 0f, 0f, if (rnd.chance(0.5f)) AMBER_MID else st.highlight, 0f)
                    if (level < 2 && i > 0 && rnd.chance(0.2f)) root(rnd, x1, y1, a + rnd.range(-0.8f, 0.8f), len * 0.45f, rb, level + 1)
                    x = x1
                    y = y1
                }
            }

            fun emit(day: Boolean) {
                // Arc length along each vine from its foot: the u of the local frame, continuous over joints.
                val arc = FloatArray(nx.size)
                for (n in 0 until nx.size) {
                    val par = parent[n]
                    arc[n] = if (par < 0) (n * 37.1f) % 50f else arc[par] + hypot(nx[n] - nx[par], ny[n] - ny[par])
                }
                val rnd = if (day) Rng(seed * 13 + p.dayKey * 97L + li * 5L + 3) else Rng(seed * 11 + li * 5L + 2)
                // Tips: for the base only base children count, so the base looks the same every day (REQ-07).
                val kids = IntArray(nx.size)
                for (n in 0 until nx.size) if (parent[n] >= 0 && (day || !this.day[n])) kids[parent[n]]++
                val drawn = li >= DepthModel.MIDDLE
                val heroFoot = heroR.values.maxOrNull() ?: 1f
                // Stems: dithered fill with a lighter edge on thick parts, for a round look.
                for (n in 0 until nx.size) {
                    val par = parent[n]
                    if (par < 0 || this.day[n] != day) continue
                    // The start of a day shoot on a base stem is as thin as the shoot itself.
                    val ra = if (this.day[par] == day) r[par] else r[n]
                    val rb = r[n]
                    val fa = if (this.day[par] == day) rFull[par] / ra else rFull[n] / rb
                    val fb = rFull[n] / rb
                    val ta = if (this.day[par] == day) tEnd[par] else tEnd[n]
                    // Trunk look (dithered fill and a light band) from the width without the day, so the base stays the same.
                    val ref = if (day) rFull[n] else r[n]
                    val thick = ref >= 1.4f
                    // Mycelium: thin threads that glow by themselves, thicker towards the base of the net.
                    if (bio.form == Form.MYCELIUM) {
                        out.emit = 1f
                        out.rim = 1f
                        val cap = (if (li >= DepthModel.MIDDLE) 1.2f else 0.8f) * k
                        out.segment(nx[par], ny[par], nx[n], ny[n], min(max(0.5f, 0.4f * ra), cap), min(max(0.5f, 0.4f * rb), cap), t0[n], t1[n], st.stem * 0.8f, wind(ny[par]) * 0.3f, wind(ny[n]) * 0.3f, 1f, 1f, 0f, 0f, arc[par])
                        out.emit = 0f
                        out.rim = 0f
                        continue
                    }
                    // Front layers: drawn textures from the atlas (route 1 of the look). The hero trunks carry the
                    // trunk drawing, thick branches the thin trunk, twigs a dot chain at least one dot wide.
                    if (drawn) {
                        val hero = heroR[n] != null && trunk[n]
                        val tl = if (hero) (if (li == DepthModel.NEAR) VegAtlas.TRUNK else VegAtlas.TRUNK_MID) else if (thick) VegAtlas.TRUNK_THIN else VegAtlas.STEM
                        val minHw = if (hero) 0f else if (thick) 4f * k else 1.7f * k
                        val refHw = if (hero) heroFoot else minHw
                        out.tile = tl
                        out.tileLen = 2f * refHw * tl.h / tl.w
                        out.rim = if (thick) 0.35f else 0.7f
                        // The minimum width is the final width too: thickening only adds where the stem grows past it.
                        // Near a free zone the stem keeps its own width.
                        val fwa = max(ra * fa, minHw)
                        val fwb = max(rb * fb, minHw)
                        val wide = free(nx[par], ny[par], 1.2f * fwa) && free(nx[n], ny[n], 1.2f * fwb)
                        val wa = if (wide) max(ra, minHw) else ra
                        val wb = if (wide) max(rb, minHw) else rb
                        val ga = if (wide) fwa / wa else fa
                        val gb = if (wide) fwb / wb else fb
                        out.segment(nx[par], ny[par], nx[n], ny[n], wa, wb, t0[n], t1[n], texGain * (if (hero && li == DepthModel.NEAR) 1.5f else if (hero) 1f else 1.25f), wind(ny[par]), wind(ny[n]), ga, gb, ta, tEnd[n], arc[par])
                        out.tile = null
                        // The drawn foot stands on the socket: the trunk widens into root fingers.
                        if (hero && parent[par] < 0 && !day) {
                            val foot = VegAtlas.FOOT
                            val len = foot.by * (2f * heroFoot / VegAtlas.TRUNK.w)
                            out.rim = 0.4f
                            out.sprite(foot, nx[par], ny[par] - 0.12f * len, PI.toFloat() / 2f, len, false, t0[n], t1[n], texGain * 1.5f, 0f)
                        }
                        continue
                    }
                    val inten = if (thick) st.trunk else st.stem
                    out.rim = if (thick) 0.35f else 0.7f
                    out.segment(nx[par], ny[par], nx[n], ny[n], ra, rb, t0[n], t1[n], inten, wind(ny[par]), wind(ny[n]), fa, fb, ta, tEnd[n], arc[par])
                    if (thick) {
                        out.rim = 1f
                        // As in the original artwork: a dark dotted body, a bright light streak on one side and a lit
                        // outline on the other.
                        val sd = side[n].toFloat()
                        out.band(nx[par], ny[par], nx[n], ny[n], ra, rb, sd, t0[n], t1[n], st.highlight, wind(ny[par]), wind(ny[n]), fa, fb, ta, tEnd[n], 0.3f, 0.55f, arc[par])
                        out.band(nx[par], ny[par], nx[n], ny[n], ra, rb, -sd, t0[n], t1[n], st.bark, wind(ny[par]), wind(ny[n]), fa, fb, ta, tEnd[n], 0.78f, 1f, arc[par])
                    }
                }
                out.rim = 0f
                // Leaves, glowing nodes, tendrils, buds and hanging shoots.
                var alt = 1f
                for (n in 0 until nx.size) {
                    val par = parent[n]
                    if (par < 0 || this.day[n] != day) continue
                    val dx = nx[n] - nx[par]
                    val dy = ny[n] - ny[par]
                    val a = kotlin.math.atan2(dy, dx)
                    val tLeaf0 = t1[n]
                    val tLeaf1 = min(1f, t1[n] + LEAF_TIME)
                    val height = (ny[n] - groundY) / (top - groundY)
                    if (bio.form == Form.MYCELIUM) {
                        myceliumNode(rnd, n, kids[n], a, height)
                        continue
                    }
                    // Jungle and deciduous: leaves along the stems too, not only at the tips.
                    if (bio.alongLeaves > 0f && !trunk[n] && kids[n] > 0 && height > 0.08f && depth(n) > 3 && rnd.chance(bio.alongLeaves) && !bareFor(rnd)) {
                        alt = -alt
                        val la = mixAngle(a + alt * rnd.range(0.6f, 1.1f), -PI.toFloat() / 2f, 0.3f)
                        if (drawn) {
                            val len = bio.leafScale * k * (if (li == DepthModel.NEAR) rnd.range(30f, 44f) else rnd.range(22f, 32f))
                            partAt(VegAtlas.LEAVES[rnd.int(0, VegAtlas.LEAVES.size)], nx[n], ny[n], la, len, rnd.chance(0.5f), tLeaf0, tLeaf1, autumnAmber(rnd))
                        } else {
                            val size = bio.leafScale * st.size * k * rnd.range(18f, 26f)
                            leaf(nx[n], ny[n], la, size, size * rnd.range(0.32f, 0.42f), tLeaf0, tLeaf1, curve = alt * 0.15f, outline = li >= DepthModel.MIDDLE, veins = false)
                        }
                    }
                    // Pine: needle tufts at the tips instead of leaves; snow on top in winter.
                    if (bio.form == Form.CONIFERS && !trunk[n] && kids[n] == 0 && height > 0.04f) {
                        needleTuft(nx[n], ny[n], a, st.size * k * rnd.range(9f, 15f), tLeaf0, tLeaf1)
                        if (p.season == Season.WINTER && rnd.chance(0.4f)) frost(nx[n], ny[n], t1[n])
                        continue
                    }
                    // A few glowing points along the stems; the drawn trunks bring their own detail.
                    if (r[n] >= 1.1f && li >= DepthModel.MIDDLE && rnd.chance(if (drawn) 0.05f else 0.3f)) {
                        out.disc(nx[n], ny[n], if (drawn) 0.9f * k else max(1.1f, r[n] * 0.45f), t1[n], t1[n], if (rnd.chance(0.4f)) AMBER_LIGHT else st.highlight, wind(ny[n]))
                    }
                    // Leaves only at the ends of the twigs: a small fan of two or three.
                    // Winter: rime on the upper side of the branches (SDD §6.4).
                    if (p.season == Season.WINTER && !trunk[n] && height > 0.1f && rnd.chance(0.05f)) frost(nx[n], ny[n] + r[n], t1[n])
                    if (height > 0.04f && !trunk[n] && kids[n] == 0) {
                        // Seasons (SDD §6.4): summer the most leaves, spring young ones, autumn fewer and some amber,
                        // winter mostly bare twigs with rime.
                        val count = if (rnd.chance(if (p.season == Season.SUMMER) 0.4f else 0.55f)) 1 else 2
                        for (q in 0 until count) {
                            alt = -alt
                            val off = if (count == 1) alt * rnd.range(0.1f, 0.35f) else alt * rnd.range(0.35f, 0.7f)
                            var la = a + off
                            // High up the leaves hang down, as on the arch of the original artwork.
                            val droop = ((height - 0.45f) / 0.55f).coerceIn(0f, 1f) * 0.55f
                            la = mixAngle(la, -PI.toFloat() / 2f, droop)
                            val big = (if (li >= DepthModel.MIDDLE) 1.2f else 1f) * bio.leafScale
                            val young = if (p.season == Season.SPRING) 0.85f else 1f
                            val size = young * big * st.size * k * rnd.range(22f, 32f) * (if (q == 0) 1f else 0.8f)
                            val seasonRoll = rnd.float()
                            val bare = when {
                                bio.evergreen -> false
                                // Deciduous forest: bare in winter, half bare in autumn (SDD §6.4).
                                bio.deciduous -> p.season == Season.WINTER || (p.season == Season.AUTUMN && seasonRoll < 0.4f)
                                else -> (p.season == Season.AUTUMN && seasonRoll < 0.3f) || (p.season == Season.WINTER && seasonRoll < 0.6f)
                            }
                            if (bare) {
                                if (p.season == Season.WINTER && q == 0) frost(nx[n], ny[n], t1[n])
                                continue
                            }
                            val autumnAmber = p.season == Season.AUTUMN && !bio.evergreen && seasonRoll > (if (bio.deciduous) 0.45f else 0.62f)
                            if (drawn) {
                                // Drawn leaves, now and then a fern frond or a bud, as in the original artwork.
                                val lr = rnd.float()
                                val len = bio.leafScale * young * k * (if (li == DepthModel.NEAR) rnd.range(36f, 52f) else rnd.range(26f, 38f)) * (if (q == 0) 1f else 0.85f)
                                when {
                                    lr < bio.fern -> partAt(VegAtlas.FERN, nx[n], ny[n], la, len * 1.5f, rnd.chance(0.5f), tLeaf0, tLeaf1)
                                    lr < 0.16f && day -> partAt(VegAtlas.BUD, nx[n], ny[n], la, len * 0.75f, rnd.chance(0.5f), tLeaf0, tLeaf1)
                                    else -> partAt(VegAtlas.LEAVES[rnd.int(0, VegAtlas.LEAVES.size)], nx[n], ny[n], la, len, rnd.chance(0.5f), tLeaf0, tLeaf1, autumnAmber)
                                }
                                continue
                            }
                            leaf(nx[n], ny[n], la, size, size * rnd.range(0.32f, 0.42f), tLeaf0, tLeaf1, curve = alt * rnd.range(-0.25f, 0.1f), outline = li >= DepthModel.MIDDLE, veins = li >= DepthModel.MIDDLE)
                        }
                    }
                    if (kids[n] == 0 && depth(n) > 6) {
                        when {
                            day && rnd.chance(0.2f) -> tendril(rnd, nx[n], ny[n], a, st.size * k * rnd.range(14f, 28f), t1[n], min(1f, t1[n] + 0.05f))
                            day && li >= DepthModel.MIDDLE && rnd.chance(if (p.season == Season.SPRING) 0.6f else 0.4f) -> bud(nx[n], ny[n], a, t1[n], amber = rnd.chance(0.55f))
                        }
                    }
                    // Curls along the stems, as in the original artwork.
                    if (day && r[n] < 1.6f && height > 0.1f && rnd.chance(0.05f)) {
                        tendril(rnd, nx[n], ny[n], a + (if (rnd.chance(0.5f)) 1.1f else -1.1f), st.size * k * rnd.range(8f, 16f), t1[n], min(1f, t1[n] + 0.04f))
                    }
                    if (day && li >= DepthModel.MIDDLE && height > 0.55f && r[n] < 1.5f && rnd.chance(p.amber.chance)) pendant(rnd, nx[n], ny[n], t1[n])
                }
            }

            /** A leaf along a stem is left out in the bare seasons, as the tip leaves are. */
            fun bareFor(rnd: Rng): Boolean = when {
                bio.evergreen -> false
                bio.deciduous -> p.season == Season.WINTER || (p.season == Season.AUTUMN && rnd.chance(0.4f))
                else -> p.season == Season.WINTER && rnd.chance(0.6f)
            }

            fun autumnAmber(rnd: Rng) = p.season == Season.AUTUMN && !bio.evergreen && rnd.chance(0.45f)

            /**
             * Mycelium (SDD §6.2): glowing knots where threads meet; at the tips a spore capsule on a thin stalk or
             * a small mushroom, some of them amber.
             */
            fun myceliumNode(rnd: Rng, n: Int, kidCount: Int, a: Float, height: Float) {
                val wt = wind(ny[n]) * 0.3f
                if (kidCount >= 2 && rnd.chance(0.5f)) {
                    out.disc(nx[n], ny[n], (if (li >= DepthModel.MIDDLE) 1.3f else 0.9f) * k, t1[n], t1[n], st.highlight * 0.85f, wt)
                }
                if (kidCount != 0 || depth(n) < 4) return
                // On the base net (born at 0) the tips are there from the start too: no birth after the base.
                fun after(d: Float) = if (t1[n] == 0f) 0f else min(1f, t1[n] + d)
                val r0 = rnd.float()
                when {
                    r0 < 0.4f -> {
                        // Spore capsule: a hair-thin stalk and a round head.
                        val len = st.size * k * rnd.range(6f, 14f)
                        val sa = mixAngle(a, PI.toFloat() / 2f, 0.7f)
                        val ex = nx[n] + cos(sa) * len
                        val ey = ny[n] + sin(sa) * len
                        if (!free(ex, ey, 3f * k)) return
                        out.emit = 1f
                        out.segment(nx[n], ny[n], ex, ey, 0.5f, 0.5f, t1[n], after(0.03f), st.stem, wt, wt)
                        out.emit = 0f
                        out.disc(ex, ey, st.size * k * rnd.range(1.4f, 2.4f), after(0.03f), after(0.05f), if (rnd.chance(0.35f) && li >= DepthModel.MIDDLE) AMBER_MID else st.highlight, wt)
                    }
                    r0 < 0.62f && height < 0.6f -> {
                        val ht = st.size * k * rnd.range(10f, 22f)
                        mushroom(rnd, nx[n], ny[n], ht, ht * rnd.range(0.8f, 1.2f), t1[n], after(0.06f))
                    }
                }
            }

            fun tendril(rnd: Rng, x0: Float, y0: Float, a0: Float, size: Float, ta: Float, tb: Float) {
                var x = x0
                var y = y0
                var a = a0
                val turn = (if (rnd.chance(0.5f)) 1f else -1f) * rnd.range(0.28f, 0.4f)
                val n = 16
                for (i in 0 until n) {
                    a += turn * (1f + i / 5f)
                    val l = size / n * (1.4f - i / 16f)
                    val x1 = x + cos(a) * l
                    val y1 = y + sin(a) * l
                    if (!free(x1, y1, 1f)) return
                    out.segment(x, y, x1, y1, 0.5f, 0.5f, ta + (tb - ta) * i / n, ta + (tb - ta) * (i + 1) / n, st.stem, wind(y), wind(y1))
                    x = x1
                    y = y1
                }
            }

            fun bud(x: Float, y: Float, a: Float, t: Float, amber: Boolean) {
                val r0 = 1.4f * k * st.size + 0.4f
                val bx = x + cos(a) * r0
                val by = y + sin(a) * r0
                if (!free(bx, by, r0 * 2f)) return
                out.disc(bx, by, r0, t, min(1f, t + 0.04f), if (amber) AMBER_LIGHT else st.highlight, wind(by))
            }

            fun pendant(rnd: Rng, x0: Float, y0: Float, t: Float) {
                var x = x0
                var y = y0
                val len = rnd.range(18f, 46f) * k * st.size
                val n = 8
                var a = -PI.toFloat() / 2f + rnd.range(-0.2f, 0.2f)
                val ta = t
                val tb = min(1f, t + 0.08f)
                for (i in 0 until n) {
                    a += rnd.range(-0.15f, 0.15f)
                    val x1 = x + cos(a) * len / n
                    val y1 = y + sin(a) * len / n
                    if (!free(x1, y1, 3f * k)) return
                    val tt0 = ta + (tb - ta) * i / n
                    val tt1 = ta + (tb - ta) * (i + 1) / n
                    out.segment(x, y, x1, y1, 0.5f, 0.5f, tt0, tt1, st.stem, wind(y), wind(y1))
                    if (i == 3 || i == 6) {
                        val sz = st.size * k * rnd.range(5f, 8f)
                        leaf(x1, y1, a + (if (i == 3) 0.9f else -0.9f), sz, sz * 0.4f, tt1, min(1f, tt1 + 0.03f), 0f, outline = false, veins = false)
                    }
                    x = x1
                    y = y1
                }
                // A hanging amber charm, sometimes with a spark under it.
                val cr = 1.3f * k * st.size + 0.4f
                if (!free(x, y - cr, cr + 1f)) return
                out.disc(x, y - cr, cr, tb, min(1f, tb + 0.03f), AMBER_MID, wind(y))
                if (rnd.chance(0.4f)) sparkle(x, y - 4f * cr, 2.2f * cr, tb, min(1f, tb + 0.03f), AMBER_LIGHT)
            }
        }

        // ------------------------------------------------------------------------------------------ biome shapes

        /** The forest floor of a back layer, in the biome's own shapes. */
        fun ground(rnd: Rng, hMin: Float, hMax: Float, gap: Float) {
            when (bio.form) {
                Form.CONIFERS -> {
                    var x = rnd.range(0f, gap) * w
                    while (x < 1.04f * w) {
                        youngPine(rnd, x, rnd.range(hMin, hMax) * k * 1.6f)
                        x += rnd.range(0.4f, 0.9f) * gap * w
                    }
                }
                Form.MYCELIUM -> {
                    var x = rnd.range(0f, gap) * w
                    while (x < 1.04f * w) {
                        val ht = rnd.range(hMin, hMax) * k * 0.45f
                        mushroom(rnd, x, groundY, ht, ht * rnd.range(0.9f, 1.5f), 0f, 0f)
                        x += rnd.range(0.35f, 0.8f) * gap * w
                    }
                }
                // Jungle: bigger, denser bushes.
                Form.LIANAS -> undergrowth(rnd, hMin * 1.3f, hMax * 1.4f, gap * 0.75f)
                else -> undergrowth(rnd, hMin, hMax, gap)
            }
        }

        /**
         * A pine bough from (x0, y0) to side [sd]: a drooping, lanceolate pad of needles whose tip turns up again,
         * with needle strokes on the front layers and snow on top in winter.
         */
        fun bough(x0: Float, y0: Float, sd: Float, len: Float, droop: Float, ta: Float, tb: Float) {
            if (len < 3f) return
            val a = if (sd > 0f) -droop else PI.toFloat() + droop
            val curve = sd * 0.3f
            val hw = len * 0.13f
            val front = li >= DepthModel.MIDDLE
            // The wood of the bough, then two or three needle clumps hanging along it, smaller towards the tip.
            out.rim = 0.5f
            var bx = x0
            var by = y0
            for (j in 1..4) {
                val ca = a + curve * j / 4f
                val ex = bx + cos(ca) * len / 4f
                val ey = by + sin(ca) * len / 4f
                if (!free(ex, ey, 1f)) break
                out.segment(bx, by, ex, ey, max(0.5f, (0.9f - 0.15f * j) * k * st.size), 0.5f, ta, tb, st.trunk, wind(by), wind(ey))
                bx = ex
                by = ey
            }
            out.rim = 0f
            val clumps = if (len > 30f * k) 3 else 2
            for (c in 0 until clumps) {
                val u0 = 0.12f + 0.3f * c
                val cl = len * (0.55f - 0.1f * c)
                val ca = a + curve * u0
                val cx0 = x0 + cos(a) * len * u0
                val cy0 = y0 + sin(a) * len * u0 - hw * 0.3f
                leaf(cx0, cy0, ca + sd * 0.1f, cl, hw * (1f - 0.15f * c), ta, tb, curve, outline = false, veins = false)
            }
            val m = (len / (3.2f * k)).toInt().coerceIn(3, 30)
            var x = x0
            var y = y0
            for (j in 1..m) {
                val u = j.toFloat() / m
                val ca = a + curve * u
                x += cos(ca) * len / m
                y += sin(ca) * len / m
                if (front && u < 0.95f) {
                    // Needles: short strokes on both sides, sloping towards the tip; longer and hanging underneath.
                    val nl = hw * (1.3f - 0.6f * u) * 1.4f
                    for (side in floatArrayOf(-1f, 1f)) {
                        val na = ca + side * (if (side * sd < 0f) 1.25f else 0.8f)
                        val ex = x + cos(na) * nl
                        val ey = y + sin(na) * nl
                        if (free(ex, ey)) out.line(x0, y0, x, y, ex, ey, 0.5f, ta, tb, st.leafEdge * 0.9f, wind(y))
                    }
                }
                if (p.season == Season.WINTER && j % 3 == 1 && u > 0.1f) frost(x, y + hw * 0.35f, ta)
            }
        }

        /** A small conifer on the forest floor: a thin trunk and four to seven tiers of pads, dark like the floor. */
        fun youngPine(rnd: Rng, x: Float, ht: Float) {
            if (!free(x, groundY + ht)) return
            out.rim = 0.5f
            out.segment(x, groundY, x, groundY + ht, max(0.5f, 0.05f * ht), 0.5f, 0f, 0f, st.trunk, 0f, wind(groundY + ht))
            out.rim = 0f
            val tiers = rnd.int(4, 8)
            for (i in 0 until tiers) {
                val rel = 0.15f + 0.85f * i / tiers
                val len = ht * 0.42f * (1f - rel).pow(0.8f) + 1.5f * k
                val y = groundY + ht * rel
                for (sd in floatArrayOf(-1f, 1f)) {
                    val a = if (sd > 0f) -0.35f else PI.toFloat() + 0.35f
                    leaf(x, y, a, len, len * 0.24f, 0f, 0f, sd * 0.4f, outline = true, veins = false)
                }
            }
        }

        /** Pine tips: a small fan of needles. */
        fun needleTuft(x: Float, y: Float, a: Float, len: Float, ta: Float, tb: Float) {
            for (i in -3..3) {
                val na = a + i * 0.22f
                val ex = x + cos(na) * len * (1f - 0.08f * abs(i))
                val ey = y + sin(na) * len * (1f - 0.08f * abs(i))
                if (!free(ex, ey)) continue
                out.rim = 0.8f
                out.line(x, y, x, y, ex, ey, 0.5f, ta, tb, if (i == 0) st.highlight * 0.9f else st.leafEdge, wind(y))
            }
            out.rim = 0f
        }

        /** A liana sagging from (x0, y0) to (x1, y1) by [sag], with big leaves hanging from it and now and then a curl. */
        fun rope(rnd: Rng, x0: Float, y0: Float, x1: Float, y1: Float, sag: Float, ta: Float, tb: Float) {
            val n = 26
            val r0 = (if (li == DepthModel.NEAR) 1.6f else if (li >= DepthModel.MIDDLE) 1.2f else 0.8f) * k
            var px = x0
            var py = y0
            for (i in 1..n) {
                val u = i.toFloat() / n
                val x = x0 + (x1 - x0) * u
                val y = y0 + (y1 - y0) * u - sag * 4f * u * (1f - u)
                val t0 = if (tb > ta) ta + (tb - ta) * (i - 1) / n else ta
                val t1 = if (tb > ta) ta + (tb - ta) * i / n else ta
                if (free(x, y, r0 + 1f) && free(px, py, r0 + 1f)) {
                    out.rim = 0.6f
                    out.segment(px, py, x, y, r0, r0, t0, t1, st.trunk, wind(py), wind(y))
                    out.rim = 0f
                    if (i % 3 == 0 && rnd.chance(0.75f)) hangLeaf(rnd, x, y, t1)
                    if (i % 7 == 3 && rnd.chance(0.3f)) curl(rnd, x, y, t1)
                }
                px = x
                py = y
            }
        }

        /** A vine hanging from the top edge, [len] long, swaying a little, leaves in pairs and a curl at its end. */
        fun hanging(rnd: Rng, x0: Float, len: Float, ta: Float, tb: Float) {
            val n = 16
            var x = x0
            var y = top + 2f
            var a = -PI.toFloat() / 2f + rnd.range(-0.15f, 0.15f)
            val r0 = (if (li >= DepthModel.MIDDLE) 0.9f else 0.6f) * k
            for (i in 1..n) {
                a += rnd.range(-0.1f, 0.1f)
                val x1 = x + cos(a) * len / n
                val y1 = y + sin(a) * len / n
                val t0 = if (tb > ta) ta + (tb - ta) * (i - 1) / n else ta
                val t1 = if (tb > ta) ta + (tb - ta) * i / n else ta
                if (!free(x1, y1, r0 + 1f)) return
                out.rim = 0.7f
                out.segment(x, y, x1, y1, r0, r0, t0, t1, st.stem, 1f, 1f)
                out.rim = 0f
                if (i % 3 == 0) hangLeaf(rnd, x1, y1, t1)
                x = x1
                y = y1
            }
            curl(rnd, x, y, if (tb > ta) tb else ta)
        }

        /** A big jungle leaf hanging from a rope or vine. */
        fun hangLeaf(rnd: Rng, x: Float, y: Float, t: Float) {
            val la = -PI.toFloat() / 2f + rnd.range(-0.9f, 0.9f)
            val t1 = if (t > 0f) min(1f, t + LEAF_TIME) else 0f
            if (li >= DepthModel.MIDDLE) {
                val len = bio.leafScale * k * (if (li == DepthModel.NEAR) rnd.range(30f, 44f) else rnd.range(22f, 32f))
                partAt(VegAtlas.LEAVES[rnd.int(0, VegAtlas.LEAVES.size)], x, y, la, len, rnd.chance(0.5f), t, t1)
            } else {
                val size = bio.leafScale * st.size * k * rnd.range(16f, 24f)
                leaf(x, y, la, size, size * 0.4f, t, t1, rnd.range(-0.2f, 0.2f), outline = false, veins = false)
            }
        }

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
         * Microbiology (SDD §6.2): mushrooms on the board. The near layer has two big ones beside the LEDs, the middle
         * layer a few groups; the base has most of them, the day lets a few more come up.
         */
        fun mushrooms(rnd: Rng, day: Boolean) {
            if (li < DepthModel.MIDDLE) return
            val near = li == DepthModel.NEAR
            fun times(): Pair<Float, Float> {
                if (!day) return 0f to 0f
                val t = base + (1f - base) * rnd.range(0.05f, 0.8f)
                return t to min(1f, t + 0.12f)
            }
            if (!day) {
                val spots = if (near) DepthModel.HERO_FEET else floatArrayOf(0.06f, 0.94f)
                for (u in spots) {
                    val x = nearestFoot(u * w)
                    val ht = (if (near) rnd.range(0.3f, 0.38f) else rnd.range(0.13f, 0.2f)) * (top - groundY)
                    mushroom(rnd, x, groundY, ht, ht * rnd.range(0.7f, 0.85f), 0f, 0f)
                    // A few small ones at its foot.
                    repeat(if (near) 3 else 2) {
                        val sx = x + rnd.range(-0.06f, 0.06f) * w
                        val sh = ht * rnd.range(0.12f, 0.28f)
                        mushroom(rnd, sx, groundY, sh, sh * rnd.range(0.8f, 1.3f), 0f, 0f)
                    }
                }
            } else {
                repeat(if (near) 2 else 3) {
                    val (ta, tb) = times()
                    val x = nearestFoot(rnd.range(0.02f, 0.98f) * w)
                    val ht = (if (near) rnd.range(0.05f, 0.1f) else rnd.range(0.04f, 0.08f)) * (top - groundY)
                    mushroom(rnd, x, groundY, ht, ht * rnd.range(0.8f, 1.2f), ta, tb)
                }
            }
        }

        /**
         * A mushroom of height [ht] and cap width [capW]: a slightly bent stalk with a light band, a domed cap with a
         * bright rim, gills underneath and glowing spots. The stalk grows first, then the cap unfolds from its middle.
         */
        fun mushroom(rnd: Rng, x0: Float, y0: Float, ht: Float, capW0: Float, ta: Float, tb: Float) {
            if (ht < 3f) return
            val grows = tb > ta
            val tm = if (grows) ta + (tb - ta) * 0.6f else ta
            val lean = rnd.range(-0.12f, 0.12f)
            val n = max(3, (ht / (4f * k)).toInt()).coerceAtMost(16)
            val r0 = max(0.6f, capW0 * 0.06f)
            val x = x0 + sin(1.4f) * lean * ht
            val y = y0 + ht
            // The cap: a dome over the top of the stalk, built from columns (a horizontal centre line whose half-width
            // is half the dome's height there). Near an LED it gets smaller until it fits; without a cap, no stalk.
            val m = 12
            val cx = FloatArray(m + 1)
            val cy = FloatArray(m + 1)
            val ca = FloatArray(m + 1)
            val wd = FloatArray(m + 1)
            val hRatio = rnd.range(0.42f, 0.56f)
            var capW = capW0
            var capH = 0f
            var baseY = 0f
            var fits = false
            while (!fits && capW >= 4f * r0) {
                capH = capW * hRatio
                baseY = y - capH * 0.15f
                fits = true
                for (i in 0..m) {
                    val u = 2f * i / m - 1f
                    // A round dome whose underside arches up a little towards the stalk.
                    val prof = max(0f, 1f - u * u).pow(0.6f)
                    val lift = capH * 0.14f * max(0f, 1f - u * u)
                    cx[i] = x - capW / 2f + capW * i / m
                    wd[i] = max(0.5f, (capH * prof - lift) / 2f)
                    cy[i] = baseY + lift + wd[i]
                    ca[i] = 0f
                    if (!free(cx[i], cy[i] + wd[i]) || !free(cx[i], baseY - 1f)) { fits = false; break }
                }
                if (!fits) capW *= 0.8f
            }
            if (!fits) return
            for (i in 1..n) {
                val u = i.toFloat() / n
                if (!free(x0 + sin(u * 1.4f) * lean * ht, y0 + ht * u, r0 + 1f)) return
            }
            var sx = x0
            var sy = y0
            for (i in 1..n) {
                val u = i.toFloat() / n
                val x1 = x0 + sin(u * 1.4f) * lean * ht
                val y1 = y0 + ht * u
                val ra = r0 * (1.25f - 0.35f * (i - 1f) / n)
                val rb = r0 * (1.25f - 0.35f * u)
                val t0 = if (grows) ta + (tm - ta) * (i - 1) / n else ta
                val t1 = if (grows) ta + (tm - ta) * u else ta
                out.rim = 0.4f
                out.segment(sx, sy, x1, y1, ra, rb, t0, t1, st.trunk, wind(sy) * 0.2f, wind(y1) * 0.2f)
                if (ra >= 1.4f) {
                    out.rim = 1f
                    out.band(sx, sy, x1, y1, ra, rb, if (lean > 0f) 1f else -1f, t0, t1, st.highlight * 0.8f, wind(sy) * 0.2f, wind(y1) * 0.2f, 1f, 1f, 0f, 0f, 0.25f, 0.55f)
                }
                out.rim = 0f
                sx = x1
                sy = y1
            }
            val wt = wind(y) * 0.2f
            val c0 = if (grows) tm else ta
            out.rim = 1f
            out.strip(x, y, cx, cy, ca, wd, 0f, c0, tb, st.leafEdge, wt)
            out.rim = 0.2f
            out.strip(x, y, cx, cy, ca, wd, max(1f, 0.08f * capH), c0, tb, st.leafFill, wt)
            out.rim = 0.5f
            // Gills: lines from the stalk out to the rim, under the cap.
            val gills = max(3, (capW / (3f * k)).toInt()).coerceAtMost(14)
            for (g in 0..gills) {
                val gx = x - capW * 0.46f + capW * 0.92f * g / gills
                out.line(x, y, x, baseY - 0.5f, gx, baseY + 0.5f, 0.5f, c0, tb, st.vein, wt)
            }
            out.rim = 0f
            // Spots on the cap, glowing; amber now and then.
            val spots = (capW / (9f * k)).toInt().coerceIn(1, 6)
            repeat(spots) {
                val u = rnd.range(-0.65f, 0.65f)
                val i = ((u + 1f) / 2f * m).toInt().coerceIn(0, m)
                val sx = cx[i]
                val sy = cy[i] + wd[i] * rnd.range(0.0f, 0.6f)
                out.disc(sx, sy, max(0.7f, capW * rnd.range(0.018f, 0.032f)), if (grows) tb else ta, if (grows) min(1f, tb + 0.02f) else ta, if (rnd.chance(0.3f) && li >= DepthModel.MIDDLE) AMBER_MID else st.highlight, wt)
            }
        }

        // ------------------------------------------------------------------------------------------ other plants

        /** Screen y of the board at depth [sl], and the size of things there relative to this layer. */
        fun boardY(sl: Float) = vpy * (1f - sl)

        /**
         * Ground cover running forward from this layer's ground over the far board, down to depth [sFront]: small
         * bushes and leaf tufts that grow larger towards the viewer (perspective) and thin out, most of all in the
         * middle, so the board and its components stay open.
         */
        fun groundCover(rnd: Rng, n: Int, sFront: Float) {
            repeat(n) {
                val f = rnd.float().pow(1.6f)
                val sl = s + (sFront - s) * f
                val y = boardY(sl)
                val x = rnd.float() * w
                val centre = 1f - 2f * min(x / w, 1f - x / w)
                val keep = rnd.float() > f * (0.35f + 0.65f * centre)
                val ht = rnd.range(14f, 34f) * k * (sl / s).coerceAtMost(1.8f)
                if (keep && free(x, y + 0.6f * ht)) bush(rnd, x, ht, y)
            }
        }

        /**
         * Where a bus of the PCB ends, the far vegetation reaches out to it: a creeping vine runs from the forest
         * floor forward to the end of the traces, glowing like copper where it meets them, with a tuft at the end.
         */
        fun traceFeed(rnd: Rng, bx: Float, se: Float) {
            if (se <= s) return
            val ex = vpx + (bx - vpx) * se
            val ey = boardY(se)
            val persp = (se / s).coerceAtMost(1.8f)
            val sx = ex + rnd.range(-0.04f, 0.04f) * w
            val sy = groundY + rnd.range(0f, 0.01f) * h
            val n = 10
            var px = sx
            var py = sy
            for (i in 1..n) {
                val t = i.toFloat() / n
                val x = sx + (ex - sx) * t + sin(PI.toFloat() * t * rnd.range(1.5f, 2.5f)) * 4f * k
                val y = sy + (ey - sy) * t
                if (!free(x, y, 2f * k)) return
                val r0 = (0.5f + 0.6f * t) * k * persp * 0.85f
                out.rim = 0.7f
                out.segment(px, py, x, y, r0, r0, 0f, 0f, if (t > 0.4f) st.highlight else st.stem, 0f, 0f)
                if (i % 3 == 1) {
                    val sz = rnd.range(6f, 10f) * k * persp
                    leaf(x, y, PI.toFloat() / 2f + rnd.range(-1.1f, 1.1f), sz, sz * 0.4f, 0f, 0f, 0f, outline = true, veins = false)
                }
                px = x
                py = y
            }
            out.rim = 0f
            out.disc(ex, ey, 1.2f * k * persp, 0f, 0f, st.highlight, 0f)
            bush(rnd, px + rnd.range(-6f, 6f) * k, rnd.range(16f, 26f) * k * persp, py)
        }

        /** Bushes along the layer's ground, [hMin] … [hMax] (× k) high, about [gap] of the width apart. */
        fun undergrowth(rnd: Rng, hMin: Float, hMax: Float, gap: Float) {
            var x = rnd.range(0f, gap) * w
            while (x < 1.04f * w) {
                val ht = rnd.range(hMin, hMax) * k
                if (free(x, groundY + 0.6f * ht)) bush(rnd, x, ht)
                x += rnd.range(0.45f, 1.1f) * gap * w
            }
        }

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
                    leaf(bx, by, la, sz, sz * 0.4f, 0f, 0f, curve = rnd.range(-0.3f, 0.3f), outline = true, veins = false)
                }
            }
        }

        /** Low shrubs along the horizon: the far tree line, part of the permanent base. */
        fun horizonShrubs(rnd: Rng) {
            var x = rnd.range(0f, 0.05f) * w
            while (x < w) {
                val ht = rnd.range(8f, 22f) * k
                if (free(x, groundY + ht)) shrubAt(rnd, x, ht, 0f, 0f, flowers = false)
                x += rnd.range(0.05f, 0.2f) * w
            }
        }

        fun shrub(rnd: Rng, u: Float, ta: Float, tb: Float) {
            val x = nearestFoot((u + rnd.range(-0.03f, 0.03f)) * w)
            shrubAt(rnd, x, rnd.range(42f, 60f) * k * st.size / 0.72f, ta, tb, flowers = true)
        }

        /** Rhododendron: a few woody branches with rosettes of long leaves and sometimes a flower truss. */
        fun shrubAt(rnd: Rng, x0: Float, height: Float, ta: Float, tb: Float, flowers: Boolean) {
            fun branch(x: Float, y: Float, a: Float, len: Float, r0: Float, level: Int, t0: Float, t1: Float) {
                val x1 = x + cos(a) * len
                val y1 = y + sin(a) * len
                if (!free(x1, y1, 2f * k)) return
                val tm = t0 + (t1 - t0) * 0.45f
                out.segment(x, y, x1, y1, r0, max(0.5f, r0 * 0.6f), t0, tm, st.trunk, wind(y), wind(y1))
                if (level < 2) {
                    val n = if (level == 0) rnd.int(2, 4) else 2
                    for (i in 0 until n) {
                        val da = (i - (n - 1) / 2f) * rnd.range(0.45f, 0.75f) + rnd.range(-0.15f, 0.15f)
                        branch(x1, y1, a + da, len * rnd.range(0.55f, 0.75f), max(0.5f, r0 * 0.6f), level + 1, tm, t1)
                    }
                } else {
                    val leaves = rnd.int(6, 9)
                    for (i in 0 until leaves) {
                        val la = PI.toFloat() / 2f + (i - (leaves - 1) / 2f) / ((leaves - 1) / 2f) * rnd.range(1.5f, 1.9f)
                        val sz = height * rnd.range(0.2f, 0.27f)
                        leaf(x1, y1, mixAngle(la, -PI.toFloat() / 2f, 0.12f), sz, sz * 0.27f, tm, min(1f, t1), curve = rnd.range(-0.2f, 0.2f), outline = li >= DepthModel.MIDDLE, veins = false)
                    }
                    if (flowers && rnd.chance(0.55f)) {
                        val n = rnd.int(4, 7)
                        for (i in 0 until n) {
                            val fa = rnd.range(0f, 2f * PI.toFloat())
                            val fr = rnd.range(1.5f, 3.5f) * k * st.size
                            val fx = x1 + cos(fa) * fr
                            val fy = y1 + 2.5f * k * st.size + sin(fa) * fr
                            if (free(fx, fy, 2f * k)) out.disc(fx, fy, 1.3f * k * st.size + 0.4f, t1, min(1f, t1 + 0.04f), st.highlight, wind(fy))
                        }
                    }
                }
            }
            val r0 = if (flowers) max(0.8f, 1.4f * k * st.size) else 0.6f
            branch(x0, groundY, PI.toFloat() / 2f + rnd.range(-0.15f, 0.15f), height * 0.38f, r0, 0, ta, tb)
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

        fun grassRow(rnd: Rng, tufts: Int, ta: Float, tb: Float) {
            repeat(tufts) {
                // Near layers keep the middle free for the components; far grass may stand anywhere.
                val u = if (li < DepthModel.MIDDLE) rnd.float() else if (rnd.chance(0.5f)) rnd.range(0f, 0.32f) else rnd.range(0.68f, 1f)
                val x = u * w
                val blades = rnd.int(4, 9)
                val t0 = ta + (tb - ta) * rnd.float() * 0.7f
                val t1 = if (tb > ta) min(tb, t0 + 0.12f) else ta
                for (b in 0 until blades) {
                    val bx = x + rnd.range(-3f, 3f) * k * st.size
                    val ht = rnd.range(7f, 22f) * k * st.size
                    val a = PI.toFloat() / 2f + rnd.range(-0.45f, 0.45f)
                    val bend = rnd.range(-0.5f, 0.5f)
                    var px = bx
                    var py = groundY
                    val n = 4
                    for (i in 0 until n) {
                        val aa = a + bend * (i + 1f) / n
                        val nx1 = px + cos(aa) * ht / n
                        val ny1 = py + sin(aa) * ht / n
                        if (!free(nx1, ny1, 1f)) break
                        val r0 = max(0.5f, 1.0f * k * st.size * (1f - i.toFloat() / n))
                        val r1 = max(0.5f, 1.0f * k * st.size * (1f - (i + 1f) / n))
                        out.rim = 1f
                        out.segment(px, py, nx1, ny1, r0, r1, t0 + (t1 - t0) * i / n, t0 + (t1 - t0) * (i + 1) / n, st.leafEdge, wind(py), wind(ny1))
                        out.rim = 0f
                        px = nx1
                        py = ny1
                    }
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

        /** A young plant: a curved stem with pairs of leaves and a bud, for the open middle behind the components. */
        fun sprout(rnd: Rng, u: Float, ta: Float, tb: Float) {
            val x0 = nearestFoot(u * w)
            val ht = rnd.range(0.04f, 0.09f) * h
            val n = 8
            var x = x0
            var y = groundY
            var a = PI.toFloat() / 2f + rnd.range(-0.2f, 0.2f)
            val bend = rnd.range(-0.5f, 0.5f)
            for (i in 0 until n) {
                a += bend / n
                val x1 = x + cos(a) * ht / n
                val y1 = y + sin(a) * ht / n
                if (!free(x1, y1, 4f * k)) return
                val tt0 = ta + (tb - ta) * i / n
                val tt1 = ta + (tb - ta) * (i + 1) / n
                out.rim = 0.7f
                out.segment(x, y, x1, y1, max(0.5f, 0.9f * k * (1f - i.toFloat() / n)), 0.5f, tt0, tt1, st.stem, wind(y), wind(y1))
                out.rim = 0f
                if (i % 3 == 2) {
                    val sz = st.size * k * rnd.range(9f, 15f) * (1f - 0.4f * i / n)
                    leaf(x1, y1, a + 1f, sz, sz * 0.38f, tt1, min(1f, tt1 + 0.04f), 0.2f, outline = true, veins = true)
                    leaf(x1, y1, a - 1f, sz, sz * 0.38f, tt1, min(1f, tt1 + 0.04f), -0.2f, outline = true, veins = true)
                }
                x = x1
                y = y1
            }
            val br = 1.3f * k * st.size + 0.4f
            if (free(x, y + br, br + 1f)) out.disc(x, y + br, br, tb, min(1f, tb + 0.03f), if (rnd.chance(0.5f)) AMBER_LIGHT else st.highlight, wind(y))
        }

        fun seedling(rnd: Rng, u: Float, ta: Float, tb: Float) {
            val x = nearestFoot(u * w)
            val ht = rnd.range(12f, 20f) * k
            val a = PI.toFloat() / 2f + rnd.range(-0.15f, 0.15f)
            val x1 = x + cos(a) * ht
            val y1 = groundY + sin(a) * ht
            if (!free(x1, y1, 6f * k)) return
            out.segment(x, groundY, x1, y1, 0.8f * k, 0.5f, ta, ta + (tb - ta) * 0.6f, st.stem, 0f, wind(y1))
            val tm = ta + (tb - ta) * 0.6f
            leaf(x1, y1, a + 0.95f, 7f * k, 2.8f * k, tm, tb, 0.2f, outline = true, veins = false)
            leaf(x1, y1, a - 0.95f, 7f * k, 2.8f * k, tm, tb, -0.2f, outline = true, veins = false)
        }

        // ------------------------------------------------------------------------------------------ leaf

        /**
         * A leaf from (x, y) at angle [a]: ovate with a pointed tip, or lobed for fern pinnae. Outline, a dithered
         * fill (the dotted look of the original), a midrib and side veins. Skipped entirely if any part would touch
         * a free zone.
         */
        /** Gain of the drawn parts: the near layer at full strength, the middle layer dimmer, further away. */
        val texGain = if (li == DepthModel.NEAR) 1f else 0.62f

        /** Winter rime (SDD §6.4): a small bright point, lit like the rest, on the upper side of a twig. */
        fun frost(x: Float, y: Float, t: Float) {
            val r = 0.8f * k * st.size + 0.3f
            if (!free(x, y + r, r + 1f)) return
            out.disc(x, y + r, r, t, min(1f, t + 0.03f), st.highlight, wind(y), glow = false)
        }

        /** A drawn part from (x, y) at angle [a], [len] long from base to tip; skipped if it would touch a free zone. */
        fun partAt(s: VegAtlas.Sprite, x: Float, y: Float, a: Float, len: Float, mirror: Boolean, ta: Float, tb: Float, amber: Boolean = false) {
            val c = Mesh.spriteCorners(s, x, y, a, len, mirror)
            for (i in 0 until 4) if (!free(c[2 * i], c[2 * i + 1])) return
            if (!free(x + cos(a) * len * 0.5f, y + sin(a) * len * 0.5f)) return
            out.rim = 0.5f
            out.sprite(s, x, y, a, len, mirror, ta, tb, if (amber) -texGain else texGain, wind(y))
            out.rim = 0f
        }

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

        private fun vert(
            ax: Float, ay: Float, tx: Float, ty: Float, ox: Float, oy: Float, t0: Float, t1: Float, i: Float, wind: Float,
            thick: Float = 1f, tEnd: Float = 0f, lu: Float = 0f, lv: Float = 0f, lh: Float = 0f, su: Float = 0f, sv: Float = 0f,
        ): Int {
            v.add(ax); v.add(ay); v.add(tx); v.add(ty); v.add(ox); v.add(oy); v.add(t0); v.add(t1); v.add(i); v.add(wind)
            v.add(thick); v.add(tEnd); v.add(rim); v.add(lu); v.add(lv); v.add(lh)
            // Texture: uv inside the region (v down, wrapped with fract in the shader) and the region in the atlas.
            // A tile runs upwards from its bottom row along the stem: v = −u / tileLen.
            val sp = spriteOf
            val t = tile
            when {
                sp != null -> { v.add(su); v.add(sv); region(sp.x, sp.y, sp.w, sp.h) }
                t != null -> { v.add(0.5f + 0.5f * lv); v.add(-lu / tileLen); region(t.x, t.y, t.w, t.h) }
                else -> { v.add(0f); v.add(0f); v.add(0f); v.add(0f); v.add(0f); v.add(0f) }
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
         * A drawn part that unfolds from its base: base at (x, y), its base → tip axis at angle [a] and [len] long,
         * optionally mirrored over that axis.
         */
        fun sprite(s: VegAtlas.Sprite, x: Float, y: Float, a: Float, len: Float, mirror: Boolean, t0: Float, t1: Float, inten: Float, wind: Float) {
            val dx = s.tx - s.bx
            val dy = -(s.ty - s.by)
            val sl = hypot(dx, dy)
            if (sl < 1e-3f || len < 1f) return
            val c = spriteCorners(s, x, y, a, len, mirror)
            spriteOf = s
            reserve(4)
            val ids = IntArray(4)
            for (k in 0 until 4) {
                val px = if (k == 1 || k == 2) s.w.toFloat() else 0f
                val py = if (k >= 2) s.h.toFloat() else 0f
                ids[k] = vert(x, y, c[2 * k], c[2 * k + 1], 0f, 0f, t0, t1, inten, wind, lu = 0f, lv = 0f, lh = 0f, su = px / s.w, sv = min(py / s.h, 0.999f))
            }
            spriteOf = null
            tri(ids[0], ids[1], ids[2]); tri(ids[0], ids[2], ids[3])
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
            val n = 8
            reserve(n + 1)
            val c = vert(x, y, x, y, 0f, 0f, t0, t1, inten, wind, lu = 0f, lv = 0f, lh = r)
            val first = count
            for (i in 0 until n) {
                val a = 2f * PI.toFloat() * i / n + PI.toFloat() / 8f
                vert(x, y, x + cos(a) * r, y + sin(a) * r, 0f, 0f, t0, t1, inten, wind, lu = cos(a) * r, lv = sin(a), lh = r)
            }
            for (i in 0 until n) tri(c, first + i, first + (i + 1) % n)
            emit = was
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Uniform grid of node indices for nearest-node queries. */
    private class NodeGrid(val cell: Float) {
        private val cells = HashMap<Long, IntList>()
        private fun key(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)
        fun put(id: Int, x: Float, y: Float) {
            cells.getOrPut(key(floor(x / cell).toInt(), floor(y / cell).toInt())) { IntList() }.add(id)
        }

        /** Nearest node within [radius] (≤ cell), or −1. */
        fun nearest(x: Float, y: Float, radius: Float, nx: FloatList, ny: FloatList): Int {
            val cx = floor(x / cell).toInt()
            val cy = floor(y / cell).toInt()
            var best = -1
            var bd = radius * radius
            for (gy in cy - 1..cy + 1) for (gx in cx - 1..cx + 1) {
                val list = cells[key(gx, gy)] ?: continue
                for (q in 0 until list.size) {
                    val id = list[q]
                    val dx = nx[id] - x
                    val dy = ny[id] - y
                    val d = dx * dx + dy * dy
                    if (d < bd) { bd = d; best = id }
                }
            }
            return best
        }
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
        /** Size [n], all zero. */
        fun clearTo(n: Int) {
            if (a.size < n) a = FloatArray(max(n, a.size * 2))
            java.util.Arrays.fill(a, 0, n, 0f)
            size = n
        }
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
