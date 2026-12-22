package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural PCB (SDD §5.2). Pure Kotlin, no GL, deterministic.
 *
 * Board coordinates: `x` is the front-plane x in art pixels, `d` the distance along the board in art pixels,
 * with `d = VP0.y · z` and depth `s = 1/z = VP0.y / d`. In these units a square on the board looks square at
 * the bottom edge of the screen and flattens towards the horizon, as a real board in perspective does.
 *
 * Layout, in this order: buses of parallel traces, the plant pads per vegetation layer, component footprints
 * (SMD and through-hole, populated with bodies in a V: full at the front, thinning out with distance), traces routed from the pins (octilinear: straight runs and 45° turns, with a
 * clearance grid so traces do not cross), stitching vias and the board edge. Drawn back to front: substrate
 * (a light gradient), copper traces, silkscreen, pads and vias with their drill holes, and the component bodies
 * (boxes and cylinders with height, far to near). A point at height h projects to y = VP0.y + (h − VP0.y)·s, so the
 * vertex anchor (x, h) at depth s moves with the depth model like everything else.
 *
 * Every vertex is an anchor on the board at depth s plus a screen offset in art pixels; shaders/pcb.vert
 * moves the anchor with the depth model. The offset only keeps thin shapes at least one art pixel wide.
 */
class PcbGenerator(private val seed: Long = BASE_SEED) {

    fun generate(artW: Int, artH: Int): PcbGeometry = Layout(artW, artH, Rng(seed)).build()

    private class P(val x: Float, val d: Float)

    private class PadDef(val ring: Boolean, val square: Boolean, val x: Float, val d: Float, val a: Float, val b: Float)
    private class Pin(val x: Float, val d: Float, val dir: Int) { var used = false }
    private class Footprint(
        val pads: List<PadDef>, val silk: List<FloatArray>, val pins: List<Pin>, val hx: Float, val hd: Float,
        val body: List<Solid> = emptyList(),
        /** Headers stay across the view: turned, their pins would line up behind each other into one bar. */
        val rotatable: Boolean = true,
    )

    /**
     * Part of a component body, in board units with height h above the board.
     * Box: x0..x1, d0..d1, h0..h1; faces top/front/side in their own tint, [inner] an inset on the top (a bevelled
     * package). Cylinder: centre (x0, d0), radius x1; [mark] a crescent on the top (polarity of an electrolytic).
     * [onTop] parts are drawn after the other parts of their component (pins, the can of an electrolytic).
     */
    private class Solid(
        val box: Boolean, val x0: Float, val d0: Float, val x1: Float, val d1: Float, val h0: Float, val h1: Float,
        val top: Float, val front: Float, val side: Float, val inner: Float = -1f, val mark: Float = -1f, val onTop: Boolean = false,
    ) {
        fun moved(x: Float, d: Float) =
            if (box) Solid(true, x0 + x, d0 + d, x1 + x, d1 + d, h0, h1, top, front, side, inner, mark, onTop)
            else Solid(false, x0 + x, d0 + d, x1, d1, h0, h1, top, front, side, inner, mark, onTop)

        fun swapped() =
            if (box) Solid(true, d0, x0, d1, x1, h0, h1, top, front, side, inner, mark, onTop)
            else Solid(false, d0, x0, x1, d1, h0, h1, top, front, side, inner, mark, onTop)

        val cx get() = if (box) 0.5f * (x0 + x1) else x0
        val cd get() = if (box) 0.5f * (d0 + d1) else d0
    }

    /** A body part with its draw order: components far from the eye first, then the parts of one component. */
    private class BodyPart(val solid: Solid, val compKey: Float, val partKey: Float, val inFront: Boolean)
    private class Placed(val id: Int, val x: Float, val d: Float, val pins: List<Pin>)

    private enum class Mode { NET, FAR, NEAR, FANOUT }

    private class Layout(artW: Int, artH: Int, val rnd: Rng) {
        val w = artW.toFloat()
        val k = w / 540f // size unit: 1 art pixel on a 1080-wide screen at pixelSize 2
        val vpx = DepthModel.VP_X * w
        val vpy = DepthModel.VP_Y * artH
        val margin = 0.12f * w // room for Δ
        val dNear = vpy
        val dDetail = vpy * Z_DETAIL
        val dFar = vpy * Z_FAR

        val substrate = MeshOut(vpx, vpy)
        val copper = MeshOut(vpx, vpy)
        val silk = MeshOut(vpx, vpy)
        val pads = MeshOut(vpx, vpy)
        val glow = MeshOut(vpx, vpy)
        val ledOn = MeshOut(vpx, vpy)
        val ledOff = MeshOut(vpx, vpy)
        val halo = MeshOut(vpx, vpy)
        val ledPositions = ArrayList<Float>()

        /** Indices of the first LED in glow, on, off and halo: the lamps are switched one by one. */
        val ledSplit = IntArray(4)

        /** Ends of the buses near the horizon: x, d of the middle of each bus (board). */
        val traceEnds = ArrayList<Float>()

        // Clearance grid over the detail region; 0 = free, otherwise the id of what lies there.
        val g = 3f * k
        val gx0 = vpx - (0.5f * w + margin) * Z_DETAIL
        val gd0 = vpy * 0.9f
        val cols = ceil((2f * (0.5f * w + margin) * Z_DETAIL) / g).toInt() + 1
        val rows = ceil((dDetail - gd0) / g).toInt() + 1
        val grid = IntArray(cols * rows)
        var nextId = 1

        val traceW = 1.8f * k
        val comps = ArrayList<Placed>()
        val bodies = ArrayList<BodyPart>()

        /** Distance of the plant row of the middle layer; bodies in front of it are drawn after that layer. */
        val dLayer2 = vpy / DepthModel.LAYER_DEPTHS[DepthModel.MIDDLE]

        fun halfVisible(d: Float) = (0.5f * w + margin) * d / vpy

        fun build(): PcbGeometry {
            drawSubstrate()
            avenue()
            leds()
            repeat(1 + rnd.int(0, 2)) { bus() }
            val layerPads = plantPads()
            placeHeroes()
            placeComponents()
            routeComponents()
            repeat(3 + rnd.int(0, 4)) { stitching() }
            copper.segment(vpx - halfVisible(dFar), dFar, vpx + halfVisible(dFar), dFar, traceW, Palette.tint(1))
            return merge(layerPads)
        }

        // ---------------------------------------------------------------- tints

        fun traceTint(d: Float) = if (vpy / d >= NEAR_S) Palette.tint(2) else Palette.tint(1)
        fun padTint(d: Float) = if (vpy / d >= NEAR_S) Palette.tint(3) else Palette.tint(2)

        /** A light gradient: SUBSTRATE_NEAR at the bottom edge, 0 at the far edge (linear on the screen). */
        fun drawSubstrate() {
            val hn = halfVisible(dNear)
            val hf = halfVisible(dFar)
            substrate.quadRaw(
                floatArrayOf(vpx - hn, vpx + hn, vpx + hf, vpx - hf),
                floatArrayOf(dNear, dNear, dFar, dFar),
                floatArrayOf(SUBSTRATE_NEAR, SUBSTRATE_NEAR, 0f, 0f),
            )
        }

        // ---------------------------------------------------------------- clearance grid

        fun cellOf(x: Float, d: Float): Int {
            if (x < gx0 || d < gd0) return -1
            val c = ((x - gx0) / g).toInt()
            val r = ((d - gd0) / g).toInt()
            if (c >= cols || r >= rows) return -1
            return r * cols + c
        }

        /** Free if the cell and its neighbours hold nothing, or only [a] or [b]. Beyond the detail region: free. */
        fun pointFree(x: Float, d: Float, a: Int, b: Int): Boolean {
            if (d >= dDetail) return abs(x - vpx) < halfVisible(d)
            if (d < dNear) return false // nothing in front of the bottom edge of the screen
            val i = cellOf(x, d)
            if (i < 0) return false
            val c = i % cols
            val r = i / cols
            for (rr in r - 1..r + 1) for (cc in c - 1..c + 1) {
                if (rr < 0 || cc < 0 || rr >= rows || cc >= cols) continue
                val o = grid[rr * cols + cc]
                if (o != 0 && o != a && o != b) return false
            }
            return true
        }

