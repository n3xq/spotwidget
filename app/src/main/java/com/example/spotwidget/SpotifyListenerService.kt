package com.example.spotwidget

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
 *
 * Battery notes: everything is event-driven; the only timer is the progress ticker, which runs
 * only while music is playing AND the screen is on. While the screen is off nothing is redrawn.
 */
class SpotifyListenerService : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var meta: MediaMetadata? = null
    private var pstate: PlaybackState? = null
    private var artCache: Pair<String, Bitmap>? = null
    private var loadingKey: String? = null
    private var sessionsRegistered = false
    private var screenRegistered = false
    private var tickerPending = false

    private fun interactive() = getSystemService(PowerManager::class.java).isInteractive

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { refresh() }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            meta = metadata
            apply()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pstate = state
            apply()
        }

        override fun onSessionDestroyed() = refresh()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    handler.removeCallbacks(ticker)
                    tickerPending = false
                }
                Intent.ACTION_SCREEN_ON -> {
                    SpotifyWidgetProvider.updateAll(applicationContext) // catch up once
                    scheduleTicker()
                }
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            tickerPending = false
            val ctx = this@SpotifyListenerService
            val np = NowPlayingStore.current
            val s = WidgetSettings.load(ctx)
            if (!np.isPlaying || !s.showProgress || !interactive()) return
            SpotifyWidgetProvider.updateProgress(ctx.applicationContext)
            tickerPending = true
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
        if (!screenRegistered) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            screenRegistered = true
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
        if (np.hasTrack && np.art == null) handler.post { apply() }
    }

    private fun cleanup() {
        instance = null
        handler.removeCallbacks(ticker)
        tickerPending = false
        detach()
        if (sessionsRegistered) {
            try {
                getSystemService(MediaSessionManager::class.java)
                    .removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
            }
            sessionsRegistered = false
        }
        if (screenRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenRegistered = false
        }
    }

    private fun attach(c: MediaController) {
        controller?.unregisterCallback(callback)
        controller = c
        c.registerCallback(callback, handler)
    }

    private fun detach() {
        controller?.unregisterCallback(callback)
        controller = null
    }

    /** Re-sync with whatever Spotify session exists. Only hits the binder when the session changed. */
    private fun refresh() {
        val c = Spotify.findController(this)
        if (c == null) {
            detach()
            meta = null
            pstate = null
            push(NowPlayingStore.current.copy(isPlaying = false))
            return
        }
        if (controller?.sessionToken != c.sessionToken) {
            attach(c)
            meta = c.metadata
            pstate = c.playbackState
        }
        apply()
    }

    /** Builds the state from the cached metadata/playback state delivered by the callbacks. */
    private fun apply() {
        if (controller == null) return
        val m = meta
        val key = Spotify.keyOf(m)
        var art = Spotify.bitmapFrom(m)?.let { soft(it) }
            ?: artCache?.takeIf { it.first == key }?.second
        if (art == null) {
            art = notificationArt(m?.getString(MediaMetadata.METADATA_KEY_TITLE))?.let { soft(it) }
            if (art == null) loadArtFromUri(m, key)
        }
        if (art != null) artCache = key to art
        push(Spotify.snapshot(m, pstate, art))
    }

    private fun push(np: NowPlaying) {
        val prev = NowPlayingStore.current
        NowPlayingStore.current = np
        if (interactive()) {
            val visual = prev.key != np.key || prev.isPlaying != np.isPlaying ||
                prev.hasTrack != np.hasTrack || prev.art !== np.art
            if (visual) SpotifyWidgetProvider.updateAll(applicationContext)
            else SpotifyWidgetProvider.updateProgress(applicationContext)
        }
        scheduleTicker()
    }

    /**
     * Starts the progress ticker if it isn't already running (and music is playing, screen on).
     * Pass reset = true only when the interval setting changed.
     */
    fun scheduleTicker(reset: Boolean = false) {
        val s = WidgetSettings.load(this)
        val wanted = NowPlayingStore.current.isPlaying && s.showProgress && interactive()
        if (!wanted) {
            handler.removeCallbacks(ticker)
            tickerPending = false
            return
        }
        if (reset) {
            handler.removeCallbacks(ticker)
            tickerPending = false
        }
        if (!tickerPending) {
            tickerPending = true
            handler.postDelayed(ticker, s.tickMs.toLong())
        }
    }

    /** Hardware bitmaps can't be drawn onto a software canvas, so always keep a software copy. */
    private fun soft(b: Bitmap): Bitmap =
        if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) ?: b else b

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
                    val sb = soft(bmp)
                    artCache = key to sb
                    push(NowPlayingStore.current.copy(art = sb))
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
                i.handler.post { i.scheduleTicker(reset = true) }
            } else if (Spotify.hasAccess(ctx)) {
                try {
                    requestRebind(Spotify.listenerComponent(ctx))
                } catch (_: Exception) {
                }
            }
        }
    }
}
