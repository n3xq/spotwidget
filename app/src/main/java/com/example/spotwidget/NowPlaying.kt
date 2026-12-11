package com.example.spotwidget

import android.graphics.Bitmap
import android.os.SystemClock

data class NowPlaying(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val art: Bitmap? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val positionUpdateTime: Long = 0,
    val speed: Float = 1f,
    val isPlaying: Boolean = false,
    val key: String = "",
    val hasTrack: Boolean = false,
) {
    fun currentPositionMs(): Long {
        if (durationMs <= 0) return 0
        var p = positionMs
        if (isPlaying && positionUpdateTime > 0) {
            p += ((SystemClock.elapsedRealtime() - positionUpdateTime) * speed).toLong()
        }
        return p.coerceIn(0, durationMs)
    }

    fun progressPermille(): Int =
        if (durationMs <= 0) 0 else ((currentPositionMs() * 1000) / durationMs).toInt().coerceIn(0, 1000)
}

/** Process-wide latest state, written by the listener service, read by the widget. */
object NowPlayingStore {
    @Volatile
    var current: NowPlaying = NowPlaying()
}
