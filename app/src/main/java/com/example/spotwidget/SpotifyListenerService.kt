package com.example.spotwidget

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import java.net.URL
import kotlin.concurrent.thread

/**
 * Notification-access service. Holding this permission lets us read Spotify's media session
 * (track, album art, position, play state) and control it. No Spotify API key / login needed.
 */
class SpotifyListenerService : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var artCache: Pair<String, Bitmap>? = null
    private var loadingKey: String? = null
    private var sessionsRegistered = false

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { refresh() }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() = refresh()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val ctx = this@SpotifyListenerService
            val np = NowPlayingStore.current
            val s = WidgetSettings.load(ctx)
            if (!np.isPlaying || !s.showProgress) return
            val pm = ctx.getSystemService(PowerManager::class.java)
            if (pm.isInteractive) SpotifyWidgetProvider.updateProgress(ctx.applicationContext)
            handler.postDelayed(this, s.tickMs.toLong())
        }
    }

    override fun onListenerConnected() {
        instance = this
        try {
            getSystemService(MediaSessionManager::class.java)
                .addOnActiveSessionsChangedListener(sessionsListener, Spotify.listenerComponent(this), handler)
            sessionsRegistered = true
        } catch (e: SecurityException) {
            // permission revoked
        }
        refresh()
    }

    override fun onListenerDisconnected() {
        cleanup()
        try {
            requestRebind(ComponentName(this, SpotifyListenerService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName !in Spotify.PACKAGES) return
        val np = NowPlayingStore.current
        if (np.hasTrack && np.art == null) handler.post { refresh() }
    }

    private fun cleanup() {
        instance = null
        handler.removeCallbacks(ticker)
        detach()
        if (sessionsRegistered) {
            try {
                getSystemService(MediaSessionManager::class.java)
                    .removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
            }
            sessionsRegistered = false
        }
    }

    private fun attach(c: MediaController) {
        if (controller?.sessionToken == c.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = c
        c.registerCallback(callback, handler)
    }

    private fun detach() {
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun refresh() {
        val c = Spotify.findController(this)
        if (c == null) {
            detach()
            push(NowPlayingStore.current.copy(isPlaying = false))
            return
        }
        attach(c)
        val m = c.metadata
        val key = Spotify.keyOf(m)
        var art = Spotify.bitmapFrom(m)
        if (art != null) {
            artCache = key to art
        } else {
            art = artCache?.takeIf { it.first == key }?.second
            if (art == null) {
                art = notificationArt(m?.getString(MediaMetadata.METADATA_KEY_TITLE))
                if (art != null) artCache = key to art else loadArtFromUri(m, key)
            }
        }
        push(Spotify.snapshot(c, art))
    }

    private fun push(np: NowPlaying) {
        NowPlayingStore.current = np
        SpotifyWidgetProvider.updateAll(applicationContext)
        scheduleTicker()
    }

    fun scheduleTicker() {
        handler.removeCallbacks(ticker)
        val s = WidgetSettings.load(this)
        if (NowPlayingStore.current.isPlaying && s.showProgress) {
            handler.postDelayed(ticker, s.tickMs.toLong())
        }
    }

    /** Fallback: Spotify's media notification carries the album art as its large icon. */
    private fun notificationArt(title: String?): Bitmap? = try {
        activeNotifications
            ?.firstOrNull {
                it.packageName in Spotify.PACKAGES &&
                    (title == null || it.notification.extras
                        .getCharSequence(Notification.EXTRA_TITLE)?.toString() == title)
            }
            ?.notification?.getLargeIcon()?.loadDrawable(this)?.toBitmap()
    } catch (e: Exception) {
        null
    }

    /** Last resort: fetch the art from the metadata URI (spotify:image:ID maps to i.scdn.co). */
    private fun loadArtFromUri(m: MediaMetadata?, key: String) {
        if (m == null || loadingKey == key) return
        val raw = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: m.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            ?: return
        loadingKey = key
        thread {
            val bmp: Bitmap? = try {
                val url = if (raw.startsWith("spotify:image:"))
                    "https://i.scdn.co/image/" + raw.removePrefix("spotify:image:") else raw
                if (url.startsWith("http")) {
                    URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                } else {
                    contentResolver.openInputStream(Uri.parse(url))?.use { BitmapFactory.decodeStream(it) }
                }
            } catch (e: Exception) {
                null
            }
            handler.post {
                loadingKey = null
                if (bmp != null && NowPlayingStore.current.key == key) {
                    artCache = key to bmp
                    push(NowPlayingStore.current.copy(art = bmp))
                }
            }
        }
    }

    companion object {
        @Volatile
        var instance: SpotifyListenerService? = null

        /** Make sure the service is alive and its ticker matches current settings. */
        fun poke(ctx: Context) {
            val i = instance
            if (i != null) {
                i.handler.post { i.scheduleTicker() }
            } else if (Spotify.hasAccess(ctx)) {
                try {
                    requestRebind(Spotify.listenerComponent(ctx))
                } catch (_: Exception) {
                }
            }
        }
    }
}