        fun segmentFree(x1: Float, d1: Float, x2: Float, d2: Float, a: Int, b: Int = -1): Boolean {
            val n = max(1, ceil(hypot(x2 - x1, d2 - d1) / (0.5f * g)).toInt())
            for (i in 1..n) {
                val t = i.toFloat() / n
                if (!pointFree(x1 + (x2 - x1) * t, d1 + (d2 - d1) * t, a, b)) return false
            }
            return true
        }

        fun markSegment(x1: Float, d1: Float, x2: Float, d2: Float, id: Int) {
            val n = max(1, ceil(hypot(x2 - x1, d2 - d1) / (0.5f * g)).toInt())
            for (i in 0..n) {
                val t = i.toFloat() / n
                val c = cellOf(x1 + (x2 - x1) * t, d1 + (d2 - d1) * t)
                if (c >= 0) grid[c] = id
            }
        }

        fun rectFree(x0: Float, d0: Float, x1: Float, d1: Float): Boolean {
            var d = d0
            while (d <= d1) {
                var x = x0
                while (x <= x1) {
                    if (!pointFree(x, d, -1, -1)) return false
                    x += g
                }
                d += g
            }
            return true
        }

        fun markRect(x0: Float, d0: Float, x1: Float, d1: Float, id: Int) {
            var d = d0
            while (d <= d1 + 1e-3f) {
                var x = x0
                while (x <= x1 + 1e-3f) {
                    val c = cellOf(x, d)
                    if (c >= 0) grid[c] = id
                    x += g
                }
                d += g
            }
        }

        // ---------------------------------------------------------------- primitives

        fun trace(pts: List<P>, id: Int) {
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                copper.segment(a.x, a.d, b.x, b.d, traceW, traceTint(0.5f * (a.d + b.d)))
                markSegment(a.x, a.d, b.x, b.d, id)
            }
        }

        fun via(x: Float, d: Float, id: Int) {
            pads.ring(x, d, 2.3f * k, 1.0f * k, padTint(d), square = false)
            val c = cellOf(x, d)
            if (c >= 0) grid[c] = id
        }

        // ---------------------------------------------------------------- buses

        /**
         * The path of the [Avenue]: the main bus runs straight from the viewer to the light on the horizon, and for
         * every row of trees a trace leaves it at 45° and ends in the socket of the tree.
         */
        fun avenue() {
            val id = nextId++
            for (i in -3..3) {
                val x = vpx + i * 6.5f * k
                var d = dNear
                while (d < dFar - 1f) {
                    val e = min(d * 1.35f, dFar)
                    val s = vpy / e
                    copper.segment(x, d, x, e, traceW * (if (i == 0) 1.6f else 1f), if (s > NEAR_S) Palette.tint(3) else Palette.tint(2))
                    markSegment(x, d, x, e, id)
                    d = e
                }
            }
            for (li in 0..DepthModel.MIDDLE) {
                val d = vpy / DepthModel.LAYER_DEPTHS[li]
                val near = li >= DepthModel.MIDDLE - 1
                for (sd in floatArrayOf(-1f, 1f)) for ((c, col) in Avenue.COLUMNS.withIndex()) {
                    if (c > 1) continue
                    val x = vpx + sd * col * w
                    val from = vpx + sd * (if (c == 0) 19.5f * k else Avenue.COLUMNS[c - 1] * w)
                    val run = abs(x - from)
                    val rid = nextId++
                    // Diagonal out of the bus, then straight on to the socket.
                    val jog = min(run, 0.28f * w)
                    var x0 = from
                    var d0 = d - jog
                    if (d0 < dNear) { x0 += sd * (dNear - d0); d0 = dNear }
                    val tint = if (near) Palette.tint(4) else Palette.tint(3)
                    val kneeX = from + sd * jog
                    copper.segment(x0, d0, kneeX, d, traceW * 1.3f, tint)
                    markSegment(x0, d0, kneeX, d, rid)
                    copper.segment(kneeX, d, x, d, traceW * 1.3f, tint)
                    markSegment(kneeX, d, x, d, rid)
                    pads.ring(x, d, 15f * k, 3f * k, tint, square = false)
                    pads.ring(x, d, 8f * k, 2f * k, Palette.tint(3), square = false)
                    markRect(x - 15f * k, d - 15f * k, x + 15f * k, d + 15f * k, rid)
                }
            }
        }

        /** A group of parallel traces from the bottom edge towards the horizon, with shared 45° jogs. */
        fun bus() {
            val n = rnd.int(3, 7)
            val pitch = 5f * k
            var x = vpx + rnd.range(-0.42f, 0.42f) * w
            var d = dNear
            val lead = arrayListOf(P(x, d))
            // Buses end on vias before the horizon: in the distance their traces would merge into one band.
            val dEnd = vpy * rnd.range(2.6f, Z_DETAIL)
            while (d < dEnd) {
                d += rnd.int(8, 26) * g
                lead += P(x, min(d, dEnd))
                if (d >= dEnd) break
                val j = rnd.int(2, 5) * g
                x += if (rnd.chance(0.5f)) j else -j
                d += j
                lead += P(x, d)
            }

            val members = (0 until n).map { offset(lead, (it - (n - 1) / 2f) * pitch) }
            // Truncate all members at the first vertex where any of them is blocked.
            var last = lead.size - 1
            for (m in members) for (i in 0 until last) {
                if (!segmentFree(m[i].x, m[i].d, m[i + 1].x, m[i + 1].d, -1)) {
                    last = i
                    break
                }
            }
            if (last < 1) return
            val id = nextId++
            val ended = true
            for ((mi, m) in members.withIndex()) {
                val pts = m.subList(0, last + 1).toMutableList()
                if (ended && mi % 2 == 1) {
                    // Stagger the end vias so they do not touch.
                    val end = pts[pts.size - 1]
                    val prev = pts[pts.size - 2]
                    val len = hypot(end.x - prev.x, end.d - prev.d)
                    pts[pts.size - 1] = P(end.x + (end.x - prev.x) / len * 5f * k, end.d + (end.d - prev.d) / len * 5f * k)
                }
                trace(pts, id)
                if (ended) via(pts.last().x, pts.last().d, id)
            }
            // The middle of the bus end: the vegetation in the depth runs forward to meet it.
            val ends = members.map { it[last] }
            traceEnds += ends.map { it.x }.average().toFloat()
            traceEnds += ends.map { it.d }.average().toFloat()
        }

        fun offset(pts: List<P>, o: Float): List<P> = pts.indices.map { i ->
            val nIn = if (i > 0) normal(pts[i - 1], pts[i]) else null
            val nOut = if (i < pts.size - 1) normal(pts[i], pts[i + 1]) else null
            val m = when {
                nIn == null -> nOut!!
                nOut == null -> nIn
                else -> {
                    val dot = 1f + nIn.x * nOut.x + nIn.d * nOut.d
                    P((nIn.x + nOut.x) / dot, (nIn.d + nOut.d) / dot)
                }
            }
            P(pts[i].x + m.x * o, pts[i].d + m.d * o)
        }

        fun normal(a: P, b: P): P {
            val len = hypot(b.x - a.x, b.d - a.d)
            return P((b.d - a.d) / len, -(b.x - a.x) / len)
        }

        // ---------------------------------------------------------------- plant pads

