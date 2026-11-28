package app.outage.places

import android.annotation.SuppressLint
import android.content.Context
import app.outage.net.FollowResult
import app.outage.net.PushHost

/**
 * `my_places` in SharedPreferences (ADR 0063): labels, cells and "Ward, LGA" names only, never a coordinate. Delete-my-data
 * clears it. https://developer.android.com/training/data-storage/shared-preferences
 */
// commit() on purpose, same as the other stores: "Deleted" is shown only after the data is on disk.
@SuppressLint("ApplySharedPref")
class PrefsMyPlacesBox(context: Context) : MyPlacesBox {
    private val prefs = context.applicationContext.getSharedPreferences("my_places", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString(KEY_LIST, null)
    override fun write(text: String) { prefs.edit().putString(KEY_LIST, text).commit() }
    override fun readPending(): String? = prefs.getString(KEY_PENDING, null)
    override fun writePending(text: String) { prefs.edit().putString(KEY_PENDING, text).commit() }
    override fun clear() { prefs.edit().clear().commit() }

    /** "Add another place?" on Now: shown until the person adds a place or says not now. */
    var nudgeDismissed: Boolean
        get() = prefs.getBoolean(KEY_NUDGE, false)
        set(v) { prefs.edit().putBoolean(KEY_NUDGE, v).commit() }

    private companion object {
        const val KEY_LIST = "places"
        const val KEY_PENDING = "pending_unfollow"
        const val KEY_NUDGE = "nudge_dismissed"
    }
}

/**
 * Cells whose server rows still need deleting after the phone side of delete-my-data has emptied the places list.
 * Cleared once the server confirms the delete.
 */
@SuppressLint("ApplySharedPref")
class PrefsPlacesDeleteCells(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("my_places_delete", Context.MODE_PRIVATE)
    fun read(): List<String> = MyPlacesCodec.decodeCells(prefs.getString("cells", null))
    fun add(cells: List<String>) { prefs.edit().putString("cells", MyPlacesCodec.encodeCells(read() + cells)).commit() }
    fun clear() { prefs.edit().clear().commit() }
}

/** Saved places follow their cells through the same push registration as Home. */
class PushPlaceFollowClient(private val push: PushHost) : PlaceFollowClient {
    override fun blocked(): FollowResult? = push.blocked()
    override fun follow(cell: String, done: (FollowResult) -> Unit) = push.followPlace(cell, done)
    override fun unfollow(cell: String, done: (FollowResult) -> Unit) = push.unfollowPlace(cell, done)
}
