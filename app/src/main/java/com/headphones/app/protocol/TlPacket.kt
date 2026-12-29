package com.headphones.app.protocol

/**
 * TL vendor packet: cmdId(2 LE) + transferId(1) + dataLen(2 LE) + payload.
 * Response bit is 0x8000 on cmdId.
 */
data class TlPacket(
    val commandId: Int,
    val transferId: Int,
    val payload: ByteArray,
) {
    val isResponse: Boolean get() = (commandId and RESPONSE_BIT) != 0
    val requestCommandId: Int get() = commandId and COMMAND_MASK

    fun encode(): ByteArray {
        val out = ByteArray(HEADER_SIZE + payload.size)
        writeLe(commandId and 0xFFFF, out, 0, 2)
        out[2] = (transferId and 0xFF).toByte()
        writeLe(payload.size, out, 3, 2)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, HEADER_SIZE, payload.size)
        }
        return out
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TlPacket) return false
        return commandId == other.commandId &&
            transferId == other.transferId &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = commandId
        result = 31 * result + transferId
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        const val HEADER_SIZE = 5
        const val RESPONSE_BIT = 0x8000
        const val COMMAND_MASK = 0x7FFF

        fun decode(bytes: ByteArray): TlPacket? {
            if (bytes.size < HEADER_SIZE) return null
            val cmd = readLe(bytes, 0, 2)
            val xfer = bytes[2].toInt() and 0xFF
            val len = readLe(bytes, 3, 2)
            if (bytes.size < HEADER_SIZE + len) return null
            val payload = if (len == 0) {
                ByteArray(0)
            } else {
                bytes.copyOfRange(HEADER_SIZE, HEADER_SIZE + len)
            }
            return TlPacket(cmd, xfer, payload)
        }

        fun writeLe(value: Int, dest: ByteArray, offset: Int, length: Int) {
            var v = value
            for (i in 0 until length) {
                dest[offset + i] = (v and 0xFF).toByte()
                v = v ushr 8
            }
        }

        fun readLe(src: ByteArray, offset: Int, length: Int): Int {
            var value = 0
            for (i in 0 until length) {
                value = value or ((src[offset + i].toInt() and 0xFF) shl (8 * i))
            }
            return value
        }
    }
}

object TlCommands {
    const val GET_CAPABILITY = 256
    const val GET_MTU = 257
    const val SEND_PROTOCOL_VERSION = 260
    const val GET_BATTERY = 262
    const val GET_KEY_FUNCTION = 264
    const val GET_NOISE = 268
    const val GET_SWITCH_FEATURE = 269
    const val GET_EQ = 271
    const val GET_MULTI_CONNECT = 274
    const val GET_USE_TIME = 296
    const val SET_FIND_MODE = 1024
    const val SET_KEY_FUNCTION = 1025
    const val SET_SWITCH_FEATURE = 1027
    const val SET_NOISE = 1028
    const val SET_EQ = 1030
    const val SET_MULTI_CONNECT_ACTION = 1035

    const val RSP_CAPABILITY = GET_CAPABILITY or TlPacket.RESPONSE_BIT
    const val RSP_BATTERY = GET_BATTERY or TlPacket.RESPONSE_BIT
    const val RSP_KEY_FUNCTION = GET_KEY_FUNCTION or TlPacket.RESPONSE_BIT
    const val RSP_NOISE = GET_NOISE or TlPacket.RESPONSE_BIT
    const val RSP_SWITCH_FEATURE = GET_SWITCH_FEATURE or TlPacket.RESPONSE_BIT
    const val RSP_EQ = GET_EQ or TlPacket.RESPONSE_BIT
    const val RSP_MULTI_CONNECT = GET_MULTI_CONNECT or TlPacket.RESPONSE_BIT
    const val RSP_USE_TIME = GET_USE_TIME or TlPacket.RESPONSE_BIT
    const val RSP_SET_FIND = SET_FIND_MODE or TlPacket.RESPONSE_BIT
    const val RSP_SET_KEY = SET_KEY_FUNCTION or TlPacket.RESPONSE_BIT
    const val RSP_SET_SWITCH = SET_SWITCH_FEATURE or TlPacket.RESPONSE_BIT
    const val RSP_SET_NOISE = SET_NOISE or TlPacket.RESPONSE_BIT
    const val RSP_SET_EQ = SET_EQ or TlPacket.RESPONSE_BIT
    const val RSP_SET_MULTI_CONNECT = SET_MULTI_CONNECT_ACTION or TlPacket.RESPONSE_BIT

