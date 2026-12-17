package nl.ketten.livewallpaper

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Procedural PCB (SDD §5.2): traces, pads and vias defined in board coordinates (front-plane x `u`,
 * distance `z`, depth `s = 1/z`) and projected by shaders/pcb.vert. Pure Kotlin, no GL, deterministic.
 *
 * Every primitive is a quad around one or two anchors: anchor (u, 0) at depth s, plus a screen-space
 * offset in art pixels. The offset keeps traces and pads at least one art pixel wide in the distance.
 */
class PcbGenerator(private val seed: Long = BASE_SEED) {

    fun generate(artW: Int, artH: Int): PcbGeometry {
        val b = Builder(artW, artH)
        val rnd = Rng(seed)
        val w = artW.toFloat()
        val vpx = DepthModel.VP_X * w

        // Rows evenly spaced in distance -> closer together towards the horizon.
        val rows = ArrayList<Float>()
        var z = 1f
        while (z < Z_FAR - 1e-3f) { rows += z; z += ROW_STEP }
        rows += Z_FAR

        // Longitudinal traces towards the vanishing point, with the occasional 45° jog.
        val margin = 0.12f * w // room for Δ
        val uMin = vpx - (vpx + margin) * Z_FAR
        val uMax = vpx + (w - vpx + margin) * Z_FAR
        var u = uMin + rnd.range(0f, 0.08f * w)
        while (u < uMax) {
            // Only start where the trace can be seen: |u − vpx| / z must fit on the screen.
            val visibleFrom = max(1f, kotlin.math.abs(u - vpx) / (0.5f * w + margin))
            var k = rows.indexOfFirst { it >= visibleFrom }.coerceAtLeast(0)
            if (k == 0 && rnd.chance(0.25f)) k = rnd.int(1, 3)
            // Most traces end on the way; only some reach the far edge, so the horizon stays calm.
            val last = if (rnd.chance(FAR_CHANCE)) rows.size - 1 else (k + rnd.int(3, 12)).coerceAtMost(rows.size - 1)
            var cu = u
            if (k > 0) b.pad(cu, rows[k], PAD_SIZE)
            while (k < last) {
                val nu = if (rnd.chance(JOG_CHANCE)) cu + (if (rnd.chance(0.5f)) 1 else -1) * JOG * w else cu
                b.segment(cu, rows[k], nu, rows[k + 1], TRACE_WIDTH)
                if (rnd.chance(VIA_CHANCE)) b.pad(nu, rows[k + 1], VIA_SIZE)
                cu = nu
                k++
            }
            b.pad(cu, rows[last], PAD_SIZE)
            // Spacing grows with the depth at which a trace appears, so it stays even on the screen.
            u += rnd.range(0.018f * w, 0.045f * w) * rows[k]
        }

        // Cross traces on the nearer rows.
        for (row in rows) {
            if (row > CROSS_MAX_Z) break
            val n = rnd.int(1, 4)
            repeat(n) {
                val half = 0.5f * w * row + margin
                val a = vpx + rnd.range(-half, half)
                val len = rnd.range(0.04f, 0.16f) * w
                b.segment(a, row, a + len, row, TRACE_WIDTH)
                b.pad(a, row, VIA_SIZE)
                b.pad(a + len, row, VIA_SIZE)
            }
        }

        // Rows of pads where the plants of each layer take root (phase 4), each with a short stub forward.
        val layerPads = Array(DepthModel.LAYER_DEPTHS.size) { i ->
            val zl = 1f / DepthModel.LAYER_DEPTHS[i]
            val half = 0.5f * w * zl + margin
            val list = ArrayList<Float>()
            var pu = vpx - half + rnd.range(0f, 0.05f * w)
            while (pu < vpx + half) {
                list += pu
                b.pad(pu, zl, PAD_SIZE)
                if (rnd.chance(STUB_CHANCE)) {
                    val stubEnd = max(1f, zl - rnd.range(0.1f, STUB))
                    if (stubEnd < zl) b.segment(pu, zl, pu, stubEnd, TRACE_WIDTH)
                }
                pu += rnd.range(0.04f * w, 0.09f * w)
            }
            list.toFloatArray()
        }

        // The far edge of the board.
        b.segment(uMin, Z_FAR, uMax, Z_FAR, TRACE_WIDTH)

        return b.build(layerPads)
    }

