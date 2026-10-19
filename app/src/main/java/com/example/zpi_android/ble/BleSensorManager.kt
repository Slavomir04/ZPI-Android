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
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    var maxDeviceCount = 2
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
                var service: BluetoothGattService? = gatt.getService(SERVICE_UUID)
                if(service != null)
                {
                    var dataCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(DATA_UUID)
                    var rateCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(RATE_UUID)

                    if(dataCharacteristic != null)
                    {
                        /*NOTE(bartek): odpalamy nasluchiwanie po stronie telefonu */
                        gatt.setCharacteristicNotification(dataCharacteristic, true)
                        /**/
                        var descriptor: BluetoothGattDescriptor? = dataCharacteristic.getDescriptor(CCCD_UUID)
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
            if(characteristic.uuid == DATA_UUID && value.size == 17)
            {
                var buffer: ByteBuffer = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)

                var controllerTimestampUs: Long = buffer.int.toLong() and 0xFFFFFFFFL
                var receptionTimestampUs: Long = SystemClock.elapsedRealtimeNanos() / 1000L
                var refreshHz: Int = buffer.get().toInt() and 0xFF
                var accelX: Short = buffer.short
                var accelY: Short = buffer.short
                var accelZ: Short = buffer.short
                var gyroX: Short = buffer.short
                var gyroY: Short = buffer.short
                var gyroZ: Short = buffer.short

                var parsedData: ImuData = ImuData(
                    gatt.device.address,
                    controllerTimestampUs,
                    receptionTimestampUs,
                    refreshHz,
                    accelX,
                    accelY,
                    accelZ,
                    gyroX,
                    gyroY,
                    gyroZ
                )

                this@BleSensorManager._imuDataFlow.tryEmit(parsedData)
            }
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

            if(!this@BleSensorManager.availableDevicesMap.containsKey(macAddress))
            {
                var info: DeviceInfo = DeviceInfo(macAddress, deviceName)
                this@BleSensorManager.availableDevicesMap.put(macAddress, info)
                this@BleSensorManager._availableDevicesFlow.tryEmit(this@BleSensorManager.availableDevicesMap)
            }
        }
    }

    override fun startScanning()
    {
        this.availableDevicesMap.clear()
        this._availableDevicesFlow.tryEmit(this.availableDevicesMap)

        /*NOTE(bartek): filtrujemy wyniki skanowania tylko na takie ktore maja nasze serviceUUID */
        var serviceParcelUUID: ParcelUuid = ParcelUuid(SERVICE_UUID)
        var filter: ScanFilter = ScanFilter.Builder()
            .setServiceUuid(serviceParcelUUID)
            .build()
        /**/

        var filters: ArrayList<ScanFilter> = ArrayList()
        filters.add(filter)

        var settings: ScanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        this.scanner?.startScan(filters, settings, this.scanCallback)
    }

    override fun stopScanning()
    {
        this.scanner?.stopScan(this.scanCallback)
    }
}