    /** Feature ids used by realme Link setSwitchFeature (cmd 1027). */
    const val FEATURE_GAME_MODE = 8
    const val FEATURE_DUAL_CONNECT = 17
    const val FEATURE_HIGH_QUALITY = 24
    const val FEATURE_SPATIAL_3D = 27
    const val FEATURE_DYNAMIC_SOUND = 29
    const val FEATURE_TAKE_PHOTO = 54

    /** DualConnectionActivity o4 actions. */
    const val MULTI_ACTION_DISCONNECT = 0
    const val MULTI_ACTION_CONNECT = 1
    const val MULTI_ACTION_DELETE = 2

    /** Link O5(): setting 2 (NORMAL/CLOSE) → protocol 1; setting 1 (ANC) → 8; setting 4 (TRANSPARENT) → 2. */
    const val NOISE_NORMAL = 1
    const val NOISE_TRANSPARENCY = 2
    const val NOISE_ANC = 8
    const val NOISE_OFF_LEGACY = 0

    const val PROTOCOL_VERSION = "001"
    const val SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB"
}

data class BudBattery(
    val role: Int,
    val percent: Int,
    val charging: Boolean,
) {
    val label: String
        get() = when (role) {
            1 -> "L"
            2 -> "R"
            3 -> "Case"
            else -> "#$role"
        }

    /** True when the buds reported a usable level (not “unknown / hidden”). */
    val isKnown: Boolean get() = percent in 1..100
}

enum class NoiseMode { Off, Anc, Transparency }

fun NoiseMode.toProtocolValue(): Int = when (this) {
    // ITEM_NOISE_CLOSE / ITEM_NOISE_NORMAL → settingValue 2 → protocol 1
    NoiseMode.Off -> TlCommands.NOISE_NORMAL
    NoiseMode.Anc -> TlCommands.NOISE_ANC
    NoiseMode.Transparency -> TlCommands.NOISE_TRANSPARENCY
}

fun noiseModeFromProtocol(value: Int): NoiseMode = when (value) {
    TlCommands.NOISE_ANC, 16, 32 -> NoiseMode.Anc
    TlCommands.NOISE_TRANSPARENCY, 4 -> NoiseMode.Transparency
    // 0 (legacy) and 1 (Link NORMAL/CLOSE) are both "Normal"
    TlCommands.NOISE_NORMAL, TlCommands.NOISE_OFF_LEGACY -> NoiseMode.Off
    else -> NoiseMode.Off
}

/** Recommend EQ setting values from Link AllEqActivity → protocol via T5. */
enum class EqPreset(val settingValue: Int, val protocolId: Int, val label: String) {
    DeepBass(1, 1, "Deep bass"),
    PureRaw(2, 0, "Pure raw"),
    PureVoice(4, 2, "Pure voice"),
    PureBass(8, 3, "Pure bass"),
    ;

    companion object {
        fun fromProtocol(id: Int): EqPreset? = entries.firstOrNull { it.protocolId == id }
        fun fromSetting(value: Int): EqPreset? = entries.firstOrNull { it.settingValue == value }
    }
}

/** Gesture action codes (KeyFunctionInfo.action / ItemFactory.e). */
enum class KeyAction(val code: Int, val label: String) {
    DoubleTap(2, "Double tap"),
    TripleTap(3, "Triple tap"),
    PressHold(4, "Press & hold"),
}

/** Protocol function ids after ParamsConverter.A (Link setKeyFunction). */
enum class KeyFunction(val code: Int, val label: String) {
    Off(0, "Off"),
    PlayPause(1, "Play / Pause"),
    Assistant(3, "Voice assistant"),
    Previous(5, "Previous track"),
    Next(6, "Next track"),
    Noise(8, "Noise control"),
    VolumeUp(11, "Volume up"),
    VolumeDown(12, "Volume down"),
    Game(17, "Game mode"),
    ;

    companion object {
        fun fromCode(code: Int): KeyFunction =
            entries.firstOrNull { it.code == code } ?: Off
    }
}

data class KeyBinding(
    val ear: Int, // 1 = left deviceType, 2 = right deviceType
    val action: Int,
    val function: Int,
) {
    val earLabel: String get() = if (ear == 2) "Right" else "Left"
    val actionLabel: String get() = KeyAction.entries.firstOrNull { it.code == action }?.label ?: "Action $action"
    val functionLabel: String get() = KeyFunction.fromCode(function).label
}

