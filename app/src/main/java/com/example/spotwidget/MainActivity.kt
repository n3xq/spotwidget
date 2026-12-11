package com.example.spotwidget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private var hasAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            val ctx = LocalContext.current
            MaterialTheme(colorScheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SettingsScreen(hasAccess)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = Spotify.hasAccess(this)
        if (hasAccess) SpotifyListenerService.poke(this)
        if (WidgetSettings.load(this).keepAlive) KeepAliveService.start(this)
    }
}

private const val PREVIEW_W = 320
private const val PREVIEW_H = 120

private fun demoNowPlaying(): NowPlaying {
    val bmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
    val p = Paint().apply {
        shader = LinearGradient(0f, 0f, 300f, 300f, 0xFF7F00FF.toInt(), 0xFF00C6FF.toInt(), Shader.TileMode.CLAMP)
    }
    Canvas(bmp).drawRect(0f, 0f, 300f, 300f, p)
    return NowPlaying(
        title = "Song Title", artist = "Artist Name", album = "Album", art = bmp,
        durationMs = 210_000, positionMs = 75_000, positionUpdateTime = SystemClock.elapsedRealtime(),
        speed = 0f, isPlaying = true, key = "demo", hasTrack = true,
    )
}

@Composable
fun SettingsScreen(hasAccess: Boolean) {
    val ctx = LocalContext.current
    var s by remember { mutableStateOf(WidgetSettings.load(ctx)) }
    fun upd(n: WidgetSettings) {
        s = n
        n.save(ctx)
        SpotifyWidgetProvider.updateAll(ctx)
        SpotifyListenerService.poke(ctx)
    }

    val demo = remember { demoNowPlaying() }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val np = remember(tick) { NowPlayingStore.current.takeIf { it.hasTrack } ?: demo }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Spotify Widget", style = MaterialTheme.typography.headlineMedium)

        if (!hasAccess) {
            Section("1. Allow notification access") {
                Text("Needed to read the current Spotify song, album art and progress, and to control playback. Nothing leaves your phone.")
                Button(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Open notification access") }
                Text("If the switch is greyed out (\"Restricted setting\"): open App info for this app, tap the \u22EE menu, choose \"Allow restricted settings\", then try again.")
                OutlinedButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Open App info") }
            }
        }

        Section("Live preview") {
            val rv = WidgetRenderer.build(ctx, s, np, PREVIEW_W, PREVIEW_H)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { FrameLayout(it) },
                    update = { fl ->
                        fl.removeAllViews()
                        fl.addView(rv.apply(fl.context, fl))
                    },
                    modifier = Modifier.size(PREVIEW_W.dp, PREVIEW_H.dp)
                )
            }
            val awm = AppWidgetManager.getInstance(ctx)
            if (awm.isRequestPinAppWidgetSupported) {
                OutlinedButton(onClick = {
                    awm.requestPinAppWidget(ComponentName(ctx, SpotifyWidgetProvider::class.java), null, null)
                }) { Text("Add widget to home screen") }
            }
            Text("Or long-press the home screen \u2192 Widgets \u2192 Spotify Widget. The widget can be resized.")
        }

        Section("Elements") {
            SwitchRow("Album art", s.showArt) { upd(s.copy(showArt = it)) }
            SwitchRow("Song title", s.showTitle) { upd(s.copy(showTitle = it)) }
            SwitchRow("Artist", s.showArtist) { upd(s.copy(showArtist = it)) }
            SwitchRow("Play / pause button", s.showPlayPause) { upd(s.copy(showPlayPause = it)) }
            SwitchRow("Previous / next buttons", s.showSkip) { upd(s.copy(showSkip = it)) }
            SwitchRow("Progress bar", s.showProgress) { upd(s.copy(showProgress = it)) }
        }

        Section("Shape & background") {
            SliderRow("Widget corner radius", s.cornerRadius, 0, 40, " dp") { upd(s.copy(cornerRadius = it)) }
            SliderRow("Album art corner radius", s.artCorner, 0, 60, " dp") { upd(s.copy(artCorner = it)) }
            ChoiceRow("Background", listOf("Solid colour", "Album colour", "Blurred album art"), s.bgStyle) {
                upd(s.copy(bgStyle = it))
            }
            if (s.bgStyle == 2) {
                SliderRow("Blur amount", s.blur, 0, 100, " %") { upd(s.copy(blur = it)) }
                SliderRow("Darkness overlay", s.dim, 0, 90, " %") { upd(s.copy(dim = it)) }
            }
            if (s.bgStyle == 0) ColorRow("Background colour", s.bgColor) { upd(s.copy(bgColor = it)) }
            SliderRow("Background opacity", s.bgOpacity, 0, 100, " %") { upd(s.copy(bgOpacity = it)) }
        }

        Section("Colours & text") {
            SwitchRow("Auto text colour (light/dark)", s.autoText) { upd(s.copy(autoText = it)) }
            if (!s.autoText) ColorRow("Text & icon colour", s.textColor) { upd(s.copy(textColor = it)) }
            ColorRow("Progress bar colour", s.accentColor) { upd(s.copy(accentColor = it)) }
            SliderRow("Title size", s.titleSize, 10, 26, " sp") { upd(s.copy(titleSize = it)) }
            SliderRow("Artist size", s.artistSize, 8, 22, " sp") { upd(s.copy(artistSize = it)) }
        }

        Section("Progress bar refresh") {
            val opts = listOf(500, 1000, 2000, 5000)
            ChoiceRow("Update every", listOf("0.5 s", "1 s", "2 s (balanced)", "5 s (battery saver)"), opts.indexOf(s.tickMs).coerceAtLeast(0)) {
                upd(s.copy(tickMs = opts[it]))
            }
            Text("Slower = less battery. Song changes and play/pause always update instantly, and nothing updates while the screen is off.")
            val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            SwitchRow("Keep-alive notification (fixes HyperOS stalling)", s.keepAlive) { on ->
                upd(s.copy(keepAlive = on))
                if (on) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    KeepAliveService.start(ctx)
                } else KeepAliveService.stop(ctx)
            }
            Text("Shows a tiny silent notification so HyperOS keeps the app awake. Re-open this app once after a reboot.")
        }

        Section("Xiaomi / HyperOS tips") {
            Text("\u2022 Settings \u2192 Apps \u2192 Permissions \u2192 Autostart: enable this app.")
            Text("\u2022 App info \u2192 Battery saver: set to \"No restrictions\".")
            Text("\u2022 Open the Recents screen, long-press this app card and tap the lock icon so it isn't killed.")
        }
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SliderRow(label: String, value: Int, min: Int, max: Int, unit: String = "", onChange: (Int) -> Unit) {
    Column {
        Text("$label: $value$unit")
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat()
        )
    }
}

@Composable
fun ChoiceRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { i, o ->
                FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(o) })
            }
        }
    }
}

private val SWATCHES = listOf(
    0xFF1DB954, 0xFFFFFFFF, 0xFF121212, 0xFFE91E63, 0xFFFF9800,
    0xFFFFEB3B, 0xFF2196F3, 0xFF9C27B0, 0xFF00BCD4, 0xFFF44336
).map { it.toInt() }

@Composable
fun ColorRow(label: String, color: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SWATCHES.forEach { c ->
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                        .border(if (c == color) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable { onChange(c) }
                )
            }
        }
        var hex by remember(color) { mutableStateOf(String.format("%06X", color and 0xFFFFFF)) }
        OutlinedTextField(
            value = hex,
            onValueChange = { v ->
                val t = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                hex = t
                if (t.length == 6) onChange(("FF" + t).toLong(16).toInt())
            },
            label = { Text("Hex colour") },
            prefix = { Text("#") },
            singleLine = true
        )
    }
}
