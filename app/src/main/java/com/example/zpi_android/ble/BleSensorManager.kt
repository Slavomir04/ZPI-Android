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

enum class DeviceConnectionState
{
    DEVICE_STATE_CONNECTED,
    DEVICE_STATE_CONNECTING,
    DEVICE_STATE_DISCONNECTED,
    DEVICE_STATE_DISCONNECTING,
}

@SuppressLint("MissingPermission")
class BleSensorManager(private var context: Context)
{
    private var bluetoothManager: BluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private var bluetoothAdapter:  BluetoothAdapter = bluetoothManager.adapter
    private var scanner: BluetoothLeScanner = bluetoothAdapter.bluetoothLeScanner
    private var activeConnections: HashMap<String, BluetoothGatt> = HashMap()
    private var connectionsStatesMap: HashMap<String, DeviceConnectionState> = HashMap()

    var maxDeviceCount = 0
    var deviceCount = 0

    private fun connect(device: BluetoothDevice)
    {
        /*NOTE(bartek):
         * podajemy nasz gattCallback czyli ten obiekt w ktorym nadpisujemy onConnectionStateChanged
         * i inne. */
        var address: String = device.address
        var gatt: BluetoothGatt = device.connectGatt(context, false, this.gattCallback)

        this.activeConnections.put(address, gatt)
        /**/
    }

    /*NOTE(bartek):
     * gdy to wywolamy to tez dostaniemy callback onConnectionStateChanged z informacja
     * ze sie rozlaczylo, dlatego poza gatt.disconnect() nie musimy robic nic innego */
    private fun disconnectAll()
    {
        for((address, gatt) in this.activeConnections)
        {
            var tempGatt: BluetoothGatt? = gatt
            if(tempGatt != null)
            {
                tempGatt.disconnect()
            }
        }
    }

    private var gattCallback: BluetoothGattCallback = object : BluetoothGattCallback()
    {
        /*NOTE(bartek):
         * ten callback zostanie wywolany po uzyciu BluetoothDevice.connectGatt().
         * Dostajemy tu informacje, czy udalo sie polaczyc z urzadzeniem ktore podalismy
         * w connectGatt() */
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int)
        {
            if(newState == BluetoothProfile.STATE_CONNECTED)
            {
                gatt.discoverServices()
            }
            else if(newState == BluetoothProfile.STATE_DISCONNECTED)
            {
                var address: String = gatt.device.address
                gatt.close()
                this@BleSensorManager.activeConnections.remove(address)
                this@BleSensorManager.deviceCount = this@BleSensorManager.activeConnections.size
            }
            return
        }

        /*NOTE(bartek):
         * ten callback zostanie wywolany po uzyciu BluetoothGatt.discoverServices().
         * Dostajemy w nim informacje o np characteristicach zadeklarowanych przez czujniki */
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int)
        {
            if(status == BluetoothGatt.GATT_SUCCESS)
            {
                var serviceUuid: UUID = UUID.fromString("7A200000-2A1B-4C3D-8E5F-123456789ABC")
                var dataUuid: UUID = UUID.fromString("7A200001-2A1B-4C3D-8E5F-123456789ABC")
                var rateUuid: UUID = UUID.fromString("7A200002-2A1B-4C3D-8E5F-123456789ABC")
                var cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

                var service: BluetoothGattService? = gatt.getService(serviceUuid)
                if(service != null)
                {
                    var dataCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(dataUuid)
                    var rateCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(rateUuid)

                    if(dataCharacteristic != null)
                    {
                        /*NOTE(bartek): odpalamy nasluchiwanie po stronie telefonu */
                        gatt.setCharacteristicNotification(dataCharacteristic, true)
                        /**/
                        var descriptor: BluetoothGattDescriptor? = dataCharacteristic.getDescriptor(cccdUuid)
                        if(descriptor != null)
                        {
                            /*NOTE(bartek): informujemy czujniki ze od teraz nasluchujemy */
                            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(descriptor)
                            /**/
                        }
                    }
                }
            }
            return
        }

        /*WARNING(bartek):
         * mamy dwie wersje onCharacteristicChanged dlatego ze w starszych wersjach api
         * sygnatura tej funkcji miala dwa argumenty, a w nowszej ma juz trzy. Roznica jest
         * taka ze w nowszym value przychodzi osobno a w starszym value bylo w obiekcie characteristic.
         * Tutaj robimy to tak ze w callbacku na stare api po prostu pakujemy odpowiednio argumenty
         * i wywolujemy ten nowy callback zeby miec jeden punkt z ktorego wychodzi przetwarzanie danych*/
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic)
        {
            onCharacteristicChanged(gatt, characteristic, characteristic.value)
            return
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray)
        {
            this@BleSensorManager.sendBytesToC(value)
            return
        }
        /**/
    }

    private var scanCallback: ScanCallback = object : ScanCallback()
    {
        override fun onScanResult(callbackType: Int, result: ScanResult)
        {
            var device: BluetoothDevice = result.device
            var deviceName: String? = device.name
            var macAddress: String = device.address

            if(deviceName == "CZUJNIK")
            {
                if(!this@BleSensorManager.activeConnections.containsKey(macAddress) && 
                    this@BleSensorManager.deviceCount < this@BleSensorManager.maxDeviceCount)
                {
                    this@BleSensorManager.connect(device)
                }
            }

            this@BleSensorManager.deviceCount = this@BleSensorManager.activeConnnections.size
            if(this@BleSensorManager.deviceCount >= this@BleSensorManager.maxDeviceCount)
            {
                this@BleSensorManager.scanner.stopScan(this@BleSensorManager.stopScanning())
            }
        }
    }

    fun startScanning()
    {
        this.scanner.startScan(this.scanCallback)
    }

    fun stopScanning()
    {
        this.scanner.stopScan(this.scanCallback)
    }
}