        /** Through-hole pads in a row on every layer depth: the feet of the plants (phase 4). */
        fun plantPads(): Array<FloatArray> = Array(DepthModel.LAYER_DEPTHS.size) { li ->
            val z = 1f / DepthModel.LAYER_DEPTHS[li]
            val d = vpy * z
            val half = halfVisible(d)
            val ro = 2.8f * k
            val list = ArrayList<Float>()
            val ids = ArrayList<Int>()
            var x = vpx - half + rnd.range(0f, 0.04f * w)
            while (x < vpx + half) {
                var px = x
                var ok = false
                for (t in 0 until 4) {
                    if (rectFree(px - ro, d - ro, px + ro, d + ro)) {
                        ok = true
                        break
                    }
                    px += g
                }
                if (ok) {
                    val id = nextId++
                    pads.ring(px, d, ro, 1.3f * k, padTint(d), square = false)
                    markRect(px - ro, d - ro, px + ro, d + ro, id)
                    list += px
                    ids += id
                    if (d < dDetail && rnd.chance(0.5f)) {
                        val r = rnd.float()
                        when {
                            r < 0.45f -> route(P(px, d), 0, Mode.FAR, id)
                            r < 0.75f -> route(P(px, d), 4, Mode.NEAR, id)
                            else -> route(P(px, d), rnd.int(0, 8), Mode.FANOUT, id)
                        }
                    }
                }
                x = max(x, px) + rnd.range(0.04f, 0.09f) * w * sqrt(z)
            }
            if (li == DepthModel.NEAR) for (u in DepthModel.HERO_FEET) {
                // The pad the vegetation chooses for a main trunk (nearest on the screen): a large socket with traces
                // fanning out from it, in place of roots.
                val s = 1f / z
                val i = list.indices.minByOrNull { abs(vpx + (list[it] - vpx) * s - u * w) } ?: continue
                heroSocket(list[i], d, ids[i])
            }
            list.toFloatArray()
        }

        /** A trunk socket: a large ring and traces running out from it towards the viewer, sideways and back. */
        fun heroSocket(px: Float, d: Float, id: Int) {
            // Wider than the trunk foot, so the ring and the traces leaving it stay visible around the trunk.
            val ro = 22f * k
            pads.ring(px, d, ro, 2.4f * k, Palette.tint(4), square = false)
            pads.ring(px, d, ro * 0.7f, 1.2f * k, Palette.tint(3), square = false)
            markRect(px - ro, d - ro, px + ro, d + ro, id)
            // Bright traces fan out from the socket over the board: straight, one 45° jog, a via at the end. They
            // are drawn over whatever lies there, so the feeding of the trunk always reads.
            val outward = if (px < vpx) -1f else 1f
            val dirs = listOf(
                0f to -1f, 0.7f * outward to -0.7f, -0.7f * outward to -0.7f, outward to 0f, -outward to 0f,
                0.7f * outward to 0.7f, 0f to 1f, -0.7f * outward to 0.7f,
            )
            for ((ex, ed) in dirs) {
                val l = hypot(ex, ed)
                val ux = ex / l
                val ud = ed / l
                val sx = px + ux * ro
                val sd = d + ud * ro
                val l1 = rnd.range(8f, 22f) * k
                val mx = sx + ux * l1
                val md = sd + ud * l1
                // Jog 45° to one side, then run on.
                val turn = if (rnd.chance(0.5f)) 0.785f else -0.785f
                val jx = ux * cos(turn) - ud * sin(turn)
                val jd = ux * sin(turn) + ud * cos(turn)
                val l2 = rnd.range(6f, 14f) * k
                val qx = mx + jx * l2
                val qd = md + jd * l2
                val l3 = rnd.range(10f, 40f) * k
                val ex2 = qx + ux * l3
                val ed2 = (qd + ud * l3).coerceAtLeast(dNear)
                for ((p, q) in listOf(P(px + ux * ro * 0.7f, d + ud * ro * 0.7f) to P(sx, sd), P(sx, sd) to P(mx, md), P(mx, md) to P(qx, qd), P(qx, qd) to P(ex2, ed2))) {
                    copper.segment(p.x, p.d, q.x, q.d, traceW * 1.2f, Palette.tint(4))
                    markSegment(p.x, p.d, q.x, q.d, id)
                }
                pads.ring(ex2, ed2, 2.4f * k, 1f * k, Palette.tint(4), square = false)
            }
        }

        // ---------------------------------------------------------------- footprints

        fun placeComponents() {
            val area = 1.24f * w * vpy * (MAX_COMPONENT_Z * MAX_COMPONENT_Z - 1f) / 2f
            val target = (area / (1500f * k * k)).roundToInt().coerceIn(8, 140)
            var placed = 0
            var attempts = 0
            while (placed < target && attempts < target * 8) {
                attempts++
                val r = rnd.float()
                val (fp, zMax) = when {
                    r < 0.36f -> passive() to 2.4f
                    r < 0.54f -> soic(intArrayOf(8, 8, 14, 16)[rnd.int(0, 4)]) to 2.1f
                    r < 0.66f -> sot23() to 2.3f
                    r < 0.74f -> header(rnd.int(3, 9), if (rnd.chance(0.4f)) 2 else 1) to 2.0f
                    r < 0.81f -> qfp(intArrayOf(8, 10)[rnd.int(0, 2)]) to 1.6f
                    r < 0.87f -> capacitor() to 2.0f
                    else -> testPoint() to 2.4f
                }
                val f = if (rnd.chance(0.5f) || !fp.rotatable) fp else rotate(fp)
                val z = rnd.range(1.08f, zMax)
                if (tryPlace(f, vpx + rnd.range(-0.5f, 0.5f) * w * z, vpy * z, hero = false)) placed++
            }
        }

        /**
         * The eye-catchers, always populated, in three rows that form a V: up front over the full width an SMD
         * electrolytic, SOICs, a QFP, a radial electrolytic and a pin header; behind them a narrower row of
         * smaller parts; then a few small ones near the centre.
         */
        fun placeHeroes() {
            heroRow(listOf(smdElco(), soic(8), qfp(10), capacitor(), header(5, 2), smdElco(), soic(14)), 1.12f, 1.45f, 0.85f)
            heroRow(listOf(soic(8), header(4, 1), smdElco(), qfp(8), soic(16)), 1.55f, 1.9f, 0.55f)
            heroRow(listOf(sot23(), soic(8), passive(), sot23()), 1.95f, 2.3f, 0.3f)
        }

        fun heroRow(row: List<Footprint>, zMin: Float, zMax: Float, spread: Float) {
            for ((i, fp) in row.withIndex()) {
                for (attempt in 0 until 40) {
                    val f = if (rnd.chance(0.5f) || !fp.rotatable) fp else rotate(fp)
                    val z = rnd.range(zMin, zMax)
                    val frac = -spread + 2f * spread * (i + rnd.range(0.15f, 0.85f)) / row.size
                    if (tryPlace(f, vpx + frac * 0.5f * w * z, vpy * z, hero = true)) break
                }
            }
        }

        fun tryPlace(f: Footprint, x: Float, d: Float, hero: Boolean): Boolean {
            val clr = 1.5f * g
            if (d - f.hd < dNear) return false
            if (!rectFree(x - f.hx - clr, d - f.hd - clr, x + f.hx + clr, d + f.hd + clr)) return false
            val id = nextId++
            markRect(x - f.hx, d - f.hd, x + f.hx, d + f.hd, id)
            for (s in f.silk) silk.segment(x + s[0], d + s[1], x + s[2], d + s[3], 0.9f * k, Palette.tint(2))
            for (p in f.pads) {
                if (p.ring) pads.ring(x + p.x, d + p.d, p.a, p.b, padTint(d), p.square)
                else pads.rect(x + p.x - p.a, d + p.d - p.b, x + p.x + p.a, d + p.d + p.b, padTint(d))
            }
            comps += Placed(id, x, d, f.pins.map { Pin(x + it.x, d + it.d, it.dir) })
            if (f.body.isNotEmpty() && (hero || populated(f, x, d))) {
                val compKey = eyeDistance(x, 0f, d)
                val inFront = d - f.hd < dLayer2
                for (b in f.body) {
                    val m = b.moved(x, d)
                    val partKey = eyeDistance(m.cx, 0.5f * (m.h0 + m.h1), m.cd) - if (m.onTop) 1e9f else 0f
                    bodies += BodyPart(m, compKey, partKey, inFront)
                }
            }
            return true
        }

