package com.gabrielmutseriwa.colortune

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val Accent = Color(0xFF7FB2FF)
private val CardBg = Color(0xFF181B22)
private val Muted = Color(0xFF9AA3B2)

class MainActivity : ComponentActivity() {
    companion object { const val EXTRA_TAB = "tab" }

    private var player: ExoPlayer? = null
    private val incoming = mutableStateOf<Pair<Uri, Boolean>?>(null)
    private val tab = mutableIntStateOf(0)
    val overlayAllowed = mutableStateOf(false)

    fun player(): ExoPlayer = player ?: ExoPlayer.Builder(this).build().also {
        it.repeatMode = Player.REPEAT_MODE_ALL
        player = it
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, surface = Color(0xFF0E1014), background = Color(0xFF0E1014))) {
                App(this, tab.intValue, { tab.intValue = it }, incoming.value) { incoming.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.hasExtra(EXTRA_TAB)) tab.intValue = intent.getIntExtra(EXTRA_TAB, 0)
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            else -> null
        }
        if (uri != null) {
            val type = intent.type ?: contentResolver.getType(uri) ?: ""
            incoming.value = uri to type.startsWith("video")
            tab.intValue = 0
        }
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed.value = Settings.canDrawOverlays(this)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}

@Composable
private fun App(act: MainActivity, tab: Int, setTab: (Int) -> Unit, incoming: Pair<Uri, Boolean>?, consumed: () -> Unit) {
    Scaffold(
        containerColor = Color(0xFF0E1014),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF14171D)) {
                NavigationBarItem(
                    selected = tab == 0, onClick = { setTab(0) },
                    icon = { Icon(painterResource(R.drawable.ic_tab_media), null) }, label = { Text("Media") },
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { setTab(1) },
                    icon = { Icon(painterResource(R.drawable.ic_tab_screen), null) }, label = { Text("Screen") },
                )
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) MediaScreen(act, incoming, consumed) else ScreenFilterScreen(act)
        }
    }
}

// ───────────────────────────── Media tab ─────────────────────────────

private class SliderSpec(
    val label: String, val min: Float, val max: Float, val default: Float,
    val get: (ColorParams) -> Float, val set: (ColorParams, Float) -> ColorParams,
    val needsFull: Boolean = false, val fmt: (Float) -> String = { pct(it) },
)

private fun pct(v: Float) = (if (v > 0) "+" else "") + (v * 100).roundToInt()

private val SLIDERS = listOf(
    SliderSpec("Brightness", -1f, 1f, 0f, { it.brightness }, { p, v -> p.copy(brightness = v) }),
    SliderSpec("Contrast", -1f, 1f, 0f, { it.contrast }, { p, v -> p.copy(contrast = v) }),
    SliderSpec("Gamma", 0.4f, 2.5f, 1f, { it.gamma }, { p, v -> p.copy(gamma = v) }, needsFull = true, fmt = { "%.2f".format(it) }),
    SliderSpec("Saturation", -1f, 1f, 0f, { it.saturation }, { p, v -> p.copy(saturation = v) }),
    SliderSpec("Vibrance", -1f, 1f, 0f, { it.vibrance }, { p, v -> p.copy(vibrance = v) }, needsFull = true),
    SliderSpec("Hue", -180f, 180f, 0f, { it.hue }, { p, v -> p.copy(hue = v) }, fmt = { "${it.roundToInt()}°" }),
    SliderSpec("Temperature", -1f, 1f, 0f, { it.temperature }, { p, v -> p.copy(temperature = v) }),
    SliderSpec("Tint (green ↔ magenta)", -1f, 1f, 0f, { it.tint }, { p, v -> p.copy(tint = v) }),
    SliderSpec("Red", 0f, 2f, 1f, { it.red }, { p, v -> p.copy(red = v) }, fmt = { pct(it - 1f) }),
    SliderSpec("Green", 0f, 2f, 1f, { it.green }, { p, v -> p.copy(green = v) }, fmt = { pct(it - 1f) }),
    SliderSpec("Blue", 0f, 2f, 1f, { it.blue }, { p, v -> p.copy(blue = v) }, fmt = { pct(it - 1f) }),
)

private fun loadCustomPresets(ctx: Context): List<Preset> =
    ctx.getSharedPreferences("presets", Context.MODE_PRIVATE).getStringSet("custom", emptySet())!!
        .mapNotNull { line ->
            val i = line.indexOf('\t'); if (i < 0) return@mapNotNull null
            ColorParams.decode(line.substring(i + 1))?.let { Preset(line.substring(0, i), it, custom = true) }
        }.sortedBy { it.name }