data class DualDevice(
    val mac: String,
    val name: String,
    val connectionState: Int,
    val flag: Int,
) {
    val isConnected: Boolean get() = connectionState == 2
    val isConnecting: Boolean get() = connectionState == 1
    val isThisPhone: Boolean get() = flag == 1
    val stateLabel: String
        get() = when {
            isThisPhone && isConnected -> "This phone"
            isConnected -> "Connected"
            isConnecting -> "Connecting…"
            else -> "Not connected"
        }
}

data class UseTimeEntry(
    val role: Int,
    /** Wear time in minutes (Link: TimeUtil.y0(minutes/60, minutes%60)). */
    val minutes: Int,
) {
    val roleLabel: String
        get() = when (role) {
            1 -> "L"
            2 -> "R"
            else -> "#$role"
        }

    val formatted: String
        get() {
            val h = minutes / 60
            val m = minutes % 60
            return when {
                h > 0 && m > 0 -> "${h}h ${m}m"
                h > 0 -> "${h}h"
                else -> "${m}m"
            }
        }
}

fun parseBatteryPayload(payload: ByteArray): List<BudBattery>? {
    if (payload.isEmpty()) return null
    val status = payload[0].toInt() and 0xFF
    if (status != 0) return null
    if (payload.size < 2) return null
    val count = payload[1].toInt() and 0xFF
    if (count <= 0 || payload.size < 2 + count * 2) return null
    val out = ArrayList<BudBattery>(count)
    var offset = 2
    repeat(count) {
        val role = payload[offset].toInt() and 0xFF
        val raw = payload[offset + 1].toInt() and 0xFF
        offset += 2
        // Oppo/realme TL: bit7 = charging, bits0–6 = level.
        // Level 0 / >100 / 0x7F = unknown — skip so we can keep the last good reading.
        // Case at 0% is especially noisy when the lid is closed (T200 / Gadgetbridge).
        val charging = (raw and 0x80) != 0
        val level = raw and 0x7F
        if (level == 0 || level > 100) return@repeat
        if (role !in 1..3) return@repeat
        out += BudBattery(role, level, charging)
    }
    return out
}

/**
 * Merge a fresh battery report into the previous snapshot.
 * Parts omitted or reported as unknown keep their last known percent/charging flag.
 */
fun mergeBatteries(previous: List<BudBattery>, incoming: List<BudBattery>): List<BudBattery> {
    if (incoming.isEmpty()) return previous
    val byRole = previous.associateBy { it.role }.toMutableMap()
    for (next in incoming) {
        if (!next.isKnown) continue
        byRole[next.role] = next
    }
    return listOfNotNull(byRole[1], byRole[2], byRole[3])
}

fun parseNoisePayload(payload: ByteArray): NoiseMode? {
    if (payload.size < 4) return null
    if ((payload[0].toInt() and 0xFF) != 0) return null
    val value = payload[3].toInt() and 0xFF
    return noiseModeFromProtocol(value)
}

fun parseSwitchFeaturePayload(payload: ByteArray): Map<Int, Boolean>? {
    if (payload.size < 2) return null
    if ((payload[0].toInt() and 0xFF) != 0) return null
    val count = payload[1].toInt() and 0xFF
    if (count <= 0 || payload.size < 2 + count * 2) return null
    val out = LinkedHashMap<Int, Boolean>(count)
    var offset = 2
    repeat(count) {
        val feature = payload[offset].toInt() and 0xFF
        val status = payload[offset + 1].toInt() and 0xFF
        out[feature] = status == 1
        offset += 2
    }
    return out
}

fun parseKeyFunctionPayload(payload: ByteArray): List<KeyBinding>? {
    if (payload.size < 2) return null
    if ((payload[0].toInt() and 0xFF) != 0) return null
    val count = payload[1].toInt() and 0xFF
    if (count <= 0 || payload.size < 2 + count * 4) return null
    val out = ArrayList<KeyBinding>(count)
    var offset = 2
    repeat(count) {
        val deviceType = payload[offset].toInt() and 0xFF
        val action = payload[offset + 2].toInt() and 0xFF
        val function = payload[offset + 3].toInt() and 0xFF
        out += KeyBinding(deviceType, action, function)
        offset += 4
    }
    return out
}

fun parseEqPayload(payload: ByteArray): EqPreset? {
    if (payload.size < 2) return null
    if ((payload[0].toInt() and 0xFF) != 0) return null
    return EqPreset.fromProtocol(payload[1].toInt() and 0xFF)
}

/**
 * Link PollCommandManager.s0 / CommandUtil.o:
 * payload = [status][count][role u8][minutes u32 LE]… (5 bytes per ear).
 * Role map (ParamsConverter.f): 1=Left, 2=Right, 3=Case.
 * Some notify paths omit status — fall back to count-at-0.
 */