    /** Accumulates quads; vertex layout: anchorX, anchorY, depth, offsetX, offsetY, intensity. */
    private class Builder(artW: Int, private val artH: Int) {
        private val vpx = DepthModel.VP_X * artW
        private val vpy = DepthModel.VP_Y * artH
        private val verts = FloatArrayList()
        private val idx = ShortArrayList()

        fun segment(u1: Float, z1: Float, u2: Float, z2: Float, width: Float) {
            val s1 = 1f / z1
            val s2 = 1f / z2
            // Direction on screen (without Δ), to offset the quad sideways.
            val x1 = DepthModel.project(u1, s1, vpx); val y1 = DepthModel.project(0f, s1, vpy)
            val x2 = DepthModel.project(u2, s2, vpx); val y2 = DepthModel.project(0f, s2, vpy)
            var dx = x2 - x1; var dy = y2 - y1
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-4f) return
            dx /= len; dy /= len
            val nx = -dy; val ny = dx
            val h1 = max(width * s1, 1f) / 2f
            val h2 = max(width * s2, 1f) / 2f
            val tint = traceTint(0.5f * (s1 + s2))
            val base = vertexCount()
            vertex(u1, s1, nx * h1, ny * h1, tint)
            vertex(u1, s1, -nx * h1, -ny * h1, tint)
            vertex(u2, s2, -nx * h2, -ny * h2, tint)
            vertex(u2, s2, nx * h2, ny * h2, tint)
            quad(base)
        }

        fun pad(u: Float, z: Float, size: Float) {
            val s = 1f / z
            val h = max(size * s, 1f) / 2f
            val tint = padTint(s)
            val base = vertexCount()
            vertex(u, s, -h, -h, tint)
            vertex(u, s, h, -h, tint)
            vertex(u, s, h, h, tint)
            vertex(u, s, -h, h, tint)
            quad(base)
        }

        private fun vertex(u: Float, s: Float, ox: Float, oy: Float, intensity: Float) {
            verts.add(u); verts.add(0f); verts.add(s); verts.add(ox); verts.add(oy); verts.add(intensity)
        }

        private fun quad(b: Int) {
            for (i in intArrayOf(0, 1, 2, 2, 3, 0)) idx.add((b + i).toShort())
        }

        private fun vertexCount() = verts.size / FLOATS_PER_VERTEX

        fun build(layerPads: Array<FloatArray>): PcbGeometry {
            check(vertexCount() <= 65535) { "PCB too large for short indices: ${vertexCount()} vertices" }
            return PcbGeometry(verts.toArray(), idx.toArray(), layerPads)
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
        var size = 0; private set
        fun add(v: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    private class ShortArrayList {
        private var a = ShortArray(4096)
        private var size = 0
        fun add(v: Short) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    companion object {
        /** Fixed seed: the board is the same every day (it is the "ground"). Per biome from phase 7. */
        const val BASE_SEED = 0x4B455454454EL // "KETTEN"
        const val FLOATS_PER_VERTEX = 6

        const val Z_FAR = 1f / DepthModel.BOARD_FAR // 10
        private const val ROW_STEP = 0.45f
        private const val CROSS_MAX_Z = 6f
        private const val STUB = 0.35f
        private const val STUB_CHANCE = 0.4f

        /** Sizes in front-plane art pixels (scaled by s, at least 1 art pixel). */
        private const val TRACE_WIDTH = 2.5f
        private const val PAD_SIZE = 5f
        private const val VIA_SIZE = 3f

        private const val JOG = 0.04f
        private const val JOG_CHANCE = 0.12f
        private const val VIA_CHANCE = 0.08f
        private const val FAR_CHANCE = 0.3f

        /** Traces: tint 2 nearby, tint 1 in the distance (SDD §4.1). Exact tints, so never dithered. */
        fun traceTint(s: Float) = if (s >= 0.4f) Palette.tint(2) else Palette.tint(1)

        /** Pads and vias one step brighter than the traces. */
        fun padTint(s: Float) = if (s >= 0.4f) Palette.tint(3) else Palette.tint(2)
    }
}

/** Generated PCB: vertices and indices for one mesh, plus the pad positions (u) per vegetation layer. */
class PcbGeometry(val vertices: FloatArray, val indices: ShortArray, val layerPads: Array<FloatArray>)