        /**
         * Which footprints get a component: a V on the board, wide and full at the front, narrowing towards the
         * centre and thinning out with distance, until bodies are too small to read.
         */
        fun populated(f: Footprint, x: Float, d: Float): Boolean {
            val z = d / vpy
            if (z > POP_Z_MAX) return false
            if (2f * f.hx / z < 4f) return false // narrower than 4 art pixels on the screen: no point
            val frac = abs(x - vpx) / z / (0.5f * w)
            if (frac > 1.15f - 0.9f * (z - 1f) / (POP_Z_MAX - 1f)) return false
            val p = ((POP_Z_MAX - z) / (POP_Z_MAX - 1.5f)).coerceIn(0f, 1f)
            return rnd.chance(p)
        }

        /**
         * Two 3 mm through-hole LEDs, left and right up front (SDD §5.2). Each has an "on" body (bright dome, tint 5
         * on top) with a glow on the board, and an "off" body; the renderer draws one of the two (setting `leds_enabled`).
         */
        fun leds() {
            for (side in intArrayOf(-1, 1)) {
                val f = ledFootprint()
                val z = rnd.range(1.2f, 1.3f)
                val d = vpy * z
                // At about 30 % and 70 % of the screen: the near trunks stand outside them, as in the original artwork.
                val x = vpx + side * rnd.range(0.36f, 0.44f) * 0.5f * w * z
                if (!tryPlace(f, x, d, hero = false)) continue
                glow.glowDisc(x, d, LED_GLOW_RADIUS * k, LED_GLOW)
                // Lit: the whole lens is white hot, the flange catches the light. Unlit: dark green plastic.
                for ((mesh, on) in listOf(ledOn to true, ledOff to false)) {
                    val lens = if (on) Palette.tint(5) else Palette.tint(2)
                    val dome = if (on) Palette.tint(5) else Palette.tint(3)
                    val flangeTop = if (on) Palette.tint(4) else Palette.tint(2)
                    mesh.solid(cylinder(0f, 0f, 5.2f, 0f, 1.2f, flangeTop, Palette.tint(1), -1f, false).moved(x, d))
                    mesh.solid(cylinder(0f, 0f, 4.5f, 1.2f, 11f, dome, lens, -1f, false).moved(x, d))
                    mesh.solid(cylinder(0f, 0f, 3.2f, 11f, 13.5f, dome, dome, -1f, false).moved(x, d))
                }
                // Light in the air around the lens (a vertical disc facing the viewer), added like the glow.
                val hc = LED_LIGHT_HEIGHT * k
                halo.haloDisc(x, d - 5f * k, hc, LED_HALO_RADIUS * k, LED_HALO)
                ledPositions += x; ledPositions += d; ledPositions += hc
                if (ledPositions.size == 3) listOf(glow, ledOn, ledOff, halo).forEachIndexed { i, m -> ledSplit[i] = m.idx.size }
            }
        }

        /** 3 mm LED: round anode pad, square cathode pad, silk circle with the flat on the cathode side. */
        fun ledFootprint(): Footprint {
            val pads = listOf(PadDef(true, false, 3.8f * k, 0f, 2.4f * k, 1.1f * k), PadDef(true, true, -3.8f * k, 0f, 2.4f * k, 1.1f * k))
            val r = 6.5f * k
            val silkLines = ArrayList<FloatArray>()
            val n = 20
            for (i in 0 until n) {
                val a0 = 2 * PI * i / n
                val a1 = 2 * PI * (i + 1) / n
                if (cos(a0) < -0.8 && cos(a1) < -0.8) continue
                silkLines += floatArrayOf((r * cos(a0)).toFloat(), (r * sin(a0)).toFloat(), (r * cos(a1)).toFloat(), (r * sin(a1)).toFloat())
            }
            val fx = (-0.8f * r)
            val fd = (r * sqrt(1 - 0.64)).toFloat()
            silkLines += floatArrayOf(fx, -fd, fx, fd)
            return Footprint(pads, silkLines, listOf(Pin(3.8f * k, 0f, 2), Pin(-3.8f * k, 0f, 6)), r + 0.5f * k, r + 0.5f * k)
        }

        /** Distance from the eye at (VP0.x, height VP0.y, d = 0): painter's order for bodies. */
        fun eyeDistance(x: Float, h: Float, d: Float): Float {
            val dx = x - vpx
            val dh = h - vpy
            return sqrt(dx * dx + dh * dh + d * d)
        }

        fun routeComponents() {
            for (c in comps) for (pin in c.pins) {
                if (pin.used || !rnd.chance(0.6f)) continue
                pin.used = true
                val r = rnd.float()
                if (r < 0.5f) {
                    val near = comps.filter { it !== c && hypot(it.x - pin.x, it.d - pin.d) < 70f * k && it.pins.any { p -> !p.used } }
                    if (near.isNotEmpty()) {
                        val other = near[rnd.int(0, near.size)]
                        val tp = other.pins.filter { !it.used }.minBy { hypot(it.x - pin.x, it.d - pin.d) }
                        if (route(P(pin.x, pin.d), pin.dir, Mode.NET, c.id, P(tp.x, tp.d), other.id)) tp.used = true
                        continue
                    }
                }
                when {
                    r < 0.68f -> route(P(pin.x, pin.d), pin.dir, Mode.FAR, c.id)
                    r < 0.78f -> route(P(pin.x, pin.d), pin.dir, Mode.NEAR, c.id)
                    else -> route(P(pin.x, pin.d), pin.dir, Mode.FANOUT, c.id)
                }
            }
        }

        fun rotate(f: Footprint) = Footprint(
            f.pads.map { if (it.ring) PadDef(true, it.square, it.d, it.x, it.a, it.b) else PadDef(false, false, it.d, it.x, it.b, it.a) },
            f.silk.map { floatArrayOf(it[1], it[0], it[3], it[2]) },
            f.pins.map { Pin(it.d, it.x, SWAP_DIR[it.dir]) },
            f.hd, f.hx,
            f.body.map { it.swapped() },
        )

        // Body tints: dark epoxy with a lighter rim, black front faces for relief, bright metal.
        val t0 get() = Palette.tint(0)
        val t1 get() = Palette.tint(1)
        val t2 get() = Palette.tint(2)
        val t3 get() = Palette.tint(3)
        val t4 get() = Palette.tint(4)

        fun box(x0: Float, d0: Float, x1: Float, d1: Float, h0: Float, h1: Float, top: Float, front: Float, side: Float, inner: Float = -1f, onTop: Boolean = false) =
            Solid(true, x0 * k, d0 * k, x1 * k, d1 * k, h0 * k, h1 * k, top, front, side, inner, -1f, onTop)

        fun cylinder(x: Float, d: Float, r: Float, h0: Float, h1: Float, top: Float, side: Float, mark: Float, onTop: Boolean) =
            Solid(false, x * k, d * k, r * k, 0f, h0 * k, h1 * k, top, side, side, -1f, mark, onTop)

        /** Epoxy package: lighter rim, dark top, black front. */
        fun pkg(x0: Float, d0: Float, x1: Float, d1: Float, h0: Float, h1: Float) = box(x0, d0, x1, d1, h0, h1, t2, t0, t0, inner = t1)

        /** Gull-wing lead from the package to the pad. */
        fun lead(x0: Float, d0: Float, x1: Float, d1: Float) = box(x0, d0, x1, d1, 0f, 1.1f, t3, t2, t2)

        fun box(hx: Float, hd: Float) = listOf(
            floatArrayOf(-hx, -hd, hx, -hd), floatArrayOf(hx, -hd, hx, hd),
            floatArrayOf(hx, hd, -hx, hd), floatArrayOf(-hx, hd, -hx, -hd),
        )

