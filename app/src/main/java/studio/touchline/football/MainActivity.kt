package studio.touchline.football

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Window
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import studio.touchline.core.MatchLength

private val Ink = Color(0xff121524)
private val Lime = Color(0xffd6fa73)
private val Coral = Color(0xffff957c)
private val Dark = darkColorScheme(
    primary = Lime, onPrimary = Ink, background = Ink, surface = Color(0xff1c2034),
    onBackground = Color(0xfff5f3ff), onSurface = Color(0xfff5f3ff),
    onSurfaceVariant = Color(0xffbabdd2), outline = Color(0xff5b6082),
)
private val Light = lightColorScheme(
    primary = Color(0xff373890), onPrimary = Color.White, background = Color(0xfff7f7fd),
    surface = Color(0xffececf8), onBackground = Ink, onSurface = Ink,
    onSurfaceVariant = Color(0xff505473), outline = Color(0xff7b80a0),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as FootballApp
        setContent {
            TouchlineTheme(window, app) {
                Shell(app, ::requestPermissionsForNearby, ::launchMatch)
            }
        }
    }

    private fun launchMatch(game: Game, mode: Mode, seconds: Int) {
        when (game) {
            Game.COURIER -> {
                startActivity(Intent(this, CourierActivity::class.java))
                return
            }
            Game.FOUR -> {
                startActivity(Intent(this, FourActivity::class.java).putExtra(MatchActivity.MODE, mode.name))
                return
            }
            Game.FOOTBALL -> Unit
        }
        startActivity(Intent(this, MatchActivity::class.java).apply {
            if (BuildConfig.DEBUG) intent.getStringExtra(LatencyTrace.EXTRA)?.let {
                putExtra(LatencyTrace.EXTRA, it)
            }
            putExtra(MatchActivity.MODE, mode.name)
            putExtra(MatchActivity.DURATION, seconds)
        })
    }

    private fun requestPermissionsForNearby(): Array<String> {
        val requested = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            requested += listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
            )
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requested += Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            requested += Manifest.permission.ACCESS_COARSE_LOCATION
            if (Build.VERSION.SDK_INT >= 29) requested += Manifest.permission.ACCESS_FINE_LOCATION
        }
        // Request coarse and fine together on Android 12 when location is needed.
        if (Build.VERSION.SDK_INT in 31..32 &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return requested.filter {
                it == Manifest.permission.ACCESS_COARSE_LOCATION || checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
        }
        return requested.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()
    }
}

