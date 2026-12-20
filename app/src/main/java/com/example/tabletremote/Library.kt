package com.example.tabletremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

data class LibItem(
    val uri: String,
    val name: String,
    val type: String,
    val downloaded: Boolean = false,
    /** Added by hand or marked downloaded: never trimmed from the list automatically. */
    val pinned: Boolean = false,
    val lastPlayed: Long = 0L,
    val added: Long = 0L,
) {
    val sortKey: Long get() = max(lastPlayed, added)
}

/** The tablet's list of playlists/albums it has played (also used as the phone's offline cache). */
class LibraryStore(context: Context, prefsName: String) {
    private val sp = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val items: MutableList<LibItem> = load()

    fun all(): List<LibItem> = items.sortedByDescending { it.sortKey }

    /** Records that [uri] just played. Returns true if it was something we keep (playlist, album, …). */
    fun recordPlayed(uri: String, title: String, type: String): Boolean {
        if (!isKeepable(uri)) return false
        val now = System.currentTimeMillis()
        val i = items.indexOfFirst { it.uri == uri }
        if (i >= 0) {
            val old = items[i]
            val name = if (old.pinned || title.isBlank()) old.name else title.take(80)
            items[i] = old.copy(lastPlayed = now, name = name)
        } else {
            items.add(LibItem(uri, title.ifBlank { uri }.take(80), type.ifBlank { typeOf(uri) }, lastPlayed = now))
        }
        trim()
        save()
        return true
    }

    fun upsert(uri: String, name: String, downloaded: Boolean) {
        val i = items.indexOfFirst { it.uri == uri }
        if (i >= 0) {
            items[i] = items[i].copy(name = name.take(80), downloaded = downloaded, pinned = true)
        } else {
            items.add(
                LibItem(uri, name.ifBlank { uri }.take(80), typeOf(uri), downloaded, pinned = true,
                    added = System.currentTimeMillis())
            )
        }
        save()
    }

    fun setDownloaded(uri: String, on: Boolean) {
        val i = items.indexOfFirst { it.uri == uri }
        if (i >= 0) {
            items[i] = items[i].copy(downloaded = on)
            save()
        }
    }

    fun remove(uri: String) {
        if (items.removeAll { it.uri == uri }) save()
    }

    fun replaceAll(list: List<LibItem>) {
        items.clear()
        items.addAll(list)
        save()
    }

    private fun trim() {
        while (items.size > MAX_ITEMS) {
            val victim = items.filter { !(it.pinned || it.downloaded) }.minByOrNull { it.sortKey } ?: break
            items.remove(victim)
        }
    }

    private fun load(): MutableList<LibItem> {
        val raw = sp.getString("json", null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                LibItem(
                    o.getString("u"), o.getString("n"), o.optString("t"),
                    o.optBoolean("d"), o.optBoolean("p"), o.optLong("lp"), o.optLong("ad"),
                )
            }.toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject().put("u", it.uri).put("n", it.name).put("t", it.type)
                    .put("d", it.downloaded).put("p", it.pinned).put("lp", it.lastPlayed).put("ad", it.added)
            )
        }
        sp.edit().putString("json", arr.toString()).apply()
    }

    companion object {
        private const val MAX_ITEMS = 60
        private val keepable = Regex("""^spotify:(playlist|album|artist|show):[A-Za-z0-9]+$""")

        fun isKeepable(uri: String) =
            keepable.matches(uri) || (uri.startsWith("spotify:user:") && uri.endsWith(":collection"))

        fun typeOf(uri: String): String =
            if (uri.endsWith(":collection")) "liked songs" else uri.split(":").getOrNull(1) ?: ""
    }
}

/** Wire format for the tablet's list (small keys keep the message well under Nearby's 32 KB limit). */
object LibraryProtocol {
    const val CMD_LIST = "LIST"
    const val CMD_ADD = "LIB_ADD"
    const val CMD_DL = "LIB_DL"
    const val CMD_RM = "LIB_RM"
    const val EVT_LIST = "LIST"

    fun listEvent(items: List<LibItem>): ByteArray {
        val arr = JSONArray()
        items.take(60).forEach {
            arr.put(
                JSONObject().put("u", it.uri).put("n", it.name.take(80)).put("t", it.type)
                    .put("d", it.downloaded).put("lp", it.lastPlayed).put("ad", it.added)
            )
        }
        return Protocol.encode(JSONObject().put("evt", EVT_LIST).put("items", arr))
    }

    fun parseList(o: JSONObject): List<LibItem> {
        val arr = o.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<LibItem>()
        for (i in 0 until arr.length()) {
            val x = arr.optJSONObject(i) ?: continue
            val uri = x.optString("u")
            if (uri.isEmpty()) continue
            out.add(
                LibItem(
                    uri, x.optString("n").ifEmpty { uri }, x.optString("t"),
                    x.optBoolean("d"), lastPlayed = x.optLong("lp"), added = x.optLong("ad"),
                )
            )
        }
        return out
    }
}
