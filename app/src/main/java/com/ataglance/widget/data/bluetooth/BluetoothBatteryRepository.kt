package com.ataglance.widget.data.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.ataglance.widget.data.WidgetStateStore
import com.ataglance.widget.model.BluetoothBatteryInfo
import com.ataglance.widget.model.BluetoothDeviceKind
import com.ataglance.widget.model.WatchAlertType
import com.ataglance.widget.model.WatchStatusAlert
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BluetoothBatteryRepository(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun readConnectedDevices(): List<BluetoothBatteryInfo> {
        if (!hasBluetoothPermission()) return emptyList()
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = manager?.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()

        val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return emptyList()
        val connected = mutableListOf<BluetoothBatteryInfo>()
        val now = System.currentTimeMillis()

        for (device in bonded) {
            if (!isConnected(device)) continue
            val battery = readBatteryLevel(device)
            if (battery !in 0..100) continue
            val name = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Device"
            val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            connected += BluetoothBatteryInfo(
                deviceName = name,
                batteryPercent = battery,
                kind = classifyDevice(name, majorClass),
                updatedAtEpochMs = now
            )
        }

        // Watches first, then audio devices, then others
        return connected.sortedBy {
            when (it.kind) {
                BluetoothDeviceKind.WATCH -> 0
                BluetoothDeviceKind.AUDIO -> 1
                BluetoothDeviceKind.OTHER -> 2
            }
        }
    }

    /**
     * Returns true if ANY bonded watch currently has an active Bluetooth ACL link
     * (either Classic BR/EDR or BLE), regardless of whether battery level is reported.
     * Prevents false "Left watch behind?" alerts when a dual-transport Pixel Watch
     * tears down a temporary BLE link while BR/EDR remains connected.
     */
    @SuppressLint("MissingPermission")
    fun isAnyWatchConnected(): Boolean {
        if (!hasBluetoothPermission()) return false
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = manager?.adapter ?: return false
        if (!adapter.isEnabled) return false

        val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return false
        for (device in bonded) {
            if (!isConnected(device)) continue
            val name = device.name.orEmpty()
            val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            if (classifyDevice(name, majorClass) == BluetoothDeviceKind.WATCH) {
                return true
            }
        }
        return false
    }

    private fun hasBluetoothPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun isConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            (method.invoke(device) as? Boolean) == true
        }.getOrDefault(false)
    }

    private fun readBatteryLevel(device: BluetoothDevice): Int {
        return runCatching {
            val method = device.javaClass.getMethod("getBatteryLevel")
            (method.invoke(device) as? Int) ?: -1
        }.getOrDefault(-1)
    }

    companion object {
        fun classifyDevice(name: String, majorDeviceClass: Int?): BluetoothDeviceKind {
            val lower = name.lowercase()
            if (
                majorDeviceClass == BluetoothClass.Device.Major.WEARABLE ||
                lower.contains("watch") ||
                lower.contains("fitbit") ||
                lower.contains("garmin") ||
                lower.contains("wear")
            ) {
                return BluetoothDeviceKind.WATCH
            }
            if (
                majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                lower.contains("buds") ||
                lower.contains("pods") ||
                lower.contains("headphone") ||
                lower.contains("earbud") ||
                lower.contains("bose") ||
                lower.contains("sony") ||
                lower.contains("jabra")
            ) {
                return BluetoothDeviceKind.AUDIO
            }
            return BluetoothDeviceKind.OTHER
        }
    }
}

class BluetoothStateReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = WidgetStateStore(context)
                val settings = store.getSettings()
                if (settings.demoModeEnabled) return@launch
                val repo = BluetoothBatteryRepository(context)
                val hasPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
                val device = getBluetoothDevice(intent)
                val deviceName = if (hasPerm) device?.name.orEmpty() else ""
                val majorClass = if (hasPerm) runCatching { device?.bluetoothClass?.majorDeviceClass }.getOrNull() else null
                val kind = BluetoothBatteryRepository.classifyDevice(deviceName, majorClass)

                val connectedList = repo.readConnectedDevices().toMutableList()

                when (action) {
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        store.saveBluetoothDevices(connectedList)
                        if (deviceName.contains("pod", ignoreCase = true)) {
                            store.saveAirPodsStatus(null)
                        }
                        if (kind == BluetoothDeviceKind.WATCH && settings.showWatchDisconnectedAlert) {
                            // Dual-transport Pixel Watch frequently drops its BLE link while BR/EDR
                            // stays connected. Wait briefly and verify no watch link remains active.
                            if (repo.isAnyWatchConnected()) {
                                val currentAlert = store.getSnapshot().watchAlert
                                if (currentAlert?.type == WatchAlertType.DISCONNECTED_LEFT_BEHIND) {
                                    store.saveWatchAlert(null)
                                }
                            } else {
                                delay(6_000L)
                                val stillDisconnected = !repo.isAnyWatchConnected()
                                if (stillDisconnected) {
                                    val label = deviceName.ifBlank { "Pixel Watch" }
                                    store.saveWatchAlert(
                                        WatchStatusAlert(
                                            type = WatchAlertType.DISCONNECTED_LEFT_BEHIND,
                                            deviceName = label,
                                            message = "Left $label behind?",
                                            postedAtEpochMs = System.currentTimeMillis()
                                        )
                                    )
                                } else {
                                    store.saveBluetoothDevices(repo.readConnectedDevices())
                                    val currentAlert = store.getSnapshot().watchAlert
                                    if (currentAlert?.type == WatchAlertType.DISCONNECTED_LEFT_BEHIND) {
                                        store.saveWatchAlert(null)
                                    }
                                }
                            }
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        store.saveBluetoothDevices(connectedList)
                        if (kind == BluetoothDeviceKind.WATCH || repo.isAnyWatchConnected()) {
                            // Clear any charged / left-behind alerts once the watch reconnects
                            store.saveWatchAlert(null)
                        }
                    }
                    ACTION_BATTERY_LEVEL_CHANGED -> {
                        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                        if (device != null && level in 0..100 && hasPerm) {
                            val label = deviceName.ifBlank { "Bluetooth Device" }
                            val updated = BluetoothBatteryInfo(
                                deviceName = label,
                                batteryPercent = level,
                                kind = kind,
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                            connectedList.removeAll { it.deviceName.equals(label, ignoreCase = true) }
                            connectedList.add(0, updated)
                        }
                        store.saveBluetoothDevices(connectedList)
                        if (kind == BluetoothDeviceKind.WATCH || repo.isAnyWatchConnected()) {
                            val currentAlert = store.getSnapshot().watchAlert
                            if (currentAlert?.type == WatchAlertType.DISCONNECTED_LEFT_BEHIND) {
                                store.saveWatchAlert(null)
                            }
                        }
                    }
                }
                AtAGlanceWidgetRenderer.updateAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    companion object {
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
}
