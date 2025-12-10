package com.example.camerauw

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

@SuppressLint("MissingPermission") // Permissions are handled in MainActivity
class BluetoothManager(private val context: Context, private val listener: BluetoothListener) {

    interface BluetoothListener {
        fun onConnected()
        fun onDisconnected()
        fun onFocusTrigger()
        fun onShutterTrigger()
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager
        bluetoothManager.adapter
    }

    private val bluetoothLeScanner = bluetoothAdapter?.bluetoothLeScanner
    private var bluetoothGatt: BluetoothGatt? = null
    private var isScanning = false
    private val handler = Handler(Looper.getMainLooper())

    // UUIDs - Replace these with your actual hardware UUIDs
    // Using random UUIDs for demonstration
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("12345678-1234-1234-1234-1234567890AB")
        val CHARACTERISTIC_UUID: UUID = UUID.fromString("12345678-1234-1234-1234-1234567890AC")
        val CLIENT_CHARACTERISTIC_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    fun startScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter!!.isEnabled) {
            Log.e("BluetoothManager", "Bluetooth not enabled")
            return
        }

        if (isScanning) return

        val scanFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()

        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        isScanning = true
        bluetoothLeScanner?.startScan(listOf(scanFilter), scanSettings, scanCallback)
        Log.d("BluetoothManager", "Started scanning for $SERVICE_UUID")

        // Stop scan after 10 seconds to save battery if not found
        handler.postDelayed({
            if (isScanning) {
                stopScan()
                Log.d("BluetoothManager", "Scan timeout")
            }
        }, 10000)
    }

    fun stopScan() {
        if (!isScanning) return
        isScanning = false
        bluetoothLeScanner?.stopScan(scanCallback)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            super.onScanResult(callbackType, result)
            Log.d("BluetoothManager", "Device found: ${result.device.address}")
            stopScan()
            connectToDevice(result.device)
        }

        override fun onScanFailed(errorCode: Int) {
            super.onScanFailed(errorCode)
            Log.e("BluetoothManager", "Scan failed: $errorCode")
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        bluetoothGatt = device.connectGatt(context, false, gattCallback)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.d("BluetoothManager", "Connected to GATT server.")
                listener.onConnected()
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.d("BluetoothManager", "Disconnected from GATT server.")
                listener.onDisconnected()
                startScan() // Try to reconnect
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val service = gatt.getService(SERVICE_UUID)
                val characteristic = service?.getCharacteristic(CHARACTERISTIC_UUID)
                if (characteristic != null) {
                    gatt.setCharacteristicNotification(characteristic, true)
                    val descriptor = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID)
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(descriptor)
                    Log.d("BluetoothManager", "Subscribed to notifications")
                }
            } else {
                Log.w("BluetoothManager", "onServicesDiscovered received: $status")
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid == CHARACTERISTIC_UUID) {
                val value = characteristic.value[0].toInt()
                Log.d("BluetoothManager", "Received value: $value")
                handler.post {
                    when (value) {
                        1 -> listener.onFocusTrigger()
                        2 -> listener.onShutterTrigger()
                    }
                }
            }
        }
    }

    fun close() {
        bluetoothGatt?.close()
        bluetoothGatt = null
    }
}
