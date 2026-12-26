package com.ataglance.widget.data.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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
import com.ataglance.widget.widget.AtAGlanceWidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BluetoothBatteryRepository(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun readConnectedDeviceBattery(): BluetoothBatteryInfo? {
        if (!hasBluetoothPermission()) return null
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = manager?.adapter ?: return null
        if (!adapter.isEnabled) return null

        val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return null
        for (device in bonded) {
            if (isConnected(device)) {
                val battery = readBatteryLevel(device)
                if (battery in 0..100) {
                    return BluetoothBatteryInfo(
                        deviceName = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio",
                        batteryPercent = battery,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                }
            }
        }
        return null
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
}

class BluetoothStateReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = WidgetStateStore(context)
                val repo = BluetoothBatteryRepository(context)
                when (action) {
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        store.saveBluetoothDevice(repo.readConnectedDeviceBattery())
                    }
                    ACTION_BATTERY_LEVEL_CHANGED -> {
                        val device = getBluetoothDevice(intent)
                        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.BLUETOOTH_CONNECT
                        ) == PackageManager.PERMISSION_GRANTED
                        if (device != null && level in 0..100 && hasPerm) {
                            store.saveBluetoothDevice(
                                BluetoothBatteryInfo(
                                    deviceName = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio",
                                    batteryPercent = level,
                                    updatedAtEpochMs = System.currentTimeMillis()
                                )
                            )
                        } else {
                            store.saveBluetoothDevice(repo.readConnectedDeviceBattery())
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        store.saveBluetoothDevice(repo.readConnectedDeviceBattery())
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
