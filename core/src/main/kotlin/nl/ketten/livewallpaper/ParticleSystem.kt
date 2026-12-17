package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** What drifts through the scene in a season (SDD §6.4). */
enum class ParticleKind { NONE, SPORES, FIREFLIES, LEAVES, CRYSTALS }

/**
 * Season particles (SDD §6.4): a fixed pool, allocated once; [update] and [fill] allocate nothing. Positions in art
 * px, origin bottom left. Deterministic for a given [reset] and sequence of time steps, so frame exports repeat.
 *
 * Spring: spores rising slowly from the undergrowth. Summer: fireflies blinking at dusk and at night (none by day).
 * Autumn: drawn leaves tumbling down. Winter: frost crystals drifting down and glinting.
 * Nothing is drawn inside the HUD block (widened by a margin), so the clock stays clean.
 */
class ParticleSystem(val capacity: Int = 48) {
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val age = FloatArray(capacity)
    private val life = FloatArray(capacity)
    private val phase = FloatArray(capacity)
    private val size = FloatArray(capacity)
    private val tone = FloatArray(capacity)
    private val variant = IntArray(capacity)
    private val gen = IntArray(capacity)

    var kind = ParticleKind.NONE
        private set
    private var count = 0
    private var w = 1f
    private var h = 1f
    private var k = 1f
    private var daylight = 1f
    private var bx0 = 0f
    private var by0 = 0f
    private var bx1 = 0f
    private var by1 = 0f
    private var seed = 1L

    /** Upper edge of the particles: below the top margin with room for their glow, so the margin stays black (REQ-02). */
    private var top = 1f

    /** True when this season and time of day have particles. */
    val active get() = kind != ParticleKind.NONE && count > 0

    /** The particles of [season] at [mode] for an art size; [hudBlock] from HudLayout. Warms up, so they are spread. */
    fun reset(season: Season, biome: Biome, mode: TimeMode, daylight: Float, artW: Int, artH: Int, hudBlock: IntArray, seed: Long, topMargin: Float = VegetationGenerator.TOP_MARGIN) {
        // Microbiology: rising spores all year round (SDD §6.2).
        kind = if (biome == Biome.MICRO_BIOLOGY) ParticleKind.SPORES else when (season) {
            Season.SPRING -> ParticleKind.SPORES
            Season.SUMMER -> if (mode == TimeMode.DAY) ParticleKind.NONE else ParticleKind.FIREFLIES
            Season.AUTUMN -> ParticleKind.LEAVES
            Season.WINTER -> ParticleKind.CRYSTALS
        }
        count = when (kind) {
            ParticleKind.NONE -> 0
            ParticleKind.SPORES -> 30
            ParticleKind.FIREFLIES -> 18
            ParticleKind.LEAVES -> 12
            ParticleKind.CRYSTALS -> 28
        }.coerceAtMost(capacity)
        w = artW.toFloat()
        h = artH.toFloat()
        k = min(w, 0.5f * h) / 540f
        top = h * (1f - topMargin) - 14f * k
        this.daylight = daylight
        val m = 6f * k
        bx0 = hudBlock[0] - m; by0 = hudBlock[1] - m; bx1 = hudBlock[2] + m; by1 = hudBlock[3] + m
        this.seed = seed
        gen.fill(0)
        for (i in 0 until count) spawn(i, initial = true)
        // Warm up: as if they had been drifting for a while already.
        repeat(120) { update(0.1f) }
    }

