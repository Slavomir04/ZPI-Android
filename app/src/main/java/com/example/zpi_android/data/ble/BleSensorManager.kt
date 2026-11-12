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
import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.zpi_android.data.ble.BleScanState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.iterator

import android.util.Log
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.IBleSensorManager

@SuppressLint("MissingPermission")
class BleSensorManager(private var context: Context) : IBleSensorManager
{
    val SERVICE_UUID:   UUID =  UUID.fromString("7A200000-2A1B-4C3D-8E5F-123456789ABC");
    val DATA_UUID:      UUID =  UUID.fromString("7A200001-2A1B-4C3D-8E5F-123456789ABC");
    val READS_PER_FRAME_UUID:      UUID =  UUID.fromString("7A200002-2A1B-4C3D-8E5F-123456789ABC");
    val CCCD_UUID:      UUID =  UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private var bluetoothManager: BluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private var scanner: BluetoothLeScanner? = null

    private val activeConnections = ConcurrentHashMap<String, BluetoothGatt>()
    private val connectionsStatesMap = ConcurrentHashMap<String, DeviceConnectionState>()
    private val availableDevicesMap = ConcurrentHashMap<String, DeviceInfo>()

    private var _availableDevicesFlow: MutableStateFlow<HashMap<String, DeviceInfo>> = MutableStateFlow(hashMapOf())
    override val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>> = _availableDevicesFlow.asStateFlow()

    private var _connectionStatesFlow: MutableStateFlow<HashMap<String, DeviceConnectionState>> = MutableStateFlow(hashMapOf())
    override val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>> = _connectionStatesFlow.asStateFlow()

    private var _imuDataFlow: MutableSharedFlow<ImuData> = MutableSharedFlow(extraBufferCapacity = 64)
    override val imuDataFlow: SharedFlow<ImuData> = _imuDataFlow.asSharedFlow()

    // Liczba probek w ostatniej odebranej ramce BLE dla kazdego urzadzenia.
    private val _receivedReadsPerFrameFlow = MutableStateFlow<HashMap<String, Int>>(hashMapOf())
    override val receivedReadsPerFrameFlow: StateFlow<HashMap<String, Int>> = _receivedReadsPerFrameFlow.asStateFlow()

    private val _scanState = MutableStateFlow(BleScanState())
    override val scanStateFlow = _scanState.asStateFlow()

    var maxDeviceCount = 2
    var deviceCount = 0

    override fun connect(deviceId: String)
    {
        if(this.activeConnections.containsKey(deviceId) || this.activeConnections.size >= this.maxDeviceCount)
        {
            return
        }

        val adapter = checkNotNull(bluetoothAdapter) { "Bluetooth unavailable" }
        check(adapter.isEnabled) { "Bluetooth disabled" }
        var device: BluetoothDevice = adapter.getRemoteDevice(deviceId)

        this.connectionsStatesMap.put(deviceId, DeviceConnectionState.DEVICE_STATE_CONNECTING)
        this._connectionStatesFlow.value = HashMap(this.connectionsStatesMap)

        /*NOTE(bartek):
         * podajemy nasz gattCallback czyli ten obiekt w ktorym nadpisujemy onConnectionStateChanged
         * i inne. */
        try {
            val gatt = checkNotNull(device.connectGatt(context, false, this.gattCallback))
            this.activeConnections[deviceId] = gatt
            this.deviceCount = this.activeConnections.size
        } catch (error: RuntimeException) {
            this.connectionsStatesMap[deviceId] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
            this._connectionStatesFlow.value = HashMap(this.connectionsStatesMap)
            throw error
        }
        /**/

        // Firmware ustawia poczatkowo readsPerFrame = 1.
        // Konfiguracja wiekszej ramki dopiero po odkryciu uslug i negocjacji MTU.
    }