        /** Two-terminal SMD part (0805). */
        fun passive(): Footprint {
            val pads = listOf(PadDef(false, false, -3.2f * k, 0f, 1.6f * k, 2f * k), PadDef(false, false, 3.2f * k, 0f, 1.6f * k, 2f * k))
            val resistor = rnd.chance(0.5f)
            val body = listOf(
                box(-4f, -1.5f, -2.4f, 1.5f, 0f, 1.8f, t3, t2, t2),
                box(2.4f, -1.5f, 4f, 1.5f, 0f, 1.8f, t3, t2, t2),
                if (resistor) box(-2.4f, -1.5f, 2.4f, 1.5f, 0f, 1.8f, t1, t0, t0) else box(-2.4f, -1.5f, 2.4f, 1.5f, 0f, 1.8f, t2, t1, t1),
            )
            return Footprint(pads, emptyList(), listOf(Pin(-3.2f * k, 0f, 6), Pin(3.2f * k, 0f, 2)), 4.8f * k, 2f * k, body)
        }

        fun sot23(): Footprint {
            val pads = listOf(
                PadDef(false, false, -3.6f * k, -3.8f * k, 1.2f * k, 1.6f * k),
                PadDef(false, false, 3.6f * k, -3.8f * k, 1.2f * k, 1.6f * k),
                PadDef(false, false, 0f, 3.8f * k, 1.2f * k, 1.6f * k),
            )
            val pins = listOf(Pin(-3.6f * k, -3.8f * k, 4), Pin(3.6f * k, -3.8f * k, 4), Pin(0f, 3.8f * k, 0))
            val body = listOf(
                pkg(-2.6f, -1.4f, 2.6f, 1.4f, 0.3f, 3f),
                lead(-4.1f, -4.3f, -3.1f, -1.4f), lead(3.1f, -4.3f, 4.1f, -1.4f), lead(-0.5f, 1.4f, 0.5f, 4.3f),
            )
            return Footprint(pads, box(5.2f * k, 1.6f * k), pins, 5.2f * k, 5.4f * k, body)
        }

        /** SOIC-n: two rows of pads with pitch 1.27 mm (3.8 units), body outline and a pin-1 mark. */
        fun soic(n: Int): Footprint {
            val half = n / 2
            val pitch = 3.8f * k
            val pads = ArrayList<PadDef>()
            val pins = ArrayList<Pin>()
            for (i in 0 until half) {
                val dd = (i - (half - 1) / 2f) * pitch
                pads += PadDef(false, false, -6.5f * k, dd, 2.3f * k, 0.9f * k)
                pads += PadDef(false, false, 6.5f * k, dd, 2.3f * k, 0.9f * k)
                pins += Pin(-6.5f * k, dd, 6)
                pins += Pin(6.5f * k, dd, 2)
            }
            val hd = half * pitch / 2f + 0.8f * k
            val silkLines = box(3.6f * k, hd).toMutableList()
            silkLines += floatArrayOf(-2.4f * k, -hd + 1.6f * k, -1.6f * k, -hd + 1.6f * k) // pin-1 mark
            val bd = hd / k - 0.3f
            val body = ArrayList<Solid>()
            body += pkg(-3.8f, -bd, 3.8f, bd, 0.4f, 4.5f)
            for (i in 0 until half) {
                val dd = (i - (half - 1) / 2f) * 3.8f
                body += lead(-7.4f, dd - 0.55f, -3.8f, dd + 0.55f)
                body += lead(3.8f, dd - 0.55f, 7.4f, dd + 0.55f)
            }
            return Footprint(pads, silkLines, pins, 8.8f * k, hd + 0.4f * k, body)
        }

        /** QFP: pads on four sides, pitch 3 units. */
        fun qfp(m: Int): Footprint {
            val pitch = 3f * k
            val c = m * pitch / 2f + 3.5f * k
            val pads = ArrayList<PadDef>()
            val pins = ArrayList<Pin>()
            for (i in 0 until m) {
                val t = (i - (m - 1) / 2f) * pitch
                pads += PadDef(false, false, -c, t, 2f * k, 0.7f * k); pins += Pin(-c, t, 6)
                pads += PadDef(false, false, c, t, 2f * k, 0.7f * k); pins += Pin(c, t, 2)
                pads += PadDef(false, false, t, -c, 0.7f * k, 2f * k); pins += Pin(t, -c, 4)
                pads += PadDef(false, false, t, c, 0.7f * k, 2f * k); pins += Pin(t, c, 0)
            }
            val b = m * pitch / 2f + 0.8f * k
            val silkLines = box(b, b).toMutableList()
            silkLines += floatArrayOf(-b + 1.5f * k, -b + 1.5f * k, -b + 2.3f * k, -b + 1.5f * k)
            val bb = b / k
            val cc = c / k
            val body = ArrayList<Solid>()
            body += pkg(-bb, -bb, bb, bb, 0.3f, 4f)
            for (i in 0 until m) {
                val t = (i - (m - 1) / 2f) * 3f
                body += lead(-cc, t - 0.45f, -bb, t + 0.45f)
                body += lead(bb, t - 0.45f, cc, t + 0.45f)
                body += lead(t - 0.45f, -cc, t + 0.45f, -bb)
                body += lead(t - 0.45f, bb, t + 0.45f, cc)
            }
            return Footprint(pads, silkLines, pins, c + 2f * k, c + 2f * k, body)
        }

        /** Pin header, through-hole, pitch 2.54 mm (7.6 units); pin 1 has a square pad. */
        fun header(n: Int, rowsN: Int): Footprint {
            val pitch = 7.6f * k
            val pads = ArrayList<PadDef>()
            val pins = ArrayList<Pin>()
            for (r in 0 until rowsN) for (i in 0 until n) {
                val x = (i - (n - 1) / 2f) * pitch
                val d = (r - (rowsN - 1) / 2f) * pitch
                pads += PadDef(true, r == 0 && i == 0, x, d, 2.6f * k, 1.2f * k)
                pins += Pin(x, d, if (r == 0) 4 else 0)
            }
            val hx = n * pitch / 2f
            val hd = rowsN * pitch / 2f
            // Black plastic carrier with bright square pins sticking up: the most relief on the board.
            val body = ArrayList<Solid>()
            body += box(-hx / k + 0.3f, -hd / k + 0.3f, hx / k - 0.3f, hd / k - 0.3f, 0f, 7.5f, t1, t0, t0)
            for (p in pads) body += box(p.x / k - 0.8f, p.d / k - 0.8f, p.x / k + 0.8f, p.d / k + 0.8f, 0f, 18f, t4, t3, t3, onTop = true)
            return Footprint(pads, box(hx, hd), pins, hx + 0.5f * k, hd + 0.5f * k, body, rotatable = false)
        }

        /** Electrolytic capacitor: round outline, two through-hole pads, a + mark. */
        fun capacitor(): Footprint {
            val r = 9f * k
            val silkLines = ArrayList<FloatArray>()
            val n = 20
            for (i in 0 until n) {
                val a0 = 2 * PI * i / n
                val a1 = 2 * PI * (i + 1) / n
                silkLines += floatArrayOf((r * cos(a0)).toFloat(), (r * sin(a0)).toFloat(), (r * cos(a1)).toFloat(), (r * sin(a1)).toFloat())
            }
            silkLines += floatArrayOf(-7f * k, -5.5f * k, -5f * k, -5.5f * k)
            silkLines += floatArrayOf(-6f * k, -6.5f * k, -6f * k, -4.5f * k)
            val pads = listOf(PadDef(true, true, -3.5f * k, 0f, 2.4f * k, 1.1f * k), PadDef(true, false, 3.5f * k, 0f, 2.4f * k, 1.1f * k))
            val body = listOf(cylinder(0f, 0f, 8.5f, 0f, 17f, t3, t2, t1, onTop = false))
            return Footprint(pads, silkLines, listOf(Pin(-3.5f * k, 0f, 6), Pin(3.5f * k, 0f, 2)), r + 0.5f * k, r + 0.5f * k, body)
        }

