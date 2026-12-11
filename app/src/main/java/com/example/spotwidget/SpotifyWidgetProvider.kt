package com.example.spotwidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.PlaybackState
import android.view.KeyEvent

class SpotifyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        // cold start: read whatever Spotify is doing right now
        if (!NowPlayingStore.current.hasTrack) {
            Spotify.findController(context)?.let {
                val m = it.metadata
                NowPlayingStore.current = Spotify.snapshot(m, it.playbackState, Spotify.bitmapFrom(m))
            }
        }
        ids.forEach { updateOne(context, mgr, it) }
        SpotifyListenerService.poke(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle?
    ) {
        updateOne(context, mgr, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != WidgetRenderer.ACTION_PLAY_PAUSE &&
            action != WidgetRenderer.ACTION_NEXT &&
            action != WidgetRenderer.ACTION_PREV
        ) return

        val c = Spotify.findController(context)
        if (c != null) {
            val t = c.transportControls
            when (action) {
                WidgetRenderer.ACTION_PLAY_PAUSE -> {
                    val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
                    if (playing) t.pause() else t.play()
                    // optimistic UI; the session callback corrects it if needed
                    NowPlayingStore.current = NowPlayingStore.current.copy(isPlaying = !playing)
                    updateAll(context)
                }
                WidgetRenderer.ACTION_NEXT -> t.skipToNext()
                WidgetRenderer.ACTION_PREV -> t.skipToPrevious()
            }
        } else {
            // no live session: fall back to a media key
            val code = when (action) {
                WidgetRenderer.ACTION_NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
                WidgetRenderer.ACTION_PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            val am = context.getSystemService(AudioManager::class.java)
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    companion object {
        private fun ids(ctx: Context, mgr: AppWidgetManager) =
            mgr.getAppWidgetIds(ComponentName(ctx, SpotifyWidgetProvider::class.java))

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            ids(ctx, mgr).forEach { updateOne(ctx, mgr, it) }
        }

        fun updateOne(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val o = mgr.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 250
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 } ?: 110
            val rv = WidgetRenderer.build(ctx, WidgetSettings.load(ctx), NowPlayingStore.current, w, h)
            mgr.updateAppWidget(id, rv)
        }

        fun updateProgress(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = ids(ctx, mgr)
            if (ids.isEmpty()) return
            mgr.partiallyUpdateAppWidget(ids, WidgetRenderer.progressOnly(ctx, NowPlayingStore.current))
        }
    }
}
