package com.example.spotwidget

import android.content.Context
import android.graphics.Color

data class WidgetSettings(
    // elements
    val showArt: Boolean = true,
    val showTitle: Boolean = true,
    val showArtist: Boolean = true,
    val showPlayPause: Boolean = true,
    val showSkip: Boolean = true,
    val showProgress: Boolean = true,
    // album art
    val artCorner: Int = 14,
    // background: 0 = solid colour, 1 = album colour, 2 = blurred album art
    val bgStyle: Int = 2,
    val bgColor: Int = 0xFF121212.toInt(),
    val bgOpacity: Int = 100,
    val blur: Int = 60,
    val dim: Int = 45,
    val cornerRadius: Int = 24,
    // colours
    val autoText: Boolean = true,
    val textColor: Int = Color.WHITE,
    val accentColor: Int = 0xFF1DB954.toInt(),
    // text
    val titleSize: Int = 16,
    val artistSize: Int = 13,
    // progress refresh interval
    val tickMs: Int = 1000,
    val keepAlive: Boolean = false,
) {
    fun save(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("showArt", showArt)
            .putBoolean("showTitle", showTitle)
            .putBoolean("showArtist", showArtist)
            .putBoolean("showPlayPause", showPlayPause)
            .putBoolean("showSkip", showSkip)
            .putBoolean("showProgress", showProgress)
            .putInt("artCorner", artCorner)
            .putInt("bgStyle", bgStyle)
            .putInt("bgColor", bgColor)
            .putInt("bgOpacity", bgOpacity)
            .putInt("blur", blur)
            .putInt("dim", dim)
            .putInt("cornerRadius", cornerRadius)
            .putBoolean("autoText", autoText)
            .putInt("textColor", textColor)
            .putInt("accentColor", accentColor)
            .putInt("titleSize", titleSize)
            .putInt("artistSize", artistSize)
            .putInt("tick2", tickMs)
            .putBoolean("keepAlive", keepAlive)
            .apply()
    }

    companion object {
        private const val PREFS = "widget_settings"

        fun load(ctx: Context): WidgetSettings {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = WidgetSettings()
            return WidgetSettings(
                showArt = p.getBoolean("showArt", d.showArt),
                showTitle = p.getBoolean("showTitle", d.showTitle),
                showArtist = p.getBoolean("showArtist", d.showArtist),
                showPlayPause = p.getBoolean("showPlayPause", d.showPlayPause),
                showSkip = p.getBoolean("showSkip", d.showSkip),
                showProgress = p.getBoolean("showProgress", d.showProgress),
                artCorner = p.getInt("artCorner", d.artCorner),
                bgStyle = p.getInt("bgStyle", d.bgStyle),
                bgColor = p.getInt("bgColor", d.bgColor),
                bgOpacity = p.getInt("bgOpacity", d.bgOpacity),
                blur = p.getInt("blur", d.blur),
                dim = p.getInt("dim", d.dim),
                cornerRadius = p.getInt("cornerRadius", d.cornerRadius),
                autoText = p.getBoolean("autoText", d.autoText),
                textColor = p.getInt("textColor", d.textColor),
                accentColor = p.getInt("accentColor", d.accentColor),
                titleSize = p.getInt("titleSize", d.titleSize),
                artistSize = p.getInt("artistSize", d.artistSize),
                tickMs = p.getInt("tick2", d.tickMs),
                keepAlive = p.getBoolean("keepAlive", d.keepAlive),
            )
        }
    }
}