    private fun rnd(i: Int, salt: Int): Float {
        var z = seed * 0x9E3779B97F4A7C15uL.toLong() + i * 0x632BE59BD9B4E019L + salt * 0x85EBCA77C2B2AE63uL.toLong() + gen[i] * 0x2545F4914F6CDD1DL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 40).toFloat() / (1L shl 24).toFloat()
    }

    private fun range(i: Int, salt: Int, a: Float, b: Float) = a + (b - a) * rnd(i, salt)

    private fun spawn(i: Int, initial: Boolean) {
        gen[i]++
        val side = rnd(i, 1)
        // More at the sides than in the middle, as the vegetation.
        val u = if (side < 0.5f) side * side * 1.6f else 1f - (1f - side) * (1f - side) * 1.6f
        x[i] = u.coerceIn(0f, 1f) * w
        age[i] = 0f
        phase[i] = rnd(i, 2) * 2f * PI.toFloat()
        variant[i] = (rnd(i, 3) * 4f).toInt().coerceIn(0, 3)
        when (kind) {
            ParticleKind.SPORES -> {
                y[i] = if (initial) range(i, 4, 0.1f, 0.7f) * h else range(i, 4, 0.08f, 0.3f) * h
                vx[i] = 0f; vy[i] = range(i, 5, 7f, 15f) * k
                life[i] = range(i, 6, 6f, 11f); size[i] = range(i, 7, 2.2f, 3.4f) * k; tone[i] = range(i, 8, 0.55f, 0.8f)
            }
            ParticleKind.FIREFLIES -> {
                y[i] = range(i, 4, 0.1f, 0.75f) * top
                vx[i] = range(i, 5, -8f, 8f) * k; vy[i] = range(i, 9, -5f, 5f) * k
                life[i] = range(i, 6, 12f, 24f); size[i] = range(i, 7, 2.2f, 3.2f) * k; tone[i] = range(i, 8, 2.2f, 4f)
            }
            ParticleKind.LEAVES -> {
                y[i] = if (initial) range(i, 4, 0.2f, 1f) * top else top * range(i, 4, 0.97f, 1f)
                vx[i] = range(i, 5, -6f, 6f) * k; vy[i] = -range(i, 9, 18f, 32f) * k
                life[i] = 60f; size[i] = range(i, 7, 15f, 22f) * k; tone[i] = if (rnd(i, 8) < 0.55f) -0.62f else 0.5f
            }
            ParticleKind.CRYSTALS -> {
                y[i] = if (initial) range(i, 4, 0.15f, 1f) * top else top * range(i, 4, 0.97f, 1f)
                vx[i] = range(i, 5, -3f, 3f) * k; vy[i] = -range(i, 9, 6f, 13f) * k
                life[i] = 60f; size[i] = range(i, 7, 3.5f, 5.5f) * k; tone[i] = range(i, 8, 0.8f, 1f)
            }
            ParticleKind.NONE -> {}
        }
    }

    /** Moves every particle by [dt] seconds (capped at 0.1 s). */
    fun update(dt: Float) {
        val d = min(dt, 0.1f)
        for (i in 0 until count) {
            age[i] += d
            when (kind) {
                ParticleKind.SPORES -> x[i] += sin(age[i] * 0.9f + phase[i]) * 6f * k * d
                ParticleKind.FIREFLIES -> {
                    // A slow wander that turns now and then.
                    val turn = sin(age[i] * 0.37f + phase[i]) * 0.9f * d
                    val c = cos(turn); val s = sin(turn)
                    val nvx = vx[i] * c - vy[i] * s
                    vy[i] = vx[i] * s + vy[i] * c
                    vx[i] = nvx
                    x[i] += vx[i] * d
                    y[i] += vy[i] * d
                }
                ParticleKind.LEAVES -> x[i] += (vx[i] + sin(age[i] * 1.3f + phase[i]) * 14f * k) * d
                ParticleKind.CRYSTALS -> x[i] += (vx[i] + sin(age[i] * 0.6f + phase[i]) * 4f * k) * d
                ParticleKind.NONE -> {}
            }
            if (kind != ParticleKind.FIREFLIES) y[i] += vy[i] * d
            val gone = age[i] > life[i] || y[i] < 0.06f * h || y[i] > top || x[i] < -0.05f * w || x[i] > 1.05f * w
            if (gone) spawn(i, initial = false)
        }
    }

    /** Brightness of particle [i] now (negative = amber); 0 = not drawn. */
    private fun intensity(i: Int): Float {
        val fade = min(1f, min(age[i] / 1.5f, (life[i] - age[i]) / 1.5f)).coerceAtLeast(0f)
        return when (kind) {
            ParticleKind.SPORES -> tone[i] * fade * (0.6f + 0.4f * daylight)
            ParticleKind.FIREFLIES -> {
                // Blinks: dark most of the time, a soft flash once per period.
                val t = (age[i] + phase[i]) % tone[i] / tone[i]
                val flash = if (t < 0.25f) sin(t / 0.25f * PI.toFloat()) else 0f
                0.95f * flash * fade
            }
            ParticleKind.LEAVES -> tone[i] * daylight
            ParticleKind.CRYSTALS -> tone[i] * (0.55f + 0.45f * abs(sin(age[i] * 2.1f + phase[i]))) * (0.5f + 0.5f * daylight)
            ParticleKind.NONE -> 0f
        }
    }

    /**
     * Writes the visible particles as quads into [out] (4 vertices × 6 floats: x, y, u, v, intensity, shape) and
     * returns how many quads. [leaves]: atlas sprites for falling leaves, in normalized atlas coordinates (x, y, w,
     * h per sprite).
     */
    fun fill(out: FloatArray, leaves: FloatArray): Int {
        var q = 0
        for (i in 0 until count) {
            val inten = intensity(i)
            if (abs(inten) < 0.02f) continue
            if (x[i] > bx0 && x[i] < bx1 && y[i] > by0 && y[i] < by1) continue
            val shape = when (kind) { ParticleKind.CRYSTALS -> 1f; ParticleKind.LEAVES -> 2f; else -> 0f }
            val r = size[i] * (if (kind == ParticleKind.FIREFLIES) 2.2f else 1f)
            val a = if (kind == ParticleKind.LEAVES) age[i] * 1.6f + phase[i] else 0f
            val c = cos(a) * r
            val s = sin(a) * r
            var o = q * 24
            for (v in 0 until 4) {
                val cx = if (v == 1 || v == 2) 1f else -1f
                val cy = if (v >= 2) 1f else -1f
                out[o++] = x[i] + cx * c - cy * s
                out[o++] = y[i] + cx * s + cy * c
                if (shape == 2f) {
                    val l = variant[i] * 4
                    out[o++] = leaves[l] + leaves[l + 2] * (cx * 0.5f + 0.5f)
                    out[o++] = leaves[l + 1] + leaves[l + 3] * (0.5f - cy * 0.5f)
                } else {
                    out[o++] = cx
                    out[o++] = cy
                }
                out[o++] = inten
                out[o++] = shape
            }
            q++
        }
        return q
    }
}