        /** SMD electrolytic: square plastic base, aluminium can with a dark polarity crescent on top. */
        fun smdElco(): Footprint {
            val pads = listOf(PadDef(false, false, -7.5f * k, 0f, 2.6f * k, 1.7f * k), PadDef(false, false, 7.5f * k, 0f, 2.6f * k, 1.7f * k))
            val e = 9.5f * k
            val c = 3f * k
            val silkLines = listOf(
                floatArrayOf(-e + c, -e, e, -e), floatArrayOf(e, -e, e, e), floatArrayOf(e, e, -e + c, e),
                floatArrayOf(-e + c, e, -e, e - c), floatArrayOf(-e, e - c, -e, -e + c), floatArrayOf(-e, -e + c, -e + c, -e),
            )
            val body = listOf(
                box(-8.5f, -8.5f, 8.5f, 8.5f, 0f, 2.5f, t1, t0, t0),
                cylinder(0f, 0f, 7.6f, 2.5f, 15f, t4, t3, t1, onTop = true),
            )
            return Footprint(pads, silkLines, listOf(Pin(-7.5f * k, 0f, 6), Pin(7.5f * k, 0f, 2)), 10f * k, 10f * k, body)
        }

        fun testPoint(): Footprint {
            val pads = listOf(PadDef(true, false, 0f, 0f, 2.2f * k, 0f))
            return Footprint(pads, emptyList(), listOf(Pin(0f, 0f, rnd.int(0, 8))), 2.4f * k, 2.4f * k)
        }

        // ---------------------------------------------------------------- routing

        /**
         * Routes one trace on the octilinear grid: straight runs and 45° turns, at least [MIN_RUN] steps between
         * turns, never through anything else. Ends on the target pin (NET), beyond the detail region (FAR), off
         * the bottom edge (NEAR) or, when blocked or after a short fan-out, on a via.
         */
        fun route(start: P, startDir: Int, mode: Mode, own: Int, target: P? = null, targetOwner: Int = -1): Boolean {
            var x = start.x
            var d = start.d
            var dir = startDir
            val pts = arrayListOf(start)
            val fan = rnd.int(1, 3)
            val fanLen = rnd.int(2, 6)
            var run = 0
            var steps = 0
            var reached = false
            while (steps < MAX_STEPS) {
                var want = dir
                if (steps >= fan) when (mode) {
                    Mode.NET -> {
                        val tx = target!!.x - x
                        val td = target.d - d
                        if (hypot(tx, td) < 2.5f * g) {
                            pts += P(x, d)
                            if (abs(tx) > abs(td)) pts += P(target.x - sign(tx) * abs(td), d)
                            else pts += P(x, target.d - sign(td) * abs(tx))
                            pts += target
                            reached = true
                            break
                        }
                        want = octant(tx, td)
                    }
                    Mode.FAR -> want = 0
                    Mode.NEAR -> want = 4
                    Mode.FANOUT -> if (steps >= fan + fanLen) break
                }
                var pref = dir
                if (run >= MIN_RUN) {
                    if (want != dir) {
                        var diff = ((want - dir) % 8 + 8) % 8
                        if (diff > 4) diff -= 8
                        pref = (dir + (if (diff > 0) 1 else 7)) % 8
                    } else if (mode != Mode.NET && rnd.chance(JOG_CHANCE)) {
                        pref = (dir + if (rnd.chance(0.5f)) 1 else 7) % 8
                    }
                }
                var moved = false
                for (c in intArrayOf(pref, dir, (dir + 1) % 8, (dir + 7) % 8)) {
                    val nx = x + DX[c] * g
                    val nd = d + DD[c] * g
                    val allow = if (target != null && hypot(target.x - nx, target.d - nd) < 3f * g) targetOwner else -1
                    if (segmentFree(x, d, nx, nd, own, allow)) {
                        if (c != dir) {
                            pts += P(x, d)
                            dir = c
                            run = 0
                        }
                        x = nx
                        d = nd
                        run++
                        moved = true
                        break
                    }
                }
                if (!moved) break
                steps++
                if (mode == Mode.FAR && d >= dDetail) { reached = true; break }
                if (mode == Mode.NEAR && d <= dNear) { d = dNear; reached = true; break }
            }
            if (!(reached && mode == Mode.NET)) pts += P(x, d)
            var len = 0f
            for (i in 0 until pts.size - 1) len += hypot(pts[i + 1].x - pts[i].x, pts[i + 1].d - pts[i].d)
            if (len < 2f * g) return false
            // A connection that wanders far around obstacles reads as contour lines, not as a PCB: leave it out.
            if (mode == Mode.NET && len > 2f * hypot(target!!.x - start.x, target.d - start.d) + 4f * g) return false

            val id = nextId++
            if (reached && mode == Mode.FAR) {
                if (rnd.chance(0.3f)) {
                    pts += P(x, dFar)
                    trace(pts, id)
                } else {
                    val e = d + rnd.range(0.2f, 1.2f) * vpy
                    pts += P(x, e)
                    trace(pts, id)
                    via(x, e, id)
                }
            } else {
                trace(pts, id)
                if (!reached) via(x, d, id)
            }
            return reached || mode == Mode.FANOUT
        }

        fun octant(tx: Float, td: Float): Int = ((atan2(tx, td) / (PI / 4)).roundToInt() % 8 + 8) % 8

        /** A small grid of stitching vias in a free area, as on a real board. */
        fun stitching() {
            val z = rnd.range(1.15f, 2.4f)
            val d0 = vpy * z
            val x0 = vpx + rnd.range(-0.45f, 0.45f) * w * z
            val nx = rnd.int(2, 5)
            val nd = rnd.int(2, 4)
            val pitch = 6.5f * k
            for (i in 0 until nx) for (j in 0 until nd) {
                val x = x0 + i * pitch
                val d = d0 + j * pitch
                if (rectFree(x - g, d - g, x + g, d + g)) via(x, d, nextId++)
            }
        }

