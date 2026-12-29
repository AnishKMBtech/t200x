package com.headphones.app.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class T200SessionState(
    val sppState: TlSppClient.State = TlSppClient.State.Idle,
    val batteries: List<BudBattery> = emptyList(),
    val noiseMode: NoiseMode? = null,
    val gameMode: Boolean? = null,
    val highQuality: Boolean? = null,
    val spatial3d: Boolean? = null,
    val dynamicSound: Boolean? = null,
    val dualConnect: Boolean? = null,
    val takePhoto: Boolean? = null,
    val eqPreset: EqPreset? = null,
    val findMode: Boolean = false,
    val findPhoneRinging: Boolean = false,
    val keyBindings: List<KeyBinding> = emptyList(),
    val useTimes: List<UseTimeEntry> = emptyList(),
    /** True after a successful GET_USE_TIME (296) parse — distinguishes "not yet" from 0m. */
    val useTimeReady: Boolean = false,
    val dualDevices: List<DualDevice> = emptyList(),
    val lastError: String? = null,
    val lastEvent: String? = null,
    val linkConflict: Boolean = false,
)

class T200Session(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(T200SessionState())
    val state: StateFlow<T200SessionState> = _state.asStateFlow()

    private var client: TlSppClient? = null
    private var pollJob: Job? = null
    private var bootstrapJob: Job? = null
    private var retryJob: Job? = null
    private var boundAddress: String? = null
    private var pendingSwitchFeature: Int? = null
    private var findPhoneRingtone: Ringtone? = null
    private var connectGeneration = 0

    fun isRealmeLinkRunning(): Boolean {
        return try {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.runningAppProcesses.orEmpty().any { proc ->
                LINK_PACKAGES.any { pkg -> proc.processName == pkg || proc.processName.startsWith("$pkg:") }
            } || LINK_PACKAGES.any { pkg ->
                try {
                    appContext.packageManager.getApplicationInfo(pkg, 0)
                    am.runningAppProcesses.orEmpty().any { it.processName.contains("realme.link") }
                } catch (_: Throwable) {
                    false
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun ensureConnected(address: String?, btConnected: Boolean = true) {
        if (address.isNullOrBlank()) {
            disconnect(null)
            return
        }
        val spp = _state.value.sppState
        // Already up / in-flight for this MAC — never tear down on A2DP flicker.
        if (boundAddress == address &&
            (spp == TlSppClient.State.Connected || spp == TlSppClient.State.Connecting)
        ) {
            return
        }
        // Bonded is enough to open SPP. btConnected is a hint only — some phones
        // report A2DP late/false and used to block connect forever.
        if (!btConnected && spp == TlSppClient.State.Idle) {
            _state.update {
                it.copy(lastError = null, lastEvent = "Opening control channel…")
            }
        }
        startConnect(address)
    }

    @SuppressLint("MissingPermission")
    private fun startConnect(address: String) {
        retryJob?.cancel()
        retryJob = null
        bootstrapJob?.cancel()
        bootstrapJob = null
        pollJob?.cancel()
        pollJob = null
        stopFindPhone()
        client?.close()
        client = null
        pendingSwitchFeature = null

        boundAddress = address
        val gen = ++connectGeneration
        val linkRunning = isRealmeLinkRunning()
        val manager = appContext.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter ?: BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            _state.update { it.copy(lastError = "Bluetooth unavailable", sppState = TlSppClient.State.Failed) }
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (_: Throwable) {
            _state.update { it.copy(lastError = "Bad address", sppState = TlSppClient.State.Failed) }
            return
        }
        if (linkRunning) {
            _state.update {
                it.copy(
                    sppState = TlSppClient.State.Connecting,
                    lastEvent = "realme Link may be holding SPP — force-stop it if connect fails",
                    linkConflict = true,
                    lastError = null,
                )
            }
        } else {
            _state.update {
                it.copy(
                    sppState = TlSppClient.State.Connecting,
                    linkConflict = false,
                    lastError = null,
                    lastEvent = "Connecting control channel…",
                )
            }
        }
        val spp = TlSppClient(
            onPacket = { packet -> scope.launch { handlePacket(packet) } },
            onState = { s -> scope.launch { onSppState(s, device, gen) } },
        )
        client = spp
        spp.connect(device, adapter)
    }

    fun disconnect(reason: String?, clearAddress: Boolean = true) {
        bootstrapJob?.cancel()
        bootstrapJob = null
        pollJob?.cancel()
        pollJob = null
        retryJob?.cancel()
        retryJob = null
        connectGeneration++
        stopFindPhone()
        client?.close()
        client = null
        if (clearAddress) boundAddress = null
        pendingSwitchFeature = null
        _state.update {
            it.copy(
                sppState = TlSppClient.State.Idle,
                lastError = reason,
                lastEvent = reason?.let { r -> "disconnected: $r" },
                findMode = false,
                findPhoneRinging = false,
                useTimes = emptyList(),
                useTimeReady = false,
            )
        }
    }

    fun setNoise(mode: NoiseMode) {
        val ok = client?.send(
            TlCommands.SET_NOISE,
            byteArrayOf(1, 1, mode.toProtocolValue().toByte()),
        ) == true
        _state.update {
            it.copy(
                // Optimistic UI so Normal / ANC / Transparency always reflect the tap.
                noiseMode = if (ok) mode else it.noiseMode,
                lastEvent = if (ok) {
                    when (mode) {
                        NoiseMode.Off -> "noise → Normal"
                        NoiseMode.Anc -> "noise → ANC"
                        NoiseMode.Transparency -> "noise → Transparency"
                    }
                } else {
                    "noise command failed"
                },
                lastError = if (ok) null else "noise command failed",
            )
        }
        if (ok) {
            scope.launch {
                delay(120)
                requestNoise()
            }
        }
    }

    fun setGameMode(enabled: Boolean) {
        if (enabled) {
            // Game mode fights spatial / HQ latency — Link turns those down first.
            if (_state.value.spatial3d == true) {
                setSwitchFeature(TlCommands.FEATURE_SPATIAL_3D, false) { s, v -> s.copy(spatial3d = v) }
            }
            if (_state.value.highQuality == true) {
                setSwitchFeature(TlCommands.FEATURE_HIGH_QUALITY, false) { s, v -> s.copy(highQuality = v) }
            }
        }
        setSwitchFeature(TlCommands.FEATURE_GAME_MODE, enabled) { s, v ->
            s.copy(gameMode = v)
        }
    }

    fun setHighQuality(enabled: Boolean) {
        if (enabled && _state.value.spatial3d == true) {
            setSwitchFeature(TlCommands.FEATURE_SPATIAL_3D, false) { s, v -> s.copy(spatial3d = v) }
        }
        setSwitchFeature(TlCommands.FEATURE_HIGH_QUALITY, enabled) { s, v ->
            s.copy(highQuality = v)
        }
    }

    fun setSpatial3d(enabled: Boolean) {
        if (enabled && _state.value.highQuality == true) {
            setSwitchFeature(TlCommands.FEATURE_HIGH_QUALITY, false) { s, v -> s.copy(highQuality = v) }
        }
        setSwitchFeature(TlCommands.FEATURE_SPATIAL_3D, enabled) { s, v ->
            s.copy(spatial3d = v)
        }
    }

    fun setDynamicSound(enabled: Boolean) = setSwitchFeature(TlCommands.FEATURE_DYNAMIC_SOUND, enabled) { s, v ->
        s.copy(dynamicSound = v)
    }

    fun setDualConnect(enabled: Boolean) {
        setSwitchFeature(TlCommands.FEATURE_DUAL_CONNECT, enabled) { s, v ->
            s.copy(dualConnect = v)
        }
        if (enabled) {
            scope.launch {
                delay(200)
                requestDualDevices()
            }
        } else {
            _state.update { it.copy(dualDevices = emptyList()) }
        }
    }

    fun refreshDualDevices() {
        requestDualDevices()
    }

    fun dualDeviceAction(mac: String, action: Int) {
        val payload = encodeMultiConnectAction(mac, action) ?: run {
            _state.update { it.copy(lastError = "Bad device address") }
            return
        }
        val ok = client?.send(TlCommands.SET_MULTI_CONNECT_ACTION, payload) == true
        _state.update {
            it.copy(
                lastEvent = if (ok) {
                    when (action) {
                        TlCommands.MULTI_ACTION_DISCONNECT -> "Disconnecting $mac…"
                        TlCommands.MULTI_ACTION_CONNECT -> "Connecting $mac…"
                        TlCommands.MULTI_ACTION_DELETE -> "Removing $mac…"
                        else -> "Dual action $action"
                    }
                } else {
                    "dual action failed"
                },
                lastError = if (ok) null else "dual action failed",
            )
        }
        if (ok) {
            scope.launch {
                delay(400)
                requestDualDevices()
            }
        }
    }

    fun disconnectDualDevice(mac: String) = dualDeviceAction(mac, TlCommands.MULTI_ACTION_DISCONNECT)
    fun connectDualDevice(mac: String) = dualDeviceAction(mac, TlCommands.MULTI_ACTION_CONNECT)
    fun deleteDualDevice(mac: String) = dualDeviceAction(mac, TlCommands.MULTI_ACTION_DELETE)

    fun setEqPreset(preset: EqPreset) {
        val ok = client?.send(TlCommands.SET_EQ, byteArrayOf(preset.protocolId.toByte())) == true
        _state.update {
            it.copy(
                eqPreset = if (ok) preset else it.eqPreset,
                lastEvent = if (ok) "eq → ${preset.label}" else "eq command failed",
                lastError = if (ok) null else "eq command failed",
            )
        }
    }

    fun setFindBuds(enabled: Boolean) {
        val ok = client?.send(
            TlCommands.SET_FIND_MODE,
            byteArrayOf(if (enabled) 1 else 0),
        ) == true
        _state.update {
            it.copy(
                findMode = if (ok) enabled else it.findMode,
                lastEvent = if (ok) {
                    if (enabled) {
                        "Find buds ON — take them out of the case to hear the tone"
                    } else {
                        "Find buds OFF"
                    }
                } else {
                    "find command failed"
                },
                lastError = if (ok) null else "find command failed",
            )
        }
        // Keep pinging find while ON so tone doesn't die after a single beep.
        if (ok && enabled) {
            scope.launch {
                repeat(8) {
                    delay(2500)
                    if (!_state.value.findMode) return@launch
                    client?.send(TlCommands.SET_FIND_MODE, byteArrayOf(1))
                }
            }
        }
    }

    fun toggleFindPhone() {
        if (_state.value.findPhoneRinging) {
            stopFindPhone()
        } else {
            startFindPhone()
        }
    }

    fun setKeyFunction(ear: Int, action: Int, function: Int) {
        val binding = KeyBinding(ear, action, function)
        val ok = client?.send(
            TlCommands.SET_KEY_FUNCTION,
            encodeKeyFunctionPayload(listOf(binding)),
        ) == true
        if (ok) {
            _state.update { state ->
                val rest = state.keyBindings.filterNot { it.ear == ear && it.action == action }
                state.copy(
                    keyBindings = rest + binding,
                    lastEvent = "${binding.earLabel} ${binding.actionLabel} → ${binding.functionLabel}",
                    lastError = null,
                )
            }
            // Delay GET so optimistic UI isn't immediately overwritten by a stale 0.
            scope.launch {
                delay(500)
                requestKeys()
            }
        } else {
            _state.update { it.copy(lastError = "key command failed", lastEvent = "key command failed") }
        }
    }

    fun refresh() {
        client?.send(TlCommands.GET_BATTERY)
        requestNoise()
        requestFeatures()
        requestKeys()
        client?.send(TlCommands.GET_EQ)
        client?.send(TlCommands.GET_USE_TIME)
        if (_state.value.dualConnect == true) requestDualDevices()
    }

    fun retry(address: String?) {
        if (address.isNullOrBlank()) return
        boundAddress = null
        startConnect(address)
    }

    private fun setSwitchFeature(
        featureId: Int,
        enabled: Boolean,
        apply: (T200SessionState, Boolean?) -> T200SessionState,
    ) {
        pendingSwitchFeature = featureId
        val ok = client?.send(
            TlCommands.SET_SWITCH_FEATURE,
            byteArrayOf(featureId.toByte(), if (enabled) 1 else 0),
        ) == true
        _state.update {
            val next = if (ok) apply(it, enabled) else it
            next.copy(
                lastEvent = if (ok) "feature $featureId → $enabled" else "feature $featureId failed",
                lastError = if (ok) null else "feature $featureId failed",
            )
        }
    }

    private fun requestNoise() {
        client?.send(TlCommands.GET_NOISE, byteArrayOf(1, 1))
    }

    private fun requestFeatures() {
        client?.send(
            TlCommands.GET_SWITCH_FEATURE,
            encodeSwitchFeatureQuery(
                intArrayOf(
                    TlCommands.FEATURE_DUAL_CONNECT,
                    TlCommands.FEATURE_HIGH_QUALITY,
                    TlCommands.FEATURE_SPATIAL_3D,
                    TlCommands.FEATURE_DYNAMIC_SOUND,
                ),
            ),
        )
    }

    private fun requestKeys() {
        client?.send(TlCommands.GET_KEY_FUNCTION, encodeKeyFunctionQuery())
    }

    private fun requestDualDevices() {
        client?.send(TlCommands.GET_MULTI_CONNECT)
    }

    private fun startFindPhone() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtone = RingtoneManager.getRingtone(appContext, uri)
            ringtone?.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            ringtone?.play()
            findPhoneRingtone = ringtone
            _state.update {
                it.copy(findPhoneRinging = true, lastEvent = "phone ringing — tap again to stop")
            }
        } catch (t: Throwable) {
            _state.update { it.copy(lastError = "find phone failed: ${t.message}") }
        }
    }

    private fun stopFindPhone() {
        runCatching { findPhoneRingtone?.stop() }
        findPhoneRingtone = null
        _state.update {
            if (it.findPhoneRinging) it.copy(findPhoneRinging = false, lastEvent = "phone ring stopped")
            else it
        }
    }

    private fun onSppState(s: TlSppClient.State, device: BluetoothDevice, gen: Int) {
        if (gen != connectGeneration) return
        when (s) {
            TlSppClient.State.Connecting -> {
                _state.update {
                    it.copy(sppState = s, lastEvent = "Connecting control channel…", lastError = null)
                }
            }
            TlSppClient.State.Connected -> {
                _state.update {
                    it.copy(
                        sppState = s,
                        lastError = null,
                        linkConflict = false,
                        lastEvent = "Connected",
                    )
                }
                client?.send(TlCommands.GET_CAPABILITY)
                bootstrapJob?.cancel()
                bootstrapJob = scope.launch {
                    delay(200)
                    if (gen != connectGeneration) return@launch
                    client?.send(TlCommands.GET_BATTERY)
                    delay(80)
                    requestNoise()
                    delay(80)
                    requestFeatures()
                    delay(80)
                    requestKeys()
                    delay(80)
                    client?.send(TlCommands.GET_EQ)
                    delay(80)
                    client?.send(TlCommands.GET_USE_TIME)
                    delay(80)
                    requestDualDevices()
                }
                startPolling()
            }
            TlSppClient.State.Failed -> {
                pollJob?.cancel()
                bootstrapJob?.cancel()
                val linkRunning = isRealmeLinkRunning()
                _state.update {
                    it.copy(
                        sppState = s,
                        linkConflict = linkRunning,
                        lastError = null,
                        lastEvent = "Reconnecting…",
                    )
                }
                val addr = boundAddress ?: device.address
                retryJob?.cancel()
                retryJob = scope.launch {
                    delay(1600)
                    if (gen != connectGeneration) return@launch
                    if (_state.value.sppState != TlSppClient.State.Failed) return@launch
                    Log.i(TAG, "auto-retry SPP for $addr")
                    startConnect(addr)
                }
                // If still failed after a quiet window with no newer generation, surface error.
                scope.launch {
                    delay(12_000)
                    if (_state.value.sppState == TlSppClient.State.Failed &&
                        boundAddress == addr
                    ) {
                        _state.update {
                            it.copy(
                                lastError = if (isRealmeLinkRunning()) {
                                    "SPP blocked — force-stop realme Link, then tap Retry SPP"
                                } else {
                                    "SPP failed — tap Retry SPP"
                                },
                                lastEvent = "spp=Failed",
                            )
                        }
                    }
                }
            }
            TlSppClient.State.Closed, TlSppClient.State.Idle -> {
                _state.update { it.copy(sppState = s) }
            }
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(12_000)
                if (_state.value.sppState == TlSppClient.State.Connected) {
                    withContext(Dispatchers.IO) {
                        client?.send(TlCommands.GET_BATTERY)
                        // Use-time is easy to miss on the first bootstrap; refresh regularly.
                        if (tick % 2 == 0 || !_state.value.useTimeReady) {
                            client?.send(TlCommands.GET_USE_TIME)
                        }
                    }
                    tick++
                }
            }
        }
    }

    private fun handlePacket(packet: TlPacket) {
        when (packet.commandId) {
            TlCommands.RSP_CAPABILITY -> {
                _state.update { it.copy(lastEvent = "capability ok") }
                client?.send(TlCommands.GET_BATTERY)
                requestNoise()
            }
            TlCommands.RSP_BATTERY -> {
                Log.i(TAG, "battery payload=${packet.payload.toHex()}")
                val parsed = parseBatteryPayload(packet.payload)
                if (parsed != null) {
                    _state.update { s ->
                        val merged = mergeBatteries(s.batteries, parsed)
                        Log.i(
                            TAG,
                            "battery merged=" + merged.joinToString { b ->
                                "${b.label}:${b.percent}%${if (b.charging) "+" else ""}"
                            },
                        )
                        s.copy(batteries = merged, lastError = null)
                    }
                } else {
                    Log.w(TAG, "battery parse fail len=${packet.payload.size}")
                }
            }
            TlCommands.RSP_NOISE -> {
                Log.i(TAG, "noise payload=${packet.payload.toHex()}")
                val mode = parseNoisePayload(packet.payload)
                if (mode != null) {
                    _state.update { it.copy(noiseMode = mode, lastEvent = "noise=$mode") }
                } else {
                    _state.update { it.copy(lastEvent = "noise parse fail len=${packet.payload.size}") }
                }
            }
            TlCommands.RSP_SET_NOISE -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) "noise set ok" else "noise set status=$status",
                        lastError = if (status == 0) null else "noise set failed",
                    )
                }
                if (status == 0) requestNoise()
            }
            TlCommands.RSP_SWITCH_FEATURE -> {
                Log.i(TAG, "switch payload=${packet.payload.toHex()}")
                val map = parseSwitchFeaturePayload(packet.payload)
                if (map != null) {
                    val dualOn = map[TlCommands.FEATURE_DUAL_CONNECT]
                    _state.update { s ->
                        s.copy(
                            dualConnect = dualOn ?: s.dualConnect,
                            highQuality = map[TlCommands.FEATURE_HIGH_QUALITY] ?: s.highQuality,
                            spatial3d = map[TlCommands.FEATURE_SPATIAL_3D] ?: s.spatial3d,
                            dynamicSound = map[TlCommands.FEATURE_DYNAMIC_SOUND] ?: s.dynamicSound,
                            lastEvent = "features updated",
                        )
                    }
                    if (dualOn == true) requestDualDevices()
                }
            }
            TlCommands.RSP_SET_SWITCH -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                val feature = pendingSwitchFeature
                pendingSwitchFeature = null
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) {
                            "feature ${feature ?: "?"} set ok"
                        } else {
                            "feature set status=$status"
                        },
                        lastError = if (status == 0) null else "feature set failed",
                    )
                }
                if (status == 0) requestFeatures()
            }
            TlCommands.RSP_EQ -> {
                Log.i(TAG, "eq payload=${packet.payload.toHex()}")
                val preset = parseEqPayload(packet.payload)
                if (preset != null) {
                    _state.update { it.copy(eqPreset = preset, lastEvent = "eq=${preset.label}") }
                }
            }
            TlCommands.RSP_SET_EQ -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) "eq set ok" else "eq set status=$status",
                        lastError = if (status == 0) null else "eq set failed",
                    )
                }
                if (status == 0) client?.send(TlCommands.GET_EQ)
            }
            TlCommands.RSP_KEY_FUNCTION -> {
                Log.i(TAG, "keys payload=${packet.payload.toHex()}")
                val keys = parseKeyFunctionPayload(packet.payload)
                if (keys != null) {
                    _state.update { s ->
                        // Keep local non-zero bindings when the buds still report 0 (stale GET).
                        val merged = keys.map { remote ->
                            val local = s.keyBindings.firstOrNull {
                                it.ear == remote.ear && it.action == remote.action
                            }
                            if (remote.function == 0 && local != null && local.function != 0) local else remote
                        }
                        val extras = s.keyBindings.filter { local ->
                            merged.none { it.ear == local.ear && it.action == local.action }
                        }
                        s.copy(
                            keyBindings = merged + extras,
                            lastEvent = "keys updated (${merged.size})",
                        )
                    }
                }
            }
            TlCommands.RSP_SET_KEY -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) "key set ok" else "key set status=$status",
                        lastError = if (status == 0) null else "key set failed",
                    )
                }
            }
            TlCommands.RSP_MULTI_CONNECT -> {
                Log.i(TAG, "multiConnect payload=${packet.payload.toHex()}")
                val devices = parseMultiConnectPayload(packet.payload)
                if (devices != null) {
                    _state.update {
                        it.copy(
                            dualDevices = devices,
                            lastEvent = "dual devices (${devices.size})",
                        )
                    }
                }
            }
            TlCommands.RSP_SET_MULTI_CONNECT -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) "dual action ok" else "dual action status=$status",
                        lastError = if (status == 0) null else "dual action failed",
                    )
                }
                if (status == 0) requestDualDevices()
            }
            TlCommands.RSP_SET_FIND -> {
                val status = packet.payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
                _state.update {
                    it.copy(
                        lastEvent = if (status == 0) "find set ok" else "find set status=$status",
                        lastError = if (status == 0) null else "find set failed",
                        findMode = if (status != 0) false else it.findMode,
                    )
                }
            }
            TlCommands.RSP_USE_TIME -> {
                Log.i(TAG, "useTime payload=${packet.payload.toHex()}")
                val times = parseUseTimePayload(packet.payload)
                if (times != null) {
                    Log.i(
                        TAG,
                        "useTime parsed=" + times.joinToString { "${it.roleLabel}:${it.minutes}m" },
                    )
                    _state.update {
                        it.copy(
                            useTimes = times,
                            useTimeReady = true,
                            lastEvent = "use time updated",
                        )
                    }
                } else {
                    Log.w(TAG, "useTime parse fail len=${packet.payload.size}")
                    // Retry once shortly after a bad/empty frame.
                    scope.launch {
                        delay(400)
                        client?.send(TlCommands.GET_USE_TIME)
                    }
                }
            }
            else -> {
                Log.d(TAG, "unhandled cmd=0x${packet.commandId.toString(16)}")
            }
        }
    }

    companion object {
        private const val TAG = "T200Session"
        private val LINK_PACKAGES = listOf("com.realme.link", "com.realme.link.overseas")

        private fun ByteArray.toHex(): String =
            joinToString(" ") { b -> "%02x".format(b) }
    }
}
