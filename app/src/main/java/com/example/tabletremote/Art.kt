package com.example.tabletremote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Shrinks album art to a small JPEG so it travels quickly (and fits Nearby's 32 KB message limit). */
object ArtCodec {
    private const val MAX_B64 = 22_000

    fun encode(src: Bitmap): String {
        var last = ""
        for (size in intArrayOf(240, 192, 144, 96)) {
            val scaled = scaleTo(src, size)
            for (q in intArrayOf(70, 55, 40)) {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                last = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                if (last.length <= MAX_B64) return last
            }
        }
        return if (last.length <= 30_000) last else ""
    }

    fun decode(b64: String): Bitmap? = try {
        val bytes = Base64.decode(b64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (e: Exception) {
        null
    }

    private fun scaleTo(src: Bitmap, size: Int): Bitmap {
        val m = max(src.width, src.height)
        if (m <= size) return src
        val r = size.toFloat() / m
        return Bitmap.createScaledBitmap(
            src,
            (src.width * r).roundToInt().coerceAtLeast(1),
            (src.height * r).roundToInt().coerceAtLeast(1),
            true,
        )
    }
}

object ArtProtocol {
    const val EVT_ART = "ART"

    fun event(trackUri: String, jpegBase64: String): ByteArray =
        Protocol.encode(JSONObject().put("evt", EVT_ART).put("uri", trackUri).put("img", jpegBase64))
}