        fun merge(layerPads: Array<FloatArray>): PcbGeometry {
            val back = MeshOut(vpx, vpy)
            val front = MeshOut(vpx, vpy)
            bodies.sortWith(compareByDescending<BodyPart> { it.compKey }.thenByDescending { it.partKey })
            for (b in bodies) (if (b.inFront) front else back).solid(b.solid)
            // Order matters: see PcbGeometry. The glow lies on the board, under every body.
            val layers = listOf(substrate, copper, silk, pads, glow, back, front, ledOn, ledOff, halo)
            val starts = IntArray(layers.size + 1)
            for (i in layers.indices) starts[i + 1] = starts[i] + layers[i].idx.size
            val glowFirst = (substrate.v.size + copper.v.size + silk.v.size + pads.v.size) / FLOATS_PER_VERTEX
            val glowVertices = glowFirst until glowFirst + glow.count
            val haloFirst = (layers.sumOf { it.v.size } - halo.v.size) / FLOATS_PER_VERTEX
            val haloVertices = haloFirst until haloFirst + halo.count
            val vSize = layers.sumOf { it.v.size }
            val iSize = layers.sumOf { it.idx.size }
            val vertexCount = vSize / FLOATS_PER_VERTEX
            check(vertexCount <= 65535) { "PCB too large for short indices: $vertexCount vertices" }
            val v = FloatArray(vSize)
            val idx = ShortArray(iSize)
            var vo = 0
            var io = 0
            for (l in layers) {
                val base = vo / FLOATS_PER_VERTEX
                val lv = l.v.toArray()
                lv.copyInto(v, vo)
                val li = l.idx.toArray()
                for (j in li.indices) idx[io + j] = (li[j] + base).toShort()
                vo += lv.size
                io += li.size
            }
            return PcbGeometry(v, idx, layerPads, starts.copyOfRange(4, 11), glowVertices, haloVertices, ledPositions.toFloatArray(), traceEnds.toFloatArray(), ledSplit)
        }
    }

    /** Vertices and indices of one draw layer; vertex layout: anchorX, anchorY, depth, offsetX, offsetY, intensity. */
    private class MeshOut(val vpx: Float, val vpy: Float) {
        val v = FloatArrayList()
        val idx = IntArrayList()
        val count get() = v.size / FLOATS_PER_VERTEX

        fun sx(x: Float, d: Float) = vpx + (x - vpx) * vpy / d
        fun sy(d: Float) = vpy - vpy * vpy / d

        /** A vertex anchored at board point (x, d), drawn at screen point (X, Y) when Δ = 0. */
        fun vert(x: Float, d: Float, screenX: Float, screenY: Float, intensity: Float) {
            v.add(x); v.add(0f); v.add(vpy / d)
            v.add(screenX - sx(x, d)); v.add(screenY - sy(d))
            v.add(intensity)
        }

        /** Screen y of a point at height [h] above the board. */
        fun sy3(d: Float, h: Float) = vpy + (h - vpy) * vpy / d

        /** Convex polygon at heights [hs], anchored at (x, h) with depth s; widened like [polygon]. */
        fun poly3(xs: FloatArray, ds: FloatArray, hs: FloatArray, intensity: Float) {
            val n = xs.size
            val px = FloatArray(n) { sx(xs[it], ds[it]) }
            val py = FloatArray(n) { sy3(ds[it], hs[it]) }
            widen(px)
            widen(py)
            val base = count
            for (i in 0 until n) {
                v.add(xs[i]); v.add(hs[i]); v.add(vpy / ds[i])
                v.add(px[i] - sx(xs[i], ds[i])); v.add(py[i] - sy3(ds[i], hs[i]))
                v.add(intensity)
            }
            fan(base, n)
        }

        fun solid(b: Solid) = if (b.box) box(b) else cylinder(b)

        /** A box: the visible side face, the front face and the top (with an optional inset). */
        private fun box(b: Solid) {
            val (x0, d0, x1, d1, h0) = floatArrayOf(b.x0, b.d0, b.x1, b.d1, b.h0)
            val h1 = b.h1
            if (x1 < vpx) poly3(floatArrayOf(x1, x1, x1, x1), floatArrayOf(d0, d1, d1, d0), floatArrayOf(h0, h0, h1, h1), b.side)
            if (x0 > vpx) poly3(floatArrayOf(x0, x0, x0, x0), floatArrayOf(d1, d0, d0, d1), floatArrayOf(h0, h0, h1, h1), b.side)
            poly3(floatArrayOf(x0, x1, x1, x0), floatArrayOf(d0, d0, d0, d0), floatArrayOf(h0, h0, h1, h1), b.front)
            poly3(floatArrayOf(x0, x1, x1, x0), floatArrayOf(d0, d0, d1, d1), floatArrayOf(h1, h1, h1, h1), b.top)
            if (b.inner >= 0f) {
                val i = 0.22f * min(x1 - x0, d1 - d0)
                if (i * vpy / d1 >= 1f) {
                    poly3(floatArrayOf(x0 + i, x1 - i, x1 - i, x0 + i), floatArrayOf(d0 + i, d0 + i, d1 - i, d1 - i), floatArrayOf(h1, h1, h1, h1), b.inner)
                }
            }
        }

        /** A standing cylinder: its silhouette (convex hull of bottom and top circle), the top, a polarity crescent. */
        private fun cylinder(b: Solid) {
            val n = 16
            val r = b.x1
            val xs = FloatArray(2 * n)
            val ds = FloatArray(2 * n)
            val hs = FloatArray(2 * n)
            for (i in 0 until n) {
                val a = 2 * PI * i / n
                for (j in 0..1) {
                    xs[j * n + i] = b.x0 + r * cos(a).toFloat()
                    ds[j * n + i] = b.d0 + r * sin(a).toFloat()
                    hs[j * n + i] = if (j == 0) b.h0 else b.h1
                }
            }
            val hull = hull(FloatArray(2 * n) { sx(xs[it], ds[it]) }, FloatArray(2 * n) { sy3(ds[it], hs[it]) })
            poly3(FloatArray(hull.size) { xs[hull[it]] }, FloatArray(hull.size) { ds[hull[it]] }, FloatArray(hull.size) { hs[hull[it]] }, b.side)
            poly3(xs.copyOfRange(n, 2 * n), ds.copyOfRange(n, 2 * n), hs.copyOfRange(n, 2 * n), b.top)
            if (b.mark >= 0f) {
                // Crescent on the −x side of the top: the minus marking of an electrolytic.
                val idx = (0 until n).filter { cos(2 * PI * it / n) < -0.1 }
                poly3(FloatArray(idx.size) { xs[n + idx[it]] }, FloatArray(idx.size) { ds[n + idx[it]] }, FloatArray(idx.size) { b.h1 }, b.mark)
            }
        }

        /** Convex hull (monotone chain) of screen points; returns indices in order. */
        private fun hull(px: FloatArray, py: FloatArray): IntArray {
            val order = px.indices.sortedWith(compareBy<Int> { px[it] }.thenBy { py[it] })
            fun cross(o: Int, a: Int, b: Int) = (px[a] - px[o]) * (py[b] - py[o]) - (py[a] - py[o]) * (px[b] - px[o])
            val h = ArrayList<Int>()
            for (i in order) {
                while (h.size >= 2 && cross(h[h.size - 2], h[h.size - 1], i) <= 0f) h.removeAt(h.size - 1)
                h += i
            }
            val lower = h.size + 1
            for (i in order.reversed()) {
                while (h.size >= lower && cross(h[h.size - 2], h[h.size - 1], i) <= 0f) h.removeAt(h.size - 1)
                h += i
            }
            h.removeAt(h.size - 1)
            return h.toIntArray()
        }

        /** A glow on the board: [intensity] in the centre, falling off linearly to 0 at radius [r]. Drawn additively. */
        fun glowDisc(x: Float, d: Float, r: Float, intensity: Float) {
            val n = 24
            val base = count
            vert(x, d, sx(x, d), sy(d), intensity)
            for (i in 0..n) {
                val a = 2 * PI * i / n
                val px = x + r * cos(a).toFloat()
                val pd = d + r * sin(a).toFloat()
                vert(px, pd, sx(px, pd), sy(pd), 0f)
            }
            for (i in 1..n) {
                idx.add(base); idx.add(base + i); idx.add(base + i + 1)
            }
        }

        /** Light in the air: a disc standing at distance [d], centre height [h], facing the viewer; additive. */
        fun haloDisc(x: Float, d: Float, h: Float, r: Float, intensity: Float) {
            val n = 24
            val base = count
            fun put(px: Float, ph: Float, i: Float) {
                v.add(px); v.add(ph); v.add(vpy / d); v.add(0f); v.add(0f); v.add(i)
            }
            put(x, h, intensity)
            for (i in 0..n) {
                val a = 2 * PI * i / n
                put(x + r * cos(a).toFloat(), max(0f, h + r * sin(a).toFloat()), 0f)
            }
            for (i in 1..n) {
                idx.add(base); idx.add(base + i); idx.add(base + i + 1)
            }
        }

        fun fan(base: Int, n: Int) {
            for (i in 1 until n - 1) {
                idx.add(base); idx.add(base + i); idx.add(base + i + 1)
            }
        }

        fun quadRaw(xs: FloatArray, ds: FloatArray, intensity: FloatArray) {
            val base = count
            for (i in 0 until 4) vert(xs[i], ds[i], sx(xs[i], ds[i]), sy(ds[i]), intensity[i])
            fan(base, 4)
        }

        /** Convex polygon on the board, widened on the screen to at least MIN_PX in x and y. */
        fun polygon(xs: FloatArray, ds: FloatArray, intensity: Float) {
            val n = xs.size
            val px = FloatArray(n) { sx(xs[it], ds[it]) }
            val py = FloatArray(n) { sy(ds[it]) }
            widen(px)
            widen(py)
            val base = count
            for (i in 0 until n) vert(xs[i], ds[i], px[i], py[i], intensity)
            fan(base, n)
        }

        private fun widen(a: FloatArray) {
            val lo = a.min()
            val hi = a.max()
            val ext = hi - lo
            if (ext >= MIN_PX) return
            val c = 0.5f * (lo + hi)
            if (ext < 1e-5f) {
                for (i in a.indices) a[i] = c + if (i < a.size / 2) -MIN_PX / 2 else MIN_PX / 2
                return
            }
            for (i in a.indices) a[i] = c + (a[i] - c) * MIN_PX / ext
        }

        fun rect(x0: Float, d0: Float, x1: Float, d1: Float, intensity: Float) =
            polygon(floatArrayOf(x0, x1, x1, x0), floatArrayOf(d0, d0, d1, d1), intensity)

        /** Straight piece of track with square caps; at least MIN_PX wide on the screen. */
        fun segment(x1: Float, d1: Float, x2: Float, d2: Float, width: Float, intensity: Float) {
            var dx = x2 - x1
            var dd = d2 - d1
            val len = hypot(dx, dd)
            if (len < 1e-4f) return
            dx /= len
            dd /= len
            val h = width / 2
            val ex = dx * h
            val ed = dd * h
            val nx = dd * h
            val nd = -dx * h
            val bx = floatArrayOf(x1 - ex + nx, x1 - ex - nx, x2 + ex - nx, x2 + ex + nx)
            val bd = floatArrayOf(d1 - ed + nd, d1 - ed - nd, d2 + ed - nd, d2 + ed + nd)
            val px = FloatArray(4) { sx(bx[it], bd[it]) }
            val py = FloatArray(4) { sy(bd[it]) }
            // Screen direction of the segment, for widening.
            val sdx = sx(x2, d2) - sx(x1, d1)
            val sdy = sy(d2) - sy(d1)
            val sl = hypot(sdx, sdy)
            val perpX = if (sl > 1e-5f) -sdy / sl else 1f
            val perpY = if (sl > 1e-5f) sdx / sl else 0f
            for ((a, b) in arrayOf(0 to 1, 3 to 2)) {
                val wd = hypot(px[b] - px[a], py[b] - py[a])
                if (wd >= MIN_PX) continue
                val cx = 0.5f * (px[a] + px[b])
                val cy = 0.5f * (py[a] + py[b])
                var ux = perpX
                var uy = perpY
                if (wd > 1e-5f) {
                    ux = (px[b] - px[a]) / wd
                    uy = (py[b] - py[a]) / wd
                }
                px[a] = cx - ux * MIN_PX / 2; py[a] = cy - uy * MIN_PX / 2
                px[b] = cx + ux * MIN_PX / 2; py[b] = cy + uy * MIN_PX / 2
            }
            val base = count
            for (i in 0 until 4) vert(bx[i], bd[i], px[i], py[i], intensity)
            fan(base, 4)
        }

        /**
         * Pad or via with an annular ring: copper of radius [ro] around a drill hole of radius [ri] (black).
         * Too small on the screen for a visible ring, it becomes a plain copper dot.
         */
        fun ring(x: Float, d: Float, ro: Float, ri: Float, intensity: Float, square: Boolean) {
            val s = vpy / d
            if (2 * ro * s < 3f || 2 * ro * s * s < 2f) {
                rect(x - ro, d - ro, x + ro, d + ro, intensity)
                return
            }
            if (square) rect(x - ro, d - ro, x + ro, d + ro, intensity) else circle(x, d, ro, intensity)
            if (ri > 0f && 2 * ri * s >= 1f && 2 * ri * s * s >= 1f) circle(x, d, ri, 0f)
        }

        fun circle(x: Float, d: Float, r: Float, intensity: Float) {
            val n = 12
            polygon(
                FloatArray(n) { x + r * cos(2 * PI * it / n).toFloat() },
                FloatArray(n) { d + r * sin(2 * PI * it / n).toFloat() },
                intensity,
            )
        }
    }

    /** Small deterministic generator (SplitMix64), independent of platform and LibGDX. */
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

    private class FloatArrayList {
        private var a = FloatArray(4096)
        var size = 0
            private set
        fun add(v: Float) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        fun toArray() = a.copyOf(size)
    }

    private class IntArrayList {
        private var a = IntArray(4096)
        var size = 0
            private set
        fun add(v: Int) {
            if (size == a.size) a = a.copyOf(a.size * 2)
            a[size++] = v
        }
        fun toArray() = a.copyOf(size)
    }

    companion object {
        /** Fixed seed: the board is the same every day (it is the "ground"). Per biome from phase 7. */
        const val BASE_SEED = 0x4B455454454EL // "KETTEN"
        const val FLOATS_PER_VERTEX = 6

        /** The substrate quad comes first: 4 vertices with a gradient instead of an exact tint. */
        const val SUBSTRATE_VERTICES = 4

        /** Substrate intensity at the bottom edge: dithers between black and tint 1, under tint 1 so traces stay visible. */
        const val SUBSTRATE_NEAR = 0.12f

        const val Z_FAR = 1f / DepthModel.BOARD_FAR // 10
        private const val Z_DETAIL = 4f
        private const val MAX_COMPONENT_Z = 2.4f

        /** LED glow on the board: intensity added in the centre, and its radius in size units. */
        const val LED_GLOW = 0.5f
        const val LED_GLOW_RADIUS = 34f

        /** Light in the air around a lit LED: intensity added in the centre, radius, and the height of the centre. */
        const val LED_HALO = 0.45f
        const val LED_HALO_RADIUS = 14f
        const val LED_LIGHT_HEIGHT = 10f

        /** Beyond this distance no footprint is populated: bodies would be too small to read. */
        private const val POP_Z_MAX = 2.5f
        private const val NEAR_S = 0.33f
        private const val MIN_PX = 1f
        private const val MIN_RUN = 3
        private const val MAX_STEPS = 160
        private const val JOG_CHANCE = 0.02f

        /** Octilinear directions: 0 = away (+d), 2 = right (+x), 4 = towards the viewer, 6 = left. */
        private val DX = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
        private val DD = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)

        /** Direction index after swapping x and d (rotated footprints). */
        private val SWAP_DIR = intArrayOf(2, 1, 0, 7, 6, 5, 4, 3)
    }
}