fun parseUseTimePayload(payload: ByteArray): List<UseTimeEntry>? {
    parseUseTimeAt(payload, countOffset = 1, requireStatusOk = true)?.let { return it }
    return parseUseTimeAt(payload, countOffset = 0, requireStatusOk = false)
}

private fun parseUseTimeAt(
    payload: ByteArray,
    countOffset: Int,
    requireStatusOk: Boolean,
): List<UseTimeEntry>? {
    if (payload.size <= countOffset) return null
    if (requireStatusOk) {
        if ((payload[0].toInt() and 0xFF) != 0) return null
    }
    val count = payload[countOffset].toInt() and 0xFF
    val dataStart = countOffset + 1
    if (count <= 0 || payload.size < dataStart + count * 5) return null

    var left: Int? = null
    var right: Int? = null
    var offset = dataStart
    repeat(count) {
        val role = payload[offset].toInt() and 0xFF
        var minutes = TlPacket.readLe(payload, offset + 1, 4)
        // Guard: a few firmwares have reported seconds; Link UI expects minutes.
        if (minutes > 100_000) minutes /= 60
        if (minutes < 0) minutes = 0
        when (role) {
            1 -> left = minutes
            2 -> right = minutes
            // Rare 0-based variants
            0 -> if (left == null) left = minutes
        }
        offset += 5
    }
    // Always surface L/R so the UI never sticks on "Loading…" after a valid reply.
    return listOf(
        UseTimeEntry(1, left ?: 0),
        UseTimeEntry(2, right ?: 0),
    )
}

fun encodeKeyFunctionPayload(bindings: List<KeyBinding>): ByteArray {
    val out = ByteArray(1 + bindings.size * 4)
    out[0] = bindings.size.toByte()
    var offset = 1
    for (b in bindings) {
        out[offset] = b.ear.toByte()
        out[offset + 1] = 1 // button
        out[offset + 2] = b.action.toByte()
        out[offset + 3] = b.function.toByte()
        offset += 4
    }
    return out
}

fun encodeSwitchFeatureQuery(featureIds: IntArray): ByteArray {
    val out = ByteArray(1 + featureIds.size)
    out[0] = featureIds.size.toByte()
    featureIds.forEachIndexed { i, id -> out[i + 1] = id.toByte() }
    return out
}

fun encodeKeyFunctionQuery(): ByteArray {
    val ids = intArrayOf(1, 3, 4, 5, 6, 11, 12, 8, 13, 17, 31, 26, 27, 0)
    val out = ByteArray(1 + ids.size)
    out[0] = ids.size.toByte()
    ids.forEachIndexed { i, id -> out[i + 1] = id.toByte() }
    return out
}

/** Payload after status byte — Link CommandUtil.h(str, 1, payload). */
fun parseMultiConnectPayload(payload: ByteArray): List<DualDevice>? {
    if (payload.size < 2) return null
    if ((payload[0].toInt() and 0xFF) != 0) return null
    var offset = 1
    if (offset >= payload.size) return null
    val count = payload[offset].toInt() and 0xFF
    offset += 1
    if (count <= 0) return emptyList()
    val out = ArrayList<DualDevice>(count)
    repeat(count) {
        if (offset + 9 > payload.size) return out.ifEmpty { null }
        val macBytes = payload.copyOfRange(offset, offset + 6)
        val mac = macBytes.joinToString(":") { b -> "%02X".format(b) }
        val lengthField = payload[offset + 6].toInt() and 0xFF
        val state = payload[offset + 7].toInt() and 0xFF
        val flag = payload[offset + 8].toInt() and 0xFF
        val nameLen = payload[offset + 9].toInt() and 0xFF
        val nameStart = offset + 10
        if (nameStart + nameLen > payload.size) return out.ifEmpty { null }
        val name = payload.copyOfRange(nameStart, nameStart + nameLen)
            .toString(Charsets.UTF_8)
            .ifBlank { mac }
        out += DualDevice(mac, name, state, flag)
        // Link: i2 = i9 + ((iE - iE4) - 3) where iE = lengthField
        offset = nameStart + nameLen + ((lengthField - nameLen) - 3)
        if (offset < nameStart + nameLen) offset = nameStart + nameLen
    }
    return out
}

fun encodeMultiConnectAction(mac: String, action: Int): ByteArray? {
    val parts = mac.split(":", "-").mapNotNull { it.toIntOrNull(16)?.toByte() }
    if (parts.size != 6) return null
    val out = ByteArray(8)
    out[0] = 1
    parts.forEachIndexed { i, b -> out[1 + i] = b }
    out[7] = action.toByte()
    return out
}