private fun saveCustomPresets(ctx: Context, list: List<Preset>) {
    ctx.getSharedPreferences("presets", Context.MODE_PRIVATE).edit()
        .putStringSet("custom", list.map { "${it.name}\t${it.params.encode()}" }.toSet()).apply()
}

@OptIn(UnstableApi::class)
@Composable
private fun MediaScreen(act: MainActivity, incoming: Pair<Uri, Boolean>?, consumed: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("media", Context.MODE_PRIVATE) }
    val live = remember { LiveColorEffect(ctx) }

    var uri by remember { mutableStateOf<Uri?>(null) }
    var isVideo by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var params by remember { mutableStateOf(ColorParams.decode(prefs.getString("last", "") ?: "") ?: ColorParams()) }
    var bypass by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(-1f) }
    var transformer by remember { mutableStateOf<Transformer?>(null) }
    var naming by remember { mutableStateOf(false) }
    val custom = remember { mutableStateListOf<Preset>().apply { addAll(loadCustomPresets(ctx)) } }

    fun open(u: Uri, video: Boolean) {
        uri = u; isVideo = video
        if (video) {
            bitmap = null
            act.player().apply { setMediaItem(MediaItem.fromUri(u)); prepare(); play() }
        } else {
            act.player().stop()
            Thread {
                val b = runCatching { MediaExport.loadPreview(ctx, u) }.getOrNull()
                act.runOnUiThread {
                    if (b == null) Toast.makeText(ctx, "Couldn't open that image", Toast.LENGTH_SHORT).show()
                    bitmap = b
                }
            }.start()
        }
    }

    LaunchedEffect(incoming) { incoming?.let { open(it.first, it.second); consumed() } }
    LaunchedEffect(params) { prefs.edit().putString("last", params.encode()).apply() }
    LaunchedEffect(transformer) {
        val t = transformer ?: return@LaunchedEffect
        val holder = ProgressHolder()
        while (transformer === t) {
            if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress / 100f
            delay(300)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) open(u, (ctx.contentResolver.getType(u) ?: "").startsWith("video"))
    }

    Column(Modifier.fillMaxSize()) {
        // Preview
        Box(
            Modifier.fillMaxWidth().height(300.dp).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (uri == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Open a photo or video to adjust its colour", color = Muted, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
                        Text("Open")
                    }
                }
            } else {
                AndroidView(
                    factory = { PreviewHost(it) },
                    modifier = Modifier.fillMaxSize(),
                    update = { host ->
                        if (isVideo) host.showVideo(act.player()) else host.showImage(bitmap)
                        live.apply(host, params, bypass)
                    },
                    onRelease = { it.detachPlayer() },
                )
                if (bypass) {
                    Text(
                        "Original", color = Color.White, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Action row
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) { Text("Open") }
            Surface(
                shape = RoundedCornerShape(20.dp), color = Color(0xFF232733),
                modifier = Modifier.heightIn(min = 40.dp).pointerInput(Unit) {
                    detectTapGestures(onPress = { bypass = true; tryAwaitRelease(); bypass = false })
                },
            ) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { Text("Hold: before", fontSize = 14.sp) }
            }
            Spacer(Modifier.weight(1f))
            Button(
                enabled = uri != null && busy == null,
                onClick = {
                    val u = uri ?: return@Button
                    if (isVideo) {
                        busy = "Saving video…"; progress = 0f
                        transformer = MediaExport.exportVideo(ctx, u, params) { out, err ->
                            transformer = null; busy = null; progress = -1f
                            Toast.makeText(ctx, if (out != null) "Saved to Movies/ColorTune" else "Export failed: $err", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        busy = "Saving photo…"
                        val p = params
                        Thread {
                            val r = runCatching { MediaExport.exportPhoto(ctx, u, p) }
                            act.runOnUiThread {
                                busy = null
                                Toast.makeText(
                                    ctx,
                                    if (r.isSuccess) "Saved to Pictures/ColorTune" else "Export failed: ${r.exceptionOrNull()?.message}",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }.start()
                    }
                },
            ) { Text("Save copy") }
        }
        busy?.let {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(it, color = Muted, fontSize = 12.sp)
                if (progress >= 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // Presets
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp),
        ) {
            items(BUILT_IN_PRESETS + custom, key = { (if (it.custom) "c:" else "b:") + it.name }) { pr ->
                val selected = pr.params == params
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (selected) Accent.copy(alpha = 0.25f) else Color(0xFF232733),
                    modifier = Modifier.heightIn(min = 40.dp).pointerInput(pr) {
                        detectTapGestures(
                            onTap = { params = pr.params },
                            onLongPress = {
                                if (pr.custom) {
                                    custom.remove(pr); saveCustomPresets(ctx, custom)
                                    Toast.makeText(ctx, "Deleted ${pr.name}", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    },
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(pr.name, fontSize = 14.sp, color = if (selected) Accent else Color.White)
                    }
                }
            }
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp), color = Color(0xFF232733),
                    modifier = Modifier.heightIn(min = 40.dp).clickable { naming = true },
                ) { Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { Text("+ Save preset", fontSize = 14.sp, color = Accent) } }
            }
        }

        // Sliders
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (!live.fullPipeline) {
                Text(
                    "Gamma and vibrance need Android 13+ for the live preview; they're still applied to saved photos.",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (isVideo && (params.gamma != 1f || params.vibrance != 0f)) {
                Text(
                    "Saved videos get every control except gamma and vibrance.",
                    color = Color(0xFFFFC266), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            SLIDERS.forEach { s ->
                val v = s.get(params)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(s.fmt(v), fontSize = 13.sp, color = Muted)
                    TextButton(onClick = { params = s.set(params, s.default) }, enabled = v != s.default) { Text("Reset", fontSize = 12.sp) }
                }
                Slider(value = v, onValueChange = { params = s.set(params, it) }, valueRange = s.min..s.max)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { params = ColorParams() }, modifier = Modifier.fillMaxWidth()) { Text("Reset all") }
            Text(
                "Tip: in Gallery, Share a photo or video to ColorTune to open it here. Long-press a saved preset to delete it.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save preset") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.replace("\t", " ").take(24) }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    custom.removeAll { it.name == name.trim() }
                    custom.add(Preset(name.trim(), params, custom = true))
                    saveCustomPresets(ctx, custom)
                    naming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

// ───────────────────────────── Screen tab ─────────────────────────────

@Composable
private fun ScreenFilterScreen(act: MainActivity) {
    val ctx = LocalContext.current
    var s by remember { mutableStateOf(OverlaySettings.load(ctx)) }
    var on by remember { mutableStateOf(OverlaySettings.isOn(ctx) && OverlayService.instance != null) }
    val allowed = act.overlayAllowed.value

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun change(n: OverlaySettings) {
        s = n
        OverlaySettings.save(ctx, n)
        if (on) OverlayService.update(ctx)
    }

    fun setOn(v: Boolean) {
        if (v) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            OverlayService.start(ctx)
        } else {
            OverlayService.stop(ctx)
        }
        on = v
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Screen filter", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("A colour layer over every app — night tint, dimming, warm or cool cast.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))

        if (!allowed) {
            Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Needs “Display over other apps”", fontWeight = FontWeight.Medium)
                    Text("Allow ColorTune in the list that opens, then come back.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                    }) { Text("Allow") }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(s.drawColor()).copy(alpha = maxOf(0.25f, s.windowAlpha()))))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (on) "On" else "Off", fontWeight = FontWeight.Medium)
                    Text("Turn off any time from the notification", color = Muted, fontSize = 12.sp)
                }
                Switch(checked = on, enabled = allowed, onCheckedChange = { setOn(it) })
            }
        }

        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(OVERLAY_PRESETS, key = { it.first }) { (name, preset) ->
                FilledTonalButton(onClick = { change(preset) }) { Text(name) }
            }
        }

        Spacer(Modifier.height(8.dp))
        LabeledSlider("Filter colour", "${s.hue.roundToInt()}°", s.hue, 0f..360f) { change(s.copy(hue = it)) }
        HueStrip()
        LabeledSlider("Strength", "${(s.intensity * 100).roundToInt()}%", s.intensity, 0f..OverlaySettings.MAX_ALPHA) { change(s.copy(intensity = it)) }
        LabeledSlider("Dim", "${(s.dim * 100).roundToInt()}%", s.dim, 0f..OverlaySettings.MAX_ALPHA) { change(s.copy(dim = it)) }

        Spacer(Modifier.height(16.dp))
        Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
            Column(Modifier.padding(16.dp)) {
                Text("What the screen filter can't do", fontWeight = FontWeight.Medium)
                Text(
                    "Android only lets apps lay colour over the screen, so this tints and dims. Raising saturation, contrast or gamma " +
                        "for the whole screen (like a PC graphics panel) needs root. For true whole-screen white balance, " +
                        "use your phone's own display settings — on Samsung: Display › Screen mode › Vivid › White balance / Advanced settings. " +
                        "Overlay strength is capped at 80% because Android blocks taps through stronger overlays.",
                    color = Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }) { Text("Open display settings") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = Muted)
    }
    Slider(value = v, onValueChange = onChange, valueRange = range, colors = androidx.compose.material3.SliderDefaults.colors())
}

@Composable
private fun HueStrip() {
    val colors = remember { (0..12).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 30f, 0.85f, 1f))) } }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(colors)),
    )
}