/** Generated PCB: vertices and indices for one mesh, plus the pad positions (x) per vegetation layer. */
class PcbGeometry(
    val vertices: FloatArray,
    val indices: ShortArray,
    val layerPads: Array<FloatArray>,
    /**
     * Index offsets of the parts, in draw order: [GLOW] (LED glow on the board, additive, only with LEDs on), [BACK]
     * (bodies behind plant layer 2), [FRONT] (bodies in front of it; phase 4 draws them after that layer), [LED_ON],
     * [LED_OFF], [HALO] (light in the air around lit LEDs, additive), [END]. Everything before [GLOW] is the board.
     */
    val parts: IntArray = IntArray(7) { indices.size },
    /** Vertices of the glow and the halo: the only ones besides the substrate without an exact tint. */
    val glowVertices: IntRange = IntRange.EMPTY,
    val haloVertices: IntRange = IntRange.EMPTY,
    /**
     * Light sources for the vegetation (phase 4, SDD §5.2): per LED x, d (board) and the height of its light centre.
     * Project with the depth model: s = VP0.y / d, screen = VP0 + ((x, h) − VP0)·s + round((1 − s)·Δ).
     */
    val ledPositions: FloatArray = FloatArray(0),
    /** Bus ends near the horizon, x, d per bus (board); the far vegetation grows towards them. */
    val traceEnds: FloatArray = FloatArray(0),
    /** Index count of the first LED within [GLOW], [LED_ON], [LED_OFF] and [HALO]. */
    val ledSplit: IntArray = IntArray(4),
) {
    val frontIndexStart get() = parts[FRONT]

    companion object {
        const val GLOW = 0
        const val BACK = 1
        const val FRONT = 2
        const val LED_ON = 3
        const val LED_OFF = 4
        const val HALO = 5
        const val END = 6
    }
}
