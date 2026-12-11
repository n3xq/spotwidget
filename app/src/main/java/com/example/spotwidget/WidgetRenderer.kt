package com.example.spotwidget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

/** Builds the RemoteViews for the widget (also used for the live preview inside the app). */
object WidgetRenderer {
    const val ACTION_PLAY_PAUSE = "com.example.spotwidget.PLAY_PAUSE"
    const val ACTION_NEXT = "com.example.spotwidget.NEXT"
    const val ACTION_PREV = "com.example.spotwidget.PREV"

    fun build(ctx: Context, s: WidgetSettings, np: NowPlaying, wDp: Int, hDp: Int): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.widget_spotify)
        val density = ctx.resources.displayMetrics.density

        // ----- background -----
        val (bg, bgDark) = makeBackground(s, np.art, wDp, hDp, density)
        rv.setImageViewBitmap(R.id.bg, bg)
        val text = if (s.autoText) (if (bgDark) Color.WHITE else 0xFF121212.toInt()) else s.textColor
        val tint = ColorStateList.valueOf(text)

        // ----- album art -----
        rv.setViewVisibility(R.id.art, if (s.showArt) View.VISIBLE else View.GONE)
        if (s.showArt) {
            val artDp = (hDp - 24).coerceIn(48, 150)
            rv.setViewLayoutWidth(R.id.art, artDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            rv.setViewLayoutHeight(R.id.art, artDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            val px = (artDp * min(density, 3f)).toInt()
            rv.setImageViewBitmap(R.id.art, roundedArt(np.art, px, s.artCorner * min(density, 3f)))
        }

        // ----- text -----
        rv.setViewVisibility(R.id.title, if (s.showTitle) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.artist, if (s.showArtist) View.VISIBLE else View.GONE)
        rv.setTextViewText(R.id.title, if (np.hasTrack) np.title else "Nothing playing")
        rv.setTextViewText(R.id.artist, if (np.hasTrack) np.artist else "Play something on Spotify")
        rv.setTextColor(R.id.title, text)
        rv.setTextColor(R.id.artist, ColorUtils.setAlphaComponent(text, 0xB3))
        rv.setTextViewTextSize(R.id.title, TypedValue.COMPLEX_UNIT_SP, s.titleSize.toFloat())
        rv.setTextViewTextSize(R.id.artist, TypedValue.COMPLEX_UNIT_SP, s.artistSize.toFloat())

        // ----- controls -----
        val anyControls = s.showPlayPause || s.showSkip
        rv.setViewVisibility(R.id.controls, if (anyControls) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.prev, if (s.showSkip) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.next, if (s.showSkip) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.playpause, if (s.showPlayPause) View.VISIBLE else View.GONE)
        rv.setImageViewResource(R.id.playpause, if (np.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        for (id in intArrayOf(R.id.prev, R.id.playpause, R.id.next)) {
            rv.setColorStateList(id, "setImageTintList", tint)
        }
        rv.setOnClickPendingIntent(R.id.prev, broadcast(ctx, ACTION_PREV, 1))
        rv.setOnClickPendingIntent(R.id.playpause, broadcast(ctx, ACTION_PLAY_PAUSE, 2))
        rv.setOnClickPendingIntent(R.id.next, broadcast(ctx, ACTION_NEXT, 3))

        // ----- progress -----
        rv.setViewVisibility(R.id.progress, if (s.showProgress) View.VISIBLE else View.GONE)
        rv.setProgressBar(R.id.progress, 1000, np.progressPermille(), false)
        rv.setColorStateList(R.id.progress, "setProgressTintList", ColorStateList.valueOf(s.accentColor))
        rv.setColorStateList(
            R.id.progress, "setProgressBackgroundTintList",
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(text, 0x40))
        )

        // tap anywhere else -> open Spotify
        rv.setOnClickPendingIntent(R.id.root, Spotify.openSpotifyIntent(ctx))
        return rv
    }

    /** Lightweight update used by the 1-second ticker: only the progress bar changes. */
    fun progressOnly(ctx: Context, np: NowPlaying): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.widget_spotify).apply {
            setProgressBar(R.id.progress, 1000, np.progressPermille(), false)
        }

    private fun broadcast(ctx: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, SpotifyWidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    // ---------------------------------------------------------------- drawing

    private var bgKey: List<Any?>? = null
    private var bgCached: Pair<Bitmap, Boolean>? = null
    private var artKey: List<Any?>? = null
    private var artCached: Bitmap? = null

    private fun makeBackground(
        s: WidgetSettings, art: Bitmap?, wDp: Int, hDp: Int, density: Float
    ): Pair<Bitmap, Boolean> {
        val key = listOf(s.bgStyle, s.bgColor, s.bgOpacity, s.blur, s.dim, s.cornerRadius, wDp, hDp, density, art)
        val hit = bgCached
        if (hit != null && key == bgKey) return hit
        val made = try {
            drawBackground(s, art, wDp, hDp, density)
        } catch (e: Exception) {
            drawBackground(s.copy(bgStyle = 0), null, wDp, hDp, density)
        }
        bgKey = key
        bgCached = made
        return made
    }

    private fun drawBackground(
        s: WidgetSettings, art: Bitmap?, wDp: Int, hDp: Int, density: Float
    ): Pair<Bitmap, Boolean> {
        val scale = min(density, 480f / max(wDp, 1))
        val w = max(2, (wDp * scale).toInt())
        val h = max(2, (hDp * scale).toInt())
        val content = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(content)
        val dark: Boolean

        when {
            s.bgStyle == 2 && art != null -> {
                c.drawBitmap(blurredCover(art, w, h, s.blur), 0f, 0f, null)
                c.drawColor(Color.argb(s.dim.coerceIn(0, 90) * 255 / 100, 0, 0, 0))
                val shown = ColorUtils.blendARGB(averageColor(art), Color.BLACK, s.dim.coerceIn(0, 90) / 100f)
                dark = ColorUtils.calculateLuminance(shown) < 0.5
            }
            s.bgStyle == 1 && art != null -> {
                val col = ColorUtils.blendARGB(averageColor(art), Color.BLACK, 0.3f)
                c.drawColor(col)
                dark = ColorUtils.calculateLuminance(col) < 0.5
            }
            else -> {
                c.drawColor(s.bgColor or 0xFF000000.toInt())
                dark = ColorUtils.calculateLuminance(s.bgColor) < 0.5
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val r = s.cornerRadius * scale
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(s.bgOpacity.coerceIn(0, 100) * 255 / 100, 0, 0, 0)
        }
        oc.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, mask)
        val src = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        oc.drawBitmap(content, 0f, 0f, src)
        return out to dark
    }


    /** Centre-crops the art to the widget's aspect ratio (no stretching), then blurs it. */
    private fun blurredCover(art: Bitmap, w: Int, h: Int, blur: Int): Bitmap {
        val aspect = w.toFloat() / h
        var cw = art.width
        var ch = (cw / aspect).toInt()
        if (ch > art.height) { ch = art.height; cw = (ch * aspect).toInt() }
        cw = cw.coerceAtLeast(1); ch = ch.coerceAtLeast(1)
        val crop = Bitmap.createBitmap(art, (art.width - cw) / 2, (art.height - ch) / 2, cw, ch)

        if (blur <= 0) return Bitmap.createScaledBitmap(crop, w, h, true)

        val tw = 96
        val th = max(2, (tw / aspect).toInt())
        var small = crop
        while (small.width > tw * 2) {
            small = Bitmap.createScaledBitmap(small, small.width / 2, max(2, small.height / 2), true)
        }
        small = Bitmap.createScaledBitmap(small, tw, th, true)
        val px = IntArray(tw * th)
        small.getPixels(px, 0, tw, 0, 0, tw, th)
        val r = max(1, Math.round(blur.coerceIn(0, 100) / 100f * 16f))
        repeat(3) { boxBlur(px, tw, th, r) }
        val blurred = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        blurred.setPixels(px, 0, tw, 0, 0, tw, th)
        return Bitmap.createScaledBitmap(blurred, w, h, true)
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        blurPass(px, tmp, w, h, r, true)
        blurPass(tmp, px, w, h, r, false)
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (l in 0 until lines) {
            fun idx(i: Int): Int {
                val k = i.coerceIn(0, len - 1)
                return if (horizontal) l * w + k else k * w + l
            }
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
            }
            for (i in 0 until len) {
                dst[idx(i)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val a = src[idx(i + r + 1)]
                val b = src[idx(i - r)]
                sr += ((a shr 16) and 255) - ((b shr 16) and 255)
                sg += ((a shr 8) and 255) - ((b shr 8) and 255)
                sb += (a and 255) - (b and 255)
            }
        }
    }

    private fun roundedArt(src: Bitmap?, size: Int, radius: Float): Bitmap {
        val key = listOf(src, size, radius)
        val hit = artCached
        if (hit != null && key == artKey) return hit
        val made = try {
            drawArt(src, size, radius)
        } catch (e: Exception) {
            drawArt(null, size, radius)
        }
        artKey = key
        artCached = made
        return made
    }

    private fun drawArt(src: Bitmap?, size: Int, radius: Float): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), radius, radius, p)
        if (src != null) {
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            p.isFilterBitmap = true
            val side = min(src.width, src.height)
            val sx = (src.width - side) / 2
            val sy = (src.height - side) / 2
            c.drawBitmap(src, Rect(sx, sy, sx + side, sy + side), Rect(0, 0, size, size), p)
        } else {
            c.drawColor(0x55888888, PorterDuff.Mode.SRC_ATOP)
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xCCFFFFFF.toInt()
                textSize = size * 0.5f
                textAlign = Paint.Align.CENTER
            }
            c.drawText("\u266A", size / 2f, size / 2f - (t.descent() + t.ascent()) / 2f, t)
        }
        return out
    }

    private fun averageColor(bmp: Bitmap): Int {
        val tiny = Bitmap.createScaledBitmap(bmp, 16, 16, true)
        val px = IntArray(256)
        tiny.getPixels(px, 0, 16, 0, 0, 16, 16)
        var r = 0L; var g = 0L; var b = 0L
        for (p in px) { r += Color.red(p); g += Color.green(p); b += Color.blue(p) }
        return Color.rgb((r / 256).toInt(), (g / 256).toInt(), (b / 256).toInt())
    }
}
