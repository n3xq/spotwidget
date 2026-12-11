package com.example.spotwidget

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import androidx.core.app.NotificationManagerCompat

object Spotify {
    val PACKAGES = listOf("com.spotify.music", "com.spotify.lite")

    fun listenerComponent(ctx: Context) = ComponentName(ctx, SpotifyListenerService::class.java)

    fun hasAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun findController(ctx: Context): MediaController? = try {
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        msm.getActiveSessions(listenerComponent(ctx))
            .filter { it.packageName in PACKAGES }
            .sortedByDescending { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            .firstOrNull()
    } catch (e: SecurityException) {
        null
    }

    fun bitmapFrom(m: MediaMetadata?): Bitmap? = m?.let {
        it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    fun keyOf(m: MediaMetadata?): String =
        (m?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: "") + "|" +
            (m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "") + "|" +
            (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "") + "|" +
            (m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "")

    fun snapshot(c: MediaController, art: Bitmap?): NowPlaying {
        val m = c.metadata
        val s = c.playbackState
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val st = s?.state
        return NowPlaying(
            title = title,
            artist = artist,
            album = m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            art = art,
            durationMs = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
            positionMs = s?.position ?: 0,
            positionUpdateTime = s?.lastPositionUpdateTime ?: 0,
            speed = s?.playbackSpeed ?: 1f,
            isPlaying = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING,
            key = keyOf(m),
            hasTrack = title.isNotBlank(),
        )
    }

    fun openSpotifyIntent(ctx: Context): PendingIntent {
        val intent = PACKAGES.firstNotNullOfOrNull { ctx.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(ctx, MainActivity::class.java)
        return PendingIntent.getActivity(
            ctx, 100, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
