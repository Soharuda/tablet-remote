package com.example.tabletremote.host

import android.content.Context
import android.media.AudioManager
import kotlin.math.roundToInt

/** Thin wrapper over AudioManager STREAM_MUSIC using a 0..100 percentage scale. */
class VolumeController(context: Context) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val max: Int get() = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    fun percent(): Int =
        (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()

    fun setPercent(percent: Int) {
        val idx = (percent.coerceIn(0, 100) * max / 100f).roundToInt()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0)
    }

    fun adjust(up: Boolean) {
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            0,
        )
    }
}
