package com.headphones.app.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.headphones.app.R
import com.headphones.app.bluetooth.T200BluetoothMonitor
import com.headphones.app.bluetooth.t200PreferredNames
import com.headphones.app.data.T200ConfigRepository
import com.headphones.app.data.T200Device
import com.headphones.app.protocol.BudBattery
import com.headphones.app.protocol.DualDevice
import com.headphones.app.protocol.EqPreset
import com.headphones.app.protocol.KeyAction
import com.headphones.app.protocol.KeyFunction
import com.headphones.app.protocol.NoiseMode
import com.headphones.app.protocol.T200Session
import com.headphones.app.protocol.T200SessionState
import com.headphones.app.protocol.TlSppClient
import com.headphones.app.protocol.UseTimeEntry
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = T200ConfigRepository(applicationContext)
        val monitor = T200BluetoothMonitor(applicationContext)
        val session = T200Session(applicationContext)
        setContent {
            var darkTheme by remember { mutableStateOf(readDarkTheme(applicationContext)) }
            var userName by remember { mutableStateOf(readUserName(applicationContext)) }
            LinkDeviceTheme(darkTheme = darkTheme) {
                if (userName.isNullOrBlank()) {
                    NameOnboardingScreen(
                        darkTheme = darkTheme,
                        onContinue = { name ->
                            writeUserName(applicationContext, name)
                            userName = name
                        },
                    )
                } else {
                    val devices = remember { repo.loadProductDevices() }
                    val primary = remember(devices) {
                        devices.firstOrNull { it.abbreviatoryName == "T200x" } ?: devices.firstOrNull()
                    }
                    DeviceHomeScreen(
                        primary = primary,
                        preferredNames = t200PreferredNames(devices),
                        monitor = monitor,
                        session = session,
                        darkTheme = darkTheme,
                        userName = userName.orEmpty(),
                        onToggleTheme = {
                            darkTheme = !darkTheme
                            writeDarkTheme(applicationContext, darkTheme)
                        },
                    )
                }
            }
        }
    }
}

private const val PREFS = "t200_ui"
private const val KEY_DARK = "dark_theme"
private const val KEY_THEME = "app_theme"
private const val KEY_NAME = "user_name"

private fun readDarkTheme(context: Context): Boolean {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // Drop plum / multi-theme preference — black & white only.
    return when (prefs.getString(KEY_THEME, null)) {
        "Light" -> false
        "Dark", "Plum" -> true
        else -> prefs.getBoolean(KEY_DARK, true)
    }
}

private fun writeDarkTheme(context: Context, dark: Boolean) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(KEY_DARK, dark)
        .putString(KEY_THEME, if (dark) "Dark" else "Light")
        .apply()
}

private fun readUserName(context: Context): String? =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NAME, null)

private fun writeUserName(context: Context, name: String) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_NAME, name.trim()).apply()
}

private val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
)

private val LinkTypography = Typography(
    titleLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

/** Flat monochrome system from design ref — 3 depth levels, no gradients. */
private val RadiusMd = 14.dp

private val LinkLight = lightColorScheme(
    primary = Color(0xFF171717),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF737373),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F5F5),
    onBackground = Color(0xFF171717),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171717),
    onSurfaceVariant = Color(0xFF737373),
    outline = Color(0xFFE5E5E5),
    surfaceVariant = Color(0xFFEEEEEE),
)

private val LinkDark = darkColorScheme(
    primary = Color(0xFFF5F5F5),
    onPrimary = Color(0xFF101010),
    secondary = Color(0xFFA1A1AA),
    onSecondary = Color(0xFF101010),
    background = Color(0xFF101010),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF1B1B1B),
    onSurface = Color(0xFFF5F5F5),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF303030),
    surfaceVariant = Color(0xFF242424),
)

@Composable
private fun LinkDeviceTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) LinkDark else LinkLight,
        typography = LinkTypography,
        content = content,
    )
}

