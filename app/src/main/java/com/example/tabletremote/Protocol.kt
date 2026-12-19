package com.example.tabletremote

import org.json.JSONObject

/**
 * Newline-delimited JSON wire protocol carried in Nearby BYTES payloads.
 *
 *  Client -> Host   {"cmd":"SET_VOL","val":65}
 *                   {"cmd":"PLAY_URI","uri":"spotify:playlist:..."}
 *                   PLAY, PAUSE, NEXT, PREV, SEEK(pos ms), SHUFFLE(val bool),
 *                   VOL_UP, VOL_DOWN, GET_STATE
 *  Host -> Client   {"evt":"STATE","spotify":true,"track":"..","artist":"..","paused":false,
 *                    "pos":1234,"dur":200000,"shuffle":false}
 *                   {"evt":"VOL","val":65}
 *                   {"evt":"ERR","msg":".."}
 */
object Protocol {
    const val SERVICE_ID = "com.example.tabletremote.REMOTE"

    // Client -> Host commands
    const val CMD_SET_VOL = "SET_VOL"
    const val CMD_VOL_UP = "VOL_UP"
    const val CMD_VOL_DOWN = "VOL_DOWN"
    const val CMD_PLAY = "PLAY"
    const val CMD_PAUSE = "PAUSE"
    const val CMD_NEXT = "NEXT"
    const val CMD_PREV = "PREV"
    const val CMD_SEEK = "SEEK"
    const val CMD_PLAY_URI = "PLAY_URI"
    const val CMD_SHUFFLE = "SHUFFLE"
    const val CMD_GET_STATE = "GET_STATE"

    // Host -> Client events
    const val EVT_STATE = "STATE"
    const val EVT_VOL = "VOL"
    const val EVT_ERR = "ERR"

    fun encode(o: JSONObject): ByteArray = (o.toString() + "\n").toByteArray(Charsets.UTF_8)

    fun cmd(name: String, extra: (JSONObject.() -> Unit)? = null): ByteArray {
        val o = JSONObject().put("cmd", name)
        extra?.invoke(o)
        return encode(o)
    }

    fun volEvent(percent: Int): ByteArray =
        encode(JSONObject().put("evt", EVT_VOL).put("val", percent))

    fun errEvent(message: String): ByteArray =
        encode(JSONObject().put("evt", EVT_ERR).put("msg", message))

    /** Client puts a shared PIN into the Nearby endpoint name: "<pin>|<device name>". */
    fun endpointName(pin: String, deviceName: String) = "$pin|$deviceName"

    fun parseEndpointName(raw: String): Pair<String, String> {
        val i = raw.indexOf('|')
        return if (i < 0) "" to raw else raw.substring(0, i) to raw.substring(i + 1)
    }
}

/** Playback state as sent from Host to Client. */
data class PlayerSnapshot(
    val spotify: Boolean = false,
    val track: String = "",
    val artist: String = "",
    val paused: Boolean = true,
    val posMs: Long = 0,
    val durMs: Long = 0,
    val shuffle: Boolean = false,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("evt", Protocol.EVT_STATE)
        .put("spotify", spotify)
        .put("track", track)
        .put("artist", artist)
        .put("paused", paused)
        .put("pos", posMs)
        .put("dur", durMs)
        .put("shuffle", shuffle)
        .apply { if (error != null) put("err", error) }

    companion object {
        fun fromJson(o: JSONObject) = PlayerSnapshot(
            spotify = o.optBoolean("spotify"),
            track = o.optString("track"),
            artist = o.optString("artist"),
            paused = o.optBoolean("paused", true),
            posMs = o.optLong("pos"),
            durMs = o.optLong("dur"),
            shuffle = o.optBoolean("shuffle"),
            error = o.optString("err").ifEmpty { null },
        )
    }
}

/** Re-assembles newline-delimited messages from arbitrary byte chunks. */
class LineBuffer {
    private val sb = StringBuilder()

    fun feed(bytes: ByteArray): List<String> {
        sb.append(String(bytes, Charsets.UTF_8))
        val out = ArrayList<String>()
        while (true) {
            val i = sb.indexOf("\n")
            if (i < 0) break
            val line = sb.substring(0, i).trim()
            sb.delete(0, i + 1)
            if (line.isNotEmpty()) out.add(line)
        }
        return out
    }

    fun reset() = sb.setLength(0)
}
