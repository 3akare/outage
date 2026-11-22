package app.outage.shell

import app.outage.onboarding.MiniJson

/**
 * The spot's power state for the Now tab, from the Worker's public cell endpoint
 * `GET {base}/api/v1/public/cell/{cell}/outages?days=1` (the same endpoint the Power Log reads). Only the cell is sent.
 * The answer is saved with [save] so Now shows it offline with its age. A cell the Worker has no public state for (fewer
 * than 3 phones, ADR 0007) clears the saved state, so Now says "unknown" and never a stale word. A failed call keeps the
 * saved state. No made-up data is ever used here.
 */
class AreaStatusSync(
    private val baseUrl: String,
    private val cell: () -> String?,
    private val save: (AreaStatus) -> Unit,
    private val clear: () -> Unit,
    private val fetch: (String) -> String? = app.outage.map.MapHttp::get,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var lastTryMs: Long? = null

    /** Call off the main thread. True when it asked the Worker and the saved state may have changed. At most once per [MIN_GAP_MS]. */
    fun refresh(): Boolean {
        val c = cell() ?: return false
        if (baseUrl.isBlank() || !CELL.matches(c)) return false
        val now = clock()
        if (lastTryMs?.let { now - it < MIN_GAP_MS } == true) return false
        lastTryMs = now
        val body = fetch(baseUrl.trimEnd('/') + "/api/v1/public/cell/" + c + "/outages?days=1") ?: return false
        return when (val r = parse(body)) {
            null -> false
            Parsed.NoStatus -> { clear(); true }
            is Parsed.Level -> { save(AreaStatus(r.level, now)); true }
        }
    }

    /** Forget the throttle, for example after the spot changed. */
    fun reset() {
        lastTryMs = null
    }

    sealed interface Parsed {
        data object NoStatus : Parsed
        data class Level(val level: StatusLevel) : Parsed
    }

    companion object {
        const val MIN_GAP_MS = 30_000L
        private val CELL = Regex("^[0-9a-f]{15}$")

        /** Null for a body that is not the endpoint's shape (an error page, `{"error":"unavailable"}`). */
        fun parse(body: String): Parsed? = try {
            @Suppress("UNCHECKED_CAST")
            val m = MiniJson.parse(body) as Map<String, Any?>
            if (!m.containsKey("state") || !m.containsKey("cell")) null
            else when (val s = m["state"]) {
                null -> Parsed.NoStatus
                "NORMAL" -> Parsed.Level(StatusLevel.NORMAL)
                "POSSIBLE" -> Parsed.Level(StatusLevel.POSSIBLE)
                "CONFIRMED" -> Parsed.Level(StatusLevel.CONFIRMED)
                "RESTORED" -> Parsed.Level(StatusLevel.RESTORED)
                else -> if (s is String) Parsed.NoStatus else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
