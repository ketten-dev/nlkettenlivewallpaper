package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.math.abs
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

    companion object {
        const val FLOATS_PER_VERTEX = 13
        const val SEED = 0x4B455454454EL

        /** Largest |Δx| and |Δy| of the depth model as fractions of the art size (SDD §5.2). */
        const val MAX_DX = 0.08f
        const val MAX_DY = 0.03f

        /** Margin around the HUD block in art px (SDD §5.3), plus the wind of phase 5 (SDD §6.3). */
        const val ZONE_MARGIN = 2f
        const val WIND_BASE = 2f
        val WIND_FACTOR = floatArrayOf(0.4f, 0.5f, 0.6f, 1.1f, 1.6f)

        /** Status bar: at least 48 dp; 0.055h is 48 dp on common phones. The cutout follows via PlatformBridge. */
        const val TOP_MARGIN = 0.055f

        private const val MAX_NODES = 3500
        private const val LEAF_TIME = 0.03f
        private const val MAX_CHUNK = 65000

        /** Amber accents: negative intensities (see shaders/veg.frag), amber ramp 1/3, 2/3. */
        private const val AMBER_MID = -0.67f
        private const val AMBER_LIGHT = -1f

        /** A fully grown vine may get this much thicker than the base style's maxR. */
        private const val FULL_R = 2f

        // Back to front. The three background layers darken with depth, so the light front stands out (original
        // artwork); the deepest stays below tint 1 (I < 0.2) and may grow behind the HUD (REQ-06).
        private val STYLES = arrayOf(
            // 0 deepest: a dark lattice over the whole background
            Style(stem = 0.17f, trunk = 0.16f, bark = 0.19f, highlight = 0.19f, leafFill = 0.12f, leafEdge = 0.18f, vein = 0.15f,
                size = 0.45f, step = 3f, tipR = 0.5f, maxR = 1.2f, influence = 60f, baseAttractors = 160, dayAttractors = 360,
                baseHeight = 0.5f, branch = 0.14f, leafChance = 0.3f),
            // 1 deep
            Style(stem = 0.26f, trunk = 0.24f, bark = 0.3f, highlight = 0.32f, leafFill = 0.18f, leafEdge = 0.27f, vein = 0.24f,
                size = 0.5f, step = 3f, tipR = 0.5f, maxR = 1.4f, influence = 65f, baseAttractors = 150, dayAttractors = 340,
                baseHeight = 0.42f, branch = 0.13f, leafChance = 0.3f),
            // 2 far: vines at the sides, shrubs and grass on the horizon
            Style(stem = 0.33f, trunk = 0.31f, bark = 0.4f, highlight = 0.44f, leafFill = 0.24f, leafEdge = 0.35f, vein = 0.32f,
                size = 0.6f, step = 3f, tipR = 0.5f, maxR = 1.6f, influence = 70f, baseAttractors = 150, dayAttractors = 320,
                baseHeight = 0.35f, branch = 0.12f, leafChance = 0.28f),
            // 3 middle: airy, lit
            Style(stem = 0.55f, trunk = 0.46f, bark = 0.75f, highlight = 0.9f, leafFill = 0.38f, leafEdge = 0.62f, vein = 0.55f,
                size = 0.85f, step = 4f, tipR = 0.5f, maxR = 3.4f, influence = 90f, baseAttractors = 40, dayAttractors = 200,
                baseHeight = 0.2f, branch = 0.08f, leafChance = 0.15f),
            // 4 near: two heavy trunks with a neon core and few leaves, high contrast
            Style(stem = 0.92f, trunk = 0.82f, bark = 1f, highlight = 1f, leafFill = 0.55f, leafEdge = 0.96f, vein = 0.8f,
                size = 1.25f, step = 5f, tipR = 0.6f, maxR = 6.5f, influence = 110f, baseAttractors = 14, dayAttractors = 110,
                baseHeight = 0.08f, branch = 0.06f, leafChance = 0.12f),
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
        val base = GrowthClock.LAYER_BASE[li]
        val out = Mesh()

        // Free zones (SDD §5.3), widened by the largest displacement of this layer and the wind, so no tilt,
        // swipe or gust can ever bring a plant into them (REQ-06).
        val windReserve = ceil(WIND_BASE * WIND_FACTOR[li])
        val mx = ceil((1f - s) * (MAX_DX * w + 1f)) + windReserve + ZONE_MARGIN
        val my = ceil((1f - s) * (MAX_DY * h + 1f)) + windReserve + ZONE_MARGIN
        val block = HudLayout.blockBounds(p.hud, p.artW, p.artH)
        val zx0 = block[0] - mx
        val zy0 = block[1] - my
        val zx1 = block[2] + mx
        val zy1 = block[3] + my
        val top = h * (1f - TOP_MARGIN) - my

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
            // The deepest layer is dark enough (below tint 1) to grow behind the HUD; the others keep it free.
            return li == 0 || !(x + r > zx0 && x - r < zx1 && y + r > zy0 && y - r < zy1)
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
                2 -> { horizonShrubs(baseRnd); grassRow(baseRnd, 4, 0f, 0f) }
                3 -> grassRow(baseRnd, 4, 0f, 0f)
                4 -> grassRow(baseRnd, 2, 0f, 0f)
            }
            vines.roots(baseRnd)
            vines.growBase()
            // The day's growth (day seed) is computed now, so the base stems know how thick they will get; the base
            // is written first and its shape does not depend on it (REQ-07).
            vines.growDay(dayRnd)
            vines.emit(day = false)
            val baseVertices = out.total

            when (li) {
                2 -> grassRow(dayRnd, 3, base, base + 0.4f * (1f - base))
                3 -> {
                    for (q in 0 until 3) sprout(dayRnd, 0.36f + 0.14f * q + dayRnd.range(-0.04f, 0.04f), base + 0.05f * q, 0.6f + 0.1f * q)
                    sparkles(dayRnd, 8, base, 0.95f)
                    // Open ground as in the original artwork: one fern per side, young plants in the middle.
                    fern(dayRnd, 0.22f, 2, base + 0.05f, 0.7f)
                    fern(dayRnd, 0.78f, 2, base + 0.1f, 0.75f)
                    grassRow(dayRnd, 3, base, 0.5f)
                }
                4 -> {
                    // In the corners, arching inwards over the LEDs, which stay visible.
                    fern(dayRnd, 0.025f, 3, base, 0.62f, lean = -1f)
                    fern(dayRnd, 0.975f, 3, base + 0.05f, 0.7f, lean = -1f)
                    grassRow(dayRnd, 4, base, 0.45f)
                    seedling(dayRnd, 0.5f + dayRnd.range(-0.08f, 0.08f), 0.1f, 0.45f)
                    sparkles(dayRnd, 12, base, 0.95f)
                }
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

            /** Feet of the vines: towards the sides for the near layers, spread for the far one. */
            init {
                val targets = when (li) {
                    0 -> floatArrayOf(0.04f, 0.18f, 0.32f, 0.44f, 0.56f, 0.68f, 0.82f, 0.96f)
                    1 -> floatArrayOf(0.03f, 0.12f, 0.22f, 0.32f, 0.68f, 0.78f, 0.88f, 0.97f)
                    2 -> floatArrayOf(0.03f, 0.1f, 0.18f, 0.28f, 0.72f, 0.82f, 0.9f, 0.97f)
                    3 -> floatArrayOf(0.035f, 0.2f, 0.8f, 0.965f)
                    // Outside the LEDs, as in the original artwork.
                    else -> floatArrayOf(0.15f, 0.85f)
                }
                val used = HashSet<Float>()
                for (u in targets) {
                    val fx = nearestFoot(u * w)
                    if (!used.add(fx)) continue
                    add(fx, groundY, -1, 0, isDay = false, isTrunk = true)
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
                    val y = groundY + 6f * k + rnd.float() * (top - groundY - 6f * k) * maxV
                    if (!free(x, y, 4f * k)) continue
                    if (rnd.float() > density(x, y)) continue
                    a.add(x); a.add(y)
                }
                return a
            }

            fun growBase() {
                val a = attractors(baseRnd, st.baseAttractors, st.baseHeight)
                baseIters = colonize(a, baseRnd, isDay = false, maxIter = 140)
                smooth(isDay = false)
                widths(isDay = false)
                times(isDay = false)
            }

            fun growDay(rnd: Rng) {
                val a = attractors(rnd, st.dayAttractors, 1f)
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
                val cap = max(FULL_R * st.maxR * k, 0.5f)
                for (n in nx.size - 1 downTo 0) {
                    val rr = if (acc[n] == 0f) tip else acc[n].pow(1f / 2.2f)
                    // Root flare: a trunk widens where it meets the board, as in the original artwork.
                    val flare = 1f + 0.7f * exp(-(ny[n] - groundY) / (0.035f * h))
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
                        dy += 0.18f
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
                }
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
                if (li < DepthModel.MIDDLE) return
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
                    out.segment(x, y, x1, y1, ra, rb, 0f, 0f, if (level == 0) st.bark else st.stem, 0f, 0f)
                    // Energy in the roots: green and amber points, as in the original artwork.
                    if (rnd.chance(0.14f)) out.disc(x1, y1, 0.9f * k, 0f, 0f, if (rnd.chance(0.5f)) AMBER_MID else st.highlight, 0f)
                    if (level < 2 && i > 0 && rnd.chance(0.2f)) root(rnd, x1, y1, a + rnd.range(-0.8f, 0.8f), len * 0.45f, rb, level + 1)
                    x = x1
                    y = y1
                }
            }

            fun emit(day: Boolean) {
                val rnd = if (day) Rng(seed * 13 + p.dayKey * 97L + li * 5L + 3) else Rng(seed * 11 + li * 5L + 2)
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
                    val inten = if (thick) st.trunk else st.stem
                    out.rim = if (thick) 0.35f else 0.7f
                    out.segment(nx[par], ny[par], nx[n], ny[n], ra, rb, t0[n], t1[n], inten, wind(ny[par]), wind(ny[n]), fa, fb, ta, tEnd[n])
                    if (thick) {
                        out.rim = 1f
                        out.band(nx[par], ny[par], nx[n], ny[n], ra, rb, side[n].toFloat(), t0[n], t1[n], st.bark, wind(ny[par]), wind(ny[n]), fa, fb, ta, tEnd[n])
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
                    if (r[n] >= 1.1f && li >= DepthModel.MIDDLE && rnd.chance(0.3f)) {
                        out.disc(nx[n], ny[n], max(1.1f, r[n] * 0.45f), t1[n], t1[n], if (rnd.chance(0.22f)) AMBER_LIGHT else st.highlight, wind(ny[n]))
                    }
                    if (height > 0.04f && rnd.chance(st.leafChance)) {
                        alt = -alt
                        val spread = rnd.range(0.75f, 1.25f)
                        var la = a + alt * spread
                        // High up the leaves hang down, as on the arch of the original artwork.
                        val droop = ((height - 0.45f) / 0.55f).coerceIn(0f, 1f) * 0.55f
                        la = mixAngle(la, -PI.toFloat() / 2f, droop)
                        val size = st.size * k * rnd.range(15f, 28f) * (0.55f + 0.45f * min(1f, r[n] / max(0.6f, st.maxR * k * 0.5f)))
                        leaf(nx[n], ny[n], la, size, size * rnd.range(0.32f, 0.42f), tLeaf0, tLeaf1, curve = alt * rnd.range(-0.25f, 0.1f), outline = li >= DepthModel.MIDDLE, veins = li >= DepthModel.MIDDLE)
                    }
                    if (children[n] == 0 && depth(n) > 6) {
                        when {
                            day && rnd.chance(0.75f) -> tendril(rnd, nx[n], ny[n], a, st.size * k * rnd.range(10f, 20f), t1[n], min(1f, t1[n] + 0.05f))
                            day && li >= DepthModel.MIDDLE && rnd.chance(0.4f) -> bud(nx[n], ny[n], a, t1[n], amber = rnd.chance(0.35f))
                        }
                    }
                    // Curls along the stems, as in the original artwork.
                    if (day && r[n] < 1.6f && height > 0.1f && rnd.chance(0.05f)) {
                        tendril(rnd, nx[n], ny[n], a + (if (rnd.chance(0.5f)) 1.1f else -1.1f), st.size * k * rnd.range(8f, 16f), t1[n], min(1f, t1[n] + 0.04f))
                    }
                    if (day && li >= DepthModel.MIDDLE && height > 0.7f && r[n] < 1.5f && rnd.chance(0.1f)) pendant(rnd, nx[n], ny[n], t1[n])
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

        // ------------------------------------------------------------------------------------------ other plants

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
            out.line(x, y, x - r, y, x + r, y, 0.5f, ta, tb, inten, wind(y))
            out.line(x, y, x, y - r, x, y + r, 0.5f, ta, tb, inten, wind(y))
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
                sparkle(x, y, rnd.range(1.5f, 3f) * k * st.size, t, min(1f, t + 0.03f), if (rnd.chance(0.45f)) AMBER_LIGHT else st.highlight)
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
                var ww = hw * sin(PI.toFloat() * u.pow(0.72f)).coerceAtLeast(0f)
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
            thick: Float = 1f, tEnd: Float = 0f,
        ): Int {
            v.add(ax); v.add(ay); v.add(tx); v.add(ty); v.add(ox); v.add(oy); v.add(t0); v.add(t1); v.add(i); v.add(wind)
            v.add(thick); v.add(tEnd); v.add(rim)
            total++
            return count++
        }

        private fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }

        /**
         * A stem piece that grows from its start: half-widths [ra] → [rb], square caps for closed joints. The caps and
         * widths are offsets, so they scale when the stem thickens by [fa] / [fb] until [ea] / [eb].
         */
        fun segment(
            x0: Float, y0: Float, x1: Float, y1: Float, ra: Float, rb: Float, t0: Float, t1: Float, inten: Float, w0: Float, w1: Float,
            fa: Float = 1f, fb: Float = 1f, ea: Float = 0f, eb: Float = 0f,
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
            reserve(4)
            val a = vert(x0, y0, x0, y0, (nxv - ux * 0.6f) * ha, (nyv - uy * 0.6f) * ha, t0, t1, inten, w0, fa, ea)
            val b = vert(x0, y0, x0, y0, (-nxv - ux * 0.6f) * ha, (-nyv - uy * 0.6f) * ha, t0, t1, inten, w0, fa, ea)
            val c = vert(x0, y0, x1, y1, (nxv + ux * 0.6f) * hb, (nyv + uy * 0.6f) * hb, t0, t1, inten, w1, fb, eb)
            val d = vert(x0, y0, x1, y1, (-nxv + ux * 0.6f) * hb, (-nyv + uy * 0.6f) * hb, t0, t1, inten, w1, fb, eb)
            tri(a, b, c); tri(b, d, c)
        }

        /** Light band on one side ([side] ±1) of a thick stem, from 0.2 to 0.7 of its half-width; thickens with it. */
        fun band(
            x0: Float, y0: Float, x1: Float, y1: Float, ra: Float, rb: Float, side: Float, t0: Float, t1: Float, inten: Float,
            w0: Float, w1: Float, fa: Float, fb: Float, ea: Float, eb: Float,
        ) {
            val dx = x1 - x0
            val dy = y1 - y0
            val l = hypot(dx, dy)
            if (l < 1e-3f) return
            val nxv = -dy / l * side
            val nyv = dx / l * side
            reserve(4)
            val a = vert(x0, y0, x0, y0, nxv * ra * 0.2f, nyv * ra * 0.2f, t0, t1, inten, w0, fa, ea)
            val b = vert(x0, y0, x0, y0, nxv * ra * 0.7f, nyv * ra * 0.7f, t0, t1, inten, w0, fa, ea)
            val c = vert(x0, y0, x1, y1, nxv * rb * 0.2f, nyv * rb * 0.2f, t0, t1, inten, w1, fb, eb)
            val d = vert(x0, y0, x1, y1, nxv * rb * 0.7f, nyv * rb * 0.7f, t0, t1, inten, w1, fb, eb)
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
            reserve(4)
            val a = vert(bx, by, x0 + nxv, y0 + nyv, 0f, 0f, t0, t1, inten, wind)
            val b = vert(bx, by, x0 - nxv, y0 - nyv, 0f, 0f, t0, t1, inten, wind)
            val c = vert(bx, by, x1 + nxv, y1 + nyv, 0f, 0f, t0, t1, inten, wind)
            val d = vert(bx, by, x1 - nxv, y1 - nyv, 0f, 0f, t0, t1, inten, wind)
            tri(a, b, c); tri(b, d, c)
        }

        /** Leaf body along stations (cx, cy) with half-widths [wd] minus [inset]; unfolds from (bx, by). */
        fun strip(bx: Float, by: Float, cx: FloatArray, cy: FloatArray, ca: FloatArray, wd: FloatArray, inset: Float, t0: Float, t1: Float, inten: Float, wind: Float) {
            val n = cx.size
            reserve(2 * n)
            var prevL = -1
            var prevR = -1
            for (i in 0 until n) {
                val ww = max(0f, wd[i] - inset)
                val nxv = -sin(ca[i])
                val nyv = cos(ca[i])
                // The inset strip starts and ends a little inside the outline.
                val shift = if (inset > 0f) (if (i == 0) inset else if (i == n - 1) -inset else 0f) else 0f
                val px = cx[i] + cos(ca[i]) * shift
                val py = cy[i] + sin(ca[i]) * shift
                val l = vert(bx, by, px + nxv * ww, py + nyv * ww, 0f, 0f, t0, t1, inten, wind)
                val r = vert(bx, by, px - nxv * ww, py - nyv * ww, 0f, 0f, t0, t1, inten, wind)
                if (prevL >= 0) { tri(prevL, prevR, l); tri(prevR, r, l) }
                prevL = l
                prevR = r
            }
        }

        /** Disc that swells from its centre: glowing nodes, buds, flowers. */
        fun disc(x: Float, y: Float, r: Float, t0: Float, t1: Float, inten: Float, wind: Float) {
            val n = 8
            reserve(n + 1)
            val c = vert(x, y, x, y, 0f, 0f, t0, t1, inten, wind)
            val first = count
            for (i in 0 until n) {
                val a = 2f * PI.toFloat() * i / n + PI.toFloat() / 8f
                vert(x, y, x + cos(a) * r, y + sin(a) * r, 0f, 0f, t0, t1, inten, wind)
            }
            for (i in 0 until n) tri(c, first + i, first + (i + 1) % n)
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

private val TURNS = floatArrayOf(0f, 0.45f, -0.45f, 0.9f, -0.9f)
