package app.outage.net

import org.junit.Assert.assertEquals
import org.junit.Test

/** Offline reporting: only an offline-to-online change triggers an upload (event-ingest R9.5). */
class NetworkWatchTest {
    @Test fun registering_while_online_does_not_fire() {
        val e = OnlineEdge()
        assertEquals(false, e.offer(true))
        assertEquals(false, e.offer(true))
    }

    @Test fun coming_back_online_fires_once() {
        val e = OnlineEdge()
        e.offer(true)
        assertEquals(false, e.offer(false))
        assertEquals(true, e.offer(true))
        assertEquals("repeated online reports fire once", false, e.offer(true))
    }

    @Test fun starting_offline_then_online_fires() {
        val e = OnlineEdge()
        assertEquals(false, e.offer(false))
        assertEquals(true, e.offer(true))
    }
}