@Composable
internal fun TouchlineTheme(window: Window, app: FootballApp, content: @Composable () -> Unit) {
    val options by app.options.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val dark = options.theme == "Dark" || options.theme == "System" && systemDark
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !dark
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

@Composable
private fun Shell(app: FootballApp, missingPermissions: () -> Array<String>, launch: (Game, Mode, Int) -> Unit) {
    var screen by rememberSaveable { mutableStateOf("home") }
    var gameName by rememberSaveable { mutableStateOf(Game.FOOTBALL.name) }
    val game = Game.valueOf(gameName)
    var pending by rememberSaveable { mutableStateOf(Mode.HOST.name) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var preset by rememberSaveable { mutableIntStateOf(MatchLength.DEFAULT) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var typedTime by rememberSaveable { mutableStateOf("") }
    var hostDuration by rememberSaveable { mutableIntStateOf(MatchLength.DEFAULT) }
    val selection = when {
        game != Game.FOOTBALL -> MatchLength.DEFAULT
        custom -> MatchLength.parse(typedTime)
        else -> preset
    }
    val link by app.nearby.state.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionDenied = missingPermissions().isNotEmpty()
        if (!permissionDenied) app.nearby.open(Mode.valueOf(pending), game)
    }
    fun goHome() {
        if (screen == "lobby") app.nearby.leave()
        screen = "home"
    }
    fun enter(mode: Mode) {
        pending = mode.name
        screen = "lobby"
        permissionDenied = false
        val missing = missingPermissions()
        if (missing.isEmpty()) app.nearby.open(mode, game) else permissions.launch(missing)
    }
    BackHandler(screen != "home") { goHome() }
    LaunchedEffect(link.status, screen) {
        if (screen == "lobby" && link.status == LinkStatus.CONNECTED) {
            screen = "home"
            launch(game, link.mode, hostDuration)
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (screen == "home") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("TOUCHLINE", color = MaterialTheme.colorScheme.primary,
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { screen = "settings" }) { Text("Settings") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Game.entries.forEach { item ->
                        FilterChip(selected = game == item, onClick = { gameName = item.name },
                            label = { Text(item.title) })
                    }
                }
                when (game) {
                    Game.COURIER -> {
                        val best by app.courierBest.collectAsStateWithLifecycle()
                        CourierCover(best)
                    }
                    Game.FOUR -> FourCover()
                    Game.FOOTBALL -> {
                        Cover()
                        DurationPicker(preset, custom, typedTime, selection,
                            onPreset = { preset = it; custom = false },
                            onCustom = { custom = true },
                            onTime = { typedTime = it },
                        )
                    }
                }
                Button(
                    onClick = { selection?.let { launch(game, Mode.LOCAL, it) } },
                    enabled = selection != null,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 15.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (game.supportsNearby) "Play on this phone" else "Play solo",
                            fontWeight = FontWeight.Bold, fontSize = 17.sp,
                            modifier = Modifier.weight(1f))
                        Text("→", fontSize = 22.sp)
                    }
                }
                if (game.supportsNearby) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { selection?.let { hostDuration = it; enter(Mode.HOST) } },
                        enabled = selection != null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    ) { Text("Host nearby") }
                    OutlinedButton(
                        onClick = { enter(Mode.GUEST) }, shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                    ) { Text("Join nearby") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.33f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { screen = "how" }) { Text("How to play") }
                    if (game.supportsNearby) TextButton(onClick = { screen = "history" }) { Text("Match history") }
                }
            } else {
                TextButton(onClick = ::goHome) { Text("←  Home") }
                when (screen) {
                    "lobby" -> Lobby(link, game, Mode.valueOf(pending), hostDuration, permissionDenied,
                        retry = { enter(Mode.valueOf(pending)) }, app.nearby)
                    "settings" -> Settings(app)
                    "history" -> History(app, game)
                    "how" -> when (game) {
                        Game.COURIER -> CourierInstructions()
                        Game.FOUR -> FourInstructions()
                        Game.FOOTBALL -> Instructions()
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover() {
    val violet = Color(0xff4945ab)
    val paper = Color(0xfff7f5ff)
    Box(
        Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xff171735), Color(0xff31296b), Color(0xff1b1c4c)))),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 350
            val anchor = Offset(size.width * 0.77f, size.height * 0.64f)
            for (i in 0..11) {
                val x = size.width * 0.35f + i * 15 * u
                drawLine(paper.copy(alpha = 0.08f), Offset(x + 110 * u, 0f),
                    Offset(x - 65 * u, size.height), 1.2f * u)
            }
            rotate(-26f, anchor) {
                val w = 185 * u
                val h = 121 * u
                val corner = anchor - Offset(w * 0.5f, h * 0.5f)
                drawRoundRect(Color(0xff10102a), corner + Offset(0f, 8 * u), Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(9 * u))
                drawRoundRect(violet, corner, Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(8 * u))
                val markings = Color(0xffc0baff).copy(alpha = 0.78f)
                drawRect(markings, corner + Offset(6 * u, 6 * u), Size(w - 12 * u, h - 12 * u),
                    style = Stroke(1.2f * u))
                drawLine(markings, anchor - Offset(0f, h * 0.5f - 6 * u),
                    anchor + Offset(0f, h * 0.5f - 6 * u), 1.2f * u)
                drawCircle(markings, 19 * u, anchor, style = Stroke(1.2f * u))
                val start = anchor + Offset(-52 * u, 31 * u)
                val bank = anchor + Offset(-7 * u, -42 * u)
                val ball = anchor + Offset(42 * u, -16 * u)
                drawLine(Lime.copy(alpha = 0.7f), start, bank, 2 * u)
                drawLine(Lime.copy(alpha = 0.7f), bank, ball, 2 * u)
                drawCircle(Lime.copy(alpha = 0.21f), 24 * u, start)
                drawCircle(Lime, 13 * u, start)
                drawCircle(Coral, 12 * u, anchor + Offset(61 * u, -36 * u))
                drawCircle(paper, 7 * u, ball)
            }
        }
        Column(Modifier.padding(18.dp)) {
            Text("Street\nFootball", color = paper, fontWeight = FontWeight.Black,
                fontSize = 44.sp, lineHeight = 42.sp, letterSpacing = (-2).sp)
            Spacer(Modifier.height(9.dp))
            Text("1 vs 1", color = Lime, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun DurationPicker(
    preset: Int, custom: Boolean, typedTime: String, selection: Int?,
    onPreset: (Int) -> Unit, onCustom: () -> Unit, onTime: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Match length", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(45, 90).forEach { seconds ->
                    FilterChip(selected = !custom && seconds == preset, onClick = { onPreset(seconds) },
                        label = { Text("$seconds s") })
                }
                FilterChip(selected = custom, onClick = onCustom, label = { Text("Custom") })
            }
            if (custom) OutlinedTextField(
                value = typedTime,
                onValueChange = { onTime(it.filter { char -> char in '0'..'9' }.take(3)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Seconds") },
                supportingText = { Text("${MatchLength.MIN}–${MatchLength.MAX} seconds") },
                isError = typedTime.isNotEmpty() && selection == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
        }
    }
}

@Composable
private fun PageTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineLarge,
    fontWeight = FontWeight.Black)

