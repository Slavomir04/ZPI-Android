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

import android.util.Log

enum class DeviceConnectionState
{
    DEVICE_STATE_CONNECTED,
    DEVICE_STATE_CONNECTING,
    DEVICE_STATE_DISCONNECTED,
    DEVICE_STATE_DISCONNECTING,
}

data class DeviceInfo
(
    val id: String,
    val name: String? = null
)

data class ImuData
(
    val deviceId: String,
    val controllerTimestampUs: Long,
    val receptionTimestampUs: Long,
    val refreshHz: Int,
    val accelRangeRaw: Int,
    val gyroRangeRaw: Int,
    val accelX: Short,
    val accelY: Short,
    val accelZ: Short,
    val gyroX: Short,
    val gyroY: Short,
    val gyroZ: Short
)

@SuppressLint("MissingPermission")
class BleSensorManager(private var context: Context) : IDeviceManager
{
    val SERVICE_UUID:   UUID =  UUID.fromString("7A200000-2A1B-4C3D-8E5F-123456789ABC");
    val DATA_UUID:      UUID =  UUID.fromString("7A200001-2A1B-4C3D-8E5F-123456789ABC");
    val RATE_UUID:      UUID =  UUID.fromString("7A200002-2A1B-4C3D-8E5F-123456789ABC");
    val CCCD_UUID:      UUID =  UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private var bluetoothManager: BluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private var bluetoothAdapter: BluetoothAdapter = bluetoothManager.adapter
    private var scanner: BluetoothLeScanner? = bluetoothAdapter.bluetoothLeScanner

    private var activeConnections: HashMap<String, BluetoothGatt> = HashMap()
    private var connectionsStatesMap: HashMap<String, DeviceConnectionState> = HashMap()
    private var availableDevicesMap: HashMap<String, DeviceInfo> = HashMap()

    private var _availableDevicesFlow: MutableSharedFlow<HashMap<String, DeviceInfo>> = MutableSharedFlow(replay = 1)
    override val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>> = _availableDevicesFlow.asSharedFlow()

    private var _connectionStatesFlow: MutableSharedFlow<HashMap<String, DeviceConnectionState>> = MutableSharedFlow(replay = 1)
    override val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>> = _connectionStatesFlow.asSharedFlow()

    private var _imuDataFlow: MutableSharedFlow<ImuData> = MutableSharedFlow(extraBufferCapacity = 64)
    override val imuDataFlow: SharedFlow<ImuData> = _imuDataFlow.asSharedFlow()

    var maxDeviceCount = 2
    var deviceCount = 0

    override fun connect(deviceId: String)
    {
        if(this.activeConnections.containsKey(deviceId) || this.deviceCount >= this.maxDeviceCount)
        {
            return
        }

        var device: BluetoothDevice = this.bluetoothAdapter.getRemoteDevice(deviceId)
        
        this.connectionsStatesMap.put(deviceId, DeviceConnectionState.DEVICE_STATE_CONNECTING)
        this._connectionStatesFlow.tryEmit(this.connectionsStatesMap)

        /*NOTE(bartek):
         * podajemy nasz gattCallback czyli ten obiekt w ktorym nadpisujemy onConnectionStateChanged
         * i inne. */
        var gatt: BluetoothGatt = device.connectGatt(context, false, this.gattCallback)
        this.activeConnections.put(deviceId, gatt)
        this.deviceCount = this.activeConnections.size
        /**/
    }

    override fun disconnect(deviceId: String)
    {
        var gatt: BluetoothGatt? = this.activeConnections.get(deviceId)
        if(gatt != null)
        {
            this.connectionsStatesMap.put(deviceId, DeviceConnectionState.DEVICE_STATE_DISCONNECTING)
            this._connectionStatesFlow.tryEmit(this.connectionsStatesMap)
            gatt.disconnect()
        }
    }

