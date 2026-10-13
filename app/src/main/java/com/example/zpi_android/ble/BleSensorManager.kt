package com.example.zpi_android.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import java.util.UUID

@SuppressLint("MissingPermission")
class BleSensorManager(private val context: Context)
{
    private var isConnected: Boolean = false
    external fun sendBytesToC(data: ByteArray)

    private var bluetoothManager: BluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private var bluetoothAdapter:  BluetoothAdapter = bluetoothManager.adapter
    private var scanner: BluetoothLEScanner = bluetoothAdapter.bluetoothLeScanner
    private var bluetoothGatt: BluetoothGatt? = null

    private fun connect(device: BluetoothDevice)
    {
        this.bluetoothGatt = device.connectGatt(context, false, this.gattCallback)
    }

    private fun disconnect()
    {
        var gatt: BluetoothGatt? = this.bluetoothGatt
        if(gatt != null)
        {
            gatt.disconnect()
        }
    }

    private var gattCallback: BluetoothGattCallback = object : BluteoothGattCallback()
    {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int)
        {
            if(newState == BluetoothProfile.STATE_CONNECTED)
            {
                gatt.discoverServices()
            }
            else if(newState == BluetoothProfile.STATE_DISCONNECTED)
            {
                this.bluetoothGatt?.close()
                this.bluetoothGatt = null
            }
        }
    }

    private var scanCallback: ScanCallback = object : ScanCallback()
    {
        override fun onScanResult(callbackType: Int, result: ScanResult)
        {
            var device: BluetoothDevice = result.device
            var deviceName: String? = device.name

            if(deviceName == "CZUJNIK")
            {
                // scanner.stopScan(this)
                this.connect(device)
            }
        }
    }

    fun startScanning()
    {
        this.scanner.startScan(this.scanCallback)
    }

    fun stopScanning(scanCallback)
    {
        this.scanner.stopScan(this.scanCallback)
    }

    fun connect(device: BluetoothDevice) {
        // Tu wchodzi kod callbacku BluetoothGattCallback z poprzednich przykładów
    }
}

/*
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context

@SuppressLint("MissingPermission")
class BleSkeleton(private var context: Context) {

    private var bluetoothGatt: BluetoothGatt? = null

    private var gattCallback: BluetoothGattCallback = object : BluetoothGattCallback()
    {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int)
        {

        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int)
        {

        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        )
        {

        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        )
        {

        }
    }

    fun connect(device: BluetoothDevice)
    {

    }

    fun disconnect()
    {

    }
}
*/
