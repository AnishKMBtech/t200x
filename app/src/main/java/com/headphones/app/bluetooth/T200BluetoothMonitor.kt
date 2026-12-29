package com.headphones.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.headphones.app.data.T200Device

data class T200LinkStatus(
    val matched: Boolean,
    val connected: Boolean,
    val bonded: Boolean,
    val bluetoothName: String?,
    val address: String?,
    val permissionGranted: Boolean,
    val adapterEnabled: Boolean,
    val detail: String,
)

class T200BluetoothMonitor(private val context: Context) {

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun resolve(preferredNames: Set<String>): T200LinkStatus {
        if (!hasConnectPermission()) {
            return T200LinkStatus(
                matched = false,
                connected = false,
                bonded = false,
                bluetoothName = null,
                address = null,
                permissionGranted = false,
                adapterEnabled = false,
                detail = "Bluetooth permission needed",
            )
        }

        val manager = context.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter
            ?: BluetoothAdapter.getDefaultAdapter()

        if (adapter == null) {
            return T200LinkStatus(
                matched = false,
                connected = false,
                bonded = false,
                bluetoothName = null,
                address = null,
                permissionGranted = true,
                adapterEnabled = false,
                detail = "No Bluetooth adapter",
            )
        }

        if (!adapter.isEnabled) {
            return T200LinkStatus(
                matched = false,
                connected = false,
                bonded = false,
                bluetoothName = null,
                address = null,
                permissionGranted = true,
                adapterEnabled = false,
                detail = "Bluetooth is off",
            )
        }

        val namesLower = preferredNames.map { it.lowercase() }.toSet()
        fun matches(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            val n = name.lowercase()
            if (namesLower.any { it == n }) return true
            // Prefer T200x; still accept close family names if that is what BT reports.
            return n.contains("buds t200x") || n.contains("t200x") ||
                n.contains("buds t200") || n.contains("realme buds t200")
        }

        val bonded = adapter.bondedDevices.orEmpty().filter { matches(it.name) }

        val connectedCandidates = linkedSetOf<BluetoothDevice>()
        try {
            connectedCandidates += manager.getConnectedDevices(BluetoothProfile.GATT)
            connectedCandidates += manager.getConnectedDevices(BluetoothProfile.GATT_SERVER)
        } catch (_: SecurityException) {
        }

        // Classic audio profiles often used while "already connected" in system UI
        listOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
            BluetoothProfile.HEARING_AID,
        ).forEach { profile ->
            try {
                if (adapter.getProfileConnectionState(profile) == BluetoothAdapter.STATE_CONNECTED) {
                    // Profile connected globally; refine via bonded match + isConnected
                }
            } catch (_: Throwable) {
            }
        }

        val connectedMatched = bonded.filter { device ->
            isDeviceConnected(device) || connectedCandidates.any { it.address == device.address }
        }

        val primaryName = preferredNames.firstOrNull { it.equals("realme Buds T200x", ignoreCase = true) }
            ?: "realme Buds T200x"
        val bestConnected = connectedMatched.firstOrNull { it.name.equals(primaryName, ignoreCase = true) }
            ?: connectedMatched.firstOrNull { it.name?.contains("T200x", ignoreCase = true) == true }
            ?: connectedMatched.firstOrNull()
        val bestBonded = bonded.firstOrNull { it.name.equals(primaryName, ignoreCase = true) }
            ?: bonded.firstOrNull { it.name?.contains("T200x", ignoreCase = true) == true }
            ?: bonded.firstOrNull()

        return when {
            bestConnected != null -> T200LinkStatus(
                matched = true,
                connected = true,
                bonded = true,
                bluetoothName = bestConnected.name,
                address = bestConnected.address,
                permissionGranted = true,
                adapterEnabled = true,
                detail = "Connected",
            )
            bestBonded != null -> T200LinkStatus(
                matched = true,
                connected = false,
                bonded = true,
                bluetoothName = bestBonded.name,
                address = bestBonded.address,
                permissionGranted = true,
                adapterEnabled = true,
                detail = "Paired, not connected",
            )
            else -> T200LinkStatus(
                matched = false,
                connected = false,
                bonded = false,
                bluetoothName = null,
                address = null,
                permissionGranted = true,
                adapterEnabled = true,
                detail = "No T200x found in paired devices",
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        return try {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        } catch (_: Throwable) {
            false
        }
    }
}

fun t200PreferredNames(devices: List<T200Device>): Set<String> {
    return devices.map { it.bluetoothName }.toSet() +
        devices.map { it.displayName }.toSet() +
        setOf("realme Buds T200x", "realme Buds T200")
}