    /*NOTE(bartek):
     * gdy to wywolamy to tez dostaniemy callback onConnectionStateChanged z informacja
     * ze sie rozlaczylo, dlatego poza gatt.disconnect() nie musimy robic nic innego */
    override fun disconnectAll()
    {
        for((address, gatt) in this.activeConnections)
        {
            var tempGatt: BluetoothGatt? = gatt
            if(tempGatt != null)
            {
                this.connectionsStatesMap.put(address, DeviceConnectionState.DEVICE_STATE_DISCONNECTING)
                tempGatt.disconnect()
            }
        }
        this._connectionStatesFlow.tryEmit(this.connectionsStatesMap)
    }

    override fun setRefreshRate(deviceId: String, hz: Byte)
    {
        var gatt: BluetoothGatt? = this.activeConnections.get(deviceId)
        if(gatt != null)
        {
            var service: BluetoothGattService? = gatt.getService(SERVICE_UUID)
            if(service != null)
            {
                var rateCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(RATE_UUID)
                if(rateCharacteristic != null)
                {
                    var packet: ByteArray = byteArrayOf(hz)
                    rateCharacteristic.value = packet
                    gatt.writeCharacteristic(rateCharacteristic)
                }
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
            var address: String = gatt.device.address

            if(newState == BluetoothProfile.STATE_CONNECTED)
            {
                this@BleSensorManager.connectionsStatesMap.put(address, DeviceConnectionState.DEVICE_STATE_CONNECTED)
                this@BleSensorManager._connectionStatesFlow.tryEmit(this@BleSensorManager.connectionsStatesMap)
                gatt.discoverServices()
            }
            else if(newState == BluetoothProfile.STATE_DISCONNECTED)
            {
                gatt.close()
                this@BleSensorManager.activeConnections.remove(address)
                this@BleSensorManager.deviceCount = this@BleSensorManager.activeConnections.size
                
                this@BleSensorManager.connectionsStatesMap.put(address, DeviceConnectionState.DEVICE_STATE_DISCONNECTED)
                this@BleSensorManager._connectionStatesFlow.tryEmit(this@BleSensorManager.connectionsStatesMap)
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
            if(characteristic.uuid == DATA_UUID && value.size == 18)
            {
                var buffer: ByteBuffer = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)

                var controllerTimestampUs: Long = buffer.int.toLong() and 0xFFFFFFFFL
                var receptionTimestampUs: Long = SystemClock.elapsedRealtimeNanos() / 1000L
                var refreshHz: Int = buffer.get().toInt() and 0xFF

                var sensorRangesRaw: Int = buffer.get().toInt()
                var accelRangeRaw: Int = (sensorRangesRaw ushr 4) and 0x0f
                var gyroRangeRaw: Int = sensorRangesRaw and 0x0f
                var accelX: Short = buffer.short
                var accelY: Short = buffer.short
                var accelZ: Short = buffer.short
                var gyroX: Short = buffer.short
                var gyroY: Short = buffer.short
                var gyroZ: Short = buffer.short

                var parsedData: ImuData = ImuData(
                    deviceId = gatt.device.address,
                    controllerTimestampUs = controllerTimestampUs,
                    receptionTimestampUs = receptionTimestampUs,
                    refreshHz = refreshHz,
                    accelRangeRaw = accelRangeRaw,
                    gyroRangeRaw = gyroRangeRaw,
                    accelX = accelX,
                    accelY = accelY,
                    accelZ = accelZ,
                    gyroX = gyroX,
                    gyroY = gyroY,
                    gyroZ = gyroZ
                )

                /*NOTE(bartek):
                 * kod testujacy: */
                val rawHex = value.joinToString(" ") {
                    "%02X".format(it.toInt() and 0xFF)
                }

                Log.d(
                    "BLE_IMU",
                    "Device: ${parsedData.deviceId}\n" +
                    "controllerTimestampUs: ${parsedData.controllerTimestampUs} us\n" +
                    "receptionTimestampUs: ${parsedData.receptionTimestampUs} us\n" +
                    "Refresh rate: ${parsedData.refreshHz} Hz\n" +
                    "Accel: X=${parsedData.accelX}, Y=${parsedData.accelY}, Z=${parsedData.accelZ}\n" +
                    "Gyro:  X=${parsedData.gyroX}, Y=${parsedData.gyroY}, Z=${parsedData.gyroZ}\n" +
                    "RAW: $rawHex"
                )
                /**/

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