@Composable
private fun Lobby(state: LinkState, game: Game, mode: Mode, duration: Int, denied: Boolean, retry: () -> Unit, nearby: NearbyLink) {
    PageTitle(if (mode == Mode.HOST) "Host nearby" else "Find a match")
    if (denied) {
        Text("Allow nearby permissions in Android Settings to connect to another phone.")
        val context = LocalContext.current
        Button(onClick = {
            context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)))
        }) { Text("Open Android Settings") }
        TextButton(onClick = retry) { Text("Try again") }
        return
    }
    if (state.status == LinkStatus.CLOSED) {
        Text(state.detail)
        Button(onClick = retry) { Text("Try again") }
        return
    }
    if (state.status == LinkStatus.IDLE) {
        Button(onClick = retry) { Text(if (mode == Mode.HOST) "Open nearby match" else "Find nearby matches") }
        return
    }
    if (mode == Mode.HOST) {
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(state.name.ifBlank { "Opening match…" }, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(if (game == Game.FOOTBALL) "$duration-second match" else game.title,
                    style = MaterialTheme.typography.titleMedium)
                Text("Ask your friend to select ${game.title} and tap Join nearby.")
            }
        }
    } else {
        if (state.rooms.isEmpty()) Text("Looking for a host. Keep both phones on this screen.")
        if (game == Game.FOOTBALL) Text("The host sets the match length.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.rooms.forEach { room ->
            OutlinedButton(onClick = { nearby.join(room) }, modifier = Modifier.fillMaxWidth(),
                enabled = state.status == LinkStatus.LOOKING) { Text(room.label) }
        }
    }
    if (state.detail.isNotBlank()) Text(state.detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Turn on Bluetooth and Wi-Fi on both phones.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PairingDialog(state, nearby)
}

@Composable
internal fun PairingDialog(state: LinkState, nearby: NearbyLink) {
    state.code?.let { code ->
        AlertDialog(
            onDismissRequest = nearby::decline,
            title = { Text("Confirm pairing") },
            text = { Text("Both phones should show this code.\n\n$code",
                fontWeight = FontWeight.Medium, fontSize = 18.sp) },
            confirmButton = { TextButton(onClick = nearby::confirm) { Text("Code matches") } },
            dismissButton = { TextButton(onClick = nearby::decline) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Instructions() {
    PageTitle("How to play")
    Text("Drag on your MOVE pad to run. Use it to aim before you shoot.")
    Text("Tap KICK when the ball is close. Hold KICK and release for a stronger shot. Use the side walls to bank the ball around your opponent.")
    Text("Score three goals or lead when the match clock runs out. A tie goes to golden goal.")
    Text("On one phone, sit at opposite ends and use your own controls. On two phones, your goal is always at the bottom.")
}

@Composable
private fun Settings(app: FootballApp) {
    val options by app.options.collectAsStateWithLifecycle()
    PageTitle("Settings")
    ToggleRow("Match sounds", options.sound) { app.sound(it) }
    ToggleRow("Impact haptics", options.haptics) { app.haptics(it) }
    ToggleRow("Smooth rival motion", options.smoothing) { app.smoothing(it) }
    HorizontalDivider()
    Text("Appearance", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("System", "Dark", "Light").forEach { theme ->
            FilterChip(selected = options.theme == theme, onClick = { app.theme(theme) }, label = { Text(theme) })
        }
    }
}

@Composable
private fun ToggleRow(label: String, value: Boolean, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = value, onCheckedChange = changed)
    }
}

@Composable
private fun History(app: FootballApp, game: Game) {
    val history by remember(app, game) { app.history(game) }.collectAsStateWithLifecycle(initialValue = emptyList())
    PageTitle("Match history")
    if (history.isEmpty()) {
        Text("Finished matches will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text("Lime ${history.count { it.winner == 0 }} wins   ·   Coral ${history.count { it.winner == 1 }} wins",
        style = MaterialTheme.typography.titleMedium)
    history.forEach { result ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (result.mode == Mode.LOCAL.name) "Same phone" else "Two phones", fontWeight = FontWeight.Bold)
                val outcome = when (result.winner) {
                    0 -> "Lime won"
                    1 -> "Coral won"
                    else -> "Draw"
                }
                Text(outcome,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("${result.greenScore} – ${result.coralScore}", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black)
        }
    }
}