    override fun disconnect(deviceId: String)
    {
        var gatt: BluetoothGatt? = this.activeConnections.get(deviceId)
        if(gatt != null)
        {
            this.connectionsStatesMap.put(deviceId, DeviceConnectionState.DEVICE_STATE_DISCONNECTING)
            this._connectionStatesFlow.value = HashMap(this.connectionsStatesMap)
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
        this._connectionStatesFlow.value = HashMap(this.connectionsStatesMap)
    }

    override fun setReadsPerFrame(deviceId: String, readsPerFrame: Byte)
    {
        // READS_PER_FRAME_UUID przyjmuje liczbe probek w jednej ramce, nie czestotliwosc w Hz.
        // Przy logicznym MTU 247 firmware dopuszcza maksymalnie 19 probek.
        if(readsPerFrame.toInt() !in 1..19)
        {
            return
        }

        var gatt: BluetoothGatt? = this.activeConnections.get(deviceId)
        if(gatt != null)
        {
            var service: BluetoothGattService? = gatt.getService(SERVICE_UUID)
            if(service != null)
            {
                var readsPerFrameCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(READS_PER_FRAME_UUID)
                if(readsPerFrameCharacteristic != null)
                {
                    var packet: ByteArray = byteArrayOf(readsPerFrame)
                    readsPerFrameCharacteristic.value = packet
                    gatt.writeCharacteristic(readsPerFrameCharacteristic)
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

            if(newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS)
            {
                this@BleSensorManager.connectionsStatesMap.put(address, DeviceConnectionState.DEVICE_STATE_CONNECTED)
                this@BleSensorManager._connectionStatesFlow.value = HashMap(this@BleSensorManager.connectionsStatesMap)
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.discoverServices()
            }
            else if(newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS)
            {
                gatt.close()
                this@BleSensorManager.activeConnections.remove(address)
                this@BleSensorManager.deviceCount = this@BleSensorManager.activeConnections.size
                this@BleSensorManager._receivedReadsPerFrameFlow.update { current ->
                    HashMap(current).apply { remove(address) }
                }

                this@BleSensorManager.connectionsStatesMap.put(address, DeviceConnectionState.DEVICE_STATE_DISCONNECTED)
                this@BleSensorManager._connectionStatesFlow.value = HashMap(this@BleSensorManager.connectionsStatesMap)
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
                    var readsPerFrameCharacteristic: BluetoothGattCharacteristic? = service.getCharacteristic(READS_PER_FRAME_UUID)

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

        // Najpierw konczymy zapis CCCD, dopiero potem negocjujemy MTU.
        // Android nie powinien miec dwoch operacji GATT jednoczesnie.
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int)
        {
            if(descriptor.uuid == CCCD_UUID && status == BluetoothGatt.GATT_SUCCESS)
            {
                gatt.requestMtu(247)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int)
        {
            if(status == BluetoothGatt.GATT_SUCCESS)
            {
                Log.d("BLE_MTU", "${gatt.device.address}: wynegocjowane MTU=$mtu")
            }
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
            if(characteristic.uuid == DATA_UUID && value.size >= 6)
            {
                // Naglowek main.c: u32 timestampUs, u8 readsPerFrame, u8 sensorRanges.
                var readsPerFrame: Int = value[4].toInt() and 0xFF
                if(readsPerFrame == 0 || value.size != 6 + readsPerFrame * 12)
                {
                    Log.w("BLE_IMU", "Niepoprawna ramka: ${value.size} B, readsPerFrame=$readsPerFrame")
                    return
                }

                this@BleSensorManager._receivedReadsPerFrameFlow.update { current ->
                    HashMap(current).apply { put(gatt.device.address, readsPerFrame) }
                }

                var buffer: ByteBuffer = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)

                var controllerTimestampUs: Long = buffer.int.toLong() and 0xFFFFFFFFL
                var receptionTimestampUs: Long = SystemClock.elapsedRealtimeNanos() / 1000L
                buffer.get() // readsPerFrame, juz odczytane z naglowka

                var sensorRangesRaw: Int = buffer.get().toInt() and 0xFF
                var accelRangeRaw: Int = (sensorRangesRaw ushr 4) and 0x0f
                var gyroRangeRaw: Int = sensorRangesRaw and 0x0f

                // Pole refreshHz zostaje dla zgodnosci z istniejacym ImuData.
                // Jest to przyblizona czestotliwosc wysylania ramek BLE (15 ms), a nie ODR BMI270.
                val refreshHz: Int = 66

                // ODR wyznaczany tak samo jak w plex_SetODR() w firmware (okres BLE = 15000 us).
                val requiredHz = (readsPerFrame.toLong() * 1_000_000L + 14_999L) / 15_000L
                val odrHz: Long = when {
                    requiredHz <= 25L -> 25L
                    requiredHz <= 50L -> 50L
                    requiredHz <= 100L -> 100L
                    requiredHz <= 200L -> 200L
                    requiredHz <= 400L -> 400L
                    requiredHz <= 800L -> 800L
                    else -> 1600L
                }
                val sampleIntervalUs = 1_000_000L / odrHz

                // Jedna notyfikacja BLE zawiera readsPerFrame odrebnych probek.
                for(readIdx in 0 until readsPerFrame)
                {
                    // Kolejnosc w FIFO BMI270/main.c: gyroX,Y,Z, potem accelX,Y,Z.
                    var gyroX: Short = buffer.short
                    var gyroY: Short = buffer.short
                    var gyroZ: Short = buffer.short
                    var accelX: Short = buffer.short
                    var accelY: Short = buffer.short
                    var accelZ: Short = buffer.short

                    // Timestamp w naglowku jest przyblizonym punktem odniesienia dla ostatniej
                    // probki. Starsze probki cofamy o rowne odstepy wynikajace z ODR BMI270.
                    // Maska zachowuje 32-bitowe zawijanie micros() po stronie mikrokontrolera.
                    val sampleOffsetUs = (readsPerFrame - 1 - readIdx).toLong() * sampleIntervalUs
                    val sampleControllerTimestampUs =
                        (controllerTimestampUs - sampleOffsetUs) and 0xFFFFFFFFL

                    var parsedData: ImuData = ImuData(
                        deviceId = gatt.device.address,
                        controllerTimestampUs = sampleControllerTimestampUs,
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
                     * kod testujacy: logujemy tylko pierwsza probke z ramki,
                     * zeby nie generowac setek logow na sekunde. */
                    if(readIdx == 0)
                    {
                        val rawHex = value.joinToString(" ") {
                            "%02X".format(it.toInt() and 0xFF)
                        }

                        Log.d(
                            "BLE_IMU",
                            "Device: ${parsedData.deviceId}\n" +
                                    "controllerTimestampUs: ${parsedData.controllerTimestampUs} us (czas odczytu FIFO)\n" +
                                    "receptionTimestampUs: ${parsedData.receptionTimestampUs} us\n" +
                                    "readsPerFrame: $readsPerFrame\n" +
                                    "BLE refreshHz (stala): ${parsedData.refreshHz} Hz\n" +
                                    "Accel: X=${parsedData.accelX}, Y=${parsedData.accelY}, Z=${parsedData.accelZ}\n" +
                                    "Gyro:  X=${parsedData.gyroX}, Y=${parsedData.gyroY}, Z=${parsedData.gyroZ}\n" +
                                    "RAW: $rawHex"
                        )
                    }
                    /**/

                    // Timestamp MCU jest interpolowany osobno dla kazdej probki;
                    // receptionTimestampUs pozostaje rzeczywistym czasem odbioru notyfikacji.
                    this@BleSensorManager._imuDataFlow.tryEmit(parsedData)
                }
            }
            return
        }
        /**/
    }

    private var scanCallback: ScanCallback = object : ScanCallback()
    {
        override fun onScanFailed(errorCode: Int) {
            _scanState.value = BleScanState(errorCode = errorCode)
        }

        override fun onScanResult(callbackType: Int, result: ScanResult)
        {
            var device: BluetoothDevice = result.device
            var deviceName: String? = device.name
            var macAddress: String = device.address

            if(!this@BleSensorManager.availableDevicesMap.containsKey(macAddress))
            {
                var info: DeviceInfo = DeviceInfo(macAddress, deviceName)
                this@BleSensorManager.availableDevicesMap.put(macAddress, info)
                this@BleSensorManager._availableDevicesFlow.value = HashMap(this@BleSensorManager.availableDevicesMap)
            }
        }
    }

    override fun startScanning()
    {
        val adapter = checkNotNull(bluetoothAdapter) { "Bluetooth unavailable" }
        check(adapter.isEnabled) { "Bluetooth disabled" }
        scanner = checkNotNull(adapter.bluetoothLeScanner) { "BLE scanner unavailable" }
        if (_scanState.value.isScanning) return
        this.availableDevicesMap.clear()
        this._availableDevicesFlow.value = HashMap(this.availableDevicesMap)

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

        _scanState.value = BleScanState(isScanning = true)
        try {
            this.scanner?.startScan(filters, settings, this.scanCallback)
        } catch (error: RuntimeException) {
            _scanState.value = BleScanState()
            throw error
        }
    }

    override fun stopScanning()
    {
        try {
            this.scanner?.stopScan(this.scanCallback)
        } finally {
            _scanState.value = BleScanState()
        }
    }
}
