package com.example.tabletremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(
    val id: String,
    val name: String,
    val uri: String,
    /** Marked by you as downloaded for offline use in Spotify (the app can't verify this). */
    val downloaded: Boolean = false,
)

/** Local JSON-backed playlist list, stored in SharedPreferences (works fully offline). */
class PlaylistStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("playlists", Context.MODE_PRIVATE)

    fun load(): List<Playlist> {
        val raw = sp.getString(KEY, null) ?: return defaults().also { save(it) }
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Playlist(
                    o.getString("id"),
                    o.getString("name"),
                    o.getString("uri"),
                    o.optBoolean("downloaded", false),
                )
            }
        } catch (e: Exception) {
            defaults().also { save(it) }
        }
    }

    fun save(list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("uri", it.uri)
                    .put("downloaded", it.downloaded)
            )
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    companion object {
        private const val KEY = "json"

        // Placeholder presets: replace with your own via the edit button.
        fun defaults() = listOf(
            Playlist("preset1", "Today's Top Hits (edit me)", "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"),
            Playlist("preset2", "Chill Hits (edit me)", "spotify:playlist:37i9dQZF1DX4WYpdgoIcn6"),
            Playlist("preset3", "Peaceful Piano (edit me)", "spotify:playlist:37i9dQZF1DX4sWSpwq3LiO"),
            Playlist("preset4", "RapCaviar (edit me)", "spotify:playlist:37i9dQZF1DX0XUsuxWHRQd"),
        )

        private val urlRegex =
            Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track|artist|show|episode)/([A-Za-z0-9]+)""")
        private val uriRegex = Regex("""^spotify:(playlist|album|track|artist|show|episode):[A-Za-z0-9]+$""")

        /** Accepts a spotify: URI or an open.spotify.com link; returns a spotify: URI or null. */
        fun normalizeUri(input: String): String? {
            val s = input.trim()
            if (uriRegex.matches(s)) return s
            val m = urlRegex.find(s) ?: return null
            return "spotify:${m.groupValues[1]}:${m.groupValues[2]}"
        }
    }
}
