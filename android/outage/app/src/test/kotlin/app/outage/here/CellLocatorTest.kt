package app.outage.here

import app.outage.map.LagosFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0063: lat/lng to the Lagos res-8 land cell, over the real bundled lagos-geo.json. */
class CellLocatorTest {
    private val locator by lazy { CellLocator(LagosFixtures.geo.cells) }

    @Test
    fun a_point_inside_an_ikeja_hexagon_gives_that_cell() {
        // The middle of Ikeja's centre cell.
        val ikeja = LagosFixtures.places.lga("ikeja")!!.centreCell
        assertEquals("88588264e3fffff", ikeja)
        assertEquals(ikeja, locator.cellAt(6.60487, 3.35011))
        // Near a corner, still inside.
        assertEquals(ikeja, locator.cellAt(6.6075, 3.3475))
    }

    @Test
    fun lagoon_sea_and_outside_lagos_give_none() {
        assertNull(locator.cellAt(6.50, 3.42)) // Lagos Lagoon
        assertNull(locator.cellAt(6.38, 3.40)) // Atlantic
        assertNull(locator.cellAt(7.38, 3.93)) // Ibadan
        assertNull(locator.cellAt(Double.NaN, 3.35))
    }

    @Test
    fun every_cell_centre_finds_its_own_cell() {
        var n = 0
        for ((id, _) in LagosFixtures.geo.cells) {
            val c = LagosFixtures.geo.centre(id)!!
            assertEquals(id, locator.cellAt(c.lat, c.lng))
            n++
        }
        assertEquals(4968, n)
    }

    @Test
    fun a_point_on_a_shared_edge_gets_a_neighbour_not_nothing() {
        val ring = LagosFixtures.geo.ring("88588264e3fffff")!!
        val mid = ring[0].let { a -> ring[1].let { b -> (a.lat + b.lat) / 2 to (a.lng + b.lng) / 2 } }
        assertNotNull(locator.cellAt(mid.first, mid.second))
    }

    @Test
    fun lookups_are_fast() {
        val t0 = System.nanoTime()
        repeat(10_000) { i -> locator.cellAt(6.45 + (i % 100) * 0.002, 3.2 + (i / 100) * 0.005) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("10k lookups took $ms ms", ms < 2_000)
    }
}
