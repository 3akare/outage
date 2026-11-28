package app.outage.here

import app.outage.map.LatLng
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Turns a position into the Lagos H3 resolution-8 cell that holds it (ADR 0063), with no H3 library: a point-in-hexagon
 * test over the 4,968 land cells of `lagos-geo.json` (each cell's six corners). A coarse grid of 0.01 degree buckets
 * (about 1.1 km) keeps the test to a handful of hexagons. Pure, so JUnit reads the real file.
 *
 * The corners in the file are rounded to 5 decimals (about 1 m), so neighbouring hexagons can leave a sliver between
 * them. A point that falls in no hexagon but within [EDGE_SLACK_M] of one is given that one. A point in the lagoon, the
 * sea or outside Lagos gives null: the caller falls back to the home spot.
 */
class CellLocator(rings: Map<String, List<LatLng>>) {
    private class Hex(val id: String, val lat: DoubleArray, val lng: DoubleArray)

    private val buckets = HashMap<Long, MutableList<Hex>>()

    init {
        for ((id, ring) in rings) {
            if (ring.size < 3) continue
            val hex = Hex(id, DoubleArray(ring.size) { ring[it].lat }, DoubleArray(ring.size) { ring[it].lng })
            val la0 = bucket(ring.minOf { it.lat } - SLACK_DEG); val la1 = bucket(ring.maxOf { it.lat } + SLACK_DEG)
            val ln0 = bucket(ring.minOf { it.lng } - SLACK_DEG); val ln1 = bucket(ring.maxOf { it.lng } + SLACK_DEG)
            for (a in la0..la1) for (b in ln0..ln1) buckets.getOrPut(key(a, b)) { ArrayList(4) }.add(hex)
        }
    }

    /** The land cell holding ([lat], [lng]), or null when it is in no Lagos land cell. */
    fun cellAt(lat: Double, lng: Double): String? {
        if (lat.isNaN() || lng.isNaN()) return null
        val candidates = buckets[key(bucket(lat), bucket(lng))] ?: return null
        for (h in candidates) if (inside(h, lat, lng)) return h.id
        // A rounding sliver between two hexagons: take the nearest edge if it is within a few metres.
        var best: Hex? = null
        var bestM = Double.MAX_VALUE
        for (h in candidates) {
            val d = edgeDistanceM(h, lat, lng)
            if (d < bestM) { bestM = d; best = h }
        }
        return if (bestM <= EDGE_SLACK_M) best?.id else null
    }

    /** Ray casting (even-odd rule) in plain degrees; at this size the curvature does not matter. */
    private fun inside(h: Hex, lat: Double, lng: Double): Boolean {
        var c = false
        var j = h.lat.size - 1
        for (i in h.lat.indices) {
            val yi = h.lat[i]; val yj = h.lat[j]
            if ((yi > lat) != (yj > lat)) {
                val x = (h.lng[j] - h.lng[i]) * (lat - yi) / (yj - yi) + h.lng[i]
                if (lng < x) c = !c
            }
            j = i
        }
        return c
    }

    /** Shortest distance in metres from the point to the hexagon's outline (local flat projection). */
    private fun edgeDistanceM(h: Hex, lat: Double, lng: Double): Double {
        val kx = M_PER_DEG * cos(lat * PI / 180.0)
        var best = Double.MAX_VALUE
        var j = h.lat.size - 1
        for (i in h.lat.indices) {
            val ax = (h.lng[j] - lng) * kx; val ay = (h.lat[j] - lat) * M_PER_DEG
            val bx = (h.lng[i] - lng) * kx; val by = (h.lat[i] - lat) * M_PER_DEG
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            best = minOf(best, sqrt(px * px + py * py))
            j = i
        }
        return best
    }

    private companion object {
        const val STEP = 0.01
        const val SLACK_DEG = 0.0001
        const val EDGE_SLACK_M = 5.0
        const val M_PER_DEG = 111_320.0
        fun bucket(v: Double): Int = floor(v / STEP).toInt()
        fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)
    }
}