private sealed interface PickerState {
    data object None : PickerState
    data object Eq : PickerState
    data class Key(val ear: Int, val action: KeyAction, val options: List<KeyFunction>) : PickerState
}

@Composable
private fun NameOnboardingScreen(onContinue: (String) -> Unit, darkTheme: Boolean) {
    var name by remember { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme
    val canContinue = name.trim().isNotEmpty()
    Box(
        modifier = Mod.fillMaxSize().background(scheme.background),
        contentAlignment = Alignment.Center,
    ) {
        SurfaceCard(modifier = Mod.padding(28.dp)) {
            Column(
                modifier = Mod.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_logo_earbud),
                    contentDescription = null,
                    modifier = Mod
                        .size(112.dp)
                        .clip(RoundedCornerShape(RadiusMd))
                        .background(if (darkTheme) Color(0xFF101010) else Color(0xFF171717)),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Mod.height(20.dp))
                Text(
                    text = "What’s your name?",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Text(
                    text = "Shown on your Buds T200x home screen",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Mod.padding(top = 6.dp, bottom = 18.dp),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    singleLine = true,
                    placeholder = { Text("Your name", color = Color(0xFFA3A3A3)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canContinue) onContinue(name.trim()) },
                    ),
                    shape = RoundedCornerShape(RadiusMd),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = scheme.outline,
                        unfocusedBorderColor = scheme.outline,
                        focusedTextColor = scheme.onSurface,
                        unfocusedTextColor = scheme.onSurface,
                        cursorColor = scheme.onSurface,
                        focusedContainerColor = scheme.surfaceVariant,
                        unfocusedContainerColor = scheme.surfaceVariant,
                    ),
                    modifier = Mod.fillMaxWidth(),
                )
                Spacer(Mod.height(16.dp))
                TextButton(
                    onClick = { if (canContinue) onContinue(name.trim()) },
                    enabled = canContinue,
                    modifier = Mod
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(RadiusMd))
                        .background(
                            if (canContinue) scheme.primary else scheme.surfaceVariant,
                        )
                        .padding(vertical = 6.dp),
                ) {
                    Text(
                        text = "Continue",
                        color = if (canContinue) scheme.onPrimary else Color(0xFFA3A3A3),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceHomeScreen(
    primary: T200Device?,
    preferredNames: Set<String>,
    monitor: T200BluetoothMonitor,
    session: T200Session,
    darkTheme: Boolean,
    userName: String,
    onToggleTheme: () -> Unit,
) {
    var status by remember { mutableStateOf(monitor.resolve(preferredNames)) }
    val sessionState by session.state.collectAsState()
    var picker by remember { mutableStateOf<PickerState>(PickerState.None) }
    val connected = sessionState.sppState == TlSppClient.State.Connected
    val connecting = sessionState.sppState == TlSppClient.State.Connecting

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { status = monitor.resolve(preferredNames) }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val needed = buildList {
                if (!monitor.hasConnectPermission()) add(Manifest.permission.BLUETOOTH_CONNECT)
                if (!monitor.hasScanPermission()) add(Manifest.permission.BLUETOOTH_SCAN)
            }.toTypedArray()
            if (needed.isNotEmpty()) permissionLauncher.launch(needed)
        }
        while (true) {
            val next = monitor.resolve(preferredNames)
            // Only commit when link identity actually changes — avoids 2s UI thrash.
            if (next.address != status.address ||
                next.bonded != status.bonded ||
                next.connected != status.connected ||
                next.permissionGranted != status.permissionGranted ||
                next.detail != status.detail
            ) {
                status = next
            }
            // Slow poll once SPP is up; faster while hunting a link.
            delay(if (session.state.value.sppState == TlSppClient.State.Connected) 8_000 else 2_500)
        }
    }

    LaunchedEffect(status.address, status.bonded, status.permissionGranted) {
        when {
            !status.permissionGranted -> Unit
            status.address != null && status.bonded -> {
                session.ensureConnected(status.address, btConnected = true)
            }
            // Keep an active SPP session if the BT monitor briefly blips (common on vivo).
            session.state.value.sppState == TlSppClient.State.Connected ||
                session.state.value.sppState == TlSppClient.State.Connecting -> Unit
            else -> session.disconnect(null)
        }
    }

    DisposableEffect(Unit) {
        onDispose { session.disconnect(null) }
    }

    when (val p = picker) {
        PickerState.None -> Unit
        PickerState.Eq -> OptionPickerDialog(
            title = "Sound effects",
            options = EqPreset.entries.map { it.label to it },
            selectedLabel = sessionState.eqPreset?.label,
            onDismiss = { picker = PickerState.None },
            onSelect = { preset ->
                session.setEqPreset(preset)
                picker = PickerState.None
            },
        )
        is PickerState.Key -> OptionPickerDialog(
            title = "${if (p.ear == 2) "Right" else "Left"} · ${p.action.label}",
            options = p.options.map { it.label to it },
            selectedLabel = keyLabel(sessionState, p.ear, p.action.code),
            onDismiss = { picker = PickerState.None },
            onSelect = { fn ->
                session.setKeyFunction(p.ear, p.action.code, fn.code)
                picker = PickerState.None
            },
        )
    }

    val title = "$userName's realme Buds T200x"
    val heroStatus = when {
        connected -> "Connected"
        connecting -> "Connecting…"
        status.connected -> sessionState.lastEvent ?: "Linking control…"
        else -> status.detail
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Mod
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
                Row(
                    modifier = Mod
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        modifier = Mod.weight(1f).padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = if (darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            contentDescription = "Theme",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                ModelHero(sppConnected = connected, statusText = heroStatus)

                SurfaceCard {
                    BatteryHeader(
                        batteries = sessionState.batteries,
                        connected = connected,
                        fallbackDetail = status.detail,
                    )
                }

                SurfaceCard(title = "Use time") {
                    UseTimeBlock(
                        times = sessionState.useTimes,
                        ready = sessionState.useTimeReady,
                        connected = connected,
                        onRetry = { session.refresh() },
                    )
                }

                SurfaceCard(title = "Noise control") {
                    NoiseModeRow(
                        selected = sessionState.noiseMode,
                        enabled = connected,
                        onSelect = { session.setNoise(it) },
                    )
                }

                SurfaceCard(title = "Dual device connect") {
                    SwitchRow(
                        title = "Dual device connect",
                        subtitle = if (sessionState.dualConnect == true) {
                            "On — manage phones below"
                        } else {
                            "Connect two phones / tablets"
                        },
                        checked = sessionState.dualConnect == true,
                        enabled = connected,
                        onCheckedChange = { session.setDualConnect(it) },
                    )
                    if (sessionState.dualConnect == true) {
                        DualDeviceList(
                            devices = sessionState.dualDevices,
                            enabled = connected,
                            onRefresh = { session.refreshDualDevices() },
                            onConnect = { session.connectDualDevice(it) },
                            onDisconnect = { session.disconnectDualDevice(it) },
                            onDelete = { session.deleteDualDevice(it) },
                        )
                    }
                }

                SurfaceCard(title = "Controls · Left") {
                    KeyRows(1, sessionState, connected) { action, options ->
                        picker = PickerState.Key(1, action, options)
                    }
                }
                SurfaceCard(title = "Controls · Right") {
                    KeyRows(2, sessionState, connected) { action, options ->
                        picker = PickerState.Key(2, action, options)
                    }
                }

                SurfaceCard(title = "Sound effects") {
                    JumpRow(
                        title = "EQ preset",
                        subtitle = sessionState.eqPreset?.label ?: "Choose a preset",
                        enabled = connected,
                        onClick = { picker = PickerState.Eq },
                    )
                    SwitchRow(
                        title = "3D spatial audio",
                        subtitle = "Immersive surround",
                        checked = sessionState.spatial3d == true,
                        enabled = connected,
                        onCheckedChange = { session.setSpatial3d(it) },
                    )
                    SwitchRow(
                        title = "High-quality audio",
                        subtitle = "LDAC / Hi-Res when available",
                        checked = sessionState.highQuality == true,
                        enabled = connected,
                        onCheckedChange = { session.setHighQuality(it) },
                    )
                    SwitchRow(
                        title = "Dynamic sound effect",
                        subtitle = "Auto-tunes bass to content",
                        checked = sessionState.dynamicSound == true,
                        enabled = connected,
                        onCheckedChange = { session.setDynamicSound(it) },
                    )
                }

                Spacer(Mod.height(8.dp))
                Row(
                    modifier = Mod.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(onClick = { status = monitor.resolve(preferredNames) }) {
                        Text("Refresh BT", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(
                        onClick = { session.retry(status.address) },
                        enabled = status.bonded && status.address != null,
                    ) {
                        Text("Retry SPP", color = MaterialTheme.colorScheme.onSurface)
                    }
                }

                sessionState.lastError?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        modifier = Mod.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF6B6B),
                    )
                }
        }
    }
}

@Composable
private fun SurfaceCard(
    modifier: Modifier = Mod,
    title: String? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(RadiusMd))
            .background(scheme.surface)
            .border(1.dp, scheme.outline, RoundedCornerShape(RadiusMd)),
    ) {
        if (title != null) {
            Text(
                text = title,
                modifier = Mod.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        content()
        Spacer(Mod.height(6.dp))
    }
}

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<Pair<String, T>>,
    selectedLabel: String?,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        shape = RoundedCornerShape(RadiusMd),
        title = {
            Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { (label, value) ->
                    val selected = label == selectedLabel
                    Row(
                        modifier = Mod
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(RadiusMd))
                            .background(
                                when {
                                    selected && isDark -> scheme.primary
                                    else -> scheme.surfaceVariant
                                },
                            )
                            .border(
                                width = if (selected && !isDark) 1.5.dp else 0.dp,
                                color = if (selected && !isDark) scheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(RadiusMd),
                            )
                            .clickable { onSelect(value) }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val fg = when {
                            selected && isDark -> scheme.onPrimary
                            else -> scheme.onSurface
                        }
                        Text(
                            text = label,
                            modifier = Mod.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = fg,
                                modifier = Mod.size(18.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = scheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun KeyRows(
    ear: Int,
    sessionState: T200SessionState,
    enabled: Boolean,
    onPick: (KeyAction, List<KeyFunction>) -> Unit,
) {
    JumpRow(
        title = KeyAction.DoubleTap.label,
        subtitle = keyLabel(sessionState, ear, KeyAction.DoubleTap.code),
        enabled = enabled,
        onClick = {
            onPick(
                KeyAction.DoubleTap,
                listOf(KeyFunction.PlayPause, KeyFunction.Next, KeyFunction.Assistant, KeyFunction.Off),
            )
        },
    )
    JumpRow(
        title = KeyAction.TripleTap.label,
        subtitle = keyLabel(sessionState, ear, KeyAction.TripleTap.code),
        enabled = enabled,
        onClick = {
            onPick(
                KeyAction.TripleTap,
                listOf(
                    KeyFunction.Previous, KeyFunction.Next, KeyFunction.VolumeUp,
                    KeyFunction.VolumeDown, KeyFunction.Assistant, KeyFunction.Off,
                ),
            )
        },
    )
    JumpRow(
        title = KeyAction.PressHold.label,
        subtitle = keyLabel(sessionState, ear, KeyAction.PressHold.code),
        enabled = enabled,
        onClick = {
            onPick(
                KeyAction.PressHold,
                listOf(KeyFunction.Noise, KeyFunction.Assistant, KeyFunction.Off),
            )
        },
    )
}

private fun keyLabel(state: T200SessionState, ear: Int, action: Int): String {
    val binding = state.keyBindings.firstOrNull { it.ear == ear && it.action == action }
        ?: return defaultKeyLabel(ear, action)
    // Show the real binding (including Off) so SET changes are visible in the UI.
    return binding.functionLabel
}

private fun defaultKeyLabel(ear: Int, action: Int): String = when (action) {
    KeyAction.DoubleTap.code -> "Play / Pause"
    KeyAction.TripleTap.code -> if (ear == 2) "Previous track" else "Next track"
    KeyAction.PressHold.code -> "Noise control"
    else -> "—"
}

@Composable
private fun UseTimeBlock(
    times: List<UseTimeEntry>,
    ready: Boolean,
    connected: Boolean,
    onRetry: () -> Unit,
) {
    if (!connected) {
        Text(
            text = "Connect to load wear stats",
            modifier = Mod.padding(horizontal = 20.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val left = times.firstOrNull { it.role == 1 }
    val right = times.firstOrNull { it.role == 2 }
    Column(modifier = Mod.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            modifier = Mod.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            UseTimeEarColumn(
                label = "Left",
                value = if (ready) (left?.formatted ?: "0m") else "…",
            )
            UseTimeEarColumn(
                label = "Right",
                value = if (ready) (right?.formatted ?: "0m") else "…",
            )
        }
        if (!ready) {
            Text(
                text = "Reading wear time… tap to retry",
                modifier = Mod
                    .fillMaxWidth()
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun UseTimeEarColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ModelHero(sppConnected: Boolean, statusText: String) {
    BudsHero3D(
        sppConnected = sppConnected,
        statusText = statusText,
        modifier = Mod.padding(top = 2.dp, bottom = 4.dp),
    )
}

@Composable
private fun BatteryHeader(
    batteries: List<BudBattery>,
    connected: Boolean,
    fallbackDetail: String,
) {
    val left = batteries.firstOrNull { it.role == 1 }
    val right = batteries.firstOrNull { it.role == 2 }
    val case = batteries.firstOrNull { it.role == 3 }
    Column(
        modifier = Mod.fillMaxWidth().padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!connected && batteries.isEmpty()) {
            Text(
                text = fallbackDetail,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (connected && batteries.isEmpty()) {
            Text(
                text = "Reading battery…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Row(
                modifier = Mod.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                BatteryCell(R.drawable.ic_bud_left, "L", left)
                BatteryCell(R.drawable.ic_bud_right, "R", right)
                BatteryCell(R.drawable.ic_bud_case, "Case", case)
            }
        }
    }
}

@Composable
private fun BatteryCell(icon: Int, label: String, battery: BudBattery?) {
    val scheme = MaterialTheme.colorScheme
    val known = battery?.isKnown == true
    val charging = battery?.charging == true
    val percent = battery?.takeIf { it.isKnown }?.percent
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Mod.size(20.dp),
        )
        Spacer(Mod.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BatteryBar(percent = percent ?: 0, charging = charging && known)
            Spacer(Mod.width(3.dp))
            Text(
                text = percent?.let { "$it%" } ?: "--",
                fontSize = 14.sp,
                color = scheme.onSurface,
            )
            if (charging && known) {
                Spacer(Mod.width(1.dp))
                Icon(
                    imageVector = Icons.Filled.Bolt,
                    contentDescription = "Charging",
                    tint = scheme.onSurface,
                    modifier = Mod.size(13.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Mod.padding(top = 2.dp),
        )
    }
}

@Composable
private fun DualDeviceList(
    devices: List<DualDevice>,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(modifier = Mod.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Mod.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Paired phones",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Mod.weight(1f),
            )
            TextButton(onClick = onRefresh, enabled = enabled) {
                Text("Refresh", color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (devices.isEmpty()) {
            Text(
                text = "No other devices yet — pair a second phone while Dual is on",
                modifier = Mod.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            devices.forEach { device ->
                Column(
                    modifier = Mod
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(RadiusMd))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                ) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${device.stateLabel} · ${device.mac}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Mod.padding(top = 2.dp, bottom = 8.dp),
                    )
                    if (!device.isThisPhone) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (device.isConnected) {
                                TextButton(
                                    onClick = { onDisconnect(device.mac) },
                                    enabled = enabled,
                                ) {
                                    Text("Disconnect", color = MaterialTheme.colorScheme.onSurface)
                                }
                            } else {
                                TextButton(
                                    onClick = { onConnect(device.mac) },
                                    enabled = enabled,
                                ) {
                                    Text("Connect", color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            TextButton(
                                onClick = { onDelete(device.mac) },
                                enabled = enabled,
                            ) {
                                Text("Remove", color = Color(0xFFFF6B6B))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryBar(percent: Int, charging: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val level = percent.coerceIn(0, 100)
    val baseFill = when {
        level <= 15 && !charging -> Color(0xFFFF5A5A)
        level <= 30 && !charging -> Color(0xFFFFB020)
        else -> scheme.onSurface.copy(alpha = 0.85f)
    }
    val transition = rememberInfiniteTransition(label = "batt")
    val animatedPulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "battPulse",
    )
    val pulse = if (charging) animatedPulse else 1f
    val fillFraction = if (level <= 0) 0f else level / 100f
    Box(
        modifier = Mod
            .width(22.dp)
            .height(12.dp)
            .border(1.dp, scheme.onSurface.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
            .padding(1.5.dp),
    ) {
        if (fillFraction > 0f) {
            Box(
                modifier = Mod
                    .fillMaxWidth(fillFraction)
                    .height(9.dp)
                    .background(baseFill.copy(alpha = pulse), RoundedCornerShape(1.dp)),
            )
        }
    }
}

@Composable
private fun NoiseModeRow(
    selected: NoiseMode?,
    enabled: Boolean,
    onSelect: (NoiseMode) -> Unit,
) {
    val current = selected ?: NoiseMode.Off
    val options = listOf(
        Triple(NoiseMode.Anc, "ANC", R.drawable.realme_headset_ic_noise_reduction_off),
        Triple(NoiseMode.Off, "Normal", R.drawable.realme_headset_ic_noise_default_off),
        Triple(NoiseMode.Transparency, "Transparent", R.drawable.realme_headset_ic_noise_transparent_off),
    )
    Row(
        modifier = Mod
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(RadiusMd))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (mode, label, icon) ->
            NoiseSegment(
                label = label,
                icon = icon,
                selected = current == mode,
                enabled = enabled,
                modifier = Mod.weight(1f),
                onClick = { onSelect(mode) },
            )
        }
    }
}

@Composable
private fun NoiseSegment(
    label: String,
    icon: Int,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val bg = when {
        !selected -> Color.Transparent
        isDark -> scheme.primary
        else -> scheme.surface
    }
    val border = when {
        selected && !isDark -> scheme.primary
        else -> Color.Transparent
    }
    val fg = when {
        selected && isDark -> scheme.onPrimary
        selected -> scheme.onSurface
        else -> scheme.onSurfaceVariant
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Mod.size(26.dp),
            colorFilter = ColorFilter.tint(fg),
        )
        Spacer(Mod.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun JumpRow(
    title: String,
    subtitle: String?,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Mod
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Mod.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Mod.padding(top = 3.dp),
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Mod.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Mod.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Mod.padding(top = 3.dp),
                )
            }
        }
        val scheme = MaterialTheme.colorScheme
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = scheme.primary,
                checkedThumbColor = scheme.onPrimary,
                checkedBorderColor = scheme.primary,
                uncheckedTrackColor = scheme.surfaceVariant,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedBorderColor = scheme.outline,
            ),
        )
    }
}

